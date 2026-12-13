package im.qianyan.identity;

import im.qianyan.PeerHttp;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
public class IdentityChecks implements Grants {
    private final JdbcTemplate db;
    private final PeerHttp peer;
    public IdentityChecks(JdbcTemplate db, PeerHttp peer) { this.db=db; this.peer=peer; }

    public Login resolve(String hash) {
        return db.query("""
            select account_id,session_id from sessions where token_hash=?
              and expires_at>clock_timestamp() and revoked_at is null
            """,(rs,i)->new Login(rs.getString(1),rs.getObject(2,UUID.class)),hash)
            .stream().findFirst().orElseThrow(SessionGuard::denied);
    }

    public void checkMember(String actor,UUID room,long generation) {
        im.qianyan.groups.GroupPolicy.check(db,room,actor,generation);
    }

    @PostMapping("/internal/login")
    public String login(@RequestBody String hash,HttpServletRequest req) {
        peer.verify(req,"social","groups","messaging","inbox","realtime");
        var login=resolve(hash);
        return login.account()+" "+login.id();
    }
}
