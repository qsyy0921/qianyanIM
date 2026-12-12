package im.qianyan;

import im.qianyan.delivery.Outbox;
import im.qianyan.delivery.Subscriptions;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DeliveryTest extends DbFixture {
    @Test void expiredLeaseIsReclaimedAndStaleWorkerCannotAck() {
        var outbox=new Outbox(db,new Subscriptions(access,new SimpleMeterRegistry()));
        db.update("update outbox set sent_at=now() where sent_at is null");
        UUID id=commits.submit(user,room,UUID.randomUUID(),"lease").message().messageId();
        var first=outbox.claim().getFirst();
        assertTrue(outbox.claim().isEmpty());
        db.update("update outbox set available_at=now() where message_id=?",id);
        var retry=outbox.claim().getFirst();
        assertNotEquals(first.lease(),retry.lease());
        outbox.deliver(first);
        assertNull(db.queryForObject("select sent_at from outbox where message_id=?",String.class,id));
        outbox.deliver(retry);
        assertNotNull(db.queryForObject("select sent_at from outbox where message_id=?",String.class,id));
    }
}
