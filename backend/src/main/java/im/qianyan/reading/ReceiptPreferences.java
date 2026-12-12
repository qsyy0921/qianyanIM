package im.qianyan.reading;

import im.qianyan.identity.Access;
import im.qianyan.social.DirectPolicy;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ReceiptPreferences {
    private final JdbcTemplate db;
    private final Access access;
    private final TransactionTemplate transaction;
    public record Preference(boolean enabled,String version) {}

    public ReceiptPreferences(JdbcTemplate db,Access access,TransactionTemplate transaction) {
        this.db=db;
        this.access=access;
        this.transaction=transaction;
    }

    public Preference set(Access.Principal user,UUID room,boolean enabled,long version,long epoch) {
        return transaction.execute(tx->{
            access.check(user,room);
            long current=db.queryForObject("""
                select case when friends and not lo_block and not hi_block then epoch else 0 end
                from relationships r join direct_pairs using(lo,hi) where conversation_id=? for update of r
                """,Long.class,room);
            if(current==0) throw DirectPolicy.denied();
            if(current!=epoch) throw new ResponseStatusException(HttpStatus.CONFLICT,"STALE_EPOCH");
            long last=db.queryForObject("select last_seq from conversations where id=? for update",Long.class,room);
            long prior=db.queryForObject("""
                select preference_version from participant_read_state where conversation_id=? and account_id=? for update
                """,Long.class,room,user.account());
            access.lock(user);
            if(version!=prior) throw new ResponseStatusException(HttpStatus.CONFLICT,"STALE_PREFERENCE");
            return db.queryForObject("""
                update participant_read_state set
                    share_after_seq=case when not ? then null when share_enabled then share_after_seq else ? end,
                    share_friend_epoch=case when ? then ? else null end,
                    share_enabled=?,preference_version=preference_version+1
                where conversation_id=? and account_id=? returning share_enabled,preference_version::text
                """,(rs,i)->new Preference(rs.getBoolean(1),rs.getString(2)),
                enabled,last,enabled,epoch,enabled,room,user.account());
        });
    }

    // Only called after the relationship is locked, before its termination commits.
    public static void resetPair(JdbcTemplate db,UUID room) {
        var rows=db.queryForList("""
            select account_id from participant_read_state where conversation_id=?
            order by account_id collate "C" for update
            """,String.class,room);
        if(rows.size()!=2) throw new IllegalStateException("Incomplete direct reading state");
        db.update("""
            update participant_read_state set share_after_seq=null,share_friend_epoch=null,
                share_enabled=false,preference_version=preference_version+1 where conversation_id=?
            """,room);
    }
}
