package com.finflow.ai.investigation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Validates a model answer before anything reaches an operator. An answer is accepted only when it is a JSON
 * object with a non-blank {@code summary} and at least one cause or action; anything else is discarded and the
 * caller falls back to the deterministic answer. Models sometimes wrap JSON in prose or code fences, so the
 * object is extracted from the first {@code &#123;} to the last {@code &#125;} first.
 */
@Component
public class InvestigationAnswerParser {

    private static final int MAX_SUMMARY = 600;
    private static final int MAX_ITEM = 300;
    private static final int MAX_ITEMS = 8;

    private final ObjectMapper objectMapper;

    public InvestigationAnswerParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public Optional<ParsedAnswer> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return Optional.empty();
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(raw.substring(start, end + 1));
        } catch (Exception unreadable) {
            return Optional.empty();
        }
        if (root == null || !root.isObject()) {
            return Optional.empty();
        }

        String summary = text(root.get("summary"));
        if (summary == null) {
            return Optional.empty();
        }
        List<String> causes = items(root.get("possibleCauses"));
        List<String> actions = items(root.get("recommendedActions"));
        if (causes.isEmpty() && actions.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new ParsedAnswer(summary, causes, actions));
    }

    private static String text(JsonNode node) {
        if (node == null || !node.isTextual() || node.asText().isBlank()) {
            return null;
        }
        String value = node.asText().strip().replaceAll("\\s+", " ");
        return value.length() <= MAX_SUMMARY ? value : value.substring(0, MAX_SUMMARY);
    }

    private static List<String> items(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<String> items = new ArrayList<>();
        for (JsonNode item : node) {
            if (items.size() == MAX_ITEMS) {
                break;
            }
            if (!item.isTextual() || item.asText().isBlank()) {
                continue;
            }
            String value = item.asText().strip().replaceAll("\\s+", " ");
            items.add(value.length() <= MAX_ITEM ? value : value.substring(0, MAX_ITEM));
        }
        return List.copyOf(items);
    }
}
