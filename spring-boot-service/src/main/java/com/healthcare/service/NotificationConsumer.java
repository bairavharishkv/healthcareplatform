package com.healthcare.service;

import com.healthcare.config.KafkaConfig;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import java.util.*;

@Component
public class NotificationConsumer {
    private final JdbcTemplate jdbc;
    private final EventArchive archive;
    private final MeterRegistry meters;

    public NotificationConsumer(JdbcTemplate jdbc, EventArchive archive, MeterRegistry meters) {
        this.jdbc=jdbc; this.archive=archive; this.meters=meters;
    }

    @KafkaListener(topics=KafkaConfig.APPOINTMENT_EVENTS_TOPIC, groupId="healthcare-notifications-v2",
                   concurrency="${platform.consumer.concurrency:3}")
    @Transactional
    public void consume(ConsumerRecord<String,String> message) {
        var event=archive.decode(message.value());
        if (!event.key().equals(message.key())) throw new IllegalArgumentException("Event key mismatch");
        // Verify trusted source and tenant binding, including type and full immutable event envelope.
        var archived=jdbc.query("""
            SELECT payload::text FROM outbox_events WHERE event_id=? AND tenant_id=? AND appointment_id=? AND event_type=?
            """,(r,n)->r.getString(1),event.eventId(),event.tenantId(),event.appointmentId(),event.eventType());
        if (archived.isEmpty() || !event.equals(archive.decode(archived.getFirst()))) {
            throw new IllegalArgumentException("Unrecognized or altered event");
        }
        int inserted=jdbc.update("""
            INSERT INTO processed_events(tenant_id,event_id) VALUES (?,?) ON CONFLICT DO NOTHING
            """,event.tenantId(),event.eventId());
        if (inserted==0) { meters.counter("platform.notification.duplicates").increment(); return; }
        int changed=jdbc.update("""
            UPDATE notification_events n SET status='PROCESSED',processed_at=clock_timestamp(),error_message=NULL
            FROM appointments a WHERE n.appointment_id=a.id AND a.tenant_id=? AND a.id=?
                AND n.event_id=? AND n.event_type=?
            """,event.tenantId(),event.appointmentId(),event.eventId(),"APPOINTMENT_"+event.eventType());
        if (changed != 1) throw new IllegalStateException("Notification record unavailable");
        meters.counter("platform.notification.processed").increment();
    }
}
