package im.qianyan.messaging;

import im.qianyan.identity.Access;
import im.qianyan.messaging.Recall;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;
import static im.qianyan.identity.RequestBoundary.sequence;

@RestController
@RequestMapping("/api/v5/conversations/{room}")
public class RecallApi {
    private final Access access;
    private final Recall recall;
    public RecallApi(Access access,Recall recall) { this.access=access; this.recall=recall; }

    @PutMapping("/messages/{message}/recall")
    public void retract(@PathVariable UUID room,@PathVariable UUID message,
                        @RequestParam String generation,HttpServletRequest request) {
        recall.retract(access.require(request),room,message,sequence(generation));
    }
}
