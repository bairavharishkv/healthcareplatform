package com.healthcare.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.healthcare.dto.AppointmentDTOs.*;
import com.healthcare.exception.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.Supplier;
import io.micrometer.core.instrument.MeterRegistry;

/** Invoked within the same transaction as booking, audit and outbox writes. */
@Component
public class BookingIdempotency {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final MeterRegistry meters;

    public BookingIdempotency(JdbcTemplate jdbc, ObjectMapper json, MeterRegistry meters) {
        this.jdbc = jdbc; this.json = json; this.meters = meters;
    }

    public AppointmentResponse execute(String tenant, UUID user, String key, BookingRequest request,
                                       Supplier<AppointmentResponse> operation) {
        if (key == null) return operation.get(); // Compatibility with existing API clients.
        if (!key.matches("[A-Za-z0-9._:-]{1,128}")) throw new BadRequestException("Invalid Idempotency-Key");
        String hash = hash(request);
        int inserted = jdbc.update("""
            INSERT INTO booking_idempotency(tenant_id,user_id,request_key,request_hash)
            VALUES(?,?,?,?) ON CONFLICT DO NOTHING
            """, tenant,user,key,hash);
        if (inserted == 0) {
            return jdbc.queryForObject("""
                SELECT request_hash,response::text FROM booking_idempotency
                WHERE tenant_id=? AND user_id=? AND request_key=?
                """, (rs,n) -> {
                    if (!hash.equals(rs.getString(1))) throw new ConflictException("Idempotency-Key reused with different request");
                    meters.counter("platform.booking.idempotency.hits").increment();
                    return read(rs.getString(2));
                },tenant,user,key);
        }
        AppointmentResponse response = operation.get();
        jdbc.update("""
            UPDATE booking_idempotency SET response=CAST(? AS jsonb)
            WHERE tenant_id=? AND user_id=? AND request_key=?
            """,write(response),tenant,user,key);
        return response;
    }

    private String hash(BookingRequest value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(write(value).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private String write(Object value) {
        try { return json.writeValueAsString(value); }
        catch (Exception e) { throw new IllegalStateException("Cannot serialize request", e); }
    }
    private AppointmentResponse read(String value) {
        try { return json.readValue(value, AppointmentResponse.class); }
        catch (Exception e) { throw new IllegalStateException("Cannot deserialize stored booking", e); }
    }
}
