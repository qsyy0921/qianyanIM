package im.qianyan.messaging;

import im.qianyan.identity.*;
import im.qianyan.messaging.*;

import im.qianyan.observability.Telemetry;
import im.qianyan.sync.History;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class GroupMessages {
    private final Access access;
    private final History history;
    private final CommitService commits;
    private final Telemetry telemetry;
    public GroupMessages(Access access,History history,CommitService commits,Telemetry telemetry) {
        this.access=access;
        this.history=history;
        this.commits=commits;
        this.telemetry=telemetry;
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

}
