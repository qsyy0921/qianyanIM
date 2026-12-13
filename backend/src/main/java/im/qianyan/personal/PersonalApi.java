package im.qianyan.personal;

import im.qianyan.identity.Access;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;
import static im.qianyan.identity.RequestBoundary.sequence;

@RestController
@RequestMapping("/api/v5/conversations/{room}")
public class PersonalApi {
    private final Access access;
    private final PersonalService preferences;

    public PersonalApi(Access access,PersonalService preferences) {
        this.access=access;
        this.preferences=preferences;
    }

    public record Update(String action,Boolean enabled,String version,UUID messageId,String through,String generation) {}

    @PutMapping("/view")
    public void update(@PathVariable UUID room,@RequestBody Update body,HttpServletRequest request) {
        var user=access.require(request);
        if(body.action()==null || body.enabled()==null)
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST,"INVALID_OPERATION");
        preferences.change(user,room,body.action(),body.enabled(),sequence(body.version()),body.messageId(),
            sequence(body.through()),sequence(body.generation()));
    }

}
