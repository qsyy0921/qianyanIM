package im.qianyan.sync;

import im.qianyan.identity.Access;
import im.qianyan.messaging.Message;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class History {
    private final JdbcTemplate db;
    private final Access access;

    public History(JdbcTemplate db, Access access) {
        this.db = db;
        this.access = access;
    }

    public record Page(List<Message> items, @com.fasterxml.jackson.annotation.JsonFormat(shape=com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING) long nextCursor, @com.fasterxml.jackson.annotation.JsonFormat(shape=com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING) long highWatermark, boolean hasMore) {}

    @org.springframework.transaction.annotation.Transactional
    @GetMapping("/api/v2/conversations/{room}/messages")
    public Page get(@PathVariable UUID room,@RequestParam(defaultValue="0") long after,
                    @RequestParam(required=false) Long until,@RequestParam(defaultValue="50") int limit,
                    HttpServletRequest request) {
        for(String key:List.of("after","until")) {
            String raw=request.getParameter(key);
            if(raw!=null && !raw.matches("0|[1-9][0-9]{0,18}"))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_CURSOR");
        }
        return read(access.require(request),room,after,until,limit);
    }

    public Page read(Access.Principal user, UUID room, long after, Long until, int limit) {
        access.check(user,room);
        return page(room,after,until,limit,im.qianyan.personal.PersonalService.floor(db,room,user.account(),0));
    }

    @org.springframework.transaction.annotation.Transactional
    public Page readGroup(Access.Principal user,UUID room,long after,Long until,int limit,long generation) {
        access.lock(user);
        long floor=im.qianyan.groups.GroupPolicy.lock(db,room,user.account(),generation,false);
        return page(room,after,until,limit,Math.max(floor,im.qianyan.personal.PersonalService.floor(db,room,user.account(),generation)));
    }

    private Page page(UUID room,long after,Long until,int limit,long floor) {
        if(after<0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_CURSOR");
        after=Math.max(after,floor);
        long latest = db.queryForObject("select last_seq from conversations where id=?", Long.class,room);
        long high = until == null ? latest : until;
        if (limit < 1 || limit > 100 || after < 0 || high < after || high > latest) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_CURSOR");
        }
        var rows = db.query("""
            select * from messages where conversation_id=? and seq>? and seq<=? order by seq limit ?
            """,Message::map,room,after,high,limit);
        long next = rows.size() < limit ? high : rows.getLast().seq();
        return new Page(rows,next,high,next<high);
    }
}
