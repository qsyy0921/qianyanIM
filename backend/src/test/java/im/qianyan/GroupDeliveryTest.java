package im.qianyan;

import im.qianyan.groups.*;
import im.qianyan.groups.GroupService.Command;
import im.qianyan.identity.Access.Principal;
import im.qianyan.delivery.Subscriptions;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class GroupDeliveryTest extends GroupFixture {
    @Test void generationBoundariesAndReplay() {
        UUID g=create();
        var history=new im.qianyan.sync.History(db,access);
        var read=new im.qianyan.reading.ReadingService(db,access,transaction);
        var original=commits.submitGroup(user,g,UUID.randomUUID(),"before","1").message();
        fails(403,()->history.readGroup(other,g,0,null,10,1));
        accept(g,other,invite(g,peer));
        fails(403,()->history.read(other,g,0,null,10));
        fails(403,()->commits.submit(other,g,UUID.randomUUID(),"bad"));
        var id=UUID.randomUUID();
        var stored=commits.submitGroup(other,g,id,"second","1");
        assertTrue(stored.created());
        assertEquals(stored.message(),commits.submitGroup(other,g,id,"second","1").message());
        fails(409,()->commits.submitGroup(other,g,id,"altered","1"));
        assertEquals(List.of(stored.message()),history.readGroup(other,g,0,null,10,1).items());
        fails(422,()->read.advanceGroup(other,g,1,original.messageId(),1));
        assertEquals("2",read.advanceGroup(user,g,2,stored.message().messageId(),1));
        call(user,"delete",null,null);
        var third=commits.submitGroup(user,g,UUID.randomUUID(),"still in group","1").message();
        assertEquals(3,third.seq());
        act(other,g,"leave",null,null,"1");
        fails(403,()->history.readGroup(other,g,0,null,10,1));
        fails(403,()->commits.submitGroup(other,g,id,"second","1"));
        commits.submitGroup(user,g,UUID.randomUUID(),"absent","1");
        var request=UUID.fromString(call(other,"apply",null,null));
        call(user,"decide","accept",request);
        accept(g,other,invite(g,peer));
        fails(409,()->act(user,g,"remove",peer,null,"1"));
        fails(403,()->commits.submitGroup(other,g,UUID.randomUUID(),"late","1"));
        fails(403,()->commits.submitGroup(other,g,id,"second","2"));
        assertEquals(4,history.readGroup(other,g,0,null,10,2).nextCursor());
        var visible=commits.submitGroup(user,g,UUID.randomUUID(),"new","1").message();
        assertEquals(List.of(visible),history.readGroup(other,g,0,null,10,2).items());
        assertEquals(5,db.queryForObject("select count(*) from outbox join messages on id=message_id where conversation_id=?",Integer.class,g));
    }
}
