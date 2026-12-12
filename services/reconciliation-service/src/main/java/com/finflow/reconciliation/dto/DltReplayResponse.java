package com.finflow.reconciliation.dto;

public record DltReplayResponse(
        String sourceTopic,
        String dltTopic,
        int requested,
        int replayed,
        int failed
) {
}
