package im.qianyan;

import im.qianyan.identity.*;
import im.qianyan.social.*;
import im.qianyan.limits.*;
import im.qianyan.delivery.Subscriptions;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

abstract class SocialFixture extends DbFixture {
    final AttemptWindow limits=new AttemptWindow(db);
    final Contacts contacts=new Contacts(db,access,limits,transaction,mock(Subscriptions.class));
    final SessionService sessions=new SessionService(db,access,limits,new Passwords(),new SourceKey("0".repeat(32)),transaction);
    final String token=UUID.randomUUID().toString();
    Access.Principal other=new Access.Principal(peer,Access.digest(token));
    @BeforeEach void initOther() {
        db.update("insert into sessions(token_hash,account_id,expires_at) values(?,?,now()+interval '12 hours')",other.hash(),peer);
    }
    Contacts.Command input(String action,String epoch,String version) {
        return new Contacts.Command(UUID.randomUUID(),null,action,epoch,version);
    }
    String call(Access.Principal actor,String kind,String action,UUID request) {
        return contacts.change(actor,kind,actor==user?peer:user.account(),request,input(action,"1","0"));
    }
    im.qianyan.reading.WorkspaceQuery.Unread unread(Access.Principal viewer) {
        return db.queryForObject("""
            select incoming.* from conversations c
            join read_baselines b on b.conversation_id=c.id
            join participant_read_state mine on mine.conversation_id=c.id and mine.account_id=?
            left join personal_views v on v.conversation_id=c.id and v.account_id=mine.account_id and v.generation=0
            join (select conversation_id,account_id as username from participants) contact
                on contact.conversation_id=c.id and contact.username<>mine.account_id
            """ + im.qianyan.reading.WorkspaceQuery.INCOMING+" where c.id=?",
            (rs,n)->new im.qianyan.reading.WorkspaceQuery.Unread(rs.getString(1),rs.getString(2)),viewer.account(),room);
    }
    void fails(int code,org.junit.jupiter.api.function.Executable work) {
        assertEquals(code,assertThrows(ResponseStatusException.class,work).getStatusCode().value());
    }
}
