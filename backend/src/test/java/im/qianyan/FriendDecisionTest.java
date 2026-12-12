package im.qianyan;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FriendDecisionTest extends SocialFixture {
    @Test void crossedApplicationsAndRollback() throws Exception {
        call(user,"delete",null,null);
        db.update("delete from limit_events where scope='apply' and subject=?",im.qianyan.identity.Access.digest("alice"));
        UUID id;
        try(var threads=Executors.newVirtualThreadPerTaskExecutor()) {
            var a=threads.submit(()->call(user,"apply",null,null));
            var b=threads.submit(()->call(other,"apply",null,null));
            assertEquals(a.get(),b.get());
            id=UUID.fromString(a.get());
        }
        var from="alice".equals(db.queryForObject("select sender from friend_requests where id=?",String.class,id))?user:other;
        var to=from==user?other:user;
        fails(403,()->call(from,"decide","accept",id));
        fails(403,()->call(to,"decide","withdraw",id));
        transaction.executeWithoutResult(t->{
            call(to,"decide","accept",id);
            t.setRollbackOnly();
        });
        fails(403,()->access.subscribe(user,room));
        assertEquals(room.toString(),call(to,"decide","accept",id));
        fails(409,()->call(from,"decide","withdraw",id));
        assertEquals(2,access.subscribe(user,room));
        fails(409,()->call(user,"delete",null,null));
    }

    @Test void cooldownAndWithdrawal() {
        call(user,"delete",null,null);
        UUID id=UUID.fromString(call(other,"apply",null,null));
        call(user,"decide","reject",id);
        fails(429,()->call(other,"apply",null,null));
        db.update("update friend_requests set decided_at=now()-interval '24 hours' where id=?",id);
        UUID next=UUID.fromString(call(other,"apply",null,null));
        fails(409,()->call(user,"decide","accept",id));
        call(other,"decide","withdraw",next);
        fails(403,()->access.subscribe(user,room));
    }
}
