package com.finflow.observability;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.autoconfigure.metrics.MeterRegistryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Shared observability wiring. Every service imports this and keeps only its own dashboards and alerts.
 *
 * <p>The metrics that matter here are the ones Micrometer produces without custom code: HTTP server requests
 * (rate, latency, status), the JVM, Hikari, Kafka clients and Spring Kafka listener metrics. The one thing this
 * configuration adds is the {@code application} tag, so a single Prometheus can query several services and still
 * tell them apart.
 *
 * <p>Tracing is Micrometer Tracing over OpenTelemetry: HTTP server spans are created automatically and exported
 * over OTLP to whatever {@code OTEL_EXPORTER_OTLP_ENDPOINT} points at. Sampling is a property, not a code path, so
 * a local run can keep every span while a shared environment samples a fraction.
 */
@Configuration(proxyBeanMethods = false)
public class FinflowObservabilityConfiguration {

    static final String APPLICATION_TAG = "application";

    @Bean
    MeterRegistryCustomizer<MeterRegistry> applicationTag(
            @Value("${spring.application.name:unknown}") String applicationName) {
        return registry -> registry.config().commonTags(APPLICATION_TAG, applicationName);
    }
}
