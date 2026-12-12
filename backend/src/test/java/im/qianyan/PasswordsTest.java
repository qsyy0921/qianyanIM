package im.qianyan;

import im.qianyan.identity.Passwords;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class PasswordsTest {
    @Test void exactBytes() {
        var p=new Passwords();
        String raw="你".repeat(24);
        String hashed=p.encode(raw);
        assertTrue(p.matches(raw,hashed));
        assertNotEquals(hashed,p.encode(raw));
        assertFalse(p.matches(raw,"unknown"));
        for(String s:new String[]{raw+"a","a".repeat(14)," ".repeat(18)})
            assertThrows(RuntimeException.class,()->p.encode(s));
        var spaced=p.encode(" xxxxxxxxxxxxx ");
        assertFalse(p.matches("xxxxxxxxxxxxx",spaced));
    }
}
