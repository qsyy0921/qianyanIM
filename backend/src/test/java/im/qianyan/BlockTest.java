package im.qianyan;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BlockTest extends SocialFixture {
    @Test void bothDirectionsPreventStaleWritesButPreserveReceipt() {
        UUID k1=UUID.randomUUID(),k2=UUID.randomUUID();
        var first=commits.submit(user,room,k1,"one");
        call(user,"block",null,null);
        call(other,"block",null,null);
        assertEquals(first.message(),commits.verify(user,room,k1,"one"));
        fails(403,()->commits.submit(user,room,k2,"two"));
        fails(409,()->commits.submit(user,room,k1,"conflict"));
        var cmd=input(null,null,"1");
        contacts.change(user,"unblock",peer,null,cmd);
        fails(403,()->call(other,"apply",null,null));
        contacts.change(other,"unblock","alice",null,cmd);
        var id=UUID.fromString(call(other,"apply",null,null));
        call(user,"decide","accept",id);
        contacts.change(user,"unblock",peer,null,cmd);
        fails(409,()->contacts.change(user,"block",peer,null,cmd));
        assertFalse(commits.submit(user,room,k1,"one").created());
        fails(409,()->commits.submit(user,room,k2,"two"));
        assertEquals(2,commits.submit(user,room,UUID.randomUUID(),"new","2").message().seq());
        assertEquals(2,db.queryForObject("select count(*) from messages m join outbox o on m.id=o.message_id where conversation_id=?",Integer.class,room));
    }
}
