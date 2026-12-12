package im.qianyan.reading;

import im.qianyan.identity.Access;
import im.qianyan.social.DirectPolicy;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ReadingService {
    private final JdbcTemplate db;
    private final Access access;
    private final TransactionTemplate transaction;

    public ReadingService(JdbcTemplate db,Access access,TransactionTemplate transaction) {
        this.db=db;
        this.access=access;
        this.transaction=transaction;
    }

    public String advanceGroup(Access.Principal user,UUID room,long through,UUID messageId,long generation) {
        return transaction.execute(tx->{
            access.lock(user);
            long floor=im.qianyan.groups.GroupPolicy.lock(db,room,user.account(),generation,false);
            if(through<=Math.max(floor,im.qianyan.personal.PersonalService.floor(db,room,user.account(),generation)) || !db.queryForObject("""
                select exists(select from messages where conversation_id=? and id=? and seq=?)
                """,Boolean.class,room,messageId,through))
                throw new ResponseStatusException(HttpStatus.valueOf(422),"INVALID_READ_TARGET");
            return db.queryForObject("""
                update group_members set read_seq=greatest(read_seq,?)
                where conversation_id=? and account_id=? and active and generation=? returning read_seq::text
                """,String.class,through,room,user.account(),generation);
        });
    }

    public String advance(Access.Principal user,UUID room,long through,UUID messageId) {
        return transaction.execute(tx->{
            access.check(user,room);
            DirectPolicy.lock(db,room,user.account()); // Former friends can still read their history.
            if(through<=im.qianyan.personal.PersonalService.floor(db,room,user.account(),0) || !db.queryForObject("""
                select exists(select from messages m join conversations c on c.id=m.conversation_id
                    where m.conversation_id=? and m.seq=? and m.id=? and m.seq<=c.last_seq)
                """,Boolean.class,room,through,messageId))
                throw new ResponseStatusException(HttpStatus.valueOf(422),"INVALID_READ_TARGET");
            long prior=db.queryForObject("""
                select read_seq from participant_read_state where conversation_id=? and account_id=? for update
                """,Long.class,room,user.account());
            access.lock(user);
            if(through<=prior) return Long.toString(prior);
            return db.queryForObject("""
                update participant_read_state set read_seq=greatest(read_seq,?)
                where conversation_id=? and account_id=? returning read_seq::text
                """,String.class,through,room,user.account());
        });
    }
}
