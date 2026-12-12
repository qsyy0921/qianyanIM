package im.qianyan.reading;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public final class ReadingState {
    private ReadingState() {}

    // The caller holds the relationship lock in the same transaction.
    public static void initialize(JdbcTemplate db,UUID room,boolean created) {
        if(created) {
            db.update("insert into read_baselines values(?,0)",room);
            db.update("""
                insert into participant_read_state(conversation_id,account_id)
                select conversation_id,account_id from participants where conversation_id=?
                """,room);
        }
        if(db.queryForObject("""
            select count(*) from participant_read_state s join direct_pairs d using(conversation_id)
            join read_baselines b using(conversation_id)
            where s.conversation_id=? and s.account_id in(d.lo,d.hi)
            """,Integer.class,room)!=2) throw new IllegalStateException("Incomplete direct reading state");
    }
}
