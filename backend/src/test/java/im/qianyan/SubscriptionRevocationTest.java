package im.qianyan;

import im.qianyan.delivery.Subscriptions;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.web.socket.WebSocketSession;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;

class SubscriptionRevocationTest extends SocialFixture {
    @Test void closingOneLoginPreservesOthers() throws Exception {
        var hub=new Subscriptions(access,new SimpleMeterRegistry());
        var a=mock(WebSocketSession.class);
        var b=mock(WebSocketSession.class);
        when(a.getId()).thenReturn("a");
        when(b.getId()).thenReturn("b");
        when(a.getAttributes()).thenReturn(Map.of("room",room,"user",user,"epoch",1L));
        when(b.getAttributes()).thenReturn(Map.of("room",room,"user",other,"epoch",1L));
        hub.afterConnectionEstablished(a);
        hub.afterConnectionEstablished(b);
        hub.revoke(other.hash());
        verify(b).close();
        verify(a,never()).close();
        call(user,"delete",null,null);
        hub.invalidate(room);
        verify(a).close();
    }
}
