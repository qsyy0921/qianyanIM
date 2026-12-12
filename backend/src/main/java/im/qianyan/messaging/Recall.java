package im.qianyan.messaging;

import im.qianyan.identity.Access;
import im.qianyan.personal.PersonalService;
import im.qianyan.social.DirectPolicy;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class Recall {
    private final JdbcTemplate db;
    private final Access access;
    private final TransactionTemplate transaction;

    public Recall(JdbcTemplate db,Access access,TransactionTemplate transaction) {
        this.db=db;
        this.access=access;
        this.transaction=transaction;
    }

    public void retract(Access.Principal user,UUID room,UUID message,long generation) {
        transaction.executeWithoutResult(tx->{
            long floor=PersonalService.authorize(db,access,user,room,generation,true);
            var result=db.queryForList("""
                select recalled_at is not null from messages
                where id=? and conversation_id=? and sender_id=? and seq>?
                """,Boolean.class,message,room,user.account(),floor);
            if(result.isEmpty()) throw DirectPolicy.denied();
            if(result.getFirst()) return;
            if(db.update("""
                update messages set recalled_at=clock_timestamp()
                where id=? and recalled_at is null and created_at>=clock_timestamp()-interval '120 seconds'
                """,message)!=1) throw new ResponseStatusException(HttpStatus.CONFLICT,"RECALL_EXPIRED");
            db.update("update conversations set content_revision=content_revision+1 where id=?",room);
        });
    }
}
