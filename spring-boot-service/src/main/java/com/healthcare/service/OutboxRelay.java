package com.healthcare.service;

import com.healthcare.config.KafkaConfig;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
public class OutboxRelay {
    private record Pending(UUID id, String payload, int attempts) {}
    private final JdbcTemplate jdbc;
    private final KafkaTemplate<String,String> kafka;
    private final EventArchive archive;
    private final TransactionTemplate tx;
    private final MeterRegistry meters;
    @Value("${platform.outbox.batch-size:30}") private int batchSize;

    public OutboxRelay(JdbcTemplate jdbc, KafkaTemplate<String,String> kafka, EventArchive archive,
                       TransactionTemplate tx, MeterRegistry meters) {
        this.jdbc=jdbc; this.kafka=kafka; this.archive=archive; this.tx=tx; this.meters=meters;
    }
    @Scheduled(fixedDelayString = "${platform.outbox.poll-ms:250}")
    public void poll() {
        for (int i=0;i<batchSize;i++) {
            if (!Boolean.TRUE.equals(tx.execute(status -> publishOne()))) break;
        }
    }
    // Lock one row at a time across replicas; do not pass an unpublished predecessor of the same aggregate.
    boolean publishOne() {
        var rows = jdbc.query("""
            SELECT o.event_id,o.payload::text,o.attempts FROM outbox_events o
            WHERE o.published_at IS NULL AND o.next_attempt_at <= clock_timestamp()
            AND NOT EXISTS (SELECT 1 FROM outbox_events p WHERE p.tenant_id=o.tenant_id
                AND p.appointment_id=o.appointment_id AND p.sequence<o.sequence AND p.published_at IS NULL)
            ORDER BY o.sequence LIMIT 1 FOR UPDATE OF o SKIP LOCKED
            """,(rs,n)->new Pending(rs.getObject(1,UUID.class),rs.getString(2),rs.getInt(3)));
        if (rows.isEmpty()) return false;
        var row=rows.getFirst();
        try {
            var event=archive.decode(row.payload());
            kafka.send(KafkaConfig.APPOINTMENT_EVENTS_TOPIC,event.key(),row.payload()).get(12,TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); throw new IllegalStateException("Relay interrupted",e);
        } catch (Exception e) {
            long delay=Math.min(300,1L << Math.min(row.attempts(),8));
            jdbc.update("""
                UPDATE outbox_events SET attempts=attempts+1,
                next_attempt_at=clock_timestamp()+(? * interval '1 second') WHERE event_id=?
                """,delay,row.id());
            meters.counter("platform.outbox.retries").increment();
            return true;
        }
        jdbc.update("UPDATE outbox_events SET published_at=clock_timestamp() WHERE event_id=?",row.id());
        meters.counter("platform.outbox.published").increment();
        return true;
    }
}
