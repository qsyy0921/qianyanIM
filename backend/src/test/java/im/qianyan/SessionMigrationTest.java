package im.qianyan;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SessionMigrationTest extends SocialFixture {
    @Test void fixedDeadlineAndOpaquePublicId() {
        var view=sessions.view(other);
        assertNotEquals(other.hash(),view.sessionId().toString());
        assertEquals("未知",sessions.list(other).getFirst().browser());
        assertEquals("未知",sessions.list(other).getFirst().platform());
        access.subscribe(other,room);
        commits.submit(other,room,java.util.UUID.randomUUID(),"before deadline");
        assertEquals(view.expiresAt(),sessions.list(other).getFirst().expiresAt());
        db.update("update sessions set expires_at=clock_timestamp() where token_hash=?",other.hash());
        fails(401,()->sessions.list(other));
        fails(401,()->access.subscribe(other,room));
        fails(401,()->commits.submit(other,room,java.util.UUID.randomUUID(),"expired"));
    }
}
