package im.qianyan.delivery;

import im.qianyan.PeerHttp;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
public class SignalApi {
    private final Subscriptions sockets;
    private final PeerHttp peer;
    public SignalApi(Subscriptions sockets,PeerHttp peer) {this.sockets=sockets; this.peer=peer;}

    @PostMapping("/internal/hint")
    public String hint(@RequestBody String data,HttpServletRequest req) {
        peer.verify(req,"messaging");
        var fields=data.split(" ");
        sockets.notifyRoom(UUID.fromString(fields[0]),Long.parseLong(fields[1]),Long.parseLong(fields[2]));
        return "ok";
    }
    @PostMapping("/internal/revoke")
    public String revoke(@RequestBody String hash,HttpServletRequest req) {
        peer.verify(req,"identity");
        sockets.revoke(hash);
        return "ok";
    }
    @PostMapping("/internal/invalidate")
    public String invalidate(@RequestBody String room,HttpServletRequest req) {
        peer.verify(req,"groups","social");
        sockets.invalidate(UUID.fromString(room));
        return "ok";
    }
}
