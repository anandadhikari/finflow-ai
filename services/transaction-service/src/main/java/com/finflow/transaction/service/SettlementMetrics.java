package com.finflow.transaction.service;

import com.finflow.transaction.entity.TransactionStatus;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Records how long a transaction took from creation to a terminal decision, tagged by that decision.
 *
 * <p>The value is the business latency an operator cares about: the time between the customer's request and the
 * final state. It is recorded by the saga code when Java makes the decision, not estimated from logs.
 */
@Component
public class SettlementMetrics {

    static final String TIMER_NAME = "finflow.transaction.settlement";

    private final Timer success;
    private final Timer failed;
    private final Timer cancelled;

    public SettlementMetrics(MeterRegistry meterRegistry) {
        this.success = timer(meterRegistry, TransactionStatus.SUCCESS);
        this.failed = timer(meterRegistry, TransactionStatus.FAILED);
        this.cancelled = timer(meterRegistry, TransactionStatus.CANCELLED);
    }

    /** Records one terminal transition. Other statuses are ignored; only terminal decisions are measured. */
    public void record(TransactionStatus status, Duration duration) {
        Timer timer = switch (status) {
            case SUCCESS -> success;
            case FAILED -> failed;
            case CANCELLED -> cancelled;
            default -> null;
        };
        if (timer != null && duration != null && !duration.isNegative()) {
            timer.record(duration);
        }
    }

    private static Timer timer(MeterRegistry registry, TransactionStatus status) {
        return Timer.builder(TIMER_NAME)
                .description("Time from transaction creation to a terminal status")
                .tag("status", status.name())
                .register(registry);
    }
}
