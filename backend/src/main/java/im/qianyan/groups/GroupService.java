package im.qianyan.groups;

import im.qianyan.delivery.Subscriptions;
import im.qianyan.identity.Access;
import im.qianyan.identity.AccountName;
import im.qianyan.identity.RequestBoundary;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static im.qianyan.social.DirectPolicy.denied;

@Service
public class GroupService {
    public record Command(UUID operationId,String action,UUID groupId,String name,String username,
                          UUID invitationId,String generation) {}
    private final JdbcTemplate db;
    private final Access access;
    private final TransactionTemplate tx;
    private final Subscriptions sockets;

    public GroupService(JdbcTemplate db,Access access,TransactionTemplate tx,Subscriptions sockets) {
        this.db=db;
        this.access=access;
        this.tx=tx;
        this.sockets=sockets;
    }

    private static ResponseStatusException conflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT,"STATE_CHANGED");
    }

    private static String title(String raw) {
        if(raw!=null && !raw.codePoints().anyMatch(Character::isISOControl)
                && StandardCharsets.UTF_8.newEncoder().canEncode(raw)) {
            var name=raw.replaceAll("(?U)^\\s+|\\s+$","");
            if(!name.isEmpty() && name.codePointCount(0,name.length())<=32) return name;
        }
        throw new ResponseStatusException(HttpStatus.valueOf(422),"INVALID_GROUP_NAME");
    }

    public UUID change(Access.Principal user,Command cmd) {
        if(cmd.operationId()==null || cmd.action()==null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_OPERATION");
        UUID result=tx.execute(status->{
            access.lock(user);
            var actor=user.account();
            db.queryForList("select pg_advisory_xact_lock(hashtextextended(?,0))","group:"+actor+":"+cmd.operationId());
            String fingerprint=Access.digest(Arrays.asList(cmd.action(),cmd.groupId(),cmd.name(),cmd.username(),
                cmd.invitationId(),cmd.generation()).stream().map(v->v==null?"-":Access.digest(v.toString())).toList().toString());
            var existing=db.queryForList("select fingerprint,result from group_operations where actor=? and operation_id=?",
                actor,cmd.operationId());
            if(!existing.isEmpty()) {
                if(!existing.getFirst().get("fingerprint").equals(fingerprint)) throw conflict();
                return (UUID)existing.getFirst().get("result");
            }
            UUID id="create".equals(cmd.action())?create(actor,title(cmd.name())):edit(actor,cmd);
            access.lock(user);
            db.update("insert into group_operations values(?,?,?,?)",actor,cmd.operationId(),fingerprint,id);
            return id;
        });
        if(Set.of("leave","remove","dissolve").contains(cmd.action())) sockets.invalidate(cmd.groupId());
        return result;
    }

    private UUID create(String owner,String name) {
        UUID room=UUID.randomUUID();
        db.update("insert into conversations(id) values(?)",room);
        db.update("insert into chat_groups(conversation_id,owner_id,name) values(?,?,?)",room,owner,name);
        join(room,owner);
        return room;
    }

    private UUID edit(String actor,Command cmd) {
        UUID room=cmd.groupId();
        var owner=db.queryForList("select owner_id from chat_groups where conversation_id=? and not dissolved",
            String.class,room).stream().findFirst().orElseThrow(im.qianyan.social.DirectPolicy::denied);
        boolean deciding=Set.of("accept","reject").contains(cmd.action());
        if(!deciding && !"leave".equals(cmd.action()) && !owner.equals(actor)) throw denied();
        String peer=deciding?actor:"invite".equals(cmd.action())?AccountName.lookup(cmd.username()):null;
        Long epoch=peer==null?null:friendship(owner,peer);
        // Wait for the same row as a sender, then take a fresh statement snapshot.
        db.queryForList("select id from conversations where id=? for update",room);
        if(!db.queryForObject("select not dissolved from chat_groups where conversation_id=?",Boolean.class,room))
            throw denied();
        switch(cmd.action()) {
            case "invite" -> { return invite(room,peer,epoch); }
            case "accept","reject" -> decide(room,cmd,actor,epoch);
            case "rename" -> db.update("update chat_groups set name=? where conversation_id=?",title(cmd.name()),room);
            case "dissolve" -> {
                db.update("update chat_groups set dissolved=true where conversation_id=?",room);
                db.update("update group_members set active=false where conversation_id=?",room);
                db.update("update group_invitations set status='expired' where conversation_id=? and status='pending'",room);
            }
            case "leave","remove" -> {
                String target=cmd.action().equals("leave")?actor:AccountName.lookup(cmd.username());
                if(owner.equals(target)) throw denied();
                if(db.update("""
                    update group_members set active=false
                    where conversation_id=? and account_id=? and generation=? and active
                    """,room,target,RequestBoundary.sequence(cmd.generation()))!=1) throw conflict();
            }
            default -> throw denied();
        }
        return room;
    }

    private long friendship(String owner,String peer) {
        String first=owner.compareTo(peer)<0?owner:peer;
        return db.queryForList("""
            select epoch from relationships where lo=? and hi=? and friends and not lo_block and not hi_block for share
            """,Long.class,first,first.equals(owner)?peer:owner)
            .stream().findFirst().orElseThrow(im.qianyan.social.DirectPolicy::denied);
    }

    private UUID invite(UUID room,String target,long epoch) {
        if(db.queryForObject("""
            select exists(select from group_members where conversation_id=? and account_id=? and active)
            """,Boolean.class,room,target)) throw conflict();
        db.update("""
            update group_invitations set status='expired'
            where conversation_id=? and invitee=? and status='pending' and friend_epoch<>?
            """,room,target,epoch);
        return db.queryForObject("""
            insert into group_invitations values(?,?,?,?,'pending')
            on conflict(invitee,conversation_id) where status='pending' do update set friend_epoch=excluded.friend_epoch
            returning id
            """,UUID.class,UUID.randomUUID(),room,target,epoch);
    }

    private void decide(UUID group,Command cmd,String actor,long epoch) {
        var rows=db.queryForList("""
            select friend_epoch,status from group_invitations where id=? and invitee=? and conversation_id=?
            """,cmd.invitationId(),actor,group);
        if(rows.isEmpty()) throw denied();
        var row=rows.getFirst();
        String decision=cmd.action().equals("accept")?"accepted":"rejected";
        if(!Long.valueOf(epoch).equals(row.get("friend_epoch"))) throw conflict();
        if(decision.equals(row.get("status"))) return;
        if(!"pending".equals(row.get("status"))) throw conflict();
        if(decision.equals("accepted")) join(group,actor);
        db.update("update group_invitations set status=? where id=?",decision,cmd.invitationId());
    }

    private void join(UUID group,String actor) {
        if(db.queryForObject("select count(*) from group_members where conversation_id=? and active",
                Integer.class,group)>=20) throw conflict();
        db.update("insert into participants values(?,?) on conflict do nothing",group,actor);
        int affected=db.update("""
            insert into group_members(conversation_id,account_id,joined_after)
            select id,?,last_seq from conversations where id=?
            on conflict(conversation_id,account_id) do update
            set active=true,generation=group_members.generation+1,joined_after=excluded.joined_after,read_seq=0
            where not group_members.active
            """,actor,group);
        if(affected!=1) throw conflict();
    }
}
