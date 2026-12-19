package com.healthcare.config;

import io.micrometer.core.instrument.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class PlatformMetrics {
    private final JdbcTemplate jdbc;
    private final AtomicLong pending=new AtomicLong(-1), oldest=new AtomicLong(-1), pendingNotifications=new AtomicLong(-1);
    public PlatformMetrics(JdbcTemplate jdbc,MeterRegistry meters) {
        this.jdbc=jdbc;
        Gauge.builder("platform.outbox.pending",pending,AtomicLong::get).register(meters);
        Gauge.builder("platform.outbox.oldest.seconds",oldest,AtomicLong::get).register(meters);
        Gauge.builder("platform.notification.pending",pendingNotifications,AtomicLong::get).register(meters);
    }
    @Scheduled(fixedDelay=5000)
    public void update() {
        try {
            jdbc.queryForObject("""
                SELECT count(*), COALESCE(EXTRACT(EPOCH FROM clock_timestamp()-min(created_at)),0)::bigint
                FROM outbox_events WHERE published_at IS NULL
                """,(rs,n)->{pending.set(rs.getLong(1));oldest.set(rs.getLong(2));return 0;});
            pendingNotifications.set(jdbc.queryForObject("""
                SELECT count(*) FROM notification_events WHERE event_id IS NOT NULL AND status='PENDING'
                """,Long.class));
        } catch (Exception e) { pending.set(-1);oldest.set(-1);pendingNotifications.set(-1); }
    }
}
