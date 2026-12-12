package im.qianyan.reading;

import im.qianyan.identity.SessionService;
import im.qianyan.personal.PersonalService;
import im.qianyan.social.DirectPolicy;
import im.qianyan.social.SocialApi;
import java.math.BigInteger;
import java.util.*;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class WorkspaceQuery {
    private final JdbcTemplate db;
    public WorkspaceQuery(JdbcTemplate db) { this.db=db; }

    public record Unread(String unread,String firstUnreadSeq) {}
    public record Latest(UUID messageId,String seq,long createdAt,boolean mine,String preview,
                         @com.fasterxml.jackson.annotation.JsonIgnore java.time.Instant savedAt) {}
    public record Member(String username,String name,String generation) {}
    public record Group(String owner,String generation,String joinedAfter,List<Member> members) {}
    public record Room(UUID id,String username,String peer,boolean blocked,String blockVersion,boolean writable,
                       String friendEpoch,Latest latest,String unread,String firstUnreadSeq,String readThrough,
                       ReceiptPreferences.Preference myReceipt,ReceiptView acknowledged,
                       @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                       Group group,PersonalService.View view) {}
    public record Snapshot(SessionService.View user,List<Room> rooms,List<Map<String,Object>> requests,
                           List<Map<String,Object>> blocks,String totalUnread) {}
    // c = conversation, b = baseline, mine = viewer, contact = authorized relationship.
    public static final String INCOMING="""
        left join lateral (
            select count(*)::text as unread,min(m.seq)::text as first_unread
            from messages m
            where m.conversation_id=c.id and m.sender_id=contact.username
              and m.recalled_at is null and m.seq>greatest(b.floor_seq,mine.read_seq,v.cleared_through) and m.seq<=c.last_seq
        ) incoming on true
        """;

    private static final String SNAPSHOT="with contact as ("+SocialApi.CONTACTS+")"+"""
        select contact.*,"""+PersonalService.DIRECT+"""
            c.last_seq, b.floor_seq, mine.read_seq, mine.share_enabled,
            mine.preference_version, peer_state.account_id as other_member,
            last_msg.id as latest_id,last_msg.created_at,last_msg.sender_id=mine.account_id as mine,
            case when last_msg.recalled_at is not null then '消息已撤回' else left(regexp_replace(last_msg.body,'[[:space:]]+',' ','g'),81) end as preview,
            incoming.*,disclosed.*
        from contact
        left join conversations c on c.id=contact.room

        left join read_baselines b on b.conversation_id=c.id
        left join participant_read_state mine on mine.conversation_id=c.id and mine.account_id=?
        left join personal_views v on v.conversation_id=c.id and v.account_id=mine.account_id and v.generation=0
        left join messages last_msg on last_msg.conversation_id=c.id and last_msg.seq=c.last_seq
            and last_msg.seq>coalesce(v.cleared_through,0)
        left join participant_read_state peer_state on peer_state.conversation_id=c.id
            and peer_state.account_id=contact.username
        """+INCOMING+ReceiptView.RANGE+"""
        order by coalesce(v.pinned,false) desc,last_msg.created_at desc nulls last,contact.username collate "C"
        """;

    public Snapshot load(SessionService.View viewer,UUID active) {
        String me=viewer.account();
        var rooms=new ArrayList<Room>();
        var requests=new ArrayList<Map<String,Object>>();
        var blocks=new ArrayList<Map<String,Object>>();
        db.query(SNAPSHOT,rs->{
            String name=rs.getString("username"), peer=rs.getString("peer"), version=rs.getString("blockVersion");
            boolean blocked=rs.getBoolean("blocked");
            if(blocked) blocks.add(Map.of("username",name,"peer",peer,"blockVersion",version));
            if(rs.getObject("request")!=null)
                requests.add(Map.of("username",name,"peer",peer,"blockVersion",version,
                    "id",rs.getObject("request"),"incoming",rs.getBoolean("incoming")));
            UUID id=rs.getObject("room",UUID.class);
            if(id==null) return;
            if(rs.getObject("floor_seq")==null || rs.getObject("read_seq")==null ||
               rs.getObject("other_member")==null || (rs.getLong("last_seq")>rs.getLong("cleared") && rs.getObject("latest_id")==null)) {
                org.slf4j.LoggerFactory.getLogger(WorkspaceQuery.class).error("Incomplete workspace state");
                throw new DataRetrievalFailureException("Incomplete workspace state");
            }
            String preview=rs.getString("preview");
            Latest latest=null;
            if(preview!=null) {
                if(preview.codePointCount(0,preview.length())>80)
                    preview=preview.substring(0,preview.offsetByCodePoints(0,80))+"…";
                latest=new Latest(rs.getObject("latest_id",UUID.class),rs.getString("last_seq"),
                    rs.getTimestamp("created_at").getTime(),rs.getBoolean("mine"),preview,rs.getTimestamp("created_at").toInstant());
            }
            var unread=new Unread(rs.getString("unread"),rs.getString("first_unread"));
            var setting=new ReceiptPreferences.Preference(rs.getBoolean("share_enabled"),rs.getString("preference_version"));
            var range=rs.getString("first_own")==null?null:new ReceiptView(rs.getString("first_own"),rs.getString("last_own"));
            rooms.add(new Room(id,name,peer,blocked,version,rs.getBoolean("writable"),rs.getString("friendEpoch"),
                latest,unread.unread(),unread.firstUnreadSeq(),rs.getString("read_seq"),setting,range,null,PersonalService.View.from(rs)));
        },me,me,me,me,me,me,me,active);
        if(active!=null && rooms.stream().noneMatch(r->active.equals(r.id()))) throw DirectPolicy.denied();
        var total=rooms.stream().filter(r->!r.view().muted()).map(r->new BigInteger(r.unread())).reduce(BigInteger.ZERO,BigInteger::add);
        return new Snapshot(viewer,rooms,requests,blocks,total.toString());
    }
}
