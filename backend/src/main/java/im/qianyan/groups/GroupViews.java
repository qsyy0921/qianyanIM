package im.qianyan.groups;

import im.qianyan.identity.*;




import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

import im.qianyan.reading.ReadingService;
import im.qianyan.PeerHttp;

@RestController
public class GroupViews {
    private final Access access;
    private final ReadingService reading;
    private final GroupWorkspace query;
    private final PeerHttp peer;
    public GroupViews(Access access,ReadingService reading,GroupWorkspace query,PeerHttp peer) {
        this.access=access;
        this.reading=reading;
        this.query=query;
        this.peer=peer;
    }

    @GetMapping({"/api/v4/workspace","/api/v5/workspace"})
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public GroupWorkspace.View workspace(@RequestParam(required=false) UUID activeRoom,HttpServletRequest req) {
        var user=access.require(req);
        if(activeRoom!=null) access.check(user,activeRoom);
        var viewer=access.view(user);
        GroupWorkspace.View result;
        try {
            peer.post("groups","member","available");
            result=query.load(viewer,activeRoom);
        } catch (org.springframework.web.server.ResponseStatusException ex) {
            if(ex.getStatusCode().value()!=503) throw ex;
            result=query.directOnly(viewer,activeRoom);
        }
        if(req.getRequestURI().startsWith("/api/v4/") && result.rooms().stream().anyMatch(r->r.view().needsUpgrade()))
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.UPGRADE_REQUIRED,"REFRESH_REQUIRED");
        return result;
    }

    public record Read(String throughSeq,UUID throughMessageId,String generation) {}
    @PutMapping("/api/v4/groups/{room}/read-position")
    public Map<String,String> advance(@PathVariable UUID room,@RequestBody Read body,HttpServletRequest req) {
        return Map.of("readThrough",reading.advanceGroup(access.require(req),room,
            RequestBoundary.sequence(body.throughSeq()),body.throughMessageId(),RequestBoundary.sequence(body.generation())));
    }
}
