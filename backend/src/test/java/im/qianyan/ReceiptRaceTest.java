package im.qianyan;

import java.util.*;
import im.qianyan.reading.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReceiptRaceTest extends SocialFixture {
    @Test void concurrentSettingsHaveExactlyOneWinner() throws Exception {
        var p=new ReceiptPreferences(db,access,transaction);
        var gate=new java.util.concurrent.CyclicBarrier(2);
        try(var pool=java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            var results=new ArrayList<java.util.concurrent.Future<Boolean>>();
            for(boolean on:List.of(true,false)) results.add(pool.submit(()->{
                gate.await();
                try { p.set(user,room,on,0,1); return true; }
                catch(org.springframework.web.server.ResponseStatusException e) {
                    assertEquals(409,e.getStatusCode().value());
                    return false;
                }
            }));
            assertNotEquals(results.getFirst().get(),results.getLast().get());
        }
    }
}
