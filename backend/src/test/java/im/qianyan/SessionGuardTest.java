package im.qianyan;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SessionGuardTest extends SocialFixture {
    @Test void revokeSerializesAgainstWritesAndVerification() throws Exception {
        var first=UUID.randomUUID();
        var target=sessions.view(user).sessionId();
        assertNull(sessions.revoke(other,target));
        var keep=new im.qianyan.identity.Access.Principal("alice",UUID.randomUUID().toString());
        db.update("insert into sessions(token_hash,account_id,expires_at) values(?,'alice',now()+interval '1 hour')",keep.hash());
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var entered=new CountDownLatch(1);
            var release=new CountDownLatch(1);
            var sending=executor.submit(()->transaction.execute(tx->{
                var saved=commits.submit(user,room,first,"old");
                entered.countDown();
                try { assertTrue(release.await(5,TimeUnit.SECONDS)); } catch(Exception e){throw new IllegalStateException(e);}
                return saved;
            }));
            assertTrue(entered.await(5,TimeUnit.SECONDS));
            var revoke=executor.submit(()->sessions.revoke(keep,target));
            release.countDown();
            assertTrue(sending.get().created());
            assertEquals(user.hash(),revoke.get());
        }
        assertNull(sessions.revoke(keep,target));
        fails(401,()->access.subscribe(user,room));
        fails(401,()->commits.verify(user,room,first,"old"));
        fails(401,()->commits.submit(user,room,UUID.randomUUID(),"late"));
        assertEquals(1,commits.verify(keep,room,first,"old").seq());
    }
}
