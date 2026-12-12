package im.qianyan.social;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

public final class DirectPolicy {
    public static long lock(JdbcTemplate db,UUID room,String account) {
        var rows=db.queryForList("""
            select case when friends and not lo_block and not hi_block then epoch else 0 end
            from direct_pairs d join relationships r using(lo,hi)
            where conversation_id=? and ? in (lo,hi) for share of r
            """,Long.class,room,account);
        if(rows.isEmpty()) throw denied();
        return rows.getFirst();
    }
    public static ResponseStatusException denied() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN,"FORBIDDEN");
    }
}
