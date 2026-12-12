package im.qianyan;

import im.qianyan.personal.*;
import im.qianyan.messaging.*;
import im.qianyan.reading.*;
import im.qianyan.sync.History;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PersonalServiceTest extends SocialFixture {
    final PersonalService personal=new PersonalService(db,access,transaction);
    final History history=new History(db,access);
    final WorkspaceQuery work=new WorkspaceQuery(db);
    WorkspaceQuery.Room mine() {
        return work.load(sessions.view(user),room).rooms().stream().filter(r->r.id().equals(room)).findFirst().orElseThrow();
    }

    @Test void preferencesAndNewActivity() {
        var m=commits.submit(other,room,UUID.randomUUID(),"new").message();
        personal.change(user,room,"pin",true,0,null,0,0);
        personal.change(user,room,"mute",true,1,null,0,0);
        fails(409,()->personal.change(user,room,"mute",false,1,null,0,0));
        assertTrue(mine().view().pinned());
        assertTrue(mine().view().muted());
        assertFalse(work.load(sessions.view(other),room).rooms().getFirst().view().muted());
        assertEquals("1",mine().unread());
        personal.change(user,room,"archive",true,2,m.messageId(),1,0);
        assertTrue(mine().view().archived());
        commits.submit(other,room,UUID.randomUUID(),"another");
        assertFalse(mine().view().archived());
        assertEquals("2",mine().unread());
        assertTrue(mine().view().pinned());
        personal.change(user,room,"pin",false,3,null,0,0);
    }

    @Test void clearExactlyThroughTargetWithoutReading() {
        var c=UUID.randomUUID();
        var old=commits.submit(user,room,c,"old").message();
        var target=commits.submit(other,room,UUID.randomUUID(),"at boundary").message();
        var later=commits.submit(other,room,UUID.randomUUID(),"kept").message();
        fails(422,()->personal.change(user,room,"clear",true,0,old.messageId(),2,0));
        personal.change(user,room,"clear",true,0,target.messageId(),2,0);
        assertEquals("2",mine().view().clearedThrough());
        assertEquals("0",mine().readThrough());
        assertEquals("1",mine().unread());
        assertEquals(List.of(later),history.read(user,room,0,null,10).items());
        assertEquals(3,history.read(other,room,0,null,10).items().size());
        fails(403,()->commits.verify(user,room,c,"old"));
        fails(403,()->commits.submit(user,room,c,"old"));
        personal.change(user,room,"clear",true,1,later.messageId(),3,0);
        assertNull(mine().latest());
        assertEquals("0",mine().unread());
        assertEquals(3,history.read(user,room,0,null,50).nextCursor());
        assertEquals("0",mine().readThrough());
    }
}
