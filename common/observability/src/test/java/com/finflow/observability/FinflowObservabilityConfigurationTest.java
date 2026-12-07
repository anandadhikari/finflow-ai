package com.finflow.observability;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FinflowObservabilityConfigurationTest {

    @Test
    void tagsEveryMeterWithTheApplicationName() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();

        new FinflowObservabilityConfiguration().applicationTag("payment-service").customize(registry);
        registry.counter("finflow.payments").increment();

        assertEquals("payment-service",
                registry.get("finflow.payments").counter().getId().getTag("application"));
    }

    @Test
    void fallsBackToAnExplicitUnknownNameSoServicesStayDistinguishable() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();

        new FinflowObservabilityConfiguration().applicationTag("unknown").customize(registry);
        registry.counter("finflow.payments").increment();

        assertEquals("unknown",
                registry.get("finflow.payments").counter().getId().getTag("application"));
    }
}
