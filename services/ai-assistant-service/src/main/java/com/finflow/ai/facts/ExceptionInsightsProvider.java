package com.finflow.ai.facts;

/** Port for verified exception aggregates used by portfolio questions. */
public interface ExceptionInsightsProvider {

    /** @param days rolling window, 1 to 90 */
    ExceptionInsights fetch(int days);
}
