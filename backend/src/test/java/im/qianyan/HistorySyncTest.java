package im.qianyan;

import im.qianyan.sync.History;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HistorySyncTest extends DbFixture {
    @Test void fixedSnapshotAndCatchUp() {
        History history=new History(db,access);
        for(String body:new String[]{"A","B","C"}) commits.submit(user,room,UUID.randomUUID(),body);
        var first=history.read(user,room,0,null,2);
        assertTrue(first.hasMore());
        commits.submit(user,room,UUID.randomUUID(),"D");
        var page=history.read(user,room,first.nextCursor(),first.highWatermark(),2);
        assertEquals("C",page.items().getFirst().text());
        assertFalse(page.hasMore());
        assertEquals("D",history.read(user,room,page.nextCursor(),null,2).items().getFirst().text());
    }
}
