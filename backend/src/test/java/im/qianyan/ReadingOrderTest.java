package im.qianyan;

import java.util.*;
import im.qianyan.reading.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReadingOrderTest extends SocialFixture {
    @Test void anOlderReplyCannotHideLaterMailOrAdvanceTheDevice() {
        var reads=new ReadingService(db,access,transaction);
        var history=new im.qianyan.sync.History(db,access);
        var local=transaction.execute(tx->{
            for(int n=1;n<=40;n++) commits.submit(other,room,UUID.randomUUID(),"prefix");
            var saved=history.read(user,room,0,null,40);
            reads.advance(user,room,40,saved.items().getLast().messageId());
            return saved.nextCursor();
        });
        commits.submit(other,room,UUID.randomUUID(),"41");
        commits.submit(user,room,UUID.randomUUID(),"42");
        var third=commits.submit(other,room,UUID.randomUUID(),"43").message();
        var late=reads.advance(user,room,43,third.messageId());
        var fourth=commits.submit(other,room,UUID.randomUUID(),"44").message();
        assertEquals("1",unread(user).unread());
        var second=new im.qianyan.identity.Access.Principal("alice",UUID.randomUUID().toString());
        db.update("insert into sessions(token_hash,account_id,expires_at) values (?, 'alice',now()+interval '1 hour')",second.hash());
        assertEquals("44",reads.advance(second,room,44,fourth.messageId()));
        assertEquals("43",late);
        assertEquals("44",reads.advance(user,room,43,third.messageId()));
        db.update("update sessions set revoked_at=now() where token_hash=?",second.hash());
        assertEquals("0",unread(user).unread());
        assertEquals(List.of("41","42","43","44"),history.read(user,room,local,null,10).items().stream().map(m->m.text()).toList());
        assertEquals(44,db.queryForObject("select count(*) from outbox join messages on id=message_id where conversation_id=?",Integer.class,room));
    }

    @Test void lockAndStatementBudgetsCancelWork() {
        transaction.executeWithoutResult(tx->{
            db.execute("set local lock_timeout='1s'; set local statement_timeout='3s'");
            db.queryForObject("select last_seq from conversations where id=? for update",Long.class,room);
            try(var executor=java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
                var blocked=executor.submit(()->transaction.executeWithoutResult(inner->{
                    db.execute("set local lock_timeout='1s'; set local statement_timeout='3s'");
                    db.queryForObject("select last_seq from conversations where id=? for update",Long.class,room);
                }));
                // The parent must hold the row before the worker attempts the lock.
                var failure=assertThrows(java.util.concurrent.ExecutionException.class,blocked::get);
                assertEquals("55P03",((java.sql.SQLException)failure.getCause().getCause()).getSQLState());
            }
            var timeout=assertThrows(org.springframework.dao.DataAccessException.class,()->db.execute("select pg_sleep(4)"));
            assertEquals("57014",((java.sql.SQLException)timeout.getCause()).getSQLState());
            tx.setRollbackOnly();
        });
    }
}
