package im.qianyan;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DatabaseBoundaryTest extends DbFixture {
    @Test void isolatedOnly() {
        assertEquals("qianyanim_test005",db.queryForObject("select current_database()",String.class));
        assertThrows(IllegalStateException.class,()->requireTestDatabase("qianyanim_test002"));
        assertThrows(IllegalStateException.class,()->requireTestDatabase("qianyanim"));
    }
}
