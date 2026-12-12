package im.qianyan.identity;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class Passwords {
    private final Semaphore slots=new Semaphore(2,true);
    private final Argon2PasswordEncoder encoder=new Argon2PasswordEncoder(16,32,1,19456,2);
    private final BCryptPasswordEncoder legacy=new BCryptPasswordEncoder();

    private <T> T bounded(Supplier<T> operation) {
        try {
            if(slots.tryAcquire(500,TimeUnit.MILLISECONDS)) {
                try { return operation.get(); } finally { slots.release(); }
            }
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"BUSY");
    }

    private boolean valid(String raw) {
        return raw!=null && raw.length()<=72 && StandardCharsets.UTF_8.newEncoder().canEncode(raw)
                && raw.getBytes(StandardCharsets.UTF_8).length<=72;
    }

    public String encode(String raw) {
        if(!valid(raw) || raw.codePointCount(0,raw.length())<15
                || raw.codePoints().allMatch(i->Character.isSpaceChar(i)||Character.isWhitespace(i)))
            throw AccountName.invalid("INVALID_PASSWORD");
        return bounded(()->encoder.encode(raw));
    }

    public boolean matches(String raw,String hash) {
        if(!valid(raw)) return false;
        if(hash.startsWith("$argon2id$")) return bounded(()->encoder.matches(raw,hash));
        if(hash.startsWith("$2")) return bounded(()->legacy.matches(raw,hash));
        org.slf4j.LoggerFactory.getLogger(Passwords.class).warn("Unsupported password encoding");
        return false;
    }
}
