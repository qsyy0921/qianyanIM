package im.qianyan;

import im.qianyan.identity.Access;
import im.qianyan.messaging.CommitService;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@EnabledIfEnvironmentVariable(named="QY_TEST_URL",matches=".+/qianyanim_test006[?].*")
abstract class DbFixture {
    final DataSource source = new DriverManagerDataSource(System.getenv("QY_TEST_URL"),"im_app",System.getenv("QY_TEST_PASSWORD"));
    final JdbcTemplate db = new JdbcTemplate(source);
    final UUID room = UUID.randomUUID();
    final Access access = new Access(db,new im.qianyan.identity.IdentityChecks(db,org.mockito.Mockito.mock(PeerHttp.class)));
    final Access.Principal user = new Access.Principal("alice", UUID.randomUUID().toString());
    final TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
    final CommitService commits = new CommitService(db,transaction,access);

    final String peer="z"+UUID.randomUUID().toString().replace("-","").substring(0,16);
    static void requireTestDatabase(String name) {
        if (!"qianyanim_test006".equals(name)) {
            throw new IllegalStateException("Expected the isolated integration database");
        }
    }

    @BeforeEach
    void prepare() {
        requireTestDatabase(db.queryForObject("select current_database()",String.class));
        db.update("insert into accounts values(?,?,'disabled')",peer,peer);
        db.update("insert into relationships(lo,hi,friends,epoch) values('alice',?,true,1)",peer);
        db.update("insert into conversations(id) values (?)",room);
        db.update("insert into participants values (?, 'alice'),(?,?)",room,room,peer);
        db.update("insert into direct_pairs values('alice',?,?)",peer,room);

        db.update("insert into sessions(token_hash,account_id,expires_at) values (?, 'alice', now()+interval '10 minutes')",user.hash());
    }
}
