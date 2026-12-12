package im.qianyan;

import java.util.*;
import im.qianyan.reading.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorkspaceQueryTest extends SocialFixture {
    @Test void deterministicTiesAndIndexedRangeCost() {
        var w=new WorkspaceQuery(db);
        var viewer=sessions.view(user);
        var msg=commits.submit(other,room,UUID.randomUUID(),"test").message();
        var another=UUID.randomUUID();
        var account=peer+"z";
        transaction.executeWithoutResult(tx->{
            db.update("insert into accounts values(?,?,'disabled')",account,account);
            db.update("insert into relationships(lo,hi,friends,epoch) values('alice',?,true,1)",account);
            var result=im.qianyan.messaging.DirectConversations.ensure(db,"alice",account);
            var second=result.room();
            ReadingState.initialize(db,second,result.created());
            db.update("""
                insert into messages(id,conversation_id,sender_id,client_id,seq,body,created_at)
                select ?,?,?,?,1,'sample',created_at from messages where id=?
                """,another,second,account,UUID.randomUUID(),msg.messageId());
            db.update("update conversations set last_seq=1 where id=?",second);
            var targets=Set.of(room,second);
            var tied=w.load(viewer,null).rooms().stream().filter(r->targets.contains(r.id())).toList();
            assertEquals(List.of(room,second),tied.stream().map(WorkspaceQuery.Room::id).toList());
            db.update("update messages set created_at=created_at+interval '1 microsecond' where id=?",another);
            assertEquals(second,w.load(viewer,null).rooms().stream().filter(r->targets.contains(r.id())).findFirst().orElseThrow().id());
            String sql=(String)org.springframework.test.util.ReflectionTestUtils.getField(WorkspaceQuery.class,"SNAPSHOT");
            for(int volume:List.of(1,100)) {
                if(volume>1) {
                    db.update("""
                        insert into messages(id,conversation_id,sender_id,client_id,seq,body)
                        select gen_random_uuid(),?,?,gen_random_uuid(),n,repeat('a',64) from generate_series(2,100) n
                        """,room,peer);
                    db.update("update conversations set last_seq=100 where id=?",room);
                }
                var stats=db.queryForList("explain (analyze,buffers) "+sql,String.class,
                    "alice","alice","alice","alice","alice","alice","alice",room);
                System.out.println("workspace sample incoming="+volume+" rooms="+w.load(viewer,room).rooms().size());
                stats.stream().filter(line->line.contains("Execution Time") || line.contains("Scan") || line.contains("Aggregate"))
                    .forEach(System.out::println);
                assertEquals(Integer.toString(volume),unread(user).unread());
            }
            tx.setRollbackOnly();
        });
    }

    @Test void sameSnapshotSummaryAndCounts() {
        var w=new WorkspaceQuery(db);
        var message=commits.submit(user,room,UUID.randomUUID(),"a\n  b"+"🌸".repeat(90)).message();
        var snapshot=w.load(sessions.view(other),null);
        var first=snapshot.rooms().getFirst();
        assertEquals(room,first.id());
        assertEquals("1",snapshot.totalUnread());
        assertEquals("1",first.firstUnreadSeq());
        assertFalse(first.latest().mine());
        assertEquals(message.messageId(),first.latest().messageId());
        assertEquals("a b"+"🌸".repeat(77)+"…",first.latest().preview());
        assertNull(first.acknowledged());
        assertEquals(new ReceiptPreferences.Preference(false,"0"),first.myReceipt());
        fails(403,()->w.load(sessions.view(other),UUID.randomUUID()));
        call(user,"block",null,null);
        assertFalse(w.load(sessions.view(other),room).rooms().getFirst().writable());
    }
}
