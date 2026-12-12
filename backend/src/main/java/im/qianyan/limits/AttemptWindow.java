package im.qianyan.limits;

import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AttemptWindow {
    private final JdbcTemplate db;
    public AttemptWindow(JdbcTemplate db) {this.db=db;}

    public static class Limited extends ResponseStatusException {
        public final long seconds;
        public Limited(long seconds) {
            super(HttpStatus.TOO_MANY_REQUESTS,"LIMITED");
            this.seconds=Math.max(1,seconds);
        }
    }

    public void lock(String scope,String key) {
        db.update("""
            insert into limit_subjects(scope,subject) values(?,?)
            on conflict(scope,subject) do update set touched=clock_timestamp()
            """,scope,key);
    }
    public void check(String scope,String key,int seconds,int limit) {
        Long wait=db.queryForObject("""
            select case when count(*)>=? then ceil(extract(epoch from
              min(occurred)+make_interval(secs=>?)-statement_timestamp())) else 0 end
            from limit_events where scope=? and subject=?
              and occurred>statement_timestamp()-make_interval(secs=>?)
            """,Long.class,limit,seconds,scope,key,seconds);
        if(wait>0) throw new Limited(wait);
    }
    public void add(String scope,String key) {
        db.update("insert into limit_events(scope,subject) values(?,?)",scope,key);
    }
    public void clear(String scope,String key) {
        db.update("delete from limit_events where scope=? and subject=?",scope,key);
    }
    @Transactional
    public void register(String key) {
        lock("registration",key);
        check("registration",key,600,5);
        add("registration",key);
    }
    @Scheduled(fixedDelay=60000)
    public void sweep() {
        db.update("""
            delete from limit_subjects where (scope,subject) in
             (select scope,subject from limit_subjects where touched<now()-interval '20 minutes'
              limit 200 for update skip locked) and touched<now()-interval '20 minutes'
            """);
        db.update("delete from limit_events where occurred<now()-interval '20 minutes'");
        db.update("delete from sessions where expires_at<=now()-interval '1 day'");
    }
}
