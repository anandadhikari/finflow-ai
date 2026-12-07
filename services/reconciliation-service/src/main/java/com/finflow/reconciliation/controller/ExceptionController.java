package com.finflow.reconciliation.controller;

import com.finflow.reconciliation.dto.ExceptionResponse;
import com.finflow.reconciliation.dto.PageResponse;
import com.finflow.reconciliation.dto.ResolveExceptionRequest;
import com.finflow.reconciliation.entity.ExceptionSeverity;
import com.finflow.reconciliation.entity.ExceptionStatus;
import com.finflow.reconciliation.service.ExceptionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/reconciliation/exceptions")
@Validated
@Tag(name = "Reconciliation exceptions", description = "Exception work queue and resolution")
public class ExceptionController {

    private final ExceptionService service;

    public ExceptionController(ExceptionService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "List reconciliation exceptions",
            description = "Paginated, newest first. Every filter is optional and they combine with AND.")
    public PageResponse<ExceptionResponse> list(
            @RequestParam(required = false) ExceptionStatus status,
            @RequestParam(required = false) ExceptionSeverity severity,
            @RequestParam(required = false) @Size(max = 40) String category,
            @RequestParam(required = false) UUID batchId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {

        return service.search(status, severity, category, batchId, page, size);
    }

    @GetMapping("/{id}")
    @Operation(summary = "One exception",
            description = "The exception, its workflow state and the finding that raised it. Used by the AI "
                    + "assistant to load verified facts; it never reads this service's database.")
    public ExceptionResponse find(@PathVariable UUID id) {
        return service.find(id);
    }

    @PatchMapping("/{id}")
    @Operation(summary = "Resolve an exception",
            description = """
                    Closes an OPEN exception permanently: records the authenticated operator, the timestamp and
                    the resolution notes. Resolving an exception twice returns 409.""")
    public ExceptionResponse resolve(
            @PathVariable UUID id,
            Authentication authentication,
            @Valid @RequestBody ResolveExceptionRequest request) {

        return service.resolve(id, request.resolutionNotes(), authentication.getName());
    }
}
