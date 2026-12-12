package im.qianyan;

import im.qianyan.limits.AttemptWindow;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.dao.DataAccessException;
import java.util.Map;

@RestControllerAdvice
public class ApiErrors {
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> known(ResponseStatusException ex,HttpServletRequest req) {
        var response=ResponseEntity.status(ex.getStatusCode());
        if(ex instanceof AttemptWindow.Limited limited) response.header("Retry-After",Long.toString(limited.seconds));
        return response.body(Map.of("code",String.valueOf(ex.getReason()),"requestId",req.getAttribute("attempt")));
    }

    @ExceptionHandler({org.springframework.http.converter.HttpMessageNotReadableException.class,
                       org.springframework.beans.TypeMismatchException.class})
    public ResponseEntity<?> malformed(HttpServletRequest req) {
        return ResponseEntity.badRequest().body(Map.of("code","INVALID_INPUT","requestId",req.getAttribute("attempt")));
    }

    @ExceptionHandler({DataAccessException.class,org.springframework.transaction.TransactionException.class})
    public ResponseEntity<?> database(HttpServletRequest req) {
        return ResponseEntity.status(503).body(Map.of("code","OUTCOME_UNKNOWN","requestId",req.getAttribute("attempt")));
    }
}
