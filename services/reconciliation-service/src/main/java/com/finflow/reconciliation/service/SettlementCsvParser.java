package com.finflow.reconciliation.service;

import com.finflow.reconciliation.entity.SettlementStatus;
import com.finflow.reconciliation.exception.InvalidSettlementFileException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Parser for settlement CSV files.
 *
 * <p>The canonical order is {@code external_reference,transaction_reference,amount,currency,settlement_status}.
 * Fields may be quoted with {@code "}; a quoted field may contain commas, newlines and doubled quotes. When the
 * first row is a header, its columns are mapped by name, so a source with a different column order needs no code
 * change. Without a header the canonical order is required.
 *
 * <p>Every problem in the file is reported at once with the line number where its record starts.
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

        List<String> problems = new ArrayList<>();
        List<CsvRow> rows = rows(text, problems);
        List<ParsedSettlementRecord> records = new ArrayList<>();
        Set<String> externalReferences = new HashSet<>();
        int[] columnIndexes = canonicalIndexes();
        boolean headerSeen = false;

        for (CsvRow row : rows) {
            if (row.cells().stream().allMatch(String::isBlank)) {
                continue;
            }
            if (!headerSeen) {
                headerSeen = true;
                int[] mapped = headerIndexes(row.cells());
                if (mapped != null) {
                    columnIndexes = mapped;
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
            parseLine(row.cells(), row.lineNumber(), columnIndexes, externalReferences, records, problems);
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
                                  int[] columns,
                                  Set<String> externalReferences,
                                  List<ParsedSettlementRecord> records,
                                  List<String> problems) {
        if (cells.size() != COLUMN_COUNT) {
            problems.add("line %d: expected %d columns, found %d"
                    .formatted(lineNumber, COLUMN_COUNT, cells.size()));
            return;
        }

        String externalReference = cells.get(columns[0]);
        String transactionReference = cells.get(columns[1]);
        String amountText = cells.get(columns[2]);
        String currency = cells.get(columns[3]);
        String statusText = cells.get(columns[4]);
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

    /**
     * Parses records according to RFC 4180 quoting. A record starts on the line where its first field starts, so
     * an embedded newline does not shift the line number reported for a bad row.
     */
    private static List<CsvRow> rows(String text, List<String> problems) {
        List<CsvRow> rows = new ArrayList<>();
        List<String> cells = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        int line = 1;
        int recordLine = 1;
        boolean quoted = false;

        for (int index = 0; index < text.length(); index++) {
            char current = text.charAt(index);
            if (quoted) {
                if (current == '"') {
                    if (index + 1 < text.length() && text.charAt(index + 1) == '"') {
                        field.append('"');
                        index++;
                    } else {
                        quoted = false;
                    }
                } else {
                    if (current == '\n') {
                        line++;
                    }
                    field.append(current);
                }
                continue;
            }

            if (current == '"' && field.isEmpty()) {
                quoted = true;
            } else if (current == ',') {
                cells.add(field.toString().trim());
                field.setLength(0);
            } else if (current == '\n') {
                cells.add(field.toString().trim());
                field.setLength(0);
                rows.add(new CsvRow(List.copyOf(cells), recordLine));
                cells.clear();
                line++;
                recordLine = line;
            } else if (current == '\r') {
                // Consumed by the following \n; a lone CR is treated as whitespace by the trim in parseLine.
            } else {
                field.append(current);
            }
        }

        if (quoted) {
            problems.add("line %d: quoted field is not closed".formatted(recordLine));
            return rows;
        }
        if (!field.isEmpty() || !cells.isEmpty()) {
            cells.add(field.toString().trim());
            rows.add(new CsvRow(List.copyOf(cells), recordLine));
        }
        return rows;
    }

    private static int[] canonicalIndexes() {
        int[] indexes = new int[COLUMN_COUNT];
        for (int index = 0; index < COLUMN_COUNT; index++) {
            indexes[index] = index;
        }
        return indexes;
    }

    /**
     * @return the source index of each canonical column, or null when the row is not a header
     */
    private static int[] headerIndexes(List<String> cells) {
        if (cells.size() != COLUMN_COUNT) {
            return null;
        }
        Map<String, Integer> byName = new HashMap<>();
        for (int index = 0; index < cells.size(); index++) {
            byName.put(cells.get(index).trim().toLowerCase(Locale.ROOT), index);
        }
        if (!byName.keySet().containsAll(HEADER)) {
            return null;
        }
        int[] indexes = new int[COLUMN_COUNT];
        for (int index = 0; index < COLUMN_COUNT; index++) {
            indexes[index] = byName.get(HEADER.get(index));
        }
        return indexes;
    }

    private record CsvRow(List<String> cells, int lineNumber) {
    }
}
