package com.healthcare.config;

import com.healthcare.event.AppointmentEvent;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaConfig {

    public static final String APPOINTMENT_EVENTS_TOPIC = "appointment-events";
    public static final String NOTIFICATION_STATUS_TOPIC = "notification-status";

    @Bean
    public NewTopic appointmentEventsTopic() {
        return TopicBuilder.name(APPOINTMENT_EVENTS_TOPIC)
            .partitions(3)
            .replicas(1)
            .build();
    }

    @Bean
    public NewTopic notificationStatusTopic() {
        return TopicBuilder.name(NOTIFICATION_STATUS_TOPIC)
            .partitions(3)
            .replicas(1)
            .build();
    }
}
