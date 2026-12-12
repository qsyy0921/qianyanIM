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

abstract class GroupFixture extends SocialFixture {
    final GroupService groups=new GroupService(db,access,transaction,mock(Subscriptions.class));
    UUID create() {
        return groups.change(user,new Command(UUID.randomUUID(),"create",null,"读书",null,null,null));
    }
    UUID act(Principal actor,UUID id,String action,String target,UUID invitation,String version) {
        return groups.change(actor,new Command(UUID.randomUUID(),action,id,null,target,invitation,version));
    }
    UUID invite(UUID group,String name) { return act(user,group,"invite",name,null,null); }
    UUID accept(UUID group,Principal actor,UUID invitation) { return act(actor,group,"accept",null,invitation,null); }
    int count(UUID group) {
        return db.queryForObject("select count(*) from group_members where conversation_id=? and active",Integer.class,group);
    }

}
