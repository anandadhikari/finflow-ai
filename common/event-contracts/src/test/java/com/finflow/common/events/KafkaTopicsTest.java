package com.finflow.common.events;

import org.junit.jupiter.api.Test;

import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KafkaTopicsTest {

    @Test
    void businessTopicsMatchTheArchitectureAndAreUnique() {
        assertEquals(5, KafkaTopics.BUSINESS_TOPICS.size());
        assertEquals(5, new HashSet<>(KafkaTopics.BUSINESS_TOPICS).size());
        assertTrue(KafkaTopics.BUSINESS_TOPICS.contains(KafkaTopics.TRANSACTION_EVENTS));
        assertTrue(KafkaTopics.BUSINESS_TOPICS.contains(KafkaTopics.PAYMENT_EVENTS));
        assertTrue(KafkaTopics.BUSINESS_TOPICS.contains(KafkaTopics.SETTLEMENT_EVENTS));
        assertTrue(KafkaTopics.BUSINESS_TOPICS.contains(KafkaTopics.RECONCILIATION_EVENTS));
        assertTrue(KafkaTopics.BUSINESS_TOPICS.contains(KafkaTopics.NOTIFICATION_EVENTS));
    }

    @Test
    void deadLetterTopicAppendsTheAgreedSuffix() {
        assertEquals("transaction-events.DLT", KafkaTopics.deadLetterTopic(KafkaTopics.TRANSACTION_EVENTS));
        assertThrows(IllegalArgumentException.class, () -> KafkaTopics.deadLetterTopic(" "));
    }
}
