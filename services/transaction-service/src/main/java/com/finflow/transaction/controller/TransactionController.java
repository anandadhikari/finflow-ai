package com.finflow.transaction.controller;

import com.finflow.transaction.dto.CreationResult;
import com.finflow.transaction.dto.CreateTransactionRequest;
import com.finflow.transaction.dto.PageResponse;
import com.finflow.transaction.dto.TransactionEventResponse;
import com.finflow.transaction.dto.TransactionResponse;
import com.finflow.transaction.entity.TransactionStatus;
import com.finflow.transaction.service.TransactionSearchCriteria;
import com.finflow.transaction.service.TransactionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/transactions")
@Validated
@Tag(name = "Transactions", description = "Create, read, search and cancel transactions")
public class TransactionController {

    private final TransactionService service;

    public TransactionController(TransactionService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(summary = "Create a transaction",
            description = "Returns 201 with the new transaction, or 200 with the original when the "
                    + "Idempotency-Key was already used by this customer.")
    public ResponseEntity<TransactionResponse> create(
            @Parameter(description = "Caller-supplied key, unique per customer", required = true)
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) String idempotencyKey,
            @Valid @RequestBody CreateTransactionRequest request) {

        CreationResult result = service.create(request, idempotencyKey);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result.transaction());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a transaction by id")
    public TransactionResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    @GetMapping
    @Operation(summary = "Search transactions",
            description = "All filters are optional and combine with AND. Results are newest first.")
    public PageResponse<TransactionResponse> search(
            @RequestParam(required = false) TransactionStatus status,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant createdFrom,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant createdTo,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {

        TransactionSearchCriteria criteria =
                new TransactionSearchCriteria(status, customerId, createdFrom, createdTo);
        return service.search(criteria, page, size);
    }

    @GetMapping("/{id}/events")
    @Operation(summary = "Event history of a transaction",
            description = "Events recorded in the transactional outbox for this transaction, oldest first. "
                    + "An event with no publishedAt is still waiting for Kafka.")
    public List<TransactionEventResponse> events(@PathVariable UUID id) {
        return service.history(id);
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel a transaction",
            description = "Cancels a CREATED or PROCESSING transaction. A PROCESSING payment that settles "
                    + "afterwards is refunded by the saga. A SUCCESS transaction returns 409; use /refund.")
    public TransactionResponse cancel(@PathVariable UUID id) {
        return service.cancel(id);
    }

    @PostMapping("/{id}/refund")
    @Operation(summary = "Refund a settled transaction",
            description = "Cancels a SUCCESS transaction and asks the Payment Service to compensate the charge. "
                    + "refundedAt is set when the gateway confirms the refund. Other states return 409.")
    public TransactionResponse refund(@PathVariable UUID id) {
        return service.refund(id);
    }
}
