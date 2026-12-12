package im.qianyan;

import im.qianyan.groups.*;
import im.qianyan.groups.GroupService.Command;
import im.qianyan.identity.Access.Principal;
import im.qianyan.delivery.Subscriptions;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class GroupServiceTest extends GroupFixture {
    @Test void creationAndConsent() {
        var op=UUID.randomUUID();
        var create=new Command(op,"create",null," 读书 ",null,null,null);
        var g=groups.change(user,create);
        assertEquals(g,groups.change(user,create));
        fails(409,()->groups.change(user,new Command(op,"create",null,"另一个",null,null,null)));
        fails(422,()->groups.change(user,new Command(UUID.randomUUID(),"create",null," ",null,null,null)));
        fails(403,()->invite(g,"missing"));
        fails(403,()->act(user,g,"leave",null,null,"1"));
        var pending=invite(g,peer);
        assertEquals(1,count(g));
        fails(403,()->accept(g,user,pending));
        act(other,g,"reject",null,pending,null);
        fails(409,()->accept(g,other,pending));
        var second=invite(g,peer);
        accept(g,other,second);
        accept(g,other,second);
        assertEquals(2,count(g));
        var rename=new Command(UUID.randomUUID(),"rename",g,"新名称",null,null,null);
        fails(403,()->groups.change(other,rename));
        groups.change(user,rename);
        assertEquals("新名称",db.queryForObject("select name from chat_groups where conversation_id=?",String.class,g));
        fails(403,()->act(other,g,"dissolve",null,null,null));
        act(user,g,"dissolve",null,null,null);
        assertEquals(0,count(g));
        fails(403,()->invite(g,peer));
    }

    @Test void cannotReviveAnInvitationAfterBlocking() {
        var g=create();
        var pending=invite(g,peer);
        call(user,"block",null,null);
        fails(403,()->accept(g,other,pending));
        contacts.change(user,"unblock",peer,null,input(null,"1","1"));
        UUID request=UUID.fromString(call(user,"apply",null,null));
        call(other,"decide","accept",request);
        fails(409,()->accept(g,other,pending));
        accept(g,other,invite(g,peer));
        assertEquals(2,count(g));
    }

    @Test void concurrentLastSeat() throws Exception {
        var g=create();
        String key="z"+UUID.randomUUID().toString().replace("-","").substring(0,12);
        var third=new Principal(key,UUID.randomUUID().toString());
        transaction.executeWithoutResult(tx->{
            db.update("insert into accounts values(?,?,'disabled')",key,key);
            db.update("insert into relationships(lo,hi,friends,epoch) values('alice',?,true,1)",key);
            db.update("insert into sessions(token_hash,account_id,expires_at) values(?,?,now()+interval '10 minutes')",third.hash(),key);
            for(int i=1;i<=18;i++){
                db.update("insert into accounts values(?,?,'disabled')",key+i,key+i);
                db.update("insert into participants values(?,?)",g,key+i);
                db.update("insert into group_members(conversation_id,account_id) values(?,?)",g,key+i);
            }
        });
        var barrier=new CyclicBarrier(2);
        var invitations=Map.of(other,invite(g,peer),third,invite(g,key));
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var accepted=new ArrayList<Future<Boolean>>();
            invitations.forEach((actor,id)->accepted.add(pool.submit(()->{
                barrier.await();
                try { accept(g,actor,id); return true; }
                catch(org.springframework.web.server.ResponseStatusException e) {
                    assertEquals(409,e.getStatusCode().value()); return false;
                }
            })));
            assertNotEquals(accepted.get(0).get(),accepted.get(1).get());
        }
        assertEquals(20,count(g));
    }
}
