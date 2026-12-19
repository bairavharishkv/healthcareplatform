package com.healthcare.repository;

import com.healthcare.entity.Appointment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.time.*;
import java.util.*;

public interface AppointmentRepository extends JpaRepository<Appointment, UUID> {
    List<Appointment> findByTenantIdAndUserIdOrderByAppointmentDateDescStartTimeDesc(String tenantId, UUID userId);
    Optional<Appointment> findByIdAndTenantIdAndUserId(UUID id, String tenantId, UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Appointment a where a.id=:id and a.tenantId=:tenant and a.user.id=:userId")
    Optional<Appointment> lockOwned(@Param("id") UUID id, @Param("tenant") String tenant, @Param("userId") UUID userId);

    @Query("select a.startTime from Appointment a where a.tenantId=:tenant and a.doctor.id=:doctor and a.appointmentDate=:day and a.status <> 'CANCELLED'")
    List<LocalTime> findBookedSlots(@Param("tenant") String tenant, @Param("doctor") UUID doctor, @Param("day") LocalDate day);
}
