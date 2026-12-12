package im.qianyan;

import im.qianyan.personal.*;
import im.qianyan.messaging.*;
import im.qianyan.reading.*;
import im.qianyan.sync.History;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RecallTest extends GroupFixture {
    final Recall recall=new Recall(db,access,transaction);
    final History history=new History(db,access);

    @Test void onlyAuthorInWindowAndNoRevival() {
        var c=UUID.randomUUID();
        var old=commits.submit(other,room,c,"secret").message();
        fails(403,()->recall.retract(user,room,old.messageId(),0));
        recall.retract(other,room,old.messageId(),0);
        recall.retract(other,room,old.messageId(),0);
        for(var m:List.of(history.read(user,room,0,null,5).items().getFirst(),
                commits.submit(other,room,c,"secret").message(),commits.verify(other,room,c,"secret"))) {
            assertEquals(old.messageId(),m.messageId());
            assertEquals("",m.text());
            assertTrue(m.recalled());
            assertEquals(1,m.seq());
        }
        assertEquals("0",unread(user).unread());
        fails(409,()->commits.submit(other,room,c,"changed"));
        assertEquals(1,db.queryForObject("select count(*) from outbox where message_id=?",Integer.class,old.messageId()));
        var late=commits.submit(user,room,UUID.randomUUID(),"expired").message();
        db.update("update messages set created_at=clock_timestamp()-interval '121 seconds' where id=?",late.messageId());
        fails(409,()->recall.retract(user,room,late.messageId(),0));
        var last=commits.submit(user,room,UUID.randomUUID(),"removed").message();
        call(user,"delete",null,null);
        fails(403,()->recall.retract(user,room,last.messageId(),0));
    }

    @Test void recallBeforeJoinCannotSignalHiddenActivity() {
        var g=create();
        var prior=commits.submitGroup(user,g,UUID.randomUUID(),"prior","1").message();
        accept(g,other,invite(g,peer));
        var w=new im.qianyan.groups.GroupWorkspace(db,new WorkspaceQuery(db));
        var viewer=sessions.view(other);
        var before=w.load(viewer,null).rooms().stream().filter(r->g.equals(r.id())).findFirst().orElseThrow();
        recall.retract(user,g,prior.messageId(),1);
        var after=w.load(viewer,null).rooms().stream().filter(r->g.equals(r.id())).findFirst().orElseThrow();
        assertEquals(before,after);
    }

    @Test void membershipRequiredForGroupAndPreferences() {
        var g=create();
        var personal=new PersonalService(db,access,transaction);
        accept(g,other,invite(g,peer));
        var msg=commits.submitGroup(other,g,UUID.randomUUID(),"group","1").message();
        personal.change(other,g,"pin",true,0,null,0,1);
        fails(403,()->recall.retract(user,g,msg.messageId(),1));
        recall.retract(other,g,msg.messageId(),1);
        assertTrue(history.readGroup(user,g,0,null,5,1).items().getFirst().recalled());
        var second=commits.submitGroup(other,g,UUID.randomUUID(),"later","1").message();
        act(user,g,"remove",peer,null,"1");
        fails(403,()->recall.retract(other,g,second.messageId(),1));
        fails(403,()->personal.change(other,g,"pin",false,1,null,0,1));
        accept(g,other,invite(g,peer));
        fails(403,()->recall.retract(other,g,second.messageId(),2));
        var work=new im.qianyan.groups.GroupWorkspace(db,new WorkspaceQuery(db));
        assertFalse(work.load(sessions.view(other),null).rooms().stream().filter(r->g.equals(r.id()))
            .findFirst().orElseThrow().view().pinned());
    }
}
