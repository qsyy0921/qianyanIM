package im.qianyan.social;

import im.qianyan.identity.*;
import im.qianyan.limits.AttemptWindow;
import im.qianyan.messaging.DirectConversations;
import im.qianyan.delivery.Subscriptions;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static im.qianyan.social.DirectPolicy.denied;

@Service
public class Contacts {
    private final JdbcTemplate db;
    private final Access access;
    private final AttemptWindow limits;
    private final TransactionTemplate tx;
    private final Subscriptions sockets;

    public Contacts(JdbcTemplate db,Access access,AttemptWindow limits,TransactionTemplate tx,Subscriptions sockets) {
        this.db=db; this.access=access; this.limits=limits; this.tx=tx; this.sockets=sockets;
    }

    public record Command(UUID operationId,String username,String action,String friendEpoch,String blockVersion) {}
    record State(boolean friends,long epoch,boolean mine,boolean theirs,long version,UUID room,UUID pending,String sender) {}
    record Outcome(String result, UUID closed) {}

    private static ResponseStatusException conflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT,"STATE_CHANGED");
    }

    public String change(Access.Principal user,String kind,String target,UUID request,Command cmd) {
        if(cmd.operationId()==null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_OPERATION");
        var result=tx.execute(status->{
            String actor=user.account();
            access.lock(user);
            String peer=request==null?AccountName.lookup(target):db.queryForList("""
                select case when lo=? then hi else lo end from friend_requests where id=? and ? in(lo,hi)
                """,String.class,actor,request,actor).stream().findFirst().orElseThrow(DirectPolicy::denied);
            if(actor.equals(peer)) throw denied();
            String fingerprint=Access.digest(Arrays.asList(kind,peer,request,cmd.action(),cmd.friendEpoch(),cmd.blockVersion()).toString());
            String key=Access.digest(actor);
            // Serialize receipts even when the same operation ID is raced against another pair.
            limits.lock("apply",key);
            var prior=db.queryForList("select fingerprint,result from social_operations where actor=? and operation_id=?",actor,cmd.operationId());
            if(!prior.isEmpty()) {
                if(!fingerprint.equals(prior.getFirst().get("fingerprint"))) throw conflict();
                return new Outcome((String)prior.getFirst().get("result"),null);
            }
            boolean first=actor.compareTo(peer)<0;
            String lo=first?actor:peer, hi=first?peer:actor;
            if(!db.queryForObject("select exists(select from accounts where id=?)",Boolean.class,peer)) throw denied();
            db.update("insert into relationships(lo,hi) values(?,?) on conflict do nothing",lo,hi);
            db.queryForList("select revision from relationships where lo=? and hi=? for update",lo,hi);
            access.lock(user);
            State s=db.queryForObject("""
                select r.*,d.conversation_id,f.id,f.sender from relationships r left join direct_pairs d using(lo,hi)
                left join friend_requests f on f.lo=r.lo and f.hi=r.hi and f.status='PENDING'
                where r.lo=? and r.hi=?
                """,(r,i)->new State(r.getBoolean("friends"),r.getLong("epoch"),
                     r.getBoolean(first?"lo_block":"hi_block"),r.getBoolean(first?"hi_block":"lo_block"),
                     r.getLong(first?"lo_version":"hi_version"),(UUID)r.getObject("conversation_id"),
                     (UUID)r.getObject("id"),r.getString("sender")),lo,hi);
            String value=switch(kind) {
                case "apply" -> apply(actor,key,lo,hi,s);
                case "decide" -> decide(actor,lo,hi,request,cmd.action(),s);
                case "delete" -> {
                    if(!s.friends || !Long.toString(s.epoch).equals(cmd.friendEpoch())) throw conflict();
                    db.update("update relationships set friends=false,revision=revision+1 where lo=? and hi=?",lo,hi);
                    yield "DELETED";
                }
                case "block","unblock" -> {
                    boolean on=kind.equals("block");
                    if(!Long.toString(s.version).equals(cmd.blockVersion()) || s.mine==on) throw conflict();
                    String side=first?"lo":"hi";
                    db.update("""
                        update relationships set friends=false,revision=revision+1,
                        %1$s_block=?,%1$s_version=%1$s_version+1 where lo=? and hi=?
                        """.formatted(side),on,lo,hi);
                    if(s.pending!=null) finish(s.pending,"BLOCKED");
                    yield on?"BLOCKED":"UNBLOCKED";
                }
                default -> throw denied();
            };
            if(s.friends && (kind.equals("delete") || kind.equals("block")))
                im.qianyan.reading.ReceiptPreferences.resetPair(db,s.room);
            db.update("insert into social_operations values(?,?,?,?)",actor,cmd.operationId(),fingerprint,value);
            return new Outcome(value,s.friends && (kind.equals("delete")||kind.equals("block"))?s.room:null);
        });
        if(result.closed!=null) sockets.invalidate(result.closed);
        org.slf4j.LoggerFactory.getLogger(Contacts.class).info("operation={} kind={} committed",cmd.operationId(),kind);
        return result.result;
    }

    private String apply(String actor,String key,String lo,String hi,State s) {
        if(s.mine || s.theirs) throw denied();
        if(s.friends) throw conflict();
        if(s.pending!=null) return s.pending.toString();
        long remaining=db.queryForObject("""
            select coalesce(ceil(extract(epoch from max(decided_at)+interval '24 hours'-clock_timestamp())),0)
            from friend_requests where lo=? and hi=? and sender=? and status='REJECTED'
            """,Long.class,lo,hi,actor);
        if(remaining>0) throw new AttemptWindow.Limited(remaining);
        limits.check("apply",key,60,5);
        UUID id=UUID.randomUUID();
        db.update("insert into friend_requests(id,lo,hi,sender,status) values(?,?,?,?,'PENDING')",id,lo,hi,actor);
        db.update("update relationships set revision=revision+1 where lo=? and hi=?",lo,hi);
        limits.add("apply",key);
        return id.toString();
    }

    private String decide(String actor,String lo,String hi,UUID id,String action,State s) {
        if(!id.equals(s.pending)) throw conflict();
        boolean accept="accept".equals(action),withdraw="withdraw".equals(action);
        if((!accept&&!withdraw&&!"reject".equals(action)) || withdraw!=actor.equals(s.sender)) throw denied();
        String status=accept?"ACCEPTED":withdraw?"WITHDRAWN":"REJECTED";
        finish(id,status);
        db.update("update relationships set revision=revision+1,friends=?,epoch=epoch+? where lo=? and hi=?",accept,accept?1:0,lo,hi);
        if(!accept) return status;
        var result=DirectConversations.ensure(db,lo,hi);
        im.qianyan.reading.ReadingState.initialize(db,result.room(),result.created());
        return result.room().toString();
    }
    private void finish(UUID id,String value) {
        db.update("update friend_requests set status=?,decided_at=clock_timestamp() where id=?",value,id);
    }
}
