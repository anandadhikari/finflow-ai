package com.finflow.common.events;

import java.util.List;

/**
 * Kafka topic names from the FinFlow architecture. Retry topic names are chosen per consumer
 * when that consumer is implemented. Dead-letter topics use {@link #DEAD_LETTER_SUFFIX}.
 */
public final class KafkaTopics {

    public static final String TRANSACTION_EVENTS = "transaction-events";
    public static final String PAYMENT_EVENTS = "payment-events";
    public static final String SETTLEMENT_EVENTS = "settlement-events";
    public static final String RECONCILIATION_EVENTS = "reconciliation-events";
    public static final String NOTIFICATION_EVENTS = "notification-events";
    public static final String DEAD_LETTER_SUFFIX = ".DLT";

    public static final List<String> BUSINESS_TOPICS = List.of(
            TRANSACTION_EVENTS,
            PAYMENT_EVENTS,
            SETTLEMENT_EVENTS,
            RECONCILIATION_EVENTS,
            NOTIFICATION_EVENTS
    );

    private KafkaTopics() {
    }

    public static String deadLetterTopic(String topic) {
        if (topic == null || topic.isBlank()) {
            throw new IllegalArgumentException("topic must not be blank");
        }
        return topic + DEAD_LETTER_SUFFIX;
    }
}
