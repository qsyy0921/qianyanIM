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
                select * from im.pair_fence(?,?,true)
                """,Long.class,room,user.account());
            if(current==0) throw DirectPolicy.denied();
            if(current!=epoch) throw new ResponseStatusException(HttpStatus.CONFLICT,"STALE_EPOCH");
            long last=db.queryForObject("select im.room_fence(?,true)",Long.class,room);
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
}
