package im.qianyan;

import java.util.*;
import im.qianyan.reading.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReceiptPreferenceTest extends SocialFixture {
    @Test void versionsAndBoundariesAreIndependent() {
        var p=new ReceiptPreferences(db,access,transaction);
        assertEquals(new ReceiptPreferences.Preference(true,"1"),p.set(user,room,true,0,1));
        commits.submit(other,room,UUID.randomUUID(),"1");
        assertEquals("2",p.set(user,room,true,1,1).version());
        assertEquals(0,boundary());
        fails(409,()->p.set(user,room,false,1,1));
        p.set(user,room,false,2,1);
        p.set(user,room,true,3,1);
        assertEquals(1,boundary());
        call(user,"delete",null,null);
        fails(403,()->p.set(user,room,true,5,1));
        var id=UUID.fromString(call(other,"apply",null,null));
        call(user,"decide","accept",id);
        fails(409,()->p.set(user,room,true,5,1));
        assertEquals("6",p.set(user,room,false,5,2).version());
        fails(409,()->p.set(user,room,true,5,2));
    }
    private int boundary() {
        return db.queryForObject("select share_after_seq from participant_read_state where conversation_id=? and account_id='alice'",Integer.class,room);
    }
}
