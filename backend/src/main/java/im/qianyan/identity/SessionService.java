package im.qianyan.identity;

import im.qianyan.limits.*;
import java.security.SecureRandom;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SessionService {
    private final JdbcTemplate db;
    private final Access access;
    private final AttemptWindow limits;
    private final Passwords passwords;
    private final SourceKey keys;
    private final TransactionTemplate tx;
    private final SecureRandom random=new SecureRandom();
    private final String dummy;

    public record View(String account,String name,UUID sessionId,long expiresAt,long serverTime) {}
    public record Grant(String token,View view) {}
    public record Device(UUID id,String browser,String platform,long issuedAt,long expiresAt,boolean current) {}

    public SessionService(JdbcTemplate db,Access access,AttemptWindow limits,Passwords passwords,
                          SourceKey keys,TransactionTemplate tx) {
        this.db=db; this.access=access; this.limits=limits; this.passwords=passwords;
        this.keys=keys; this.tx=tx;
        dummy=passwords.encode(UUID.randomUUID().toString());
    }

    public View view(Access.Principal p) {
        UUID sid=access.lock(p);
        return db.queryForObject("""
            select display_name,expires_at,clock_timestamp() as server_time from sessions
             join accounts on account_id=id where session_id=?
            """,(rs,i)->new View(p.account(),rs.getString(1),sid,
                   rs.getTimestamp(2).getTime(),rs.getTimestamp(3).getTime()),sid);
    }



    public Grant login(String raw,String password,String address,String agent) {
        final String account;
        try {account=AccountName.lookup(raw);} catch(ResponseStatusException e) { throw invalid(); }
        String key=keys.of(address,account);
        limits.check("login",key,600,5);
        List<String> hashes=db.queryForList("select password_hash from accounts where id=?",String.class,account);
        String hash=hashes.isEmpty()?dummy:hashes.getFirst();
        boolean valid=passwords.matches(password,hash) && !hashes.isEmpty();
        Grant result=tx.execute(status->{
            limits.lock("login",key);
            limits.check("login",key,600,5);
            if(!valid || !db.queryForObject("select exists(select from accounts where id=? and password_hash=?)",
                                            Boolean.class,account,hash)) {
                limits.add("login",key);
                return null;
            }
            limits.clear("login",key);
            byte[] bytes=new byte[32];
            random.nextBytes(bytes);
            String token=HexFormat.of().formatHex(bytes);
            var p=new Access.Principal(account,Access.digest(token));
            String ua=Objects.toString(agent,"");
            String browser=ua.contains("Edg/")?"Edge":ua.contains("Chrome/")?"Chrome":
                    ua.contains("Firefox/")?"Firefox":ua.contains("Safari/")?"Safari":"未知";
            String platform=ua.contains("Windows")?"Windows":ua.contains("Android")?"Android":
                    ua.contains("iPhone")?"iOS":ua.contains("Mac OS")?"macOS":ua.contains("Linux")?"Linux":"未知";
            db.update("""
                insert into sessions(token_hash,account_id,issued_at,expires_at,browser,platform)
                values(?,?,statement_timestamp(),statement_timestamp()+interval '12 hours',?,?)
                """,p.hash(),account,browser,platform);
            return new Grant(token,view(p));
        });
        if(result==null) throw invalid();
        return result;
    }
    private ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED,"LOGIN_FAILED");
    }
    public List<Device> list(Access.Principal p) {
        UUID current=access.lock(p);
        return db.query("""
            select session_id,browser,platform,issued_at,expires_at from sessions where account_id=?
            and revoked_at is null and expires_at>clock_timestamp() order by issued_at desc
            """,(r,i)->new Device(r.getObject(1,UUID.class),r.getString(2),r.getString(3),
                  r.getTimestamp(4).getTime(),r.getTimestamp(5).getTime(),current.equals(r.getObject(1))),p.account());
    }
    public String revoke(Access.Principal p,UUID target) {
        return tx.execute(txStatus->{
            db.queryForList("""
                select session_id from sessions where account_id=? and (token_hash=? or session_id=?)
                 order by session_id for update
                """,p.account(),p.hash(),target);
            UUID current=access.lock(p);
            if(current.equals(target)) throw new ResponseStatusException(HttpStatus.CONFLICT,"USE_LOGOUT");
            var victims=db.queryForList("""
                update sessions set revoked_at=clock_timestamp() where account_id=? and session_id=?
                and revoked_at is null and expires_at>clock_timestamp() returning token_hash
                """,String.class,p.account(),target==null?current:target);
            return victims.isEmpty()?null:victims.getFirst();
        });
    }
}
