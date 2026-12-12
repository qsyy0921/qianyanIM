package im.qianyan.groups;

import im.qianyan.identity.*;
import im.qianyan.messaging.*;
import im.qianyan.reading.ReadingService;
import im.qianyan.observability.Telemetry;
import im.qianyan.sync.History;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class GroupApi {
    private final Access access;
    private final SessionService sessions;
    private final GroupService groups;
    private final GroupWorkspace query;
    private final History history;
    private final CommitService commits;
    private final ReadingService reading;
    private final Telemetry telemetry;

    public GroupApi(Access access,SessionService sessions,GroupService groups,GroupWorkspace query,
                    History history,CommitService commits,ReadingService reading,Telemetry telemetry) {
        this.access=access;
        this.sessions=sessions;
        this.groups=groups;
        this.query=query;
        this.history=history;
        this.commits=commits;
        this.reading=reading;
        this.telemetry=telemetry;
    }

    @GetMapping({"/api/v4/workspace","/api/v5/workspace"})
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public GroupWorkspace.View workspace(@RequestParam(required=false) UUID activeRoom,HttpServletRequest req) {
        var user=access.require(req);
        if(activeRoom!=null) access.check(user,activeRoom);
        var result=query.load(sessions.view(user),activeRoom);
        if(req.getRequestURI().startsWith("/api/v4/") && result.rooms().stream().anyMatch(r->r.view().needsUpgrade()))
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.UPGRADE_REQUIRED,"REFRESH_REQUIRED");
        return result;
    }

    @PostMapping("/api/v4/groups")
    public Map<String,UUID> change(@RequestBody GroupService.Command cmd,HttpServletRequest req) {
        return Map.of("result",groups.change(access.require(req),cmd));
    }

    public record Send(String text,String generation) {}
    @PutMapping("/api/v4/groups/{room}/messages/{client}")
    public ResponseEntity<Message> send(@PathVariable UUID room,@PathVariable UUID client,
            @RequestBody Send body,HttpServletRequest req) {
        var result=commits.submitGroup(access.require(req),room,client,body.text(),body.generation());
        telemetry.event(client,(UUID)req.getAttribute("attempt"),result.created()?"stored":"replayed");
        return ResponseEntity.status(result.created()?201:200).body(result.message());
    }

    @GetMapping("/api/v4/groups/{room}/messages")
    public History.Page history(@PathVariable UUID room,@RequestParam String generation,
            @RequestParam(defaultValue="0") String after,@RequestParam(required=false) String until,
            @RequestParam(defaultValue="50") int limit,HttpServletRequest req) {
        return history.readGroup(access.require(req),room,RequestBoundary.sequence(after),
            until==null?null:RequestBoundary.sequence(until),limit,RequestBoundary.sequence(generation));
    }

    public record Read(String throughSeq,UUID throughMessageId,String generation) {}
    @PutMapping("/api/v4/groups/{room}/read-position")
    public Map<String,String> advance(@PathVariable UUID room,@RequestBody Read body,HttpServletRequest req) {
        return Map.of("readThrough",reading.advanceGroup(access.require(req),room,
            RequestBoundary.sequence(body.throughSeq()),body.throughMessageId(),RequestBoundary.sequence(body.generation())));
    }
}
