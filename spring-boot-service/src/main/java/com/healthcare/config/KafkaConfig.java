package com.healthcare.config;

import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.*;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
public class KafkaConfig {
    // Versioned topic prevents legacy PII payloads from being consumed by the new worker.
    public static final String APPOINTMENT_EVENTS_TOPIC="appointment-events.v2";
    public static final String DEAD_LETTER_TOPIC=APPOINTMENT_EVENTS_TOPIC+".DLT";
    @Value("${platform.kafka.partitions:3}") private int partitions;
    @Value("${platform.kafka.replication-factor:1}") private int replicas;
    @Value("${platform.kafka.min-insync-replicas:1}") private int minIsr;

    @Bean NewTopic appointmentEventsTopic() { return topic(APPOINTMENT_EVENTS_TOPIC); }
    @Bean NewTopic deadLetterTopic() { return topic(DEAD_LETTER_TOPIC); }
    private NewTopic topic(String name) {
        return TopicBuilder.name(name).partitions(partitions).replicas(replicas)
            .config("min.insync.replicas",String.valueOf(minIsr)).build();
    }
    @Bean CommonErrorHandler errorHandler(KafkaTemplate<String,String> kafka, MeterRegistry meters) {
        var recoverer=new DeadLetterPublishingRecoverer(kafka,
            (record,ex)->new TopicPartition(DEAD_LETTER_TOPIC,record.partition()));
        recoverer.setFailIfSendResultIsError(true);
        var handler=new DefaultErrorHandler((record,ex)->{
            recoverer.accept(record,ex);
            meters.counter("platform.notification.deadletters").increment();
        },new FixedBackOff(1000L,3L));
        handler.addNotRetryableExceptions(IllegalArgumentException.class);
        handler.setRetryListeners((record,ex,attempt)->meters.counter("platform.notification.failures").increment());
        return handler;
    }
}
