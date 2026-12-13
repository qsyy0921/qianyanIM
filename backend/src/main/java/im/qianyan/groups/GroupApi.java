package im.qianyan.groups;

import im.qianyan.identity.*;




import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

import im.qianyan.PeerHttp;
import org.springframework.jdbc.core.JdbcTemplate;

@RestController
public class GroupApi {
    private final Access access;
    private final GroupService groups;
    private final PeerHttp peer;
    private final JdbcTemplate db;

    public GroupApi(Access access,GroupService groups,PeerHttp peer,JdbcTemplate db) {
        this.access=access;
        this.groups=groups;
        this.peer=peer;
        this.db=db;
    }

    @PostMapping("/internal/member")
    public String member(@RequestBody String data,HttpServletRequest req) {
        peer.verify(req,"messaging","inbox","realtime");
        if(!"available".equals(data)) {
            var v=data.split(" ");
            GroupPolicy.check(db,UUID.fromString(v[1]),v[0],Long.parseLong(v[2]));
        }
        return "ok";
    }

    @PostMapping("/api/v4/groups")
    public Map<String,UUID> change(@RequestBody GroupService.Command cmd,HttpServletRequest req) {
        return Map.of("result",groups.change(access.require(req),cmd));
    }

}
