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

    private final Grants grants;
    public Access(JdbcTemplate db,Grants grants) {
        this.db=db;
        this.grants=grants;
        this.guard=new SessionGuard(db);
    }

    public LoginView view(Principal user) {
        lock(user);
        return db.queryForObject("""
            select session_id,display_name,expires_at,clock_timestamp() from im.live_session(?,?)
            """,(rs,i)->new LoginView(user.account(),rs.getString(2),rs.getObject(1,UUID.class),
                    rs.getTimestamp(3).getTime(),rs.getTimestamp(4).getTime()),user.hash(),user.account());
    }

    public long member(Principal user,UUID room,long generation,boolean write) {
        grants.checkMember(user.account(),room,generation);
        // A remote grant can be revoked while waiting for the conversation lock.
        return im.qianyan.groups.GroupPolicy.lock(db,room,user.account(),generation,write);
    }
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
            var login=grants.resolve(hash);
            String binding=req.getHeader("X-QY-Session");
            if(req.getRequestURI().startsWith("/ws/")) binding=req.getParameter("session");
            if((!"GET".equals(req.getMethod()) || req.getRequestURI().startsWith("/api/v3/") || req.getRequestURI().startsWith("/api/v4/") || req.getRequestURI().startsWith("/api/v5/") || binding!=null || req.getRequestURI().startsWith("/ws/"))
                    && !login.id().toString().equals(binding))
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"SESSION_CHANGED");
            return new Principal(login.account(),hash);
        }
        throw SessionGuard.denied();
    }

    @org.springframework.transaction.annotation.Transactional
    public long subscribe(Principal user,UUID room) {
        confirm(user);
        check(user,room);
        long epoch=im.qianyan.social.DirectPolicy.lock(db,room,user.account());
        if(epoch==0) throw im.qianyan.social.DirectPolicy.denied();
        return epoch;
    }

    @org.springframework.transaction.annotation.Transactional
    public long groupSubscription(Principal user,UUID room,long generation) {
        confirm(user);
        lock(user);
        return member(user,room,generation,false);
    }

    private void confirm(Principal user) {
        if(!grants.resolve(user.hash()).account().equals(user.account())) throw SessionGuard.denied();
    }
    public UUID lock(Principal user) {return guard.lock(user);}
    public void check(Principal user,UUID room) {
        lock(user);
        if(!db.queryForObject("select exists(select from participants join direct_pairs using(conversation_id) where conversation_id=? and account_id=? and account_id in (lo,hi))",
                              Boolean.class,room,user.account()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"FORBIDDEN");
    }
}
