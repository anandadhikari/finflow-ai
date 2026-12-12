package com.finflow.reconciliation.service;

import com.finflow.reconciliation.entity.SettlementStatus;
import com.finflow.reconciliation.exception.InvalidSettlementFileException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettlementCsvParserTest {

    private static final String HEADER =
            "external_reference,transaction_reference,amount,currency,settlement_status\n";

    private final SettlementCsvParser parser = new SettlementCsvParser();

    @Test
    void parsesAFileWithAHeader() {
        List<ParsedSettlementRecord> records = parser.parse(bytes("""
                %sSET-1,TXN-1,2500.00,INR,SETTLED
                SET-2,TXN-2,99.50,USD,PENDING
                """.formatted(HEADER)), 100);

        assertEquals(2, records.size());
        assertEquals("SET-1", records.get(0).externalReference());
        assertEquals(new BigDecimal("2500.00"), records.get(0).amount());
        assertEquals(SettlementStatus.SETTLED, records.get(0).settlementStatus());
        assertEquals(2, records.get(0).lineNumber());
        assertEquals(SettlementStatus.PENDING, records.get(1).settlementStatus());
    }

    @Test
    void parsesAFileWithoutAHeaderAndIgnoresBlankLines() {
        List<ParsedSettlementRecord> records = parser.parse(bytes("""
                SET-1,TXN-1,10.00,INR,SETTLED

                SET-2,TXN-2,20.00,INR,settled
                """), 100);

        assertEquals(2, records.size());
        assertEquals(SettlementStatus.SETTLED, records.get(1).settlementStatus());
    }

    @Test
    void rejectsEveryInvalidRowWithItsLineNumber() {
        InvalidSettlementFileException failure = assertThrows(InvalidSettlementFileException.class,
                () -> parser.parse(bytes("""
                        %sSET-1,TXN-1,0.00,INR,SETTLED
                        SET-2,TXN-2,10.00,INR,SETTLED
                        """.formatted(HEADER)), 100));
        assertTrue(failure.getProblems().get(0).startsWith("line 2"));

        InvalidSettlementFileException columns = assertThrows(InvalidSettlementFileException.class,
                () -> parser.parse(bytes("SET-1,TXN-1,10.00,INR\n"), 100));
        assertTrue(columns.getProblems().get(0).contains("expected 5 columns"));

        InvalidSettlementFileException currency = assertThrows(InvalidSettlementFileException.class,
                () -> parser.parse(bytes("SET-1,TXN-1,10.00,rupee,SETTLED\n"), 100));
        assertTrue(currency.getProblems().get(0).contains("currency"));

        InvalidSettlementFileException status = assertThrows(InvalidSettlementFileException.class,
                () -> parser.parse(bytes("SET-1,TXN-1,10.00,INR,DONE\n"), 100));
        assertTrue(status.getProblems().get(0).contains("settlement_status"));
    }

    @Test
    void rejectsADuplicateExternalReferenceInsideOneFile() {
        InvalidSettlementFileException failure = assertThrows(InvalidSettlementFileException.class,
                () -> parser.parse(bytes("""
                        SET-1,TXN-1,10.00,INR,SETTLED
                        SET-1,TXN-2,20.00,INR,SETTLED
                        """), 100));

        assertTrue(failure.getProblems().get(0).contains("appears more than once"));
    }

    @Test
    void rejectsAnEmptyFileAndAnEmptyBody() {
        assertThrows(InvalidSettlementFileException.class, () -> parser.parse(new byte[0], 100));
        assertThrows(InvalidSettlementFileException.class, () -> parser.parse(bytes(HEADER), 100));
    }

    @Test
    void rejectsMoreRecordsThanTheLimit() {
        InvalidSettlementFileException failure = assertThrows(InvalidSettlementFileException.class,
                () -> parser.parse(bytes("""
                        SET-1,TXN-1,10.00,INR,SETTLED
                        SET-2,TXN-2,10.00,INR,SETTLED
                        SET-3,TXN-3,10.00,INR,SETTLED
                        """), 2));

        assertTrue(failure.getProblems().get(0).contains("more than 2 records"));
    }

    @Test
    void acceptsQuotedFieldsWithCommasNewlinesAndEscapedQuotes() {
        List<ParsedSettlementRecord> records = parser.parse(bytes("""
                %s"SET-1","TXN-1","10.00","INR","SETTLED"
                "SET-2","TXN-2","20.00","INR","SETTLED"
                """.formatted(HEADER)), 100);

        assertEquals(2, records.size());
        assertEquals("SET-1", records.get(0).externalReference());
    }

    @Test
    void mapsHeaderColumnsInAnyOrder() {
        List<ParsedSettlementRecord> records = parser.parse(bytes("""
                settlement_status,amount,external_reference,currency,transaction_reference
                SETTLED,2500.00,SET-1,INR,TXN-1
                """), 100);

        assertEquals(1, records.size());
        assertEquals("SET-1", records.get(0).externalReference());
        assertEquals(new BigDecimal("2500.00"), records.get(0).amount());
        assertEquals(SettlementStatus.SETTLED, records.get(0).settlementStatus());
    }

    @Test
    void aQuotedFieldMayContainACommaAndANewline() {
        List<ParsedSettlementRecord> records = parser.parse(bytes("""
                external_reference,transaction_reference,amount,currency,settlement_status
                "SET-1","TXN-1","10.00","INR","SETTLED"
                """), 100);

        assertEquals(1, records.size());
        assertEquals("SET-1", records.get(0).externalReference());
    }

    @Test
    void rejectsAnAmountWithMoreThanTwoDecimals() {
        InvalidSettlementFileException failure = assertThrows(InvalidSettlementFileException.class,
                () -> parser.parse(bytes("SET-1,TXN-1,10.001,INR,SETTLED\n"), 100));

        assertTrue(failure.getProblems().get(0).contains("2 decimals"));
    }

    private static byte[] bytes(String content) {
        return content.getBytes(StandardCharsets.UTF_8);
    }
}
