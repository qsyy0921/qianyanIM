package im.qianyan.delivery;

import im.qianyan.identity.Access;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.WebSocketSession;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class PeerTest {
    @Test void boundedQueueMergesWatermarksAndClosesOnOverflow() throws Exception {
        var socket=mock(WebSocketSession.class);
        var peer=new Subscriptions.Peer(socket);
        peer.writing.set(true);
        peer.offer("{\"seq\":2}");
        peer.offer("{\"seq\":1}");
        peer.offer("{\"seq\":3}");
        assertEquals(1,peer.queue.size());
        assertEquals("{\"seq\":3}",peer.queue.peek());
        for (int i=0;i<63;i++) peer.offer("pong");
        assertEquals(64,peer.queue.size());
        peer.offer("pong");
        verify(socket).close();
        assertTrue(peer.queue.isEmpty());
    }

    @Test void blockedWriterDoesNotBlockSiblingOrReconnection() throws Exception {
        var slow=mock(WebSocketSession.class);
        var fast=mock(WebSocketSession.class);
        var again=mock(WebSocketSession.class);
        var entered=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        for(var socket:java.util.List.of(slow,fast,again)) when(socket.isOpen()).thenReturn(true);
        doAnswer(inv->{entered.countDown();release.await(5,java.util.concurrent.TimeUnit.SECONDS);return null;})
            .when(slow).sendMessage(any());
        doAnswer(inv->{when(slow.isOpen()).thenReturn(false);release.countDown();return null;}).when(slow).close();
        var stuck=new Subscriptions.Peer(slow);
        var healthy=new Subscriptions.Peer(fast);
        stuck.allowed=healthy.allowed=()->true;
        stuck.offer("ready");
        assertTrue(entered.await(2,java.util.concurrent.TimeUnit.SECONDS));
        healthy.offer("{\"seq\":2}");
        verify(fast,timeout(1500)).sendMessage(any());
        for(int i=0;i<65;i++) stuck.offer("pong");
        verify(slow).close();
        var restored=new Subscriptions.Peer(again);
        restored.allowed=()->true;
        restored.offer("ready");
        verify(again,timeout(1500)).sendMessage(any());
    }

    @Test void revokedAccessClosesSocket() throws Exception {
        var access=mock(Access.class);
        var socket=mock(WebSocketSession.class);
        var user=new Access.Principal("alice","test");
        var room=UUID.randomUUID();
        when(socket.getId()).thenReturn("socket");
        when(socket.getAttributes()).thenReturn(Map.of("room",room,"user",user));
        doThrow(new IllegalStateException()).when(access).subscribe(user,room);
        var hub=new Subscriptions(access,new SimpleMeterRegistry());
        hub.afterConnectionEstablished(socket);
        hub.notifyRoom(room,1,1);
        verify(socket).close();
    }
}
