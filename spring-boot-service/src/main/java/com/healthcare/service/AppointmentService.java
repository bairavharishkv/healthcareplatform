package com.healthcare.service;

import com.healthcare.dto.AppointmentDTOs.*;
import com.healthcare.entity.*;
import com.healthcare.event.AppointmentEvent;
import com.healthcare.exception.*;
import com.healthcare.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class AppointmentService {

    private final AppointmentRepository appointmentRepository;
    private final DoctorRepository doctorRepository;
    private final UserRepository userRepository;
    private final AppointmentLogRepository appointmentLogRepository;
    private final NotificationEventRepository notificationEventRepository;
    private final KafkaProducerService kafkaProducerService;

    @Transactional
    public AppointmentResponse bookAppointment(UUID userId, BookingRequest request) {
        User user = userRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Doctor doctor = doctorRepository.findById(request.getDoctorId())
            .orElseThrow(() -> new ResourceNotFoundException("Doctor not found"));

        // Validate date is not in past
        if (request.getAppointmentDate().isBefore(LocalDate.now())) {
            throw new BadRequestException("Appointment date cannot be in the past");
        }

        // Check for duplicate booking (optimistic lock via unique constraint)
        boolean slotTaken = appointmentRepository
            .existsByDoctorIdAndAppointmentDateAndStartTimeAndStatusNot(
                doctor.getId(), request.getAppointmentDate(), request.getStartTime(), "CANCELLED");

        if (slotTaken) {
            throw new ConflictException("This slot is already booked. Please choose another slot.");
        }

        // Calculate end time
        LocalTime endTime = request.getStartTime().plusMinutes(doctor.getSlotDurationMinutes());

        // Create appointment
        Appointment appointment = Appointment.builder()
            .user(user)
            .doctor(doctor)
            .appointmentDate(request.getAppointmentDate())
            .startTime(request.getStartTime())
            .endTime(endTime)
            .status("BOOKED")
            .notes(request.getNotes())
            .build();

        appointment = appointmentRepository.save(appointment);

        // Log the action
        logAction(appointment, "BOOKED", null, "BOOKED", "Appointment booked successfully", user.getEmail());

        // Save notification event record
        NotificationEvent notifEvent = NotificationEvent.builder()
            .appointment(appointment)
            .eventType("APPOINTMENT_BOOKED")
            .status("PENDING")
            .payload(buildEventPayload(appointment, user, doctor))
            .build();
        notificationEventRepository.save(notifEvent);

        // Publish Kafka event
        publishEvent(appointment, user, doctor, "BOOKED");

        log.info("Appointment booked: id={}, user={}, doctor={}, date={}",
            appointment.getId(), user.getEmail(), doctor.getName(), request.getAppointmentDate());

        return mapToResponse(appointment);
    }

    @Transactional
    public AppointmentResponse cancelAppointment(UUID appointmentId, UUID userId) {
        Appointment appointment = appointmentRepository.findById(appointmentId)
            .orElseThrow(() -> new ResourceNotFoundException("Appointment not found"));

        if (!appointment.getUser().getId().equals(userId)) {
            throw new ForbiddenException("You can only cancel your own appointments");
        }

        if ("CANCELLED".equals(appointment.getStatus())) {
            throw new BadRequestException("Appointment is already cancelled");
        }

        if ("COMPLETED".equals(appointment.getStatus())) {
            throw new BadRequestException("Cannot cancel a completed appointment");
        }

        String oldStatus = appointment.getStatus();
        appointment.setStatus("CANCELLED");
        appointment = appointmentRepository.save(appointment);

        logAction(appointment, "CANCELLED", oldStatus, "CANCELLED",
            "Appointment cancelled by user", appointment.getUser().getEmail());

        // Save notification event
        NotificationEvent notifEvent = NotificationEvent.builder()
            .appointment(appointment)
            .eventType("APPOINTMENT_CANCELLED")
            .status("PENDING")
            .payload(buildEventPayload(appointment, appointment.getUser(), appointment.getDoctor()))
            .build();
        notificationEventRepository.save(notifEvent);

        // Publish Kafka event
        publishEvent(appointment, appointment.getUser(), appointment.getDoctor(), "CANCELLED");

        log.info("Appointment cancelled: id={}", appointmentId);

        return mapToResponse(appointment);
    }

    @Transactional(readOnly = true)
    public List<AppointmentResponse> getUserAppointments(UUID userId) {
        return appointmentRepository
            .findByUserIdOrderByAppointmentDateDescStartTimeDesc(userId)
            .stream()
            .map(this::mapToResponse)
            .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public AppointmentResponse getAppointmentById(UUID appointmentId, UUID userId) {
        Appointment appointment = appointmentRepository.findById(appointmentId)
            .orElseThrow(() -> new ResourceNotFoundException("Appointment not found"));

        if (!appointment.getUser().getId().equals(userId)) {
            throw new ForbiddenException("Access denied");
        }

        return mapToResponse(appointment);
    }

    @Transactional(readOnly = true)
    public List<SlotResponse> getAvailableSlots(UUID doctorId, LocalDate date) {
        Doctor doctor = doctorRepository.findById(doctorId)
            .orElseThrow(() -> new ResourceNotFoundException("Doctor not found"));

        List<LocalTime> bookedSlots = appointmentRepository.findBookedSlots(doctorId, date);

        List<SlotResponse> slots = new ArrayList<>();
        LocalTime current = doctor.getStartTime();
        LocalTime endTime = doctor.getEndTime();

        while (current.plusMinutes(doctor.getSlotDurationMinutes()).compareTo(endTime) <= 0) {
            boolean available = !bookedSlots.contains(current);
            slots.add(SlotResponse.builder()
                .startTime(current)
                .endTime(current.plusMinutes(doctor.getSlotDurationMinutes()))
                .available(available)
                .build());
            current = current.plusMinutes(doctor.getSlotDurationMinutes());
        }

        return slots;
    }

    @Transactional(readOnly = true)
    public List<DoctorResponse> getAllDoctors() {
        return doctorRepository.findAll()
            .stream()
            .map(this::mapDoctorToResponse)
            .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<AppointmentLogResponse> getAppointmentLogs(UUID appointmentId, UUID userId) {
        Appointment appointment = appointmentRepository.findById(appointmentId)
            .orElseThrow(() -> new ResourceNotFoundException("Appointment not found"));

        if (!appointment.getUser().getId().equals(userId)) {
            throw new ForbiddenException("Access denied");
        }

        return appointmentLogRepository.findByAppointmentIdOrderByCreatedAtDesc(appointmentId)
            .stream()
            .map(log -> AppointmentLogResponse.builder()
                .id(log.getId())
                .action(log.getAction())
                .oldStatus(log.getOldStatus())
                .newStatus(log.getNewStatus())
                .message(log.getMessage())
                .performedBy(log.getPerformedBy())
                .createdAt(log.getCreatedAt())
                .build())
            .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<NotificationEventResponse> getNotificationEvents(UUID appointmentId, UUID userId) {
        Appointment appointment = appointmentRepository.findById(appointmentId)
            .orElseThrow(() -> new ResourceNotFoundException("Appointment not found"));

        if (!appointment.getUser().getId().equals(userId)) {
            throw new ForbiddenException("Access denied");
        }

        return notificationEventRepository.findByAppointmentIdOrderByCreatedAtDesc(appointmentId)
            .stream()
            .map(e -> NotificationEventResponse.builder()
                .id(e.getId())
                .eventType(e.getEventType())
                .status(e.getStatus())
                .processedAt(e.getProcessedAt())
                .createdAt(e.getCreatedAt())
                .build())
            .collect(Collectors.toList());
    }

    // ===== Private helpers =====

    private void logAction(Appointment appointment, String action, String oldStatus,
                           String newStatus, String message, String performedBy) {
        AppointmentLog log = AppointmentLog.builder()
            .appointment(appointment)
            .action(action)
            .oldStatus(oldStatus)
            .newStatus(newStatus)
            .message(message)
            .performedBy(performedBy)
            .build();
        appointmentLogRepository.save(log);
    }

    private void publishEvent(Appointment appointment, User user, Doctor doctor, String eventType) {
        AppointmentEvent event = AppointmentEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType(eventType)
            .appointmentId(appointment.getId())
            .userId(user.getId())
            .userName(user.getName())
            .userEmail(user.getEmail())
            .userPhone(user.getPhone())
            .doctorId(doctor.getId())
            .doctorName(doctor.getName())
            .specialization(doctor.getSpecialization())
            .appointmentDate(appointment.getAppointmentDate())
            .startTime(appointment.getStartTime())
            .endTime(appointment.getEndTime())
            .status(appointment.getStatus())
            .notes(appointment.getNotes())
            .timestamp(LocalDateTime.now().toString())
            .build();

        kafkaProducerService.publishAppointmentEvent(event);
    }

    private Map<String, Object> buildEventPayload(Appointment appointment, User user, Doctor doctor) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("appointmentId", appointment.getId().toString());
        payload.put("userName", user.getName());
        payload.put("userEmail", user.getEmail());
        payload.put("doctorName", doctor.getName());
        payload.put("appointmentDate", appointment.getAppointmentDate().toString());
        payload.put("startTime", appointment.getStartTime().toString());
        return payload;
    }

    private AppointmentResponse mapToResponse(Appointment a) {
        return AppointmentResponse.builder()
            .id(a.getId())
            .userId(a.getUser().getId())
            .userName(a.getUser().getName())
            .userEmail(a.getUser().getEmail())
            .doctorId(a.getDoctor().getId())
            .doctorName(a.getDoctor().getName())
            .specialization(a.getDoctor().getSpecialization())
            .appointmentDate(a.getAppointmentDate())
            .startTime(a.getStartTime())
            .endTime(a.getEndTime())
            .status(a.getStatus())
            .notes(a.getNotes())
            .createdAt(a.getCreatedAt())
            .updatedAt(a.getUpdatedAt())
            .build();
    }

    private DoctorResponse mapDoctorToResponse(Doctor d) {
        return DoctorResponse.builder()
            .id(d.getId())
            .name(d.getName())
            .specialization(d.getSpecialization())
            .email(d.getEmail())
            .phone(d.getPhone())
            .availableDays(d.getAvailableDays())
            .slotDurationMinutes(d.getSlotDurationMinutes())
            .startTime(d.getStartTime())
            .endTime(d.getEndTime())
            .build();
    }
}
