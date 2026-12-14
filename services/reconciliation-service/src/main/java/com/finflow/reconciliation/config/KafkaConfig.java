package com.finflow.reconciliation.config;

import com.finflow.common.events.KafkaTopics;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.MicrometerConsumerListener;
import org.springframework.kafka.core.MicrometerProducerListener;
import org.springframework.kafka.core.ProducerFactory;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import java.util.HashMap;
import java.util.Map;

/**
 * Kafka wiring for the Reconciliation Service.
 *
 * <p>The service consumes {@code transaction-events} and produces {@code reconciliation-events} through its own
 * outbox. The producer is also used by the error handler to publish unprocessable records to
 * {@code transaction-events.DLT}.
 */
@Configuration
public class KafkaConfig {

    private static final long RETRY_INTERVAL_MS = 2_000L;
    private static final long RETRY_ATTEMPTS = 2L;

    @Bean
    public ProducerFactory<String, String> producerFactory(
            @Value("${spring.kafka.bootstrap-servers:localhost:9092}") String bootstrapServers,
            @Value("${finflow.kafka.producer-max-block-ms:5000}") long maxBlockMs,
            MeterRegistry meterRegistry) {
        Map<String, Object> properties = new HashMap<>();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        properties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        properties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        properties.put(ProducerConfig.ACKS_CONFIG, "all");
        properties.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        // The outbox publisher must fail a publish within its bounded attempt budget instead of blocking a poll
        // thread for the client's 60 s default while the broker is unreachable.
        properties.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, maxBlockMs);
        DefaultKafkaProducerFactory<String, String> factory = new DefaultKafkaProducerFactory<>(properties);
        // Boot's Kafka metrics auto-configuration only binds the factories it creates itself, and this one is ours.
        factory.addListener(new MicrometerProducerListener<>(meterRegistry));
        return factory;
    }

    @Bean
    public KafkaTemplate<String, String> kafkaTemplate(ProducerFactory<String, String> producerFactory) {
        KafkaTemplate<String, String> template = new KafkaTemplate<>(producerFactory);
        // One Micrometer span per send; the W3C headers travel with the record so the consumer can continue
        // the trace. The registry comes from the shared observability configuration.
        template.setObservationEnabled(true);
        return template;
    }

    @Bean
    public ConsumerFactory<String, String> consumerFactory(
            @Value("${spring.kafka.bootstrap-servers:localhost:9092}") String bootstrapServers,
            @Value("${finflow.kafka.consumer-group}") String consumerGroup,
            MeterRegistry meterRegistry) {
        Map<String, Object> properties = new HashMap<>();
        properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, consumerGroup);
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        DefaultKafkaConsumerFactory<String, String> factory = new DefaultKafkaConsumerFactory<>(properties);
        // Consumer lag and records consumed are only visible through these metrics.
        factory.addListener(new MicrometerConsumerListener<>(meterRegistry));
        return factory;
    }

    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafkaTemplate,
                                                 MeterRegistry meterRegistry) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (record, exception) -> new TopicPartition(
                        KafkaTopics.deadLetterTopic(record.topic()), -1));
        // The Kafka client metrics carry no topic label, so a dead-letter publication is counted here: one counter
        // increment per record parked on a dead-letter topic, tagged with the topic it came from.
        registerDeadLetterCounter(meterRegistry, KafkaTopics.TRANSACTION_EVENTS);
        ConsumerRecordRecoverer deadLettering = (record, exception) -> {
            recoverer.accept(record, exception);
            Counter.builder("finflow.kafka.deadletter")
                    .description("Records published to a dead-letter topic")
                    .tag("source_topic", record.topic())
                    .register(meterRegistry)
                    .increment();
        };
        DefaultErrorHandler handler = new DefaultErrorHandler(
                deadLettering, new FixedBackOff(RETRY_INTERVAL_MS, RETRY_ATTEMPTS));
        handler.addNotRetryableExceptions(IllegalArgumentException.class);
        return handler;
    }

    /**
     * Registers the counter at zero before the first failure, so {@code increase()} sees the 0 → 1 step instead of a
     * series that first appears holding 1.
     */
    private static void registerDeadLetterCounter(MeterRegistry meterRegistry, String sourceTopic) {
        Counter.builder("finflow.kafka.deadletter")
                .description("Records published to a dead-letter topic")
                .tag("source_topic", sourceTopic)
                .register(meterRegistry);
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory(
            ConsumerFactory<String, String> consumerFactory, DefaultErrorHandler kafkaErrorHandler,
            ObservationRegistry observationRegistry) {
        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setCommonErrorHandler(kafkaErrorHandler);
        factory.getContainerProperties().setObservationEnabled(true);
        factory.getContainerProperties().setObservationRegistry(observationRegistry);
        return factory;
    }

    @Bean
    public NewTopic transactionEventsTopic() {
        return TopicBuilder.name(KafkaTopics.TRANSACTION_EVENTS).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic settlementEventsTopic() {
        return TopicBuilder.name(KafkaTopics.SETTLEMENT_EVENTS).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic reconciliationEventsTopic() {
        return TopicBuilder.name(KafkaTopics.RECONCILIATION_EVENTS).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic transactionEventsDeadLetterTopic() {
        return TopicBuilder.name(KafkaTopics.deadLetterTopic(KafkaTopics.TRANSACTION_EVENTS))
                .partitions(1).replicas(1).build();
    }
}
