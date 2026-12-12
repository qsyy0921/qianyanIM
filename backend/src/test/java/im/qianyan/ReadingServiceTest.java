package im.qianyan;

import java.util.*;
import im.qianyan.reading.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReadingServiceTest extends SocialFixture {
    @Test void bindsMessageAndNeverClearsLaterMail() {
        var r=new ReadingService(db,access,transaction);
        var one=commits.submit(other,room,UUID.randomUUID(),"one").message();
        var two=commits.submit(other,room,UUID.randomUUID(),"two").message();
        fails(422,()->r.advance(user,room,2,one.messageId()));
        fails(422,()->r.advance(user,room,3,two.messageId()));
        fails(403,()->r.advance(user,UUID.randomUUID(),1,one.messageId()));
        assertEquals("1",r.advance(user,room,1,one.messageId()));
        assertEquals("1",unread(user).unread());
        call(user,"block",null,null);
        assertEquals("2",r.advance(user,room,2,two.messageId()));
        assertEquals("2",r.advance(user,room,1,one.messageId()));
        assertEquals(new WorkspaceQuery.Unread("0",null),unread(user));
        assertEquals(2,db.queryForObject("select count(*) from outbox join messages on id=message_id where conversation_id=?",Integer.class,room));
    }
}
