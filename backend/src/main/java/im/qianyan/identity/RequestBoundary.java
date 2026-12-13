package im.qianyan.identity;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class RequestBoundary extends OncePerRequestFilter {
    public static long sequence(Object raw) {
        if(raw instanceof String s && s.matches("0|[1-9][0-9]{0,18}")
                && (s.length()<19 || s.compareTo(Long.toString(Long.MAX_VALUE))<=0)) {
            return Long.parseLong(s);
        }
        throw new org.springframework.web.server.ResponseStatusException(
            org.springframework.http.HttpStatus.BAD_REQUEST,"INVALID_SEQUENCE");
    }

    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private io.micrometer.core.instrument.MeterRegistry metrics;
    private final String origin;
    private final String bearer;

    public RequestBoundary(@Value("${im.origin}") String origin, @Value("${im.metrics-token}") String token) {
        this.origin = origin;
        this.bearer = "Bearer " + token;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        res.setHeader("Cache-Control","no-store");
        var attempt=UUID.randomUUID();
        req.setAttribute("attempt",attempt);
        res.setHeader("X-Request-Id",attempt.toString());
        long started=System.nanoTime();
        try {
            filter(req,res,chain,attempt);
        } finally {
            if(metrics!=null) {
                String path=req.getRequestURI();
                String group=path.endsWith("/workspace")?"workspace":path.contains("/sessions")?"sessions":
                    path.contains("/blocks/")?"block":path.contains("/friend")?"friend":
                    path.contains("/registrations")?"register":path.endsWith("/session")?"session":
                    path.contains("/messages")?"messages":path.contains("/lookup")?"lookup":"other";
                metrics.timer("im.api","operation",group,"status",String.valueOf(res.getStatus()))
                       .record(System.nanoTime()-started,java.util.concurrent.TimeUnit.NANOSECONDS);
                if(res.getStatus()==429 || res.getStatus()==426)
                    metrics.counter("im.refused","cause",res.getStatus()==429?"limit":"legacy").increment();
            }
        }
    }
    private void filter(HttpServletRequest req,HttpServletResponse res,FilterChain chain,UUID attempt)
            throws ServletException,IOException {
        if(req.getRequestURI().startsWith("/api/v1/") || req.getRequestURI().equals("/ws/v1")) {
            res.setStatus(426);
            res.setContentType("application/json;charset=utf-8");
            res.getWriter().write("{\"code\":\"REFRESH_REQUIRED\",\"requestId\":\""+attempt+"\",\"message\":\"请刷新页面升级\"}");
            return;
        }
        if (req.getRequestURI().startsWith("/internal/")) {
            if (!"POST".equals(req.getMethod()) || req.getHeader("X-QY-Caller")==null ||
                    req.getHeader("Authorization")==null || req.getContentLengthLong()>512) {
                res.setStatus(403);
                return;
            }
        } else if (req.getRequestURI().startsWith("/actuator")) {
            if (!MessageDigest.isEqual(bearer.getBytes(StandardCharsets.UTF_8),
                    String.valueOf(req.getHeader("Authorization")).getBytes(StandardCharsets.UTF_8))) {
                res.setStatus(403);
                return;
            }
        } else if (!"GET".equals(req.getMethod()) && (!origin.equals(req.getHeader("Origin"))
                || !"1".equals(req.getHeader("X-QY-Request")))) {
            res.setStatus(403);
            res.setContentType("application/json");
            res.getWriter().write("{\"code\":\"FORBIDDEN\",\"requestId\":\""+attempt+"\"}");
            return;
        }
        chain.doFilter(req,res);
    }
}
