package com.finflow.ai.investigation;

import java.util.List;

/** The validated shape of a model answer. */
public record ParsedAnswer(String summary, List<String> possibleCauses, List<String> recommendedActions) {
}
