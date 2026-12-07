package com.finflow.reconciliation.engine;

import com.finflow.reconciliation.entity.MatchStatus;
import com.finflow.reconciliation.entity.SettlementStatus;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic settlement matching. No I/O, no AI, no clock: it turns settlement records and internal
 * transactions into findings, which makes it fully unit-testable and keeps financial truth in Java.
 *
 * <p>Rules, in order, per settlement record:
 * <ol>
 *   <li>reference appears more than once in the batch → {@code DUPLICATE_SETTLEMENT} (nothing is matched
 *       automatically for an ambiguous reference)</li>
 *   <li>no internal transaction with the reference → {@code MISSING_INTERNAL}</li>
 *   <li>currency differs → {@code AMOUNT_MISMATCH}</li>
 *   <li>amount differs → {@code AMOUNT_MISMATCH}</li>
 *   <li>internal transaction not settled → {@code PENDING_TRANSACTION}</li>
 *   <li>settlement source reports pending → {@code PENDING_SETTLEMENT}</li>
 *   <li>otherwise → {@code MATCHED}</li>
 * </ol>
 *
 * <p>Then every settled internal transaction for the batch's business date that no record references
 * becomes {@code MISSING_IN_SETTLEMENT}.
 */
@Component
public class SettlementMatcher {

    public List<MatchFinding> match(List<SettlementRecordView> records,
                                    Map<String, InternalTransactionView> internalByReference,
                                    Collection<InternalTransactionView> internalForBusinessDate) {
        List<MatchFinding> findings = new ArrayList<>();
        Map<String, Long> occurrences = occurrences(records);

        for (SettlementRecordView record : records) {
            if (occurrences.get(record.transactionReference()) > 1) {
                findings.add(new MatchFinding(
                        MatchStatus.DUPLICATE_SETTLEMENT,
                        record.settlementRecordId(),
                        record.transactionReference(),
                        "Reference appears %d times in the batch".formatted(
                                occurrences.get(record.transactionReference())),
                        null,
                        record.amount()));
                continue;
            }

            InternalTransactionView internal = internalByReference.get(record.transactionReference());
            if (internal == null) {
                findings.add(new MatchFinding(
                        MatchStatus.MISSING_INTERNAL,
                        record.settlementRecordId(),
                        record.transactionReference(),
                        "No internal transaction with this reference",
                        null,
                        record.amount()));
                continue;
            }

            if (!internal.currency().equals(record.currency())) {
                findings.add(new MatchFinding(
                        MatchStatus.AMOUNT_MISMATCH,
                        record.settlementRecordId(),
                        record.transactionReference(),
                        "Currency %s does not match internal currency %s"
                                .formatted(record.currency(), internal.currency()),
                        internal.amount(),
                        record.amount()));
                continue;
            }

            if (internal.amount().compareTo(record.amount()) != 0) {
                findings.add(new MatchFinding(
                        MatchStatus.AMOUNT_MISMATCH,
                        record.settlementRecordId(),
                        record.transactionReference(),
                        "Settled amount differs from the transaction amount",
                        internal.amount(),
                        record.amount()));
                continue;
            }

            if (!internal.settled()) {
                findings.add(new MatchFinding(
                        MatchStatus.PENDING_TRANSACTION,
                        record.settlementRecordId(),
                        record.transactionReference(),
                        "Internal transaction is %s".formatted(internal.status()),
                        internal.amount(),
                        record.amount()));
                continue;
            }

            if (record.settlementStatus() == SettlementStatus.PENDING) {
                findings.add(new MatchFinding(
                        MatchStatus.PENDING_SETTLEMENT,
                        record.settlementRecordId(),
                        record.transactionReference(),
                        "Settlement source reports the record as pending",
                        internal.amount(),
                        record.amount()));
                continue;
            }

            findings.add(new MatchFinding(
                    MatchStatus.MATCHED,
                    record.settlementRecordId(),
                    record.transactionReference(),
                    null,
                    internal.amount(),
                    record.amount()));
        }

        findings.addAll(missingInSettlement(records, internalForBusinessDate));
        return findings;
    }

    private static List<MatchFinding> missingInSettlement(List<SettlementRecordView> records,
                                                          Collection<InternalTransactionView> internalForDate) {
        Set<String> referenced = new HashSet<>();
        records.forEach(record -> referenced.add(record.transactionReference()));

        List<MatchFinding> findings = new ArrayList<>();
        for (InternalTransactionView internal : internalForDate) {
            if (internal.settled() && !referenced.contains(internal.transactionReference())) {
                findings.add(new MatchFinding(
                        MatchStatus.MISSING_IN_SETTLEMENT,
                        null,
                        internal.transactionReference(),
                        "Settled transaction has no record in this batch",
                        internal.amount(),
                        null));
            }
        }
        return findings;
    }

    private static Map<String, Long> occurrences(List<SettlementRecordView> records) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (SettlementRecordView record : records) {
            counts.merge(record.transactionReference(), 1L, Long::sum);
        }
        return counts;
    }
}
