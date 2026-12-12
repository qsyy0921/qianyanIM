package im.qianyan;

import im.qianyan.social.SocialApi;
import jakarta.servlet.http.Cookie;
import org.springframework.mock.web.MockHttpServletRequest;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class DirectoryTest extends SocialFixture {
    @Test void exactLookupAndRateLimit() {
        var api=new SocialApi(access,sessions,contacts,db,limits);
        var req=new MockHttpServletRequest("GET","/api/v2/workspace");
        fails(401,()->api.lookup(new SocialApi.Query("bob"),req));
        req.setCookies(new Cookie("qy_session",token));
        transaction.executeWithoutResult(tx->{
            assertTrue(api.lookup(new SocialApi.Query("bo"),req).isEmpty());
            for(int i=1;i<20;i++) assertEquals("bob",api.lookup(new SocialApi.Query(" BoB "),req).get("username"));
            fails(429,()->api.lookup(new SocialApi.Query("bob"),req));
        });
        db.update("update limit_events set occurred=now()-interval '60 seconds' where scope='lookup' and subject=?",
                im.qianyan.identity.Access.digest(peer));
        transaction.executeWithoutResult(tx->assertEquals("bob",api.lookup(new SocialApi.Query("bob"),req).get("username")));
        for(int i=0;i<6;i++) {
            String name="k"+peer+i;
            db.update("insert into accounts values(?,?,'disabled')",name,name);
            if(i==5) {
                fails(429,()->contacts.change(other,"apply",name,null,input(null,null,null)));
                db.update("update limit_events set occurred=now()-interval '60 seconds' where scope='apply' and subject=?",
                        im.qianyan.identity.Access.digest(peer));
                assertNotNull(contacts.change(other,"apply",name,null,input(null,null,null)));
            }
            else {
                var id=contacts.change(other,"apply",name,null,input(null,null,null));
                assertEquals(id,contacts.change(other,"apply",name,null,input(null,null,null)));
            }
        }
    }
}
