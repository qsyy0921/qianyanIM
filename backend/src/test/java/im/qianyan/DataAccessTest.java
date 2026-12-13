package im.qianyan;

import com.baomidou.mybatisplus.annotation.*;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.sql.Connection;
import java.util.*;
import org.apache.ibatis.annotations.*;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import static org.junit.jupiter.api.Assertions.*;

/** Paired, serial database-adapter experiment, excluding HTTP, authorization and pool acquisition. */
class DataAccessTest extends DbFixture {
    @TableName("accounts")
    public static class Profile {
        @TableId public String id;
        public String displayName;
    }

    interface Ops {
        String rename(String account,String name);
        long submit(String room,String client,String id,String body);
    }

    interface Mapper extends BaseMapper<Profile>,Ops {
        default String rename(String account,String name) {
            Profile p=new Profile();
            p.id=account;
            p.displayName=name;
            assertEquals(1,updateById(p));
            return selectById(account).displayName;
        }

        @Select("select last_seq from conversations where id=#{r}::uuid for update")
        long lock(String r);
        @Select("select seq,body,conversation_id::text as room from messages where sender_id='alice' and client_id=#{c}::uuid")
        Map<String,Object> find(String c);
        @Select(value="update conversations set last_seq=last_seq+1 where id=#{r}::uuid returning last_seq",affectData=true)
        @Options(flushCache=Options.FlushCachePolicy.TRUE,useCache=false)
        long next(String r);
        @Insert("insert into messages(id,conversation_id,sender_id,client_id,seq,body,friend_epoch) values(#{id}::uuid,#{r}::uuid,'alice',#{c}::uuid,#{s},#{text},1)")
        void save(@Param("id") String id,@Param("r") String r,@Param("c") String c,@Param("s") long s,@Param("text") String text);
        @Insert("insert into outbox(message_id) values(#{id}::uuid)")
        void event(String id);

        default long submit(String r,String c,String id,String text) {
            lock(r);
            var previous=find(c);
            if(previous!=null) return replay(previous,r,text);
            long seq=next(r);
            save(id,r,c,seq,text);
            event(id);
            return seq;
        }
    }
    static long replay(Map<String,Object> previous,String r,String text) {
        if(!r.equals(previous.get("room")) || !text.equals(previous.get("body")))
            throw new IllegalArgumentException("conflict");
        return ((Number)previous.get("seq")).longValue();
    }

    record Spring(JdbcTemplate sql) implements Ops {
        public String rename(String account,String name) {
            assertEquals(1,sql.update("update accounts set display_name=? where id=?",name,account));
            return sql.queryForObject("select id,display_name from accounts where id=?", (rs,i)->rs.getString(2),account);
        }
        public long submit(String r,String c,String id,String text) {
            sql.queryForObject("select last_seq from conversations where id=?::uuid for update",Long.class,r);
            var previous=sql.queryForList("select seq,body,conversation_id::text as room from messages where sender_id='alice' and client_id=?::uuid",c);
            if(!previous.isEmpty()) return replay(previous.getFirst(),r,text);
            long seq=sql.queryForObject("update conversations set last_seq=last_seq+1 where id=?::uuid returning last_seq",Long.class,r);
            sql.update("insert into messages(id,conversation_id,sender_id,client_id,seq,body,friend_epoch) values(?::uuid,?::uuid,'alice',?::uuid,?,?,1)",id,r,c,seq,text);
            sql.update("insert into outbox(message_id) values(?::uuid)",id);
            return seq;
        }
    }

    @Test void equivalent() throws Exception {
        try(Connection connection=source.getConnection()) {
            connection.setAutoCommit(false);
            var ds=new SingleConnectionDataSource(connection,true);
            var cfg=new MybatisConfiguration();
            cfg.setEnvironment(new Environment("test",new JdbcTransactionFactory(),ds));
            cfg.setMapUnderscoreToCamelCase(true);
            cfg.setLocalCacheScope(org.apache.ibatis.session.LocalCacheScope.STATEMENT);
            cfg.addMapper(Mapper.class);
            var factory=new MybatisSqlSessionFactoryBuilder().build(cfg);
            var jdbc=new JdbcTemplate(ds);
            try(var session=factory.openSession(connection)) {
                Ops[] adapters={new Spring(jdbc),session.getMapper(Mapper.class)};
                long seq=0;
                var times=new TreeMap<String,List<Long>>();
                for(int i=-5;i<35;i++) for(int order=0;order<2;order++) {
                    int index=(i+order)&1;
                    var ops=adapters[index];
                    String key=index==0?"JDBC":"MP";
                    String name="trial"+i+"-"+index;
                    String r=room.toString(),c=UUID.randomUUID().toString(),m=UUID.randomUUID().toString();
                    long start=System.nanoTime();
                    assertEquals(name,ops.rename(peer,name));
                    connection.commit();
                    sample(times,key+"-profile",i,start);
                    if(i==-5) {
                        assertEquals(seq+1,ops.submit(r,c,m,name));
                        connection.rollback();
                        assertEquals(seq,jdbc.queryForObject("select last_seq from conversations where id=?",Long.class,room));
                        assertEquals(0,jdbc.queryForObject("select count(*) from outbox where message_id=?::uuid",Integer.class,m));
                        connection.commit();
                    }
                    start=System.nanoTime();
                    assertEquals(++seq,ops.submit(r,c,m,name));
                    connection.commit();
                    sample(times,key+"-message",i,start);
                    assertEquals(seq,ops.submit(r,c,m,name));
                    connection.commit();
                    assertThrows(IllegalArgumentException.class,()->ops.submit(r,c,m,"changed"));
                    connection.rollback();
                }
                assertEquals(seq,jdbc.queryForObject("select count(*) from messages join outbox on messages.id=message_id where conversation_id=?",Long.class,room));
                for(String q:List.of("select id,display_name from accounts where id='"+peer+"'",
                    "select seq,body,conversation_id::text from messages where sender_id='alice' and client_id='"+UUID.randomUUID()+"'",
                    "update conversations set last_seq=last_seq+1 where id='"+room+"' returning last_seq"))
                    System.out.println("006 plan "+jdbc.queryForList("explain "+q,String.class).getFirst());
                times.forEach((k,v)->{
                    Collections.sort(v);
                    System.out.printf("006 %s n=%d p50=%d p95=%d us%n",k,v.size(),v.get(17),v.get(33));
                });
            }
        }
    }

    private void sample(Map<String,List<Long>> times,String key,int i,long start) {
        if(i>=0) times.computeIfAbsent(key,k->new ArrayList<>()).add((System.nanoTime()-start)/1000);
    }
}
