package im.qianyan;

import im.qianyan.identity.Access;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DirectAuthorizationTest extends SocialFixture {
    @Test void firstRoomCreationRollsBackTogetherWithMembershipAndDecision() {
        String target="x"+peer;
        db.update("insert into accounts values(?,?,'disabled')",target,target);
        var actor=new Access.Principal(target,UUID.randomUUID().toString());
        db.update("insert into sessions(token_hash,account_id,expires_at) values(?,?,now()+interval '1 hour')",actor.hash(),target);
        var apply=input(null,null,null);
        var request=UUID.fromString(contacts.change(other,"apply",target,null,apply));
        var id=transaction.execute(status->{
            var mapped=UUID.fromString(contacts.change(actor,"decide",null,request,input("accept",null,null)));
            assertEquals(2,db.queryForObject("select count(*) from participants where conversation_id=?",Integer.class,mapped));
            status.setRollbackOnly();
            return mapped;
        });
        assertEquals(0,db.queryForObject("select count(*) from conversations where id=?",Integer.class,id));
        assertEquals(0,db.queryForObject("select count(*) from direct_pairs where conversation_id=?",Integer.class,id));
        assertEquals("PENDING",db.queryForObject("select status from friend_requests where id=?",String.class,request));
        contacts.change(other,"decide",null,request,input("withdraw",null,null));
        fails(409,()->contacts.change(actor,"decide",null,request,input("accept",null,null)));
        assertEquals(request.toString(),contacts.change(other,"apply",target,null,apply));
        fails(409,()->contacts.change(other,"apply","bob",null,apply));
    }

    @Test void interruptedSessionDoesNotAuthorizeHandshakeOrQueuedFrames() throws Exception {
        var hub=new im.qianyan.delivery.Subscriptions(access,new io.micrometer.core.instrument.simple.SimpleMeterRegistry());
        var socket=org.mockito.Mockito.mock(org.springframework.web.socket.WebSocketSession.class);
        var epoch=access.subscribe(other,room);
        org.mockito.Mockito.when(socket.getId()).thenReturn("test");
        org.mockito.Mockito.when(socket.getAttributes()).thenReturn(java.util.Map.of("user",other,"room",room,"epoch",epoch));
        sessions.revoke(other,null);
        hub.afterConnectionEstablished(socket);
        hub.notifyRoom(room,1,epoch);
        org.mockito.Mockito.verify(socket).close();
        org.mockito.Mockito.verify(socket,org.mockito.Mockito.never()).sendMessage(org.mockito.Mockito.any());
    }
}
