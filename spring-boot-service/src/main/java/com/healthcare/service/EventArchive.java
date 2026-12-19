package com.healthcare.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.healthcare.event.AppointmentEvent;
import com.healthcare.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Repository
public class EventArchive {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public EventArchive(JdbcTemplate jdbc, ObjectMapper json) { this.jdbc=jdbc; this.json=json; }

    @Transactional(propagation = Propagation.MANDATORY)
    public void append(AppointmentEvent event) {
        jdbc.update("""
            INSERT INTO outbox_events(event_id,tenant_id,appointment_id,event_type,payload)
            VALUES (?,?,?,?,CAST(? AS jsonb))
            """,event.eventId(),event.tenantId(),event.appointmentId(),event.eventType(),encode(event));
    }

    public String encode(AppointmentEvent event) {
        try { return json.writeValueAsString(event); }
        catch (Exception e) { throw new IllegalStateException("Event serialization failed",e); }
    }
    public AppointmentEvent decode(String payload) {
        try { var event=json.readValue(payload,AppointmentEvent.class); event.validate(); return event; }
        catch (Exception e) { throw new IllegalArgumentException("Invalid event payload",e); }
    }
    public List<Map<String,Object>> list(String tenant) {
        return jdbc.queryForList("""
            SELECT event_id,appointment_id,event_type,created_at,published_at,attempts
            FROM outbox_events WHERE tenant_id=? ORDER BY sequence DESC LIMIT 100
            """,tenant);
    }
    public String publishedPayload(String tenant, UUID eventId) {
        return jdbc.query("""
            SELECT payload::text FROM outbox_events WHERE tenant_id=? AND event_id=? AND published_at IS NOT NULL
            """,(rs,n)->rs.getString(1),tenant,eventId).stream().findFirst()
            .orElseThrow(()->new ResourceNotFoundException("Published event not found"));
    }
}
