package im.qianyan.identity;

import im.qianyan.delivery.Subscriptions;
import jakarta.servlet.http.*;
import java.util.*;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v2")
public class Sessions {
    private final Access access;
    private final SessionService service;
    private final Subscriptions sockets;
    public Sessions(Access access,SessionService service,Subscriptions sockets) {
        this.access=access; this.service=service; this.sockets=sockets;
    }
    public record Login(String username,String password) {}

    private String cookie(String token,int seconds) {
        return ResponseCookie.from("qy_session",token).httpOnly(true).secure(true)
                .path("/").sameSite("Strict").maxAge(seconds).build().toString();
    }

    @PostMapping("/session")
    public SessionService.View login(@RequestBody Login input,HttpServletRequest req,HttpServletResponse res) {
        if(req.getCookies()!=null) {
            try {
                access.require(new jakarta.servlet.http.HttpServletRequestWrapper(req) {
                    public String getMethod(){return "GET";}
                    public String getHeader(String key){return key.equals("X-QY-Session")?null:super.getHeader(key);}
                });
                throw new ResponseStatusException(HttpStatus.CONFLICT,"ALREADY_LOGGED_IN");
            } catch(ResponseStatusException e) {
                if(e.getStatusCode().value()!=401) throw e;
            }
        }
        var grant=service.login(input.username(),input.password(),req.getRemoteAddr(),req.getHeader("User-Agent"));
        res.addHeader("Set-Cookie",cookie(grant.token(),43200));
        return grant.view();
    }
    @GetMapping("/session") @Transactional
    public SessionService.View current(HttpServletRequest req) {return service.view(access.require(req));}

    @GetMapping("/sessions") @Transactional
    public List<SessionService.Device> list(HttpServletRequest req) {return service.list(access.require(req));}

    @DeleteMapping("/sessions/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable UUID id,HttpServletRequest req) {
        sockets.revoke(service.revoke(access.require(req),id));
    }
    @DeleteMapping("/session") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest req,HttpServletResponse res) {
        sockets.revoke(service.revoke(access.require(req),null));
        res.addHeader("Set-Cookie",cookie("",0));
    }
}
