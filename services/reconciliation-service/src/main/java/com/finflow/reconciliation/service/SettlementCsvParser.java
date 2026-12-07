package com.finflow.reconciliation.service;

import com.finflow.reconciliation.entity.SettlementStatus;
import com.finflow.reconciliation.exception.InvalidSettlementFileException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Strict parser for settlement CSV files.
 *
 * <p>Format: {@code external_reference,transaction_reference,amount,currency,settlement_status}, one record
 * per line, optional header. Values are never quoted, so a stray comma is a hard error rather than silently
 * shifting the columns. Every problem in the file is reported at once with its line number.
 */
@Component
public class SettlementCsvParser {

    private static final int COLUMN_COUNT = 5;
    private static final int MAX_REPORTED_PROBLEMS = 20;
    private static final int MAX_EXTERNAL_REFERENCE_LENGTH = 64;
    private static final int MAX_TRANSACTION_REFERENCE_LENGTH = 50;
    private static final Pattern CURRENCY = Pattern.compile("^[A-Z]{3}$");
    private static final List<String> HEADER = List.of(
            "external_reference", "transaction_reference", "amount", "currency", "settlement_status");

    public List<ParsedSettlementRecord> parse(byte[] content, int maxRecords) {
        if (content == null || content.length == 0) {
            throw new InvalidSettlementFileException(List.of("The file is empty"));
        }

        String text = new String(content, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }

        List<ParsedSettlementRecord> records = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        Set<String> externalReferences = new HashSet<>();
        boolean firstLineSeen = false;
        int lineNumber = 0;

        for (String rawLine : text.split("\r?\n", -1)) {
            lineNumber++;
            if (rawLine.isBlank()) {
                continue;
            }

            List<String> cells = Arrays.stream(rawLine.split(",", -1)).map(String::trim).toList();
            if (!firstLineSeen) {
                firstLineSeen = true;
                if (isHeader(cells)) {
                    continue;
                }
            }

            if (problems.size() >= MAX_REPORTED_PROBLEMS) {
                continue;
            }
            if (records.size() >= maxRecords) {
                problems.add("The file has more than %d records".formatted(maxRecords));
                break;
            }
            parseLine(cells, lineNumber, externalReferences, records, problems);
        }

        if (!problems.isEmpty()) {
            throw new InvalidSettlementFileException(problems);
        }
        if (records.isEmpty()) {
            throw new InvalidSettlementFileException(List.of("The file contains no settlement records"));
        }
        return records;
    }

    private static void parseLine(List<String> cells,
                                  int lineNumber,
                                  Set<String> externalReferences,
                                  List<ParsedSettlementRecord> records,
                                  List<String> problems) {
        if (cells.size() != COLUMN_COUNT) {
            problems.add("line %d: expected %d columns, found %d"
                    .formatted(lineNumber, COLUMN_COUNT, cells.size()));
            return;
        }

        String externalReference = cells.get(0);
        String transactionReference = cells.get(1);
        String amountText = cells.get(2);
        String currency = cells.get(3);
        String statusText = cells.get(4);
        int problemsBefore = problems.size();

        if (externalReference.isBlank() || externalReference.length() > MAX_EXTERNAL_REFERENCE_LENGTH) {
            problems.add("line %d: external_reference is required and at most %d characters"
                    .formatted(lineNumber, MAX_EXTERNAL_REFERENCE_LENGTH));
        } else if (!externalReferences.add(externalReference)) {
            problems.add("line %d: external_reference %s appears more than once in the file"
                    .formatted(lineNumber, externalReference));
        }

        if (transactionReference.isBlank() || transactionReference.length() > MAX_TRANSACTION_REFERENCE_LENGTH) {
            problems.add("line %d: transaction_reference is required and at most %d characters"
                    .formatted(lineNumber, MAX_TRANSACTION_REFERENCE_LENGTH));
        }

        BigDecimal amount = null;
        try {
            amount = new BigDecimal(amountText);
            if (amount.scale() > 2) {
                problems.add("line %d: amount must have at most 2 decimals".formatted(lineNumber));
            } else if (amount.signum() <= 0) {
                problems.add("line %d: amount must be greater than zero".formatted(lineNumber));
            } else if (amount.precision() - amount.scale() > 17) {
                problems.add("line %d: amount must fit NUMERIC(19,2)".formatted(lineNumber));
            }
        } catch (NumberFormatException notANumber) {
            problems.add("line %d: amount '%s' is not a number".formatted(lineNumber, amountText));
        }

        if (!CURRENCY.matcher(currency).matches()) {
            problems.add("line %d: currency must be a 3-letter ISO code such as INR".formatted(lineNumber));
        }

        SettlementStatus status = null;
        try {
            status = SettlementStatus.valueOf(statusText.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknownStatus) {
            problems.add("line %d: settlement_status must be SETTLED or PENDING".formatted(lineNumber));
        }

        if (problems.size() == problemsBefore) {
            records.add(new ParsedSettlementRecord(
                    externalReference, transactionReference, amount, currency, status, lineNumber));
        }
    }

    private static boolean isHeader(List<String> cells) {
        if (cells.size() != COLUMN_COUNT) {
            return false;
        }
        for (int i = 0; i < COLUMN_COUNT; i++) {
            if (!HEADER.get(i).equalsIgnoreCase(cells.get(i))) {
                return false;
            }
        }
        return true;
    }
}
