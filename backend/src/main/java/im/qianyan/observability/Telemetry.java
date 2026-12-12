package im.qianyan.observability;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.*;
import im.qianyan.identity.Access;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
public class Telemetry {
    private static final Logger LOG = LoggerFactory.getLogger(Telemetry.class);
    private final MeterRegistry registry;

    public Telemetry(MeterRegistry registry, JdbcTemplate db) {
        this.registry=registry;
        registry.gauge("im.lock.waiting",db,d -> d.queryForObject(
                "select count(*) from pg_stat_activity where datname=current_database() and wait_event_type='Lock'",Long.class));
        registry.gauge("im.stored.messages",db,
                d -> d.queryForObject("select count(*) from messages", Long.class));
        registry.gauge("im.pending.age.seconds",db,d -> d.queryForObject("""
             select coalesce(extract(epoch from now()-min(created_at)),0)
             from outbox where sent_at is null
             """,Double.class));
    }

    public void event(UUID client, UUID attempt, String outcome) {
        registry.counter("im.attempts","outcome",outcome).increment();
        LOG.info("send={} attempt={} result={}",client,attempt,outcome);
    }

    @RestController
    public static class BrowserMetrics {
        private final MeterRegistry metrics;
        private final Access access;

        public BrowserMetrics(MeterRegistry metrics,Access access) {
            this.metrics=metrics;
            this.access=access;
        }

        public record Sample(String phase,long millis,UUID clientId) {}

        @PostMapping("/api/v2/timing")
        public void timing(@RequestBody Sample sample, HttpServletRequest request) {
            access.require(request);
            if (sample.millis()<0 || sample.millis()>86400000) return;
            if ("confirmation".equals(sample.phase()) || "recovery".equals(sample.phase()) || "cleanup".equals(sample.phase()) || "workspace".equals(sample.phase())) {
                metrics.timer("im.browser."+sample.phase()).record(sample.millis(),TimeUnit.MILLISECONDS);
                LOG.info("browser={} send={} ms={}",sample.phase(),sample.clientId(),sample.millis());
            }
        }
    }
}
