package com.healthcare.service;

import com.healthcare.config.KafkaConfig;
import com.healthcare.event.AppointmentEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

@Service
@RequiredArgsConstructor
@Slf4j
public class KafkaProducerService {

    private final KafkaTemplate<String, AppointmentEvent> kafkaTemplate;

    public void publishAppointmentEvent(AppointmentEvent event) {
        String key = event.getAppointmentId().toString();
        CompletableFuture<SendResult<String, AppointmentEvent>> future =
            kafkaTemplate.send(KafkaConfig.APPOINTMENT_EVENTS_TOPIC, key, event);

        future.whenComplete((result, ex) -> {
            if (ex == null) {
                log.info("Published appointment event: type={}, appointmentId={}, partition={}, offset={}",
                    event.getEventType(),
                    event.getAppointmentId(),
                    result.getRecordMetadata().partition(),
                    result.getRecordMetadata().offset());
            } else {
                log.error("Failed to publish appointment event: type={}, appointmentId={}, error={}",
                    event.getEventType(), event.getAppointmentId(), ex.getMessage());
            }
        });
    }
}
