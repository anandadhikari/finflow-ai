package com.finflow.reconciliation.service;

import com.finflow.reconciliation.dto.BatchResultsResponse;
import com.finflow.reconciliation.dto.PageResponse;
import com.finflow.reconciliation.entity.MatchStatus;
import com.finflow.reconciliation.entity.ReconciliationResultEntity;
import com.finflow.reconciliation.entity.SettlementBatchEntity;
import com.finflow.reconciliation.exception.SettlementBatchNotFoundException;
import com.finflow.reconciliation.mapper.ReconciliationMapper;
import com.finflow.reconciliation.repository.ReconciliationResultRepository;
import com.finflow.reconciliation.repository.SettlementBatchRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
public class ReconciliationQueryService {

    private final SettlementBatchRepository batches;
    private final ReconciliationResultRepository results;
    private final ReconciliationMapper mapper;

    public ReconciliationQueryService(SettlementBatchRepository batches,
                                      ReconciliationResultRepository results,
                                      ReconciliationMapper mapper) {
        this.batches = batches;
        this.results = results;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public BatchResultsResponse batchResults(UUID batchId, MatchStatus matchStatus, int page, int size) {
        SettlementBatchEntity batch = batches.findById(batchId)
                .orElseThrow(() -> new SettlementBatchNotFoundException(batchId));

        Sort sort = Sort.by(Sort.Order.asc("transactionReference"), Sort.Order.asc("id"));
        PageRequest pageRequest = PageRequest.of(page, size, sort);
        Page<ReconciliationResultEntity> found = matchStatus == null
                ? results.findByBatchId(batchId, pageRequest)
                : results.findByBatchIdAndMatchStatus(batchId, matchStatus, pageRequest);

        return new BatchResultsResponse(
                mapper.toResponse(batch),
                findingsByStatus(batchId),
                PageResponse.from(found, mapper::toResponse));
    }

    /** Count of results per match status, in enum order, for the batch header. */
    @Transactional(readOnly = true)
    public Map<String, Long> findingsByStatus(UUID batchId) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (MatchStatus status : MatchStatus.values()) {
            counts.put(status.name(), 0L);
        }
        for (Object[] row : results.countByMatchStatus(batchId)) {
            counts.put(((MatchStatus) row[0]).name(), ((Number) row[1]).longValue());
        }
        return counts;
    }
}
