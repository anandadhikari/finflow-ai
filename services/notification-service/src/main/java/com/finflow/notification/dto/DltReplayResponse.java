package com.finflow.notification.dto;

public record DltReplayResponse(
        String sourceTopic,
        String dltTopic,
        int requested,
        int replayed,
        int failed
) {
}
