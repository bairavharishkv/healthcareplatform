package com.healthcare.event;

import lombok.*;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

@Data @NoArgsConstructor @AllArgsConstructor @Builder
public class AppointmentEvent {
    private String eventId;
    private String eventType;  // BOOKED, CANCELLED, CONFIRMED, COMPLETED
    private UUID appointmentId;
    private UUID userId;
    private String userName;
    private String userEmail;
    private String userPhone;
    private UUID doctorId;
    private String doctorName;
    private String specialization;
    private LocalDate appointmentDate;
    private LocalTime startTime;
    private LocalTime endTime;
    private String status;
    private String notes;
    private String timestamp;
}
