package im.qianyan;

import im.qianyan.groups.*;
import im.qianyan.groups.GroupService.Command;
import im.qianyan.identity.Access.Principal;
import im.qianyan.delivery.Subscriptions;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class GroupRaceTest extends GroupFixture {
    @Test void removalFirst() throws Exception { race(true); }
    @Test void messageFirst() throws Exception { race(false); }

    void race(boolean removalWins) throws Exception {
        var g=create();
        accept(g,other,invite(g,peer));
        var gate=new CountDownLatch(1);
        Runnable send=()->commits.submitGroup(other,g,UUID.randomUUID(),"race","1");
        Runnable remove=()->act(user,g,"remove",peer,null,"1");
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()){
            var waiter=transaction.execute(tx->{
                db.queryForList("select id from conversations where id=? for update",g);
                var second=pool.submit(()->{
                    gate.countDown();
                    if(removalWins) fails(403,send::run); else remove.run();
                });
                try { assertTrue(gate.await(3,TimeUnit.SECONDS)); }
                catch(InterruptedException ex) { throw new IllegalStateException(ex); }
                if(removalWins) remove.run(); else send.run();
                return second;
            });
            waiter.get(10,TimeUnit.SECONDS);
        }
        assertEquals(removalWins?0:1,db.queryForObject("select last_seq from conversations where id=?",Integer.class,g));
        assertEquals(removalWins?0:1,db.queryForObject("select count(*) from messages join outbox on id=message_id where conversation_id=?",Integer.class,g));
        fails(403,()->access.groupSubscription(other,g,1));
    }
}
