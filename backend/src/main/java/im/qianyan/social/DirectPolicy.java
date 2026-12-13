package im.qianyan.social;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

public final class DirectPolicy {
    public static long lock(JdbcTemplate db,UUID room,String account) {
        var rows=db.queryForList("""
            select * from im.pair_fence(?,?,false)
            """,Long.class,room,account);
        if(rows.isEmpty()) throw denied();
        return rows.getFirst();
    }
    public static ResponseStatusException denied() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN,"FORBIDDEN");
    }
}
