package com.healthcare.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.healthcare.dto.AppointmentDTOs.DoctorResponse;
import com.healthcare.repository.DoctorRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import java.time.Duration;
import java.util.List;

/** Cache-aside for low-volatility directory data only; slot availability always reads PostgreSQL. */
@Component
public class DoctorDirectory {
    private final DoctorRepository doctors;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final MeterRegistry meters;
    public DoctorDirectory(DoctorRepository doctors,StringRedisTemplate redis,ObjectMapper json,MeterRegistry meters) {
        this.doctors=doctors; this.redis=redis; this.json=json; this.meters=meters;
    }
    public List<DoctorResponse> list(String tenant) {
        String key="healthcare:v2:directory:"+tenant;
        try {
            String cached=redis.opsForValue().get(key);
            if (cached!=null) {
                var result=json.readValue(cached,new TypeReference<List<DoctorResponse>>(){});
                meters.counter("platform.directory.cache", "result","hit").increment();
                return result;
            }
        } catch (Exception e) { meters.counter("platform.directory.cache","result","unavailable").increment(); }
        meters.counter("platform.directory.cache","result","miss").increment();
        var result=doctors.findByTenantIdOrderByName(tenant).stream().map(d->DoctorResponse.builder()
            .id(d.getId()).name(d.getName()).specialization(d.getSpecialization()).email(d.getEmail()).phone(d.getPhone())
            .availableDays(d.getAvailableDays()).slotDurationMinutes(d.getSlotDurationMinutes())
            .startTime(d.getStartTime()).endTime(d.getEndTime()).build()).toList();
        try { redis.opsForValue().set(key,json.writeValueAsString(result),Duration.ofMinutes(2)); }
        catch (Exception e) { meters.counter("platform.directory.cache","result","write_error").increment(); }
        return result;
    }
}
