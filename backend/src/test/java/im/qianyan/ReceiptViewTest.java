package im.qianyan;

import java.util.*;
import im.qianyan.reading.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReceiptViewTest extends SocialFixture {
    @Test void disclosureOnlyWithinContinuousGrant() {
        var w=new WorkspaceQuery(db);
        var p=new ReceiptPreferences(db,access,transaction);
        var read=new ReadingService(db,access,transaction);
        p.set(user,room,true,0,1);
        commits.submit(user,room,UUID.randomUUID(),"before");
        p.set(other,room,true,0,1);
        commits.submit(user,room,UUID.randomUUID(),"eligible");
        var reply=commits.submit(other,room,UUID.randomUUID(),"private edge").message();
        read.advance(other,room,3,reply.messageId());
        var viewer=sessions.view(user);
        assertNull(w.load(viewer,null).rooms().stream().filter(r->r.id().equals(room)).findFirst().orElseThrow().acknowledged());
        assertEquals(new ReceiptView("2","2"),range(w,viewer));
        p.set(other,room,false,1,1);
        assertNull(range(w,viewer));
        var off=commits.submit(user,room,UUID.randomUUID(),"off").message();
        read.advance(other,room,4,off.messageId());
        p.set(other,room,true,2,1);
        assertNull(range(w,viewer));
        var next=commits.submit(user,room,UUID.randomUUID(),"after").message();
        read.advance(other,room,5,next.messageId());
        assertEquals(new ReceiptView("5","5"),range(w,viewer));
        call(user,"delete",null,null);
        assertNull(range(w,viewer));
    }

    private ReceiptView range(WorkspaceQuery w,im.qianyan.identity.SessionService.View viewer) {
        return w.load(viewer,room).rooms().stream().filter(r->r.id().equals(room)).findFirst().orElseThrow().acknowledged();
    }
}
