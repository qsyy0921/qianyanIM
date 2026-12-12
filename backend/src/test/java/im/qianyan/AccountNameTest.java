package im.qianyan;

import im.qianyan.identity.AccountName;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class AccountNameTest {
    @Test void identity() {
        assertEquals("alice",AccountName.register("  ALIce "));
        assertEquals("bob",AccountName.lookup("BOB"));
        assertEquals("a".repeat(24),AccountName.register("a".repeat(24)));
        for (String s:new String[]{"abcd","1user","a".repeat(25),"中文abb","Kitty"})
            assertThrows(RuntimeException.class,()->AccountName.register(s));
        assertEquals("夏",AccountName.nickname(" 夏 "));
        assertEquals(24,AccountName.nickname("夏".repeat(24)).length());
        for(String s:new String[]{" ", "a\nb", "夏".repeat(25)})
            assertThrows(RuntimeException.class,()->AccountName.nickname(s));
    }
}
