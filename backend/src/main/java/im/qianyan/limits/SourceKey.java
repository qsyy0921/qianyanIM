package im.qianyan.limits;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class SourceKey {
    private final String secret;
    public SourceKey(@Value("${im.limit-secret:}") String secret) { this.secret=secret; }
    public String of(String address,String id) {
        if(secret.length()<32) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"LIMIT_UNAVAILABLE");
        try {
            Mac mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((address+"|"+id).getBytes(StandardCharsets.UTF_8)));
        } catch(java.security.GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
}
