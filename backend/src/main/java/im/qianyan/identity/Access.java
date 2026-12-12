package im.qianyan.identity;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class Access {
    private final JdbcTemplate db;
    private final SessionGuard guard;
    public record Principal(String account,String hash) {}

    public Access(JdbcTemplate db) { this.db=db; this.guard=new SessionGuard(db); }
    public static String digest(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch(java.security.NoSuchAlgorithmException e) {throw new IllegalStateException(e);}
    }

    public Principal require(HttpServletRequest req) {
        if(req.getCookies()!=null) for(var cookie:req.getCookies()) {
            if(!cookie.getName().equals("qy_session")) continue;
            String hash=digest(cookie.getValue());
            var rows=db.queryForList("""
                select account_id,session_id from sessions where token_hash=?
                 and expires_at>clock_timestamp() and revoked_at is null
                """,hash);
            if(rows.isEmpty()) break;
            var row=rows.getFirst();
            String binding=req.getHeader("X-QY-Session");
            if(req.getRequestURI().startsWith("/ws/")) binding=req.getParameter("session");
            if((!"GET".equals(req.getMethod()) || req.getRequestURI().startsWith("/api/v3/") || req.getRequestURI().startsWith("/api/v4/") || req.getRequestURI().startsWith("/api/v5/") || binding!=null || req.getRequestURI().startsWith("/ws/"))
                    && !row.get("session_id").toString().equals(binding))
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"SESSION_CHANGED");
            return new Principal((String)row.get("account_id"),hash);
        }
        throw SessionGuard.denied();
    }

    @org.springframework.transaction.annotation.Transactional
    public long subscribe(Principal user,UUID room) {
        check(user,room);
        long epoch=im.qianyan.social.DirectPolicy.lock(db,room,user.account());
        if(epoch==0) throw im.qianyan.social.DirectPolicy.denied();
        return epoch;
    }

    @org.springframework.transaction.annotation.Transactional
    public long groupSubscription(Principal user,UUID room,long generation) {
        lock(user);
        return im.qianyan.groups.GroupPolicy.lock(db,room,user.account(),generation,false);
    }

    public UUID lock(Principal user) {return guard.lock(user);}
    public void check(Principal user,UUID room) {
        lock(user);
        if(!db.queryForObject("select exists(select from participants join direct_pairs using(conversation_id) where conversation_id=? and account_id=? and account_id in (lo,hi))",
                              Boolean.class,room,user.account()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"FORBIDDEN");
    }
}
