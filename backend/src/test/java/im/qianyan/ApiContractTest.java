package im.qianyan;

import im.qianyan.identity.RequestBoundary;
import im.qianyan.sync.History;
import jakarta.servlet.http.Cookie;
import org.springframework.mock.web.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class ApiContractTest extends DbFixture {
    @Test void decimalContract() throws Exception {
        var contract=new tools.jackson.databind.ObjectMapper().readTree(
            java.nio.file.Files.readString(java.nio.file.Path.of("../tests/reading-contract.json")));
        for(var s:contract.get("valid")) assertEquals(Long.parseLong(s.asString()),
            im.qianyan.identity.RequestBoundary.sequence(s.asString()));
        for(var s:contract.get("invalid")) assertThrows(ResponseStatusException.class,
            ()->im.qianyan.identity.RequestBoundary.sequence(s.asString()));
    }
    @Test void versionThreeRequiresOriginalSessionEvenOnReads() {
        var token=java.util.UUID.randomUUID().toString();
        var id=db.queryForObject("update sessions set token_hash=? where token_hash=? returning session_id",
            String.class,im.qianyan.identity.Access.digest(token),user.hash());
        var req=new MockHttpServletRequest("GET","/api/v3/workspace");
        req.setCookies(new Cookie("qy_session",token));
        assertThrows(ResponseStatusException.class,()->access.require(req));
        req.addHeader("X-QY-Session",id);
        assertEquals("alice",access.require(req).account());
    }
    @Test void rejectsInvalidSourceBindingAndCursor() throws Exception {
        var req=new MockHttpServletRequest("POST","/api/v2/session");
        var res=new MockHttpServletResponse();
        new RequestBoundary("local","token").doFilter(req,res,new MockFilterChain());
        assertEquals(403,res.getStatus());
        assertNotNull(res.getHeader("X-Request-Id"));
        var token=java.util.UUID.randomUUID().toString();
        db.update("update sessions set token_hash=? where token_hash=?",im.qianyan.identity.Access.digest(token),user.hash());
        req.setCookies(new Cookie("qy_session",token));
        req.addHeader("X-QY-Session","changed");
        assertThrows(ResponseStatusException.class,()->access.require(req));
        req.addParameter("after","01");
        assertThrows(ResponseStatusException.class,()->new History(db,access).get(room,1,null,10,req));
    }
}
