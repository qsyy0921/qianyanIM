package im.qianyan;

import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AttemptWindowTest extends SocialFixture {
    @Test void lastSlotIsAtomic() throws Exception {
        String key=UUID.randomUUID().toString();
        for(int i=0;i<4;i++) transaction.executeWithoutResult(t->limits.register(key));
        Callable<Boolean> tryOnce=()->{
            try { transaction.executeWithoutResult(t->limits.register(key)); return true; }
            catch(im.qianyan.limits.AttemptWindow.Limited e){ assertTrue(e.seconds>0); return false; }
        };
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()){
            var a=pool.submit(tryOnce);
            var b=pool.submit(tryOnce);
            assertNotEquals(a.get(),b.get());
        }
        db.update("update limit_events set occurred=now()-interval '10 minutes' where subject=?",key);
        assertTrue(tryOnce.call());
        fails(503,()->new im.qianyan.limits.SourceKey("").of("test",""));
    }
}
