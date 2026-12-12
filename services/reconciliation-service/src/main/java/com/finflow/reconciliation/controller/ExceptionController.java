package com.finflow.reconciliation.controller;

import com.finflow.reconciliation.dto.AssignExceptionRequest;
import com.finflow.reconciliation.dto.ExceptionInsightsResponse;
import com.finflow.reconciliation.dto.ExceptionResponse;
import com.finflow.reconciliation.dto.IgnoreExceptionRequest;
import com.finflow.reconciliation.dto.PageResponse;
import com.finflow.reconciliation.dto.ReopenExceptionRequest;
import com.finflow.reconciliation.dto.ResolveExceptionRequest;
import com.finflow.reconciliation.entity.ExceptionSeverity;
import com.finflow.reconciliation.entity.ExceptionStatus;
import com.finflow.reconciliation.service.ExceptionInsightsService;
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
    private final ExceptionInsightsService insights;

    public ExceptionController(ExceptionService service, ExceptionInsightsService insights) {
        this.service = service;
        this.insights = insights;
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

    @GetMapping("/insights")
    @Operation(summary = "Aggregate exception facts",
            description = "Open counts by severity and category, plus the change in newly opened exceptions "
                    + "over the current window against the preceding one. Read by the AI assistant's portfolio "
                    + "questions; all numbers come from this service's table.")
    public ExceptionInsightsResponse insights(
            @RequestParam(defaultValue = "7") @Min(1) @Max(90) int days) {
        return insights.insights(days);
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

    @PatchMapping("/{id}/assignment")
    @Operation(summary = "Assign an exception",
            description = """
                    Sets the operator who owns an OPEN exception. A null or blank {@code assignedTo} unassigns it.
                    Assigning a closed exception returns 409.""")
    public ExceptionResponse assign(
            @PathVariable UUID id,
            @Valid @RequestBody AssignExceptionRequest request) {

        return service.assign(id, request.assignedTo());
    }

    @PatchMapping("/{id}/ignore")
    @Operation(summary = "Ignore an exception",
            description = """
                    Closes an OPEN exception as expected without claiming it was fixed; records the operator,
                    timestamp and notes exactly like a resolution. Ignoring it again returns 409.""")
    public ExceptionResponse ignore(
            @PathVariable UUID id,
            Authentication authentication,
            @Valid @RequestBody IgnoreExceptionRequest request) {

        return service.ignore(id, request.resolutionNotes(), authentication.getName());
    }

    @PatchMapping("/{id}/reopen")
    @Operation(summary = "Reopen an exception",
            description = """
                    Returns a RESOLVED or IGNORED exception to the OPEN queue, clears the resolution fields and
                    records the reason, the previous state and the authenticated operator in the reopen audit.
                    Reopening an OPEN exception returns 409.""")
    public ExceptionResponse reopen(
            @PathVariable UUID id,
            Authentication authentication,
            @Valid @RequestBody ReopenExceptionRequest request) {

        return service.reopen(id, request.reason(), authentication.getName());
    }
}
