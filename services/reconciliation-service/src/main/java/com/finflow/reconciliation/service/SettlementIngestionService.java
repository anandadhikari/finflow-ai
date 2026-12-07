package com.finflow.reconciliation.service;

import com.finflow.reconciliation.dto.SettlementBatchResponse;
import com.finflow.reconciliation.entity.SettlementBatchEntity;
import com.finflow.reconciliation.exception.InvalidSettlementFileException;
import com.finflow.reconciliation.mapper.ReconciliationMapper;
import com.finflow.reconciliation.repository.SettlementBatchRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Ingests a settlement file.
 *
 * <p>The batch reference is derived from source, business date and file checksum, so uploading the same
 * file twice returns the original batch (200) instead of creating a second one (201). Two identical
 * uploads racing each other are resolved by the unique constraint: the loser returns the winner's batch.
 */
@Service
public class SettlementIngestionService {

    private final SettlementCsvParser parser;
    private final SettlementBatchRepository batches;
    private final SettlementBatchWriter writer;
    private final ReconciliationMapper mapper;
    private final int maxRecords;

    public SettlementIngestionService(SettlementCsvParser parser,
                                      SettlementBatchRepository batches,
                                      SettlementBatchWriter writer,
                                      ReconciliationMapper mapper,
                                      @Value("${finflow.settlement.max-records:10000}") int maxRecords) {
        this.parser = parser;
        this.batches = batches;
        this.writer = writer;
        this.mapper = mapper;
        this.maxRecords = maxRecords;
    }

    public BatchCreationResult ingest(MultipartFile file, String source, LocalDate businessDate) {
        byte[] content = read(file);
        List<ParsedSettlementRecord> parsed = parser.parse(content, maxRecords);
        String checksum = sha256(content);
        String batchReference = batchReferenceFor(source, businessDate, checksum);

        Optional<SettlementBatchEntity> existing = batches.findByBatchReference(batchReference);
        if (existing.isPresent()) {
            return new BatchCreationResult(mapper.toResponse(existing.get()), false);
        }

        try {
            SettlementBatchEntity created = writer.create(batchReference, source, businessDate, checksum, parsed);
            return new BatchCreationResult(mapper.toResponse(created), true);
        } catch (DataIntegrityViolationException conflict) {
            SettlementBatchResponse winner = batches.findByBatchReference(batchReference)
                    .map(mapper::toResponse)
                    .orElseThrow(() -> conflict);
            return new BatchCreationResult(winner, false);
        }
    }

    private static byte[] read(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException failure) {
            throw new InvalidSettlementFileException(List.of("The uploaded file could not be read"));
        }
    }

    private static String batchReferenceFor(String source, LocalDate businessDate, String checksum) {
        String seed = source + "|" + businessDate + "|" + checksum;
        return "BATCH-" + sha256(seed.getBytes(StandardCharsets.UTF_8))
                .substring(0, 16)
                .toUpperCase(Locale.ROOT);
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is not available", impossible);
        }
    }
}
