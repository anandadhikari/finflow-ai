package com.finflow.reconciliation.controller;

import com.finflow.reconciliation.dto.BatchResultsResponse;
import com.finflow.reconciliation.dto.ReconciliationSummaryResponse;
import com.finflow.reconciliation.dto.RunReconciliationRequest;
import com.finflow.reconciliation.entity.MatchStatus;
import com.finflow.reconciliation.service.ReconciliationQueryService;
import com.finflow.reconciliation.service.ReconciliationRunner;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/reconciliation")
@Validated
@Tag(name = "Reconciliation", description = "Match settlement files against internal transactions")
public class ReconciliationController {

    private final ReconciliationRunner runner;
    private final ReconciliationQueryService queryService;

    public ReconciliationController(ReconciliationRunner runner, ReconciliationQueryService queryService) {
        this.runner = runner;
        this.queryService = queryService;
    }

    @PostMapping("/run")
    @Operation(summary = "Reconcile a settlement batch",
            description = "Deterministic matching: amount mismatch, missing internal transaction, missing "
                    + "settlement record, duplicate reference, pending transaction or pending settlement. "
                    + "Running an already completed batch returns its stored summary.")
    public ReconciliationSummaryResponse run(@Valid @RequestBody RunReconciliationRequest request) {
        return runner.run(request.batchId());
    }

    @GetMapping("/batches/{id}")
    @Operation(summary = "Batch results",
            description = "Batch header, result counts by match status, and one page of results.")
    public BatchResultsResponse batchResults(
            @PathVariable UUID id,
            @RequestParam(required = false) MatchStatus matchStatus,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {

        return queryService.batchResults(id, matchStatus, page, size);
    }
}
