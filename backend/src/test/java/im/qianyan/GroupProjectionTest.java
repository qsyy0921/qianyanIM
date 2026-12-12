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

class GroupProjectionTest extends GroupFixture {
    @Test void workspaceDoesNotRevealMissingIntervals() {
        var work=new GroupWorkspace(db,new im.qianyan.reading.WorkspaceQuery(db));
        var g=create();
        commits.submitGroup(user,g,UUID.randomUUID(),"hidden","1");
        var invitation=invite(g,peer);
        var member=sessions.view(other);
        assertEquals(1,work.load(member,null).invitations().size());
        assertTrue(work.load(member,null).rooms().stream().noneMatch(r->g.equals(r.id())));
        accept(g,other,invitation);
        var empty=work.load(member,null).rooms().stream().filter(r->g.equals(r.id())).findFirst().orElseThrow();
        assertNull(empty.latest());
        assertEquals("1",empty.group().joinedAfter());
        assertEquals(2,empty.group().members().size());
        commits.submitGroup(user,g,UUID.randomUUID(),"new","1");
        var row=work.load(member,null).rooms().getFirst();
        assertEquals(g,row.id());
        assertEquals("1",row.unread());
        assertEquals("2",row.firstUnreadSeq());
        assertNull(row.acknowledged());
        assertEquals("new",row.latest().preview());
        assertEquals("0",work.load(sessions.view(user),null).rooms().stream()
            .filter(r->g.equals(r.id())).findFirst().orElseThrow().unread());
        act(user,g,"remove",peer,null,"1");
        assertTrue(work.load(member,null).rooms().stream().noneMatch(r->g.equals(r.id())));
    }

    @Test void removedSocketClosesEvenWhenMemberReturns() throws Exception {
        var g=create();
        accept(g,other,invite(g,peer));
        var hub=new Subscriptions(access,new io.micrometer.core.instrument.simple.SimpleMeterRegistry());
        var socket=mock(org.springframework.web.socket.WebSocketSession.class);
        org.mockito.Mockito.when(socket.getId()).thenReturn("group");
        org.mockito.Mockito.when(socket.getAttributes()).thenReturn(Map.of(
            "room",g,"user",other,"epoch",1L,"joinedAfter",access.groupSubscription(other,g,1)));
        hub.afterConnectionEstablished(socket);
        org.mockito.Mockito.verify(socket,org.mockito.Mockito.never()).close();
        act(user,g,"remove",peer,null,"1");
        accept(g,other,invite(g,peer));
        hub.notifyRoom(g,1,1);
        org.mockito.Mockito.verify(socket).close();
    }
}
