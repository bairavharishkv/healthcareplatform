package com.healthcare.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.LocalDateTime;
import java.util.UUID;

public class AppointmentDTOs {

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class BookingRequest {
        @NotNull(message = "Doctor ID is required")
        private UUID doctorId;

        @NotNull(message = "Appointment date is required")
        @Future(message = "Appointment date must be in the future")
        private LocalDate appointmentDate;

        @NotNull(message = "Start time is required")
        private LocalTime startTime;

        private String notes;
    }

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class AppointmentResponse {
        private UUID id;
        private UUID userId;
        private String userName;
        private String userEmail;
        private UUID doctorId;
        private String doctorName;
        private String specialization;
        private LocalDate appointmentDate;
        private LocalTime startTime;
        private LocalTime endTime;
        private String status;
        private String notes;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class SlotResponse {
        private LocalTime startTime;
        private LocalTime endTime;
        private boolean available;
    }

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class DoctorResponse {
        private UUID id;
        private String name;
        private String specialization;
        private String email;
        private String phone;
        private String availableDays;
        private Integer slotDurationMinutes;
        private LocalTime startTime;
        private LocalTime endTime;
    }

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class AppointmentLogResponse {
        private UUID id;
        private String action;
        private String oldStatus;
        private String newStatus;
        private String message;
        private String performedBy;
        private LocalDateTime createdAt;
    }

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class NotificationEventResponse {
        private UUID id;
        private String eventType;
        private String status;
        private LocalDateTime processedAt;
        private LocalDateTime createdAt;
    }
}
