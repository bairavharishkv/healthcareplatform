package com.healthcare.service;

import com.healthcare.dto.AppointmentDTOs.*;
import com.healthcare.entity.*;
import com.healthcare.event.AppointmentEvent;
import com.healthcare.exception.*;
import com.healthcare.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;

@Service @RequiredArgsConstructor
public class AppointmentService {
    private final AppointmentRepository appointmentRepository;
    private final DoctorRepository doctorRepository;
    private final AppointmentLogRepository appointmentLogRepository;
    private final NotificationEventRepository notificationEventRepository;
    private final EventArchive archive;
    private final BookingIdempotency idempotency;
    private final DoctorDirectory directory;

    @Transactional
    public AppointmentResponse bookAppointment(User user, BookingRequest request, String key) {
        return idempotency.execute(user.getTenantId(),user.getId(),key,request,()->book(user,request));
    }

    private AppointmentResponse book(User user,BookingRequest request) {
        Doctor doctor=doctor(user,request.getDoctorId());
        LocalDate date=request.getAppointmentDate();
        LocalTime start=request.getStartTime();
        if (!date.isAfter(LocalDate.now())) throw new BadRequestException("Appointment must be in the future");
        if (!validDay(doctor,date)) throw new BadRequestException("Doctor is not available on this day");
        int duration=doctor.getSlotDurationMinutes();
        long minutes=Duration.between(doctor.getStartTime(),start).toMinutes();
        if (duration<=0 || start.isBefore(doctor.getStartTime()) || start.getSecond()!=0 || start.getNano()!=0
            || minutes % duration!=0 || !start.isBefore(doctor.getEndTime())
            || Duration.between(start,doctor.getEndTime()).toMinutes()<duration)
            throw new BadRequestException("Invalid appointment slot");
        // Only the database partial unique index decides races; flush before writing FK-linked outbox row.
        var appointment=appointmentRepository.saveAndFlush(Appointment.builder().tenantId(user.getTenantId())
            .user(user).doctor(doctor).appointmentDate(date).startTime(start).endTime(start.plusMinutes(duration))
            .status("BOOKED").notes(request.getNotes()).build());
        recordEvent(appointment,null,"BOOKED");
        return mapToResponse(appointment);
    }

    @Transactional
    public AppointmentResponse cancelAppointment(UUID id,User user) {
        var appointment=appointmentRepository.lockOwned(id,user.getTenantId(),user.getId())
            .orElseThrow(()->new ResourceNotFoundException("Appointment not found"));
        if ("CANCELLED".equals(appointment.getStatus())) return mapToResponse(appointment);
        if (!"BOOKED".equals(appointment.getStatus()) && !"CONFIRMED".equals(appointment.getStatus()))
            throw new BadRequestException("Appointment cannot be cancelled");
        String old=appointment.getStatus();
        appointment.setStatus("CANCELLED");
        appointmentRepository.saveAndFlush(appointment);
        recordEvent(appointment,old,"CANCELLED");
        return mapToResponse(appointment);
    }

    private void recordEvent(Appointment appointment,String old,String type) {
        var event=AppointmentEvent.create(appointment.getTenantId(),appointment.getId(),type);
        archive.append(event);
        appointmentLogRepository.save(AppointmentLog.builder().appointment(appointment).action(type).oldStatus(old)
            .newStatus(type).message("Appointment "+type.toLowerCase(Locale.ROOT))
            .performedBy(appointment.getUser().getId().toString()).build());
        notificationEventRepository.save(NotificationEvent.builder().appointment(appointment).eventId(event.eventId())
            .eventType("APPOINTMENT_"+type).status("PENDING").payload(Map.of("eventId",event.eventId().toString())).build());
    }

    private Appointment owned(UUID id,User user) {
        return appointmentRepository.findByIdAndTenantIdAndUserId(id,user.getTenantId(),user.getId())
            .orElseThrow(()->new ResourceNotFoundException("Appointment not found"));
    }
    private Doctor doctor(User user,UUID id) {
        return doctorRepository.findByIdAndTenantId(id,user.getTenantId())
            .orElseThrow(()->new ResourceNotFoundException("Doctor not found"));
    }
    private boolean validDay(Doctor doctor,LocalDate date) {
        return Arrays.asList(doctor.getAvailableDays().split(","))
            .contains(date.getDayOfWeek().name().substring(0,3));
    }
    @Transactional(readOnly=true)
    public List<AppointmentResponse> getUserAppointments(User user) {
        return appointmentRepository.findByTenantIdAndUserIdOrderByAppointmentDateDescStartTimeDesc(
            user.getTenantId(),user.getId()).stream().map(this::mapToResponse).toList();
    }
    @Transactional(readOnly=true)
    public AppointmentResponse getAppointmentById(UUID id,User user) { return mapToResponse(owned(id,user)); }
    @Transactional(readOnly=true)
    public List<SlotResponse> getAvailableSlots(User user,UUID doctorId,LocalDate date) {
        Doctor doc=doctor(user,doctorId);
        if (!date.isAfter(LocalDate.now()) || !validDay(doc,date) || doc.getSlotDurationMinutes()<=0) return List.of();
        var booked=new HashSet<>(appointmentRepository.findBookedSlots(user.getTenantId(),doctorId,date));
        List<SlotResponse> slots=new ArrayList<>();
        for (LocalTime t=doc.getStartTime(); t.isBefore(doc.getEndTime()) &&
                Duration.between(t,doc.getEndTime()).toMinutes()>=doc.getSlotDurationMinutes();
                t=t.plusMinutes(doc.getSlotDurationMinutes())) {
            slots.add(SlotResponse.builder().startTime(t).endTime(t.plusMinutes(doc.getSlotDurationMinutes()))
                .available(!booked.contains(t)).build());
        }
        return slots;
    }
    @Transactional(readOnly=true)
    public List<DoctorResponse> getAllDoctors(User user) { return directory.list(user.getTenantId()); }

    @Transactional(readOnly=true)
    public List<AppointmentLogResponse> getAppointmentLogs(UUID id,User user) {
        owned(id,user);
        return appointmentLogRepository.findByAppointmentIdOrderByCreatedAtDesc(id).stream().map(log->
            AppointmentLogResponse.builder().id(log.getId()).action(log.getAction()).oldStatus(log.getOldStatus())
                .newStatus(log.getNewStatus()).message(log.getMessage()).performedBy(log.getPerformedBy())
                .createdAt(log.getCreatedAt()).build()).toList();
    }
    @Transactional(readOnly=true)
    public List<NotificationEventResponse> getNotificationEvents(UUID id,User user) {
        owned(id,user);
        return notificationEventRepository.findByAppointmentIdOrderByCreatedAtDesc(id).stream().map(event->
            NotificationEventResponse.builder().id(event.getId()).eventType(event.getEventType()).status(event.getStatus())
                .processedAt(event.getProcessedAt()).createdAt(event.getCreatedAt()).build()).toList();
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

}
