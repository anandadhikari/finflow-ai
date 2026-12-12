package com.finflow.reconciliation.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** Events an administrator wants the outbox publisher to retry. Only terminal {@code FAILED} rows are eligible. */
public record OutboxRequeueRequest(
        @NotEmpty @Size(max = 100) List<@NotNull UUID> eventIds
) {
}
