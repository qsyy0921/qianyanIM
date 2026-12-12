package im.qianyan;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReadingMigrationTest extends SocialFixture {
    @Test void readingStateIsInstalledAndBaselineImmutable() {
        assertEquals(5,db.queryForObject("select minimum from release_policy",Integer.class));
        assertFalse(db.queryForObject("select has_table_privilege(current_user,'read_baselines','update,delete')",Boolean.class));
        assertEquals(2,db.queryForObject("""
            select count(*) from read_baselines join participant_read_state using(conversation_id)
            where conversation_id=? and floor_seq=0 and read_seq=0 and not share_enabled
              and preference_version=0 and share_after_seq is null and share_friend_epoch is null
            """,Integer.class,room));
    }

    @Test void rejoiningKeepsPersonalPosition() {
        commits.submit(other,room,UUID.randomUUID(),"hello","1");
        db.update("update participant_read_state set read_seq=1 where conversation_id=? and account_id='alice'",room);
        call(user,"delete",null,null);
        var invitation=UUID.fromString(call(other,"apply",null,null));
        assertEquals(room.toString(),call(user,"decide","accept",invitation));
        assertEquals(1,db.queryForObject("""
            select read_seq from participant_read_state join read_baselines using(conversation_id)
            where conversation_id=? and account_id='alice' and floor_seq=0
            """,Integer.class,room));
    }
}
