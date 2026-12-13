package im.qianyan.delivery;

import im.qianyan.PeerHttp;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class RemoteEvents implements Events {
    private final PeerHttp peer;
    public RemoteEvents(PeerHttp peer) { this.peer=peer; }

    // Revocation has already committed. Every send and heartbeat also rechecks its grant.
    private void refresh(String action,String key) {
        try {
            peer.post("realtime",action,key);
        } catch(org.springframework.web.server.ResponseStatusException unavailable) {
            org.slf4j.LoggerFactory.getLogger(RemoteEvents.class)
                .warn("connection invalidation deferred to authorization check: {}",action);
        }
    }
    public void revoke(String hash) { if(hash!=null) refresh("revoke",hash); }
    public void invalidate(UUID room) { refresh("invalidate",room.toString()); }
    public void notifyRoom(UUID room,long sequence,long epoch) {
        if(!"ok".equals(peer.post("realtime","hint",room+" "+sequence+" "+epoch)))
            throw new IllegalStateException("hint not accepted");
    }
}
