package im.qianyan;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ContractTest extends DbFixture {
    @Test void interfaceCannotAuthorizeRevokedSession() {
        String query="select count(*) from im.live_session(?,?)";
        assertEquals(1,db.queryForObject(query,Integer.class,user.hash(),user.account()));
        db.update("update sessions set revoked_at=now() where token_hash=?",user.hash());
        assertEquals(0,db.queryForObject(query,Integer.class,user.hash(),user.account()));
    }
    @Test void unauthorizedPairCannotBeCreated() {
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->
            db.queryForObject("select im.ensure_pair(?,?)",UUID.class,"bob",peer));
        assertEquals(0,db.queryForObject("select count(*) from direct_pairs where lo='bob' and hi=?",Integer.class,peer));
    }
}
