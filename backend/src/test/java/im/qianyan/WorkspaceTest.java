package im.qianyan;

import im.qianyan.social.SocialApi;
import jakarta.servlet.http.Cookie;
import org.springframework.mock.web.MockHttpServletRequest;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorkspaceTest extends SocialFixture {
    @Test void scopedToParticipant() {
        var api=new SocialApi(access,sessions,contacts,db,limits);
        var req=new MockHttpServletRequest("GET","/api/v2/workspace");
        req.setCookies(new Cookie("qy_session",token));
        var workspace=api.workspace(req);
        assertTrue(workspace.get("rooms").toString().contains(room.toString()));
        call(user,"block",null,null);
        assertEquals("[]",api.workspace(req).get("blocks").toString());
        assertTrue(api.workspace(req).get("rooms").toString().contains("writable=false"));
        assertTrue(api.lookup(new SocialApi.Query("alice"),req).isEmpty());
    }
}
