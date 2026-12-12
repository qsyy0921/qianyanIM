package im.qianyan.messaging;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public final class DirectConversations {
    // Caller owns the pair lock and transaction.
    public record Result(UUID room,boolean created) {}
    public static Result ensure(JdbcTemplate db,String lo,String hi) {
        var old=db.queryForList("select conversation_id from direct_pairs where lo=? and hi=?",UUID.class,lo,hi);
        if(!old.isEmpty()) return new Result(old.getFirst(),false);
        UUID id=UUID.randomUUID();
        db.update("insert into conversations(id) values(?)",id);
        db.update("insert into participants values(?,?),(?,?)",id,lo,id,hi);
        db.update("insert into direct_pairs values(?,?,?)",lo,hi,id);
        return new Result(id,true);
    }
}
