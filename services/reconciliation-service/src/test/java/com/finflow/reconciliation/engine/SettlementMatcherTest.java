package com.finflow.reconciliation.engine;

import com.finflow.reconciliation.entity.MatchStatus;
import com.finflow.reconciliation.entity.SettlementStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettlementMatcherTest {

    private final SettlementMatcher matcher = new SettlementMatcher();

    @Test
    void matchesReferenceAmountCurrencyAndStatus() {
        SettlementRecordView record = record("TXN-1", "2500.00", "INR", SettlementStatus.SETTLED);

        MatchFinding finding = matchOne(record, Map.of("TXN-1", internal("TXN-1", "2500.00", "INR", "SUCCESS")));

        assertEquals(MatchStatus.MATCHED, finding.status());
        assertNull(finding.reason());
        assertEquals(new BigDecimal("2500.00"), finding.expectedAmount());
        assertEquals(new BigDecimal("2500.00"), finding.actualAmount());
    }

    @Test
    void reportsAmountMismatchWithBothAmounts() {
        SettlementRecordView record = record("TXN-2", "2499.00", "INR", SettlementStatus.SETTLED);

        MatchFinding finding = matchOne(record, Map.of("TXN-2", internal("TXN-2", "2500.00", "INR", "SUCCESS")));

        assertEquals(MatchStatus.AMOUNT_MISMATCH, finding.status());
        assertEquals(new BigDecimal("2500.00"), finding.expectedAmount());
        assertEquals(new BigDecimal("2499.00"), finding.actualAmount());
    }

    @Test
    void treatsACurrencyDifferenceAsAnAmountMismatch() {
        SettlementRecordView record = record("TXN-3", "2500.00", "USD", SettlementStatus.SETTLED);

        MatchFinding finding = matchOne(record, Map.of("TXN-3", internal("TXN-3", "2500.00", "INR", "SUCCESS")));

        assertEquals(MatchStatus.AMOUNT_MISMATCH, finding.status());
        assertTrue(finding.reason().contains("USD"));
    }

    @Test
    void comparesAmountsByValueNotScale() {
        SettlementRecordView record = record("TXN-4", "2500", "INR", SettlementStatus.SETTLED);

        MatchFinding finding = matchOne(record, Map.of("TXN-4", internal("TXN-4", "2500.00", "INR", "SUCCESS")));

        assertEquals(MatchStatus.MATCHED, finding.status());
    }

    @Test
    void reportsAReferenceWithNoInternalTransaction() {
        MatchFinding finding = matchOne(
                record("TXN-UNKNOWN", "100.00", "INR", SettlementStatus.SETTLED), Map.of());

        assertEquals(MatchStatus.MISSING_INTERNAL, finding.status());
        assertNull(finding.expectedAmount());
        assertEquals(new BigDecimal("100.00"), finding.actualAmount());
    }

    @Test
    void reportsAnInternalTransactionThatIsNotSettledYet() {
        SettlementRecordView record = record("TXN-5", "100.00", "INR", SettlementStatus.SETTLED);

        MatchFinding finding = matchOne(record, Map.of("TXN-5", internal("TXN-5", "100.00", "INR", "PROCESSING")));

        assertEquals(MatchStatus.PENDING_TRANSACTION, finding.status());
        assertTrue(finding.reason().contains("PROCESSING"));
    }

    @Test
    void reportsASettlementTheSourceCallsPending() {
        SettlementRecordView record = record("TXN-6", "100.00", "INR", SettlementStatus.PENDING);

        MatchFinding finding = matchOne(record, Map.of("TXN-6", internal("TXN-6", "100.00", "INR", "SUCCESS")));

        assertEquals(MatchStatus.PENDING_SETTLEMENT, finding.status());
    }

    @Test
    void flagsEveryRecordOfARepeatedReferenceAsDuplicate() {
        List<SettlementRecordView> records = List.of(
                record("TXN-7", "100.00", "INR", SettlementStatus.SETTLED),
                record("TXN-7", "100.00", "INR", SettlementStatus.SETTLED));

        List<MatchFinding> findings = matcher.match(
                records, Map.of("TXN-7", internal("TXN-7", "100.00", "INR", "SUCCESS")), List.of());

        assertEquals(2, findings.size());
        assertTrue(findings.stream().allMatch(f -> f.status() == MatchStatus.DUPLICATE_SETTLEMENT));
        assertTrue(findings.get(0).reason().contains("2 times"));
    }

    @Test
    void reportsSettledInternalTransactionsMissingFromTheBatch() {
        List<SettlementRecordView> records =
                List.of(record("TXN-8", "100.00", "INR", SettlementStatus.SETTLED));

        List<MatchFinding> findings = matcher.match(
                records,
                Map.of(
                        "TXN-8", internal("TXN-8", "100.00", "INR", "SUCCESS"),
                        "TXN-9", internal("TXN-9", "300.00", "INR", "SUCCESS")),
                List.of(
                        internal("TXN-8", "100.00", "INR", "SUCCESS"),
                        internal("TXN-9", "300.00", "INR", "SUCCESS"),
                        internal("TXN-10", "400.00", "INR", "PROCESSING")));

        assertEquals(2, findings.size());
        MatchFinding missing = findings.get(1);
        assertEquals(MatchStatus.MISSING_IN_SETTLEMENT, missing.status());
        assertEquals("TXN-9", missing.transactionReference());
        assertNull(missing.settlementRecordId());
        assertNull(missing.actualAmount());
    }

    private MatchFinding matchOne(SettlementRecordView record, Map<String, InternalTransactionView> internal) {
        List<MatchFinding> findings = matcher.match(List.of(record), internal, List.of());
        assertEquals(1, findings.size());
        return findings.get(0);
    }

    private static SettlementRecordView record(String reference,
                                               String amount,
                                               String currency,
                                               SettlementStatus status) {
        return new SettlementRecordView(
                UUID.randomUUID(), "SET-" + reference, reference, new BigDecimal(amount), currency, status);
    }

    private static InternalTransactionView internal(String reference,
                                                    String amount,
                                                    String currency,
                                                    String status) {
        return new InternalTransactionView(reference, new BigDecimal(amount), currency, status);
    }
}
