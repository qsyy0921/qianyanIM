package im.qianyan.identity;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class SessionGuard {
    private final JdbcTemplate db;
    public SessionGuard(JdbcTemplate db) { this.db=db; }
    public UUID lock(Access.Principal user) {
        var ids=db.query("""
            select session_id,set_config('qy.viewer',?,true) from im.live_session(?,?)
            """,(rs,i)->rs.getObject(1,UUID.class),user.account(),user.hash(),user.account());
        if(ids.isEmpty()) throw denied();
        return ids.getFirst();
    }
    static ResponseStatusException denied() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED,"LOGIN_REQUIRED");
    }
}
