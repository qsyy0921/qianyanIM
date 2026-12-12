package im.qianyan;

import java.util.*;
import im.qianyan.reading.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UnreadQueryTest extends SocialFixture {
    @Test void countsOnlyVisibleIncomingMessages() {
        commits.submit(other,room,UUID.randomUUID(),"one");
        commits.submit(user,room,UUID.randomUUID(),"reply");
        commits.submit(other,room,UUID.randomUUID(),"two");
        assertEquals(new WorkspaceQuery.Unread("2","1"),unread(user));
        db.update("update participant_read_state set read_seq=2 where conversation_id=? and account_id='alice'",room);
        call(user,"block",null,null);
        assertEquals(new WorkspaceQuery.Unread("1","3"),unread(user));
        assertEquals(new WorkspaceQuery.Unread("1","2"),unread(other));
    }
}
