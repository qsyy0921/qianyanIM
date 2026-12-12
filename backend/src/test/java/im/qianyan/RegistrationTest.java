package im.qianyan;

import im.qianyan.identity.*;
import im.qianyan.limits.SourceKey;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class RegistrationTest extends SocialFixture {
    @Test void onlyOneNormalizedOwner() throws Exception {
        var req=new MockHttpServletRequest();
        var keys=new SourceKey(UUID.randomUUID().toString());
        var passwords=new Passwords();
        var endpoint=new Registration(db,passwords,limits,keys,true);
        var a=new Registration.Form(" X"+peer,"A",UUID.randomUUID().toString());
        var b=new Registration.Form("x"+peer,"B",UUID.randomUUID().toString());
        fails(403,()->new Registration(db,passwords,limits,keys,false).create(a,req));
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var results=pool.invokeAll(List.<Callable<Boolean>>of(()->create(endpoint,a),()->create(endpoint,b)));
            boolean first=results.getFirst().get();
            assertNotEquals(first,results.getLast().get());
            var winner=first?a:b;
            var loser=first?b:a;
            assertFalse(create(endpoint,loser));
            fails(401,()->sessions.login(loser.username(),loser.password(),peer,null));
            var view=sessions.login(winner.username(),winner.password(),peer,null).view();
            assertEquals(winner.displayName(),view.name());
            assertEquals("x"+peer,view.account());
            assertTrue(view.expiresAt()-view.serverTime()>43190000);
            for(int i=0;i<5;i++) fails(401,()->sessions.login(loser.username(),loser.password(),peer,null));
            fails(429,()->sessions.login(winner.username(),winner.password(),peer,null));
        }
    }
    boolean create(Registration endpoint,Registration.Form form) {
        try {endpoint.create(form,new MockHttpServletRequest());return true;}
        catch(ResponseStatusException ex){assertEquals(409,ex.getStatusCode().value());return false;}
    }
}
