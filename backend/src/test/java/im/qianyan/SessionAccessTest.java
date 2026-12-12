package im.qianyan;

import im.qianyan.identity.Access;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class SessionAccessTest extends DbFixture {
    @Test void rejectsWrongAccountAndExpiredSession() {
        access.check(user,room);
        assertThrows(ResponseStatusException.class,()->access.check(new Access.Principal("charlie",user.hash()),room));
        db.update("update sessions set expires_at=now() where token_hash=?",user.hash());
        assertThrows(ResponseStatusException.class,()->access.check(user,room));
    }
}
