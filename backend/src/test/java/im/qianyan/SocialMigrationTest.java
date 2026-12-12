package im.qianyan;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SocialMigrationTest extends DbFixture {
    @Test void legacyMappingIsUniqueAndRoleCannotChangePolicy() {
        assertEquals(1,db.queryForObject("select count(*) from direct_pairs where lo='alice' and hi='bob'",Integer.class));
        assertFalse(db.queryForObject("select has_table_privilege(current_user,'release_policy','update')",Boolean.class));
    }
}
