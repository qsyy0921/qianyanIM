package im.qianyan.reading;

import im.qianyan.identity.Access;
import im.qianyan.identity.RequestBoundary;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v3")
public class ReadingApi {
    private final Access access;
    private final ReadingService reading;

    private final ReceiptPreferences preferences;

    private final WorkspaceQuery query;
    private final im.qianyan.identity.SessionService sessions;

    public ReadingApi(Access access,ReadingService reading,ReceiptPreferences preferences,
                      WorkspaceQuery query,im.qianyan.identity.SessionService sessions) {
        this.query=query;
        this.sessions=sessions;
        this.preferences=preferences;
        this.access=access;
        this.reading=reading;
    }

    @GetMapping("/workspace")
    @org.springframework.transaction.annotation.Transactional
    public WorkspaceQuery.Snapshot workspace(@RequestParam(required=false) UUID activeRoom,HttpServletRequest req) {
        var user=access.require(req);
        if(activeRoom!=null) access.check(user,activeRoom);
        var result=query.load(sessions.view(user),activeRoom);
        if(result.rooms().stream().anyMatch(r->r.view().needsUpgrade()))
            throw new ResponseStatusException(HttpStatus.UPGRADE_REQUIRED,"REFRESH_REQUIRED");
        return result;
    }

    private static ResponseStatusException malformed() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
    }

    @PutMapping("/conversations/{room}/receipt-preference")
    public ReceiptPreferences.Preference preference(@PathVariable UUID room,@RequestBody Map<String,Object> body,
                                                     HttpServletRequest req) {
        var user=access.require(req);
        if(!body.keySet().equals(Set.of("enabled","expectedVersion","friendEpoch"))
                || !(body.get("enabled") instanceof Boolean enabled)) throw malformed();
        return preferences.set(user,room,enabled,RequestBoundary.sequence(body.get("expectedVersion")),
            RequestBoundary.sequence(body.get("friendEpoch")));
    }

    @PutMapping("/conversations/{room}/read-position")
    public Map<String,Object> advance(@PathVariable UUID room,@RequestBody Map<String,Object> body,
                                      HttpServletRequest req) {
        var user=access.require(req);
        if(!body.keySet().equals(Set.of("throughSeq","throughMessageId"))
                || !(body.get("throughMessageId") instanceof String id)) throw malformed();
        UUID message;
        try { message=UUID.fromString(id); }
        catch(IllegalArgumentException e) { throw malformed(); }
        if(!message.toString().equals(id)) throw malformed();
        long seq=RequestBoundary.sequence(body.get("throughSeq"));
        return Map.of("roomId",room,"readThrough",reading.advance(user,room,seq,message));
    }
}
