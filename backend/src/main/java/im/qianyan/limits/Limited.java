package im.qianyan.limits;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class Limited extends ResponseStatusException {
    public final long seconds;

    public Limited(long seconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, "LIMITED");
        this.seconds = Math.max(1, seconds);
    }
}
