package im.qianyan.groups;

import im.qianyan.identity.LoginView;
import im.qianyan.reading.WorkspaceQuery;
import im.qianyan.reading.WorkspaceQuery.*;
import im.qianyan.reading.ReceiptPreferences.Preference;
import java.util.*;
import java.math.BigInteger;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class GroupWorkspace {
    private final JdbcTemplate db;
    private final WorkspaceQuery direct;

    public GroupWorkspace(JdbcTemplate db,WorkspaceQuery direct) {
        this.db=db;
        this.direct=direct;
    }
    public record Invitation(UUID id,UUID groupId,String name,String owner) {}
    public record View(LoginView user,List<Room> rooms,List<Map<String,Object>> requests,
                     List<Map<String,Object>> blocks,String totalUnread,List<Invitation> invitations,boolean groupsUnavailable) {}

    public View directOnly(LoginView viewer,UUID activeDirect) {
        var b=direct.load(viewer,activeDirect);
        return new View(viewer,b.rooms(),b.requests(),b.blocks(),b.totalUnread(),List.of(),true);
    }

    @org.springframework.transaction.annotation.Transactional(isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public View load(LoginView viewer,UUID activeDirect) {
        var base=direct.load(viewer,activeDirect);
        String me=viewer.account();
        var invitations=db.query("""
            select i.id,i.conversation_id,g.name,g.owner_id from group_invitations i
            join chat_groups g using(conversation_id)
            join relationships r on lo=least(g.owner_id collate "C",i.invitee) and hi=greatest(g.owner_id collate "C",i.invitee)
            where i.invitee=? and status='pending' and not dissolved and friends and epoch=i.friend_epoch
            order by i.id
            """,(r,i)->new Invitation(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getString(3),r.getString(4)),me);
        var rooms=new ArrayList<>(base.rooms());
        var roster=new HashMap<UUID,List<Member>>();
        db.query("""
            select p.conversation_id,p.account_id,a.display_name,p.generation
            from group_members mine join chat_groups using(conversation_id)
            join group_members p using(conversation_id) join accounts a on a.id=p.account_id
            where mine.account_id=? and mine.active and p.active and not dissolved order by p.account_id
            """,rs->{
                roster.computeIfAbsent(rs.getObject(1,UUID.class),k->new ArrayList<>())
                      .add(new Member(rs.getString(2),rs.getString(3),rs.getString(4)));
            },me);
        rooms.addAll(db.query("""
            select
            """+im.qianyan.personal.PersonalService.GROUP+"""
              c.id,g.name,g.owner_id,mine.generation,mine.joined_after,mine.read_seq,
              m.id as latest_id,m.created_at,m.sender_id=mine.account_id as mine,m.seq,
              case when m.recalled_at is not null then '消息已撤回' else left(regexp_replace(m.body,'[[:space:]]+',' ','g'),81) end as preview,q.*
            from group_members mine join chat_groups g using(conversation_id)
            join conversations c on c.id=mine.conversation_id
            left join personal_views v on v.conversation_id=c.id and v.account_id=mine.account_id and v.generation=mine.generation
            left join messages m on m.conversation_id=c.id and m.seq=c.last_seq and m.seq>greatest(mine.joined_after,v.cleared_through)
            left join lateral (
              select count(*) as unread,min(seq) as first_unread from messages
              where conversation_id=c.id and sender_id<>mine.account_id and recalled_at is null and seq>greatest(mine.read_seq,mine.joined_after,v.cleared_through)
            ) q on true
            where mine.account_id=? and mine.active and not g.dissolved
            """,(r,index)->{
                UUID id=r.getObject("id",UUID.class);
                String version=r.getString("generation");
                var group=new Group(r.getString("owner_id"),version,r.getString("joined_after"),roster.get(id));
                String preview=r.getString("preview");
                Latest latest=null;
                if(preview!=null) {
                    if(preview.codePointCount(0,preview.length())>80)
                        preview=preview.substring(0,preview.offsetByCodePoints(0,80))+"…";
                    var at=r.getTimestamp("created_at");
                    latest=new Latest(r.getObject("latest_id",UUID.class),r.getString("seq"),at.getTime(),
                        r.getBoolean("mine"),preview,at.toInstant());
                }
                return new Room(id,"",r.getString("name"),false,"0",true,version,latest,r.getString("unread"),
                    r.getString("first_unread"),r.getString("read_seq"),new Preference(false,"0"),null,group,im.qianyan.personal.PersonalService.View.from(r));
            },me));
        rooms.sort(Comparator.comparing((Room r)->!r.view().pinned()).thenComparing((Room r)->r.latest()==null?null:r.latest().savedAt(),
            Comparator.nullsLast(Comparator.reverseOrder())).thenComparing(Room::username).thenComparing(Room::id));
        var total=rooms.stream().filter(r->!r.view().muted()).map(r->new BigInteger(r.unread())).reduce(BigInteger.ZERO,BigInteger::add);
        return new View(viewer,rooms,base.requests(),base.blocks(),total.toString(),invitations,false);
    }
}
