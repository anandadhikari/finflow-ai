package com.finflow.reconciliation.service;

import com.finflow.reconciliation.entity.SettlementBatchEntity;
import com.finflow.reconciliation.entity.SettlementRecordEntity;
import com.finflow.reconciliation.repository.SettlementBatchRepository;
import com.finflow.reconciliation.repository.SettlementRecordRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Stores one batch and all of its records in a single transaction. A batch is therefore either fully
 * ingested or not stored at all, and the unique reference on the batch makes a re-upload of the same file
 * harmless.
 */
@Component
public class SettlementBatchWriter {

    private final SettlementBatchRepository batches;
    private final SettlementRecordRepository records;
    private final Clock clock;

    public SettlementBatchWriter(SettlementBatchRepository batches,
                                 SettlementRecordRepository records,
                                 Clock clock) {
        this.batches = batches;
        this.records = records;
        this.clock = clock;
    }

    @Transactional
    public SettlementBatchEntity create(String batchReference,
                                        String source,
                                        LocalDate businessDate,
                                        String fileChecksum,
                                        List<ParsedSettlementRecord> parsed) {
        Instant now = Instant.now(clock);
        SettlementBatchEntity batch = new SettlementBatchEntity(
                UUID.randomUUID(), batchReference, source, businessDate, fileChecksum, parsed.size(), now);
        batches.saveAndFlush(batch);

        records.saveAll(parsed.stream()
                .map(record -> new SettlementRecordEntity(
                        UUID.randomUUID(),
                        batch.getId(),
                        record.externalReference(),
                        record.transactionReference(),
                        record.amount(),
                        record.currency(),
                        record.settlementStatus(),
                        now))
                .toList());

        return batch;
    }
}
