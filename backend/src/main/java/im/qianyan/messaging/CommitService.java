package im.qianyan.messaging;

import im.qianyan.identity.Access;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CommitService {
    private final JdbcTemplate db;
    private final TransactionTemplate transaction;
    private final Access access;
    public record Result(Message message, boolean created) {}

    public CommitService(JdbcTemplate db, TransactionTemplate transaction, Access access) {
        this.db = db;
        this.transaction = transaction;
        this.access = access;
    }

    private Result existing(String account, UUID client, UUID room, String text,long floor) {
        var matches = db.query("select * from messages where sender_id=? and client_id=?",
            (rs,i)-> {
                if(!room.equals(rs.getObject("conversation_id",UUID.class)))
                    throw new ResponseStatusException(HttpStatus.CONFLICT,"IDENTITY_CONFLICT");
                if(rs.getLong("seq")<=floor) throw im.qianyan.social.DirectPolicy.denied();
                if(!rs.getString("body").equals(text))
                    throw new ResponseStatusException(HttpStatus.CONFLICT,"IDENTITY_CONFLICT");
                return Message.map(rs,i);
            },account,client);
        if (matches.isEmpty()) return null;
        var old = matches.getFirst();
        return new Result(old,false);
    }

    public Result submit(Access.Principal user, UUID room, UUID client, String text) {
        return submit(user,room,client,text,"1");
    }

    public Message verify(Access.Principal user, UUID room, UUID client, String text) {
        return transaction.execute(tx->{
            access.check(user,room);
            Result prior=existing(user.account(),client,room,text,im.qianyan.personal.PersonalService.floor(db,room,user.account(),0));
            if(prior==null) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"NOT_FOUND");
            return prior.message();
        });
    }

    public Result submit(Access.Principal user, UUID room, UUID client, String text,String expected) {
        return commit(user,room,client,text,expected,false);
    }

    public Result submitGroup(Access.Principal user,UUID room,UUID client,String text,String generation) {
        return commit(user,room,client,text,generation,true);
    }

    private record Grant(long epoch,long floor) {}
    private Grant authorize(Access.Principal user,UUID room,String expected,boolean group) {
        if(group) {
            access.lock(user);
            long generation=im.qianyan.identity.RequestBoundary.sequence(expected);
            long floor=im.qianyan.groups.GroupPolicy.lock(db,room,user.account(),generation,true);
            return new Grant(generation,Math.max(floor,im.qianyan.personal.PersonalService.floor(db,room,user.account(),generation)));
        }
        access.check(user,room);
        long epoch=im.qianyan.social.DirectPolicy.lock(db,room,user.account());
        db.queryForObject("select last_seq from conversations where id=? for update", Long.class,room);
        return new Grant(epoch,im.qianyan.personal.PersonalService.floor(db,room,user.account(),0));
    }

    private Result replay(Access.Principal user,UUID room,UUID client,String text,Grant grant) {
        return existing(user.account(),client,room,text,grant.floor());
    }

    private Result commit(Access.Principal user,UUID room,UUID client,String text,String expected,boolean group) {
        if (text == null || text.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c))
                || text.indexOf(0) >= 0 || !StandardCharsets.UTF_8.newEncoder().canEncode(text)
                || text.getBytes(StandardCharsets.UTF_8).length > 16384) {
            throw new ResponseStatusException(HttpStatus.valueOf(422),"INVALID_TEXT");
        }
        var statementsDone = new java.util.concurrent.atomic.AtomicBoolean();
        try {
            return transaction.execute(tx -> {
                var grant=authorize(user,room,expected,group);
                long epoch=grant.epoch();
                Result prior=replay(user,room,client,text,grant);
                if (prior != null) return prior;
                if(epoch==0) throw im.qianyan.social.DirectPolicy.denied();
                if(!Long.toString(epoch).equals(expected)) throw new ResponseStatusException(HttpStatus.CONFLICT,"STALE_EPOCH");
                access.lock(user);
                Long seq = db.queryForObject("""
                    update conversations set last_seq=last_seq+1 where id=? returning last_seq
                    """,Long.class,room);
                var saved = db.queryForObject("""
                    insert into messages(id,conversation_id,sender_id,client_id,seq,body,friend_epoch)
                    values(?,?,?,?,?,?,?) returning *
                    """,Message::map, UUID.randomUUID(),room,user.account(),client,seq,text,epoch);
                db.update("insert into outbox(message_id) values(?)",saved.messageId());
                statementsDone.set(true);
                return new Result(saved,true);
            });
        } catch (DuplicateKeyException race) {
            // A concurrent submission to another conversation can win the sender/client key.
            Result prior = transaction.execute(tx -> {
                return replay(user,room,client,text,authorize(user,room,expected,group));
            });
            if (prior != null) return prior;
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"OUTCOME_UNKNOWN");
        } catch (TransactionException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"OUTCOME_UNKNOWN");
        } catch (DataAccessException ex) {
            // JdbcTransactionManager can translate a commit error into DataAccessException too.
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    statementsDone.get() ? "OUTCOME_UNKNOWN" : "NOT_SAVED");
        }
    }
}
