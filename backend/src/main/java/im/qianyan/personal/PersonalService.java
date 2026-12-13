package im.qianyan.personal;

import im.qianyan.groups.GroupPolicy;
import im.qianyan.identity.Access;
import im.qianyan.social.DirectPolicy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PersonalService {
    public record View(boolean pinned,boolean muted,boolean archived,String clearedThrough,
                       String version,String contentRevision) {
        @com.fasterxml.jackson.annotation.JsonIgnore
        public boolean needsUpgrade() {
            return !version.equals("0") || !contentRevision.equals("0");
        }
        public static View from(ResultSet rs) throws SQLException {
            return new View(rs.getBoolean("pinned"),rs.getBoolean("muted"),rs.getBoolean("archived"),
                rs.getString("cleared"),rs.getString("view_version"),rs.getString("content_revision"));
        }
    }
    // Both workspace queries use the same aliases for these columns.
    private static final String COLUMNS="""
        v.pinned,v.muted,v.archive_through>=c.last_seq as archived,coalesce(v.cleared_through,0) as cleared,
        coalesce(v.version,0) as view_version,
        case when c.content_revision=0 or (%1$s)=0 then c.content_revision
             else (select count(*) from messages changed where changed.conversation_id=c.id
                   and changed.seq>(%1$s) and changed.recalled_at is not null)
        end as content_revision,
        """;
    public static final String DIRECT=COLUMNS.formatted("coalesce(v.cleared_through,0)");
    public static final String GROUP=COLUMNS.formatted("greatest(v.cleared_through,mine.joined_after)");

    private final JdbcTemplate db;
    private final Access access;
    private final TransactionTemplate tx;
    public PersonalService(JdbcTemplate db,Access access,TransactionTemplate tx) {
        this.db=db;
        this.access=access;
        this.tx=tx;
    }

    public static long floor(JdbcTemplate db,UUID room,String actor,long generation) {
        return db.queryForObject("""
            select coalesce((select cleared_through from personal_views
              where conversation_id=? and account_id=? and generation=?),0)
            """,Long.class,room,actor,generation);
    }

    public static long authorize(JdbcTemplate db,Access access,Access.Principal user,UUID room,
                                 long generation,boolean writable) {
        access.lock(user);
        long joined=0;
        if(generation!=0) joined=access.member(user,room,generation,true);
        else {
            access.check(user,room);
            if(DirectPolicy.lock(db,room,user.account())==0 && writable) throw DirectPolicy.denied();
            db.queryForList("select im.room_fence(?,true)",room);
        }
        return Math.max(joined,floor(db,room,user.account(),generation));
    }

    public void change(Access.Principal user,UUID room,String kind,boolean value,long expected,
                       UUID messageId,long through,long generation) {
        tx.executeWithoutResult(status->{
            String me=user.account();
            long lower=authorize(db,access,user,room,generation,false);
            if(("archive".equals(kind) && value) || "clear".equals(kind)) {
                boolean valid=through>lower && db.queryForObject("""
                    select exists(select from messages where conversation_id=? and id=? and seq=?)
                    """,Boolean.class,room,messageId,through);
                if(!valid && !("archive".equals(kind) && through==lower && messageId==null))
                    throw new ResponseStatusException(HttpStatus.valueOf(422),"INVALID_TARGET");
            }
            db.update("""
                insert into personal_views(conversation_id,account_id,generation) values(?,?,?)
                on conflict do nothing
                """,room,me,generation);
            if ("clear".equals(kind)) {
                if (!Boolean.TRUE.equals(db.queryForObject("select im.clear_visible(?,?,?,?,?)",
                        Boolean.class,room,me,generation,through,expected)))
                    throw new ResponseStatusException(HttpStatus.CONFLICT,"STATE_CHANGED");
                return;
            }
            String field=switch(kind) {
                case "pin" -> "pinned=?";
                case "mute" -> "muted=?";
                case "archive" -> "archive_through=?";
                default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_OPERATION");
            };
            Object next=switch(kind) {
                case "archive" -> value?through:null;
                default -> value;
            };
            if(db.update("update personal_views set "+field+",version=version+1 "+
                    "where conversation_id=? and account_id=? and generation=? and version=?",
                    next,room,me,generation,expected)!=1)
                throw new ResponseStatusException(HttpStatus.CONFLICT,"STATE_CHANGED");
        });
    }
}
