package com.healthcare.controller;

import com.healthcare.entity.User;
import com.healthcare.service.EventArchive;
import com.healthcare.config.KafkaConfig;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/admin/events")
@PreAuthorize("hasRole('ADMIN')")
public class EventOperationsController {
    private final EventArchive archive;
    private final KafkaTemplate<String,String> kafka;
    private final JdbcTemplate jdbc;
    private final MeterRegistry meters;
    public EventOperationsController(EventArchive archive,KafkaTemplate<String,String> kafka,JdbcTemplate jdbc,MeterRegistry meters) {
        this.archive=archive; this.kafka=kafka; this.jdbc=jdbc; this.meters=meters;
    }
    @GetMapping
    public List<Map<String,Object>> events(@AuthenticationPrincipal User user) {
        return archive.list(user.getTenantId());
    }
    @PostMapping("/{id}/replay")
    public ResponseEntity<Map<String,Object>> replay(@AuthenticationPrincipal User user,@PathVariable UUID id) {
        String payload=archive.publishedPayload(user.getTenantId(),id);
        var event=archive.decode(payload);
        // Audit intent before publish; identical event ID means retries and replays never duplicate the projection.
        jdbc.update("INSERT INTO replay_audit(tenant_id,event_id,requested_by) VALUES(?,?,?)",user.getTenantId(),id,user.getId());
        try { kafka.send(KafkaConfig.APPOINTMENT_EVENTS_TOPIC,event.key(),payload).get(12,TimeUnit.SECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return ResponseEntity.status(503).body(Map.of("status","UNCONFIRMED")); }
        catch (Exception e) { return ResponseEntity.status(503).body(Map.of("status","UNCONFIRMED")); }
        meters.counter("platform.events.replayed").increment();
        return ResponseEntity.ok(Map.of("eventId",id,"status","PUBLISHED"));
    }
}
