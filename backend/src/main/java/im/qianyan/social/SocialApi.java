package im.qianyan.social;

import im.qianyan.identity.*;
import im.qianyan.limits.AttemptWindow;
import im.qianyan.social.Contacts.Command;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v2")
public class SocialApi {
    private final Access access;
    private final SessionService sessions;
    private final Contacts contacts;
    private final JdbcTemplate db;
    private final AttemptWindow limits;
    public SocialApi(Access access,SessionService sessions,Contacts contacts,JdbcTemplate db,AttemptWindow limits) {
        this.access=access; this.sessions=sessions; this.contacts=contacts; this.db=db; this.limits=limits;
    }
    public record Query(String username) {}
    @PostMapping("/directory/lookup") @Transactional
    public Map<String,Object> lookup(@RequestBody Query query,HttpServletRequest req) {
        var user=access.require(req);
        access.lock(user);
        String actor=user.account(),key=Access.digest(actor);
        limits.lock("lookup",key);
        limits.check("lookup",key,60,20);
        limits.add("lookup",key);
        String peer=AccountName.lookup(query.username());
        return db.queryForList("""
            select id as username,display_name as peer,(id<>? and not coalesce(friends or lo_block or hi_block,false)) as allowed,
            case when lo=? then lo_version else hi_version end::text as "blockVersion"
            from accounts left join relationships on lo=least(id collate "C",?) and hi=greatest(id collate "C",?)
            where id=? and not coalesce(case when lo=? then hi_block else lo_block end,false)
            """,actor,actor,actor,actor,peer,actor).stream().findFirst().orElseGet(Map::of);
    }

    public static final String CONTACTS="""
            select a.id as username,a.display_name as peer,
              (case when r.lo=? then lo_version else hi_version end)::text as "blockVersion",
              case when r.lo=? then lo_block else hi_block end as blocked,
              friends as writable,epoch::text as "friendEpoch",p.conversation_id as room,
              f.id as request,f.sender<>? as incoming
            from relationships r join accounts a on a.id=case when r.lo=? then r.hi else r.lo end
            left join direct_pairs d using(lo,hi)
            left join participants p on p.conversation_id=d.conversation_id and p.account_id=?
            left join friend_requests f on f.lo=r.lo and f.hi=r.hi and status='PENDING'
            where ? in(r.lo,r.hi)
            """;

    @GetMapping("/workspace") @Transactional
    public Map<String,Object> workspace(HttpServletRequest req) {
        var user=sessions.view(access.require(req));
        var rooms=new ArrayList<Map<String,Object>>();
        var requests=new ArrayList<Map<String,Object>>();
        var blocks=new ArrayList<Map<String,Object>>();
        String me=user.account();
        for(var row:db.queryForList(CONTACTS+" order by a.id",me,me,me,me,me,me)) {
            var base=Map.of("username",row.get("username"),"peer",row.get("peer"),"blockVersion",row.get("blockVersion"));
            if(Boolean.TRUE.equals(row.get("blocked"))) blocks.add(base);
            if(row.get("room")!=null) {
                var entry=new HashMap<>(base);
                entry.put("id",row.get("room"));
                for(String key:List.of("blocked","writable","friendEpoch")) entry.put(key,row.get(key));
                rooms.add(entry);
            }
            if(row.get("request")!=null) {
                var entry=new HashMap<>(base);
                entry.put("id",row.get("request"));
                entry.put("incoming",row.get("incoming"));
                requests.add(entry);
            }
        }
        return Map.of("user",user,"rooms",rooms,"requests",requests,"blocks",blocks);
    }

    @PostMapping("/friend-requests")
    public Map<String,String> apply(@RequestBody Command body,HttpServletRequest req) {
        return Map.of("id",contacts.change(access.require(req),"apply",body.username(),null,body));
    }
    @PostMapping("/friend-requests/{id}/decision")
    public Map<String,String> decide(@PathVariable UUID id,@RequestBody Command body,HttpServletRequest req) {
        return Map.of("result",contacts.change(access.require(req),"decide",null,id,body));
    }
    @RequestMapping(value="/blocks/{peer}",method={RequestMethod.PUT,RequestMethod.DELETE})
    public Map<String,String> block(@PathVariable String peer,@RequestBody Command body,HttpServletRequest req) {
        return Map.of("result",contacts.change(access.require(req),req.getMethod().equals("PUT")?"block":"unblock",peer,null,body));
    }
    @DeleteMapping("/friends/{peer}")
    public Map<String,String> delete(@PathVariable String peer,@RequestBody Command body,HttpServletRequest req) {
        return Map.of("result",contacts.change(access.require(req),"delete",peer,null,body));
    }
}
