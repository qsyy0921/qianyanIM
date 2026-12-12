package im.qianyan;

import java.util.*;
import im.qianyan.reading.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReadingRaceTest extends SocialFixture {
    @Test void concurrentReadsAndRevocation() throws Exception {
        var r=new ReadingService(db,access,transaction);
        var one=commits.submit(other,room,UUID.randomUUID(),"one").message();
        var two=commits.submit(other,room,UUID.randomUUID(),"two").message();
        try(var pool=java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            var first=pool.submit(()->r.advance(user,room,1,one.messageId()));
            var second=pool.submit(()->r.advance(user,room,2,two.messageId()));
            assertEquals("2",second.get());
            assertTrue(Set.of("1","2").contains(first.get()));
        }
        db.update("update sessions set revoked_at=clock_timestamp() where token_hash=?",user.hash());
        fails(401,()->r.advance(user,room,1,one.messageId()));
        assertEquals(2,db.queryForObject("select read_seq from participant_read_state where conversation_id=? and account_id='alice'",Integer.class,room));
    }
}
