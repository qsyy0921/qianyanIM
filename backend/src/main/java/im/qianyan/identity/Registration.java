package im.qianyan.identity;

import im.qianyan.limits.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class Registration {
    private final JdbcTemplate db;
    private final Passwords passwords;
    private final AttemptWindow limits;
    private final SourceKey keys;
    private final boolean enabled;

    public Registration(JdbcTemplate db,Passwords passwords,AttemptWindow limits,SourceKey keys,
                        @Value("${im.registration:false}") boolean enabled) {
        this.db=db; this.passwords=passwords; this.limits=limits; this.keys=keys; this.enabled=enabled;
    }

    public record Form(String username,String displayName,String password) {}
    @PostMapping("/api/v2/registrations")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,String> create(@RequestBody Form form,HttpServletRequest req) {
        if(!enabled) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"REGISTRATION_CLOSED");
        limits.register(keys.of(req.getRemoteAddr(),""));
        String id=AccountName.register(form.username());
        String name=AccountName.nickname(form.displayName());
        String hash=passwords.encode(form.password());
        if(db.update("insert into accounts values(?,?,?) on conflict do nothing",id,name,hash)==0)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"UNAVAILABLE");
        return Map.of("username",id);
    }
}
