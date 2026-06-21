package com.healthcare.repository;

import com.healthcare.entity.AppointmentLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface AppointmentLogRepository extends JpaRepository<AppointmentLog, UUID> {
    List<AppointmentLog> findByAppointmentIdOrderByCreatedAtDesc(UUID appointmentId);
}
