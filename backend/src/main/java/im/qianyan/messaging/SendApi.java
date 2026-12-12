package im.qianyan.messaging;

import im.qianyan.identity.Access;
import im.qianyan.observability.Telemetry;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v2/conversations/{room}/messages")
public class SendApi {
    private final CommitService commits;
    private final Access access;
    private final Telemetry telemetry;
    public record Body(String text,String friendEpoch) {}

    @PostMapping("/{client}/verify")
    public Message verify(@PathVariable UUID room,@PathVariable UUID client,
                          @RequestBody Body body,HttpServletRequest request) {
        return commits.verify(access.require(request),room,client,body.text());
    }

    public SendApi(CommitService commits, Access access, Telemetry telemetry) {
        this.commits = commits;
        this.access = access;
        this.telemetry = telemetry;
    }

    @PutMapping("/{client}")
    public ResponseEntity<Message> send(@PathVariable UUID room, @PathVariable UUID client,
                                        @RequestBody Body body, HttpServletRequest request) {
        var principal = access.require(request);
        UUID attempt = (UUID)request.getAttribute("attempt");
        try {
            var result = commits.submit(principal,room,client,body.text(),body.friendEpoch());
            telemetry.event(client,attempt,result.created() ? "stored" : "replayed");
            return ResponseEntity.status(result.created() ? 201 : 200).body(result.message());
        } catch (ResponseStatusException error) {
            telemetry.event(client,attempt,error.getReason());
            throw error;
        }
    }
}
