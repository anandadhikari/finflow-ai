package com.finflow.transaction.dto;

public record DltReplayResponse(
        String sourceTopic,
        String dltTopic,
        int requested,
        int replayed,
        int failed
) {
}
