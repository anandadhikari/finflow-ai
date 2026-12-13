package com.finflow.payment.dto;

/**
 * Summary of an authorized DLT replay action.
 */
public record DltReplayResponse(
        String sourceTopic,
        String dltTopic,
        int requested,
        int replayed,
        int failed
) {
}
