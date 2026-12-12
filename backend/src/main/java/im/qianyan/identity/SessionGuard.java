package im.qianyan.identity;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class SessionGuard {
    private final JdbcTemplate db;
    public SessionGuard(JdbcTemplate db) { this.db=db; }
    public UUID lock(Access.Principal user) {
        var ids=db.queryForList("""
            select session_id from sessions where token_hash=? and account_id=?
              and expires_at>clock_timestamp() and revoked_at is null for share
            """,UUID.class,user.hash(),user.account());
        if(ids.isEmpty()) throw denied();
        return ids.getFirst();
    }
    static ResponseStatusException denied() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED,"LOGIN_REQUIRED");
    }
}
