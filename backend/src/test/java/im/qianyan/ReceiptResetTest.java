package im.qianyan;

import java.util.*;
import im.qianyan.reading.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReceiptResetTest extends SocialFixture {
    @Test void removalClearsBothWithoutLosingReadPosition() {
        db.update("""
            update participant_read_state set share_enabled=true,share_friend_epoch=1,share_after_seq=0
            where conversation_id=?
            """,room);
        var m=commits.submit(other,room,UUID.randomUUID(),"first").message();
        new ReadingService(db,access,transaction).advance(user,room,1,m.messageId());
        transaction.executeWithoutResult(tx->{
            call(user,"block",null,null);
            assertEquals(2,resetRows());
            tx.setRollbackOnly();
        });
        assertEquals(0,resetRows());
        call(user,"delete",null,null);
        assertEquals(2,resetRows());
        assertEquals("0",unread(user).unread());
    }
    private int resetRows() {
        return db.queryForObject("""
            select count(*) from participant_read_state where conversation_id=? and not share_enabled
              and share_after_seq is null and share_friend_epoch is null and preference_version=1
            """,Integer.class,room);
    }
}
