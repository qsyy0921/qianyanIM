package im.qianyan.groups;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import static im.qianyan.social.DirectPolicy.denied;

public final class GroupPolicy {
    private GroupPolicy() {}

    /** The caller holds a session lock in the current transaction. */
    public static long lock(JdbcTemplate db,UUID room,String account,long generation,boolean write) {
        if(generation<=0) throw denied();
        db.queryForList("select im.room_fence(?,?)",room,write);
        return check(db,room,account,generation);
    }

    public static long check(JdbcTemplate db,UUID room,String account,long generation) {
        return db.queryForList("""
            select joined_after from group_members join chat_groups using(conversation_id)
            where conversation_id=? and account_id=? and active and generation=? and not dissolved
            """,Long.class,room,account,generation).stream().findFirst().orElseThrow(
                im.qianyan.social.DirectPolicy::denied);
    }
}
