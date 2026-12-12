package im.qianyan;

import im.qianyan.observability.Telemetry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TelemetryTest extends DbFixture {
    @Test void replayDoesNotInflateStoredGauge() {
        var registry=new SimpleMeterRegistry();
        var telemetry=new Telemetry(registry,db);
        var stored=registry.get("im.stored.messages").gauge();
        double before=stored.value();
        var client=UUID.randomUUID();
        for (int i=0;i<2;i++) {
            var result=commits.submit(user,room,client,"unique");
            telemetry.event(client,UUID.randomUUID(),result.created()?"stored":"replayed");
        }
        assertEquals(before+1,stored.value());
        assertEquals(1,registry.get("im.attempts").tag("outcome","replayed").counter().count());
    }
}
