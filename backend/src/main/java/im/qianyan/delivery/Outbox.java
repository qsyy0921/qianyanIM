package im.qianyan.delivery;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.dao.DataAccessException;

@Component
public class Outbox {
    private static final Logger LOG=LoggerFactory.getLogger(Outbox.class);
    private final JdbcTemplate db;
    private final Subscriptions sockets;

    public Outbox(JdbcTemplate db, Subscriptions sockets) {
        this.db=db;
        this.sockets=sockets;
    }

    public record Event(UUID id, UUID client, UUID room, long seq, UUID lease, int attempts,long epoch) {}

    public java.util.List<Event> claim() {
        return db.query("""
            with pending as (
              select message_id from outbox where sent_at is null and not quarantined and available_at<=now()
              order by available_at limit 32 for update skip locked
            )
            update outbox o set lease_id=gen_random_uuid(),attempts=attempts+1,available_at=now()+interval '15 seconds'
            from pending p join messages m on m.id=p.message_id
            where o.message_id=p.message_id
            returning o.message_id,m.client_id,m.conversation_id,m.seq,o.lease_id,o.attempts,m.friend_epoch
            """,(rs,i) -> new Event(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                rs.getObject(3,UUID.class),rs.getLong(4),rs.getObject(5,UUID.class),rs.getInt(6),rs.getLong(7)));
    }

    @Scheduled(fixedDelayString="${im.poll-ms:200}")
    public void poll() {
        try {
            for (var event : claim()) deliver(event);
        } catch (DataAccessException e) {
            LOG.warn("outbox storage unavailable");
        }
    }

    public void deliver(Event event) {
        try {
            sockets.notifyRoom(event.room(),event.seq(),event.epoch());
            db.update("update outbox set sent_at=now(),lease_id=null where message_id=? and lease_id=?",
                    event.id(),event.lease());
            LOG.info("notified send={} seq={}",event.client(),event.seq());
        } catch (RuntimeException ex) {
            db.update("""
                update outbox set lease_id=null,quarantined=(attempts>=6),
                  available_at=now()+make_interval(secs=>power(2,least(attempts,6)))
                where message_id=? and lease_id=?
                """,event.id(),event.lease());
            if (event.attempts()>=6) LOG.error("delivery quarantined id={}",event.id());
        }
    }
}
