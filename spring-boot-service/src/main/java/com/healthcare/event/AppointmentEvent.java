package com.healthcare.event;

import java.time.Instant;
import java.util.UUID;

/** Versioned integration contract; intentionally omits patient PII and clinical notes. */
public record AppointmentEvent(UUID eventId, int schemaVersion, String tenantId,
                               UUID appointmentId, String eventType, Instant occurredAt) {
    public static AppointmentEvent create(String tenant, UUID appointment, String type) {
        return new AppointmentEvent(UUID.randomUUID(), 1, tenant, appointment, type, Instant.now());
    }
    public void validate() {
        if (eventId == null || schemaVersion != 1 || tenantId == null || appointmentId == null
            || occurredAt == null || !("BOOKED".equals(eventType) || "CANCELLED".equals(eventType))) {
            throw new IllegalArgumentException("Invalid event envelope");
        }
    }
    public String key() { return tenantId + ":" + appointmentId; }
}
