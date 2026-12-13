package im.qianyan;

import im.qianyan.identity.*;
import im.qianyan.delivery.*;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BoundaryRaceTest extends SocialFixture {
    @Test void bothPasswordSlotsBusy() throws Exception {
        var passwords=new Passwords();
        var field=Passwords.class.getDeclaredField("slots");
        field.setAccessible(true);
        var semaphore=(Semaphore)field.get(passwords);
        semaphore.acquire(2);
        var sample=UUID.randomUUID().toString();
        long start=System.nanoTime();
        try { fails(503,()->passwords.encode(sample)); }
        finally { semaphore.release(2); }
        long millis=(System.nanoTime()-start)/1000000;
        assertTrue(millis>=490 && millis<2000);
        var hash=passwords.encode(sample);
        assertTrue(hash.startsWith("$argon2id$"));
        assertTrue(passwords.matches(sample,hash));
        System.out.println("password wait ms="+millis+" recovered=true");
    }

    @Test void simultaneousRevocationsHaveOneSurvivor() throws Exception {
        var second=new Access.Principal("alice",UUID.randomUUID().toString());
        db.update("insert into sessions(token_hash,account_id,expires_at) values(?,'alice',now()+interval '1 hour')",second.hash());
        var a=sessions.view(user).sessionId();
        var b=sessions.view(second).sessionId();
        var gate=new CyclicBarrier(2);
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var one=pool.submit(()->{ gate.await();return revoke(user,b); });
            var two=pool.submit(()->{ gate.await();return revoke(second,a); });
            assertNotEquals(one.get(),two.get());
        }
        assertEquals(1,db.queryForObject("select count(*) from sessions where session_id in (?,?) and revoked_at is null",Integer.class,a,b));
    }
    private boolean revoke(Access.Principal actor,UUID target) {
        try { return sessions.revoke(actor,target)!=null; }
        catch(ResponseStatusException ex) {
            assertEquals(401,ex.getStatusCode().value());
            return false;
        }
    }

    @Test void deletionWinsAgainstWaitingMessage() throws Exception {
        var client=UUID.randomUUID();
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var entered=new CountDownLatch(1);
            var future=transaction.execute(status->{
                db.queryForList("select revision from relationships where lo='alice' and hi=? for update",peer);
                var late=pool.submit(()->{
                    entered.countDown();
                    fails(403,()->commits.submit(user,room,client,"late"));
                });
                try { assertTrue(entered.await(3,TimeUnit.SECONDS)); }
                catch(InterruptedException e){throw new IllegalStateException(e);}
                call(user,"delete",null,null);
                return late;
            });
            future.get();
        }
        assertEquals(0,db.queryForObject("select last_seq from conversations where id=?",Integer.class,room));
        assertEquals(0,db.queryForObject("select count(*) from messages where client_id=?",Integer.class,client));
    }

    @Test void blockBeforeSend() throws Exception { raceBlock(true); }
    @Test void blockAfterSend() throws Exception { raceBlock(false); }

    private void raceBlock(boolean blockFirst) throws Exception {
        var client=UUID.randomUUID();
        Runnable block=()->call(user,"block",null,null);
        Runnable send=()->commits.submit(other,room,client,"race");
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var second=transaction.execute(tx->{
                db.queryForList("select revision from relationships where lo='alice' and hi=? for update",peer);
                int pid=db.queryForObject("select pg_backend_pid()",Integer.class);
                var waiting=pool.submit(()->{
                    if(blockFirst) fails(403,send::run); else block.run();
                });
                long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
                while(!db.queryForObject("select exists(select from pg_stat_activity where ?=any(pg_blocking_pids(pid)))",
                                         Boolean.class,pid)) {
                    db.queryForList("select pg_stat_clear_snapshot()");
                    if(System.nanoTime()>until) fail("expected a real lock waiter");
                }
                if(blockFirst) block.run(); else send.run();
                return waiting;
            });
            second.get(10,TimeUnit.SECONDS);
        }
        assertEquals(blockFirst?0:1,db.queryForObject(
            "select count(*) from messages join outbox on message_id=id where client_id=?",Integer.class,client));
        fails(403,()->commits.submit(other,room,UUID.randomUUID(),"post-block"));
    }

    @Test void deadWorkerCannotSendAcrossEpochAndQuarantineIsRecoverable() {
        db.update("update outbox set sent_at=now() where sent_at is null");
        var id=commits.submit(user,room,UUID.randomUUID(),"old").message().messageId();
        var failed=mock(Subscriptions.class);
        doThrow(new IllegalStateException()).when(failed).notifyRoom(room,1,1);
        var jobs=new Outbox(db,failed);
        for(int i=0;i<6;i++){
            db.update("update outbox set available_at=now() where message_id=?",id);
            jobs.deliver(jobs.claim().getFirst());
        }
        assertTrue(db.queryForObject("select quarantined from outbox where message_id=?",Boolean.class,id));
        assertTrue(jobs.claim().isEmpty());
        call(user,"delete",null,null);
        UUID application=UUID.fromString(call(other,"apply",null,null));
        call(user,"decide","accept",application);
        db.update("update outbox set quarantined=false,available_at=now() where message_id=?",id);
        var job=jobs.claim().getFirst();
        assertEquals(1,job.epoch());
        assertEquals(2,access.subscribe(user,room));
        new Outbox(db,new Subscriptions(access,new SimpleMeterRegistry())).deliver(job);
        assertTrue(db.queryForObject("select sent_at is not null from outbox where message_id=?",Boolean.class,id));
    }
}
