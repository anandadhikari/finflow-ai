package com.finflow.payment.service;

import com.finflow.common.events.KafkaTopics;
import com.finflow.payment.dto.DltReplayResponse;
import com.finflow.payment.entity.DltReplayAudit;
import com.finflow.payment.repository.DltReplayAuditRepository;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Authorized, audit-logged replay of {@code transaction-events.DLT} back onto {@code transaction-events}.
 *
 * <p>The payment service consumes that topic, so the caller cannot ask it to replay anything else. Consumers
 * dedupe by event id, which makes a replay idempotent on the business side.
 */
@Service
public class DltReplayService {

    private static final Logger log = LoggerFactory.getLogger(DltReplayService.class);
    private static final Duration POLL_TIMEOUT = Duration.ofSeconds(2);
    private static final int DEFAULT_MAX_RECORDS = 100;
    private static final String SOURCE_TOPIC = KafkaTopics.TRANSACTION_EVENTS;
    private static final String DLT_TOPIC = KafkaTopics.deadLetterTopic(SOURCE_TOPIC);

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final DltReplayAuditRepository audits;
    private final Clock clock;
    private final String bootstrapServers;

    public DltReplayService(KafkaTemplate<String, String> kafkaTemplate,
                            DltReplayAuditRepository audits,
                            Clock clock,
                            @Value("${spring.kafka.bootstrap-servers:localhost:9092}") String bootstrapServers) {
        this.kafkaTemplate = kafkaTemplate;
        this.audits = audits;
        this.clock = clock;
        this.bootstrapServers = bootstrapServers;
    }

    public DltReplayResponse replay(Integer maxRecords, String replayedBy) {
        int limit = maxRecords == null ? DEFAULT_MAX_RECORDS : maxRecords;

        Properties properties = new Properties();
        properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, "dlt-replay-" + UUID.randomUUID());
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");

        List<ConsumerRecord<String, String>> batch = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(properties)) {
            consumer.subscribe(List.of(DLT_TOPIC));
            Instant deadline = clock.instant().plusSeconds(5);
            while (batch.size() < limit && clock.instant().isBefore(deadline)) {
                for (ConsumerRecord<String, String> record : consumer.poll(POLL_TIMEOUT)) {
                    if (batch.size() >= limit) {
                        break;
                    }
                    batch.add(record);
                }
            }
        }

        int replayed = 0;
        int failed = 0;
        for (ConsumerRecord<String, String> record : batch) {
            Instant now = clock.instant();
            try {
                kafkaTemplate.send(SOURCE_TOPIC, record.key(), record.value()).get(10, TimeUnit.SECONDS);
                audits.save(new DltReplayAudit(UUID.randomUUID(), SOURCE_TOPIC, DLT_TOPIC, record.key(),
                        record.offset(), record.partition(), replayedBy, now, "REPLAYED", null));
                replayed++;
            } catch (Exception failure) {
                log.warn("DLT replay failed for offset {}: {}", record.offset(), failure.getMessage());
                audits.save(new DltReplayAudit(UUID.randomUUID(), SOURCE_TOPIC, DLT_TOPIC, record.key(),
                        record.offset(), record.partition(), replayedBy, now, "FAILED",
                        failure.getMessage() == null ? "unknown error" : failure.getMessage()));
                failed++;
            }
        }

        return new DltReplayResponse(SOURCE_TOPIC, DLT_TOPIC, batch.size(), replayed, failed);
    }
}
