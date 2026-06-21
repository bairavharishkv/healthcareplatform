package com.healthcare.repository;

import com.healthcare.entity.Appointment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

@Repository
public interface AppointmentRepository extends JpaRepository<Appointment, UUID> {

    List<Appointment> findByUserIdOrderByAppointmentDateDescStartTimeDesc(UUID userId);

    List<Appointment> findByDoctorIdAndAppointmentDateAndStatus(
        UUID doctorId, LocalDate date, String status);

    boolean existsByDoctorIdAndAppointmentDateAndStartTimeAndStatusNot(
        UUID doctorId, LocalDate date, LocalTime startTime, String status);

    @Query("SELECT a FROM Appointment a WHERE a.user.id = :userId AND a.status = :status " +
           "ORDER BY a.appointmentDate DESC, a.startTime DESC")
    List<Appointment> findByUserIdAndStatus(@Param("userId") UUID userId, @Param("status") String status);

    @Query("SELECT a.startTime FROM Appointment a WHERE a.doctor.id = :doctorId " +
           "AND a.appointmentDate = :date AND a.status != 'CANCELLED'")
    List<LocalTime> findBookedSlots(@Param("doctorId") UUID doctorId, @Param("date") LocalDate date);
}
