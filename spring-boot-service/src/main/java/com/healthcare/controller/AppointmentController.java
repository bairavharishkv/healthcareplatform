package com.healthcare.controller;

import com.healthcare.dto.ApiResponse;
import com.healthcare.dto.AppointmentDTOs.*;
import com.healthcare.entity.User;
import com.healthcare.service.AppointmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@SecurityRequirement(name = "Bearer Authentication")
@Tag(name = "Appointments", description = "Appointment management endpoints")
public class AppointmentController {

    private final AppointmentService appointmentService;

    @PostMapping("/appointments")
    @Operation(summary = "Book a new appointment")
    public ResponseEntity<ApiResponse<AppointmentResponse>> bookAppointment(
        @AuthenticationPrincipal User user,
        @Valid @RequestBody BookingRequest request
    ) {
        AppointmentResponse response = appointmentService.bookAppointment(user.getId(), request);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success(response, "Appointment booked successfully"));
    }

    @DeleteMapping("/appointments/{appointmentId}")
    @Operation(summary = "Cancel an appointment")
    public ResponseEntity<ApiResponse<AppointmentResponse>> cancelAppointment(
        @AuthenticationPrincipal User user,
        @PathVariable UUID appointmentId
    ) {
        AppointmentResponse response = appointmentService.cancelAppointment(appointmentId, user.getId());
        return ResponseEntity.ok(ApiResponse.success(response, "Appointment cancelled successfully"));
    }

    @GetMapping("/appointments")
    @Operation(summary = "Get all appointments for the logged-in user")
    public ResponseEntity<ApiResponse<List<AppointmentResponse>>> getUserAppointments(
        @AuthenticationPrincipal User user
    ) {
        List<AppointmentResponse> appointments = appointmentService.getUserAppointments(user.getId());
        return ResponseEntity.ok(ApiResponse.success(appointments, "Appointments fetched successfully"));
    }

    @GetMapping("/appointments/{appointmentId}")
    @Operation(summary = "Get a specific appointment by ID")
    public ResponseEntity<ApiResponse<AppointmentResponse>> getAppointmentById(
        @AuthenticationPrincipal User user,
        @PathVariable UUID appointmentId
    ) {
        AppointmentResponse response = appointmentService.getAppointmentById(appointmentId, user.getId());
        return ResponseEntity.ok(ApiResponse.success(response, "Appointment fetched successfully"));
    }

    @GetMapping("/appointments/{appointmentId}/logs")
    @Operation(summary = "Get audit logs for an appointment")
    public ResponseEntity<ApiResponse<List<AppointmentLogResponse>>> getAppointmentLogs(
        @AuthenticationPrincipal User user,
        @PathVariable UUID appointmentId
    ) {
        List<AppointmentLogResponse> logs = appointmentService.getAppointmentLogs(appointmentId, user.getId());
        return ResponseEntity.ok(ApiResponse.success(logs, "Appointment logs fetched successfully"));
    }

    @GetMapping("/appointments/{appointmentId}/events")
    @Operation(summary = "Get notification events for an appointment (shows Kafka processing status)")
    public ResponseEntity<ApiResponse<List<NotificationEventResponse>>> getNotificationEvents(
        @AuthenticationPrincipal User user,
        @PathVariable UUID appointmentId
    ) {
        List<NotificationEventResponse> events = appointmentService.getNotificationEvents(appointmentId, user.getId());
        return ResponseEntity.ok(ApiResponse.success(events, "Notification events fetched"));
    }

    @GetMapping("/doctors")
    @Operation(summary = "Get all available doctors")
    public ResponseEntity<ApiResponse<List<DoctorResponse>>> getAllDoctors() {
        List<DoctorResponse> doctors = appointmentService.getAllDoctors();
        return ResponseEntity.ok(ApiResponse.success(doctors, "Doctors fetched successfully"));
    }

    @GetMapping("/doctors/{doctorId}/slots")
    @Operation(summary = "Get available time slots for a doctor on a specific date")
    public ResponseEntity<ApiResponse<List<SlotResponse>>> getAvailableSlots(
        @PathVariable UUID doctorId,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date
    ) {
        List<SlotResponse> slots = appointmentService.getAvailableSlots(doctorId, date);
        return ResponseEntity.ok(ApiResponse.success(slots, "Slots fetched successfully"));
    }
}
