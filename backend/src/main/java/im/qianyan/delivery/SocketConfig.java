package im.qianyan.delivery;

import im.qianyan.identity.Access;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.*;
import org.springframework.http.server.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.server.HandshakeInterceptor;

@Configuration
@EnableWebSocket
public class SocketConfig implements WebSocketConfigurer, HandshakeInterceptor {
    private final String origin;
    private final Access access;
    private final Subscriptions sockets;

    public SocketConfig(@Value("${im.origin}") String origin,Access access,Subscriptions sockets) {
        this.origin=origin;
        this.access=access;
        this.sockets=sockets;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry handlers) {
        handlers.addHandler(sockets,"/ws/v2","/ws/v4").addInterceptors(this).setAllowedOrigins(origin);
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request,ServerHttpResponse response,
                                   WebSocketHandler handler,Map<String,Object> attributes) {
        if (!origin.equals(request.getHeaders().getOrigin())) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
        try {
            var servlet=((ServletServerHttpRequest)request).getServletRequest();
            var user=access.require(servlet);
            UUID room=UUID.fromString(String.valueOf(servlet.getParameter("room")));
            if(servlet.getRequestURI().equals("/ws/v4")) {
                long generation=im.qianyan.identity.RequestBoundary.sequence(servlet.getParameter("generation"));
                attributes.put("joinedAfter",access.groupSubscription(user,room,generation));
                attributes.put("epoch",generation);
            } else attributes.put("epoch",access.subscribe(user,room));
            attributes.put("user",user);
            attributes.put("room",room);
            return true;
        } catch (ResponseStatusException ex) {
            response.setStatusCode(ex.getStatusCode());
        } catch (IllegalArgumentException ex) {
            response.setStatusCode(HttpStatus.BAD_REQUEST);
        }
        return false;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request,ServerHttpResponse response,
                               WebSocketHandler handler,Exception ex) {}
}
