package com.finflow.reconciliation.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class ClockConfig {

    /** All timestamps are UTC; tests replace this bean with a fixed clock. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
