package im.qianyan;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import javax.net.ssl.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Fixed peers, pinned project CA and a distinct capability per directed service pair. */
@Component
public final class PeerHttp {
    private final Environment config;
    private final HttpClient http;
    private final Semaphore requests=new Semaphore(16);

    public PeerHttp(Environment config) throws Exception {
        this.config=config;
        var keys=KeyStore.getInstance(KeyStore.getDefaultType());
        keys.load(null);
        try(var in=Files.newInputStream(Path.of(config.getRequiredProperty("im.peer.ca")))) {
            keys.setCertificateEntry("app",CertificateFactory.getInstance("X.509").generateCertificate(in));
        }
        var tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tm.init(keys);
        var tls=SSLContext.getInstance("TLS");
        tls.init(null,tm.getTrustManagers(),null);
        http=HttpClient.newBuilder().sslContext(tls).version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofMillis(500)).build();
    }

    public void verify(HttpServletRequest request,String... roles) {
        var caller=request.getHeader("X-QY-Caller");
        for(String role:roles) if(role.equals(caller)) {
            String token=config.getRequiredProperty("im.accept."+role);
            if(MessageDigest.isEqual(("Bearer "+token).getBytes(StandardCharsets.UTF_8),
                    String.valueOf(request.getHeader("Authorization")).getBytes(StandardCharsets.UTF_8))) return;
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN,"NOT_A_PEER");
    }

    public String post(String role,String action,String body) {
        URI url=URI.create(config.getRequiredProperty("im.peer."+role)+"/internal/"+action);
        if(!"https".equals(url.getScheme())) throw new IllegalArgumentException("TLS required");
        var request=HttpRequest.newBuilder(url).timeout(Duration.ofMillis(1300))
            .header("Content-Type","text/plain;charset=UTF-8")
            .header("Authorization","Bearer "+config.getRequiredProperty("im.send."+role))
            .header("X-QY-Caller",config.getRequiredProperty("im.role"))
            .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        if(!requests.tryAcquire()) throw unavailable();
        try {
            var r=http.send(request,HttpResponse.BodyHandlers.ofString());
            if(r.statusCode()==200) return r.body();
            if(r.statusCode()==401) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"LOGIN_REQUIRED");
            if(r.statusCode()==403) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"FORBIDDEN");
            throw unavailable();
        } catch(InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch(IOException ex) {
            throw unavailable();
        } finally {
            requests.release();
        }
    }
    private ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"PEER_UNAVAILABLE");
    }
}
