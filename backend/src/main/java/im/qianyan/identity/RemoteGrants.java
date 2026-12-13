package im.qianyan.identity;

import im.qianyan.PeerHttp;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class RemoteGrants implements Grants {
    private final PeerHttp peer;
    public RemoteGrants(PeerHttp peer) { this.peer=peer; }

    public Login resolve(String hash) {
        String[] fields=peer.post("identity","login",hash).split(" ");
        return new Login(fields[0],UUID.fromString(fields[1]));
    }

    public void checkMember(String actor,UUID room,long generation) {
        if(!"ok".equals(peer.post("groups","member",actor+" "+room+" "+generation)))
            throw im.qianyan.social.DirectPolicy.denied();
    }
}
