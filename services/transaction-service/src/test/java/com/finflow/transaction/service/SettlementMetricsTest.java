package com.finflow.transaction.service;

import com.finflow.transaction.entity.TransactionStatus;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SettlementMetricsTest {

    @Test
    void recordsTheTimeToASuccessfulSettlement() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        SettlementMetrics metrics = new SettlementMetrics(registry);

        metrics.record(TransactionStatus.SUCCESS, Duration.ofSeconds(4));
        metrics.record(TransactionStatus.SUCCESS, Duration.ofSeconds(6));

        Timer timer = registry.get(SettlementMetrics.TIMER_NAME).tag("status", "SUCCESS").timer();
        assertEquals(2, timer.count());
        assertEquals(10.0, timer.totalTime(java.util.concurrent.TimeUnit.SECONDS));
    }

    @Test
    void ignoresNonTerminalStatuses() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        SettlementMetrics metrics = new SettlementMetrics(registry);

        metrics.record(TransactionStatus.PROCESSING, Duration.ofSeconds(4));

        assertNull(registry.find(SettlementMetrics.TIMER_NAME).tag("status", "PROCESSING").timer(),
                "only terminal statuses are measured");
    }
}
