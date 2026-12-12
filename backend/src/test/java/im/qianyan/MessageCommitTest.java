package im.qianyan;

import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class MessageCommitTest extends DbFixture {
    @Test void concurrentDuplicatesCommitOnce() throws Exception {
        UUID client=UUID.randomUUID();
        try (var threads=Executors.newVirtualThreadPerTaskExecutor()) {
            var a=threads.submit(()->commits.submit(user,room,client,"好"));
            var b=threads.submit(()->commits.submit(user,room,client,"好"));
            assertNotEquals(a.get().created(),b.get().created());
            assertEquals(a.get().message(),b.get().message());
        }
        assertEquals(1,db.queryForObject("""
            select count(*) from messages m join outbox o on o.message_id=m.id where conversation_id=?
            """,Integer.class,room));
        var conflict=assertThrows(ResponseStatusException.class,()->commits.submit(user,room,client,"different"));
        assertEquals(409,conflict.getStatusCode().value());
        assertEquals(2,commits.submit(user,room,UUID.randomUUID(),"好").message().seq());
    }

    @Test void preservesUtf8AndHonorsByteLimit() {
        String text="你".repeat(5461)+"!";
        assertEquals(text,commits.submit(user,room,UUID.randomUUID(),text).message().text());
        for (String invalid : new String[]{"　 ",text+"!"}) {
            var ex=assertThrows(ResponseStatusException.class,()->commits.submit(user,room,UUID.randomUUID(),invalid));
            assertEquals(422,ex.getStatusCode().value());
        }
    }

    @Test void rollbackLeavesNoMessageOrEvent() {
        transaction.executeWithoutResult(tx->{
            commits.submit(user,room,UUID.randomUUID(),"abort");
            tx.setRollbackOnly();
        });
        assertEquals(0,db.queryForObject("select count(*) from messages where conversation_id=?",Integer.class,room));
        assertEquals(0L,db.queryForObject("select last_seq from conversations where id=?",Long.class,room));
    }
}
