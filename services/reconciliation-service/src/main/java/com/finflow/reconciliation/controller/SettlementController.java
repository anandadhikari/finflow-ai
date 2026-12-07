package com.finflow.reconciliation.controller;

import com.finflow.reconciliation.dto.SettlementBatchResponse;
import com.finflow.reconciliation.service.BatchCreationResult;
import com.finflow.reconciliation.service.SettlementIngestionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/settlements")
@Validated
@Tag(name = "Settlements", description = "Upload settlement files for reconciliation")
public class SettlementController {

    private final SettlementIngestionService service;

    public SettlementController(SettlementIngestionService service) {
        this.service = service;
    }

    @PostMapping("/upload")
    @Operation(summary = "Upload a settlement CSV",
            description = """
                    CSV columns: external_reference,transaction_reference,amount,currency,settlement_status
                    with settlement_status SETTLED or PENDING and an optional header line. Ingestion is
                    all-or-nothing; a single invalid row rejects the file with the line numbers.
                    Uploading identical content for the same source and business date returns 200 with the
                    existing batch instead of creating a second one.""")
    public ResponseEntity<SettlementBatchResponse> upload(
            @Parameter(description = "Settlement CSV file", required = true)
            @RequestParam("file") MultipartFile file,
            @Parameter(description = "Source system, for example GATEWAY_CSV", required = true)
            @RequestParam @NotBlank @Pattern(regexp = "^[A-Z][A-Z_]{1,29}$",
                    message = "source must be upper-case, for example GATEWAY_CSV") String source,
            @Parameter(description = "Business date the file settles", required = true)
            @RequestParam @NotNull @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDate) {

        BatchCreationResult result = service.ingest(file, source, businessDate);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result.batch());
    }
}
