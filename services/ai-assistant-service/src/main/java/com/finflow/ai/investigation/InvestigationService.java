package com.finflow.ai.investigation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.ai.config.AiProperties;
import com.finflow.ai.dto.InvestigationRequest;
import com.finflow.ai.dto.InvestigationResponse;
import com.finflow.ai.exception.InvestigationNotFoundException;
import com.finflow.ai.facts.ExceptionFacts;
import com.finflow.ai.facts.ExceptionFactsProvider;
import com.finflow.ai.knowledge.KnowledgeSearchService;
import com.finflow.ai.knowledge.SearchHit;
import com.finflow.ai.llm.AnswerGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Hybrid investigation pipeline (AGENTS.md §8):
 *
 * <ol>
 *   <li>Java loads verified facts from the Reconciliation Service API.</li>
 *   <li>RAG retrieves runbook excerpts from pgvector.</li>
 *   <li>The model writes an explanation from those two inputs only.</li>
 *   <li>Java validates the answer's shape and fills {@code sources} itself.</li>
 * </ol>
 *
 * <p>Every step after the facts is best effort: retrieval, model and parsing failures end in the deterministic
 * fallback, so an operator always gets an answer and the core platform is never affected.
 */
@Service
public class InvestigationService {

    private static final Logger log = LoggerFactory.getLogger(InvestigationService.class);
    private static final String FALLBACK_MODEL = "fallback";
    private static final int MAX_HITS_IN_PROMPT = 5;
    private static final int MAX_CHARS_PER_EXCERPT = 1200;
    private static final int MAX_CHARS_PER_STORED_EXCERPT = 400;

    private final ExceptionFactsProvider factsProvider;
    private final KnowledgeSearchService searchService;
    private final AnswerGenerator answerGenerator;
    private final InvestigationAnswerParser parser;
    private final FallbackPlaybook playbook;
    private final InvestigationPrompts prompts;
    private final InvestigationRepository repository;
    private final ExecutorService executor;
    private final ObjectMapper objectMapper;
    private final AiProperties properties;
    private final Clock clock;

    public InvestigationService(ExceptionFactsProvider factsProvider,
                                KnowledgeSearchService searchService,
                                AnswerGenerator answerGenerator,
                                InvestigationAnswerParser parser,
                                FallbackPlaybook playbook,
                                InvestigationPrompts prompts,
                                InvestigationRepository repository,
                                ExecutorService executor,
                                ObjectMapper objectMapper,
                                AiProperties properties,
                                Clock clock) {
        this.factsProvider = factsProvider;
        this.searchService = searchService;
        this.answerGenerator = answerGenerator;
        this.parser = parser;
        this.playbook = playbook;
        this.prompts = prompts;
        this.repository = repository;
        this.executor = executor;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.clock = clock;
    }

    public InvestigationResponse investigate(InvestigationRequest request) {
        ExceptionFacts facts = factsProvider.fetch(request.exceptionId());

        String retrievalQuery = (request.question() + ' '
                + (facts.matchStatus() == null ? "" : facts.matchStatus())).strip();
        List<SearchHit> hits = bounded(
                () -> searchService.searchContext(retrievalQuery, properties.defaultTopK()),
                properties.retrievalTimeout(),
                "vector retrieval")
                .orElseGet(List::of);

        String systemPrompt = prompts.systemPrompt(factsBlock(facts), contextBlock(hits));
        Optional<ParsedAnswer> generated = bounded(
                () -> answerGenerator.generate(systemPrompt, prompts.userPrompt(request.question())),
                properties.chatTimeout(),
                "chat model")
                .flatMap(parser::parse);

        boolean degraded = generated.isEmpty();
        ParsedAnswer answer = generated.orElseGet(() -> playbook.degraded(facts));
        List<String> sources = hits.stream()
                .map(SearchHit::documentName)
                .distinct()
                .limit(MAX_HITS_IN_PROMPT)
                .toList();

        StoredInvestigation stored = new StoredInvestigation(
                UUID.randomUUID(),
                request.exceptionId(),
                request.question().strip(),
                facts.category() == null ? facts.matchStatus() : facts.category(),
                answer.summary(),
                answer.possibleCauses(),
                answer.recommendedActions(),
                sources,
                contextLines(hits),
                factsJson(facts),
                degraded ? FALLBACK_MODEL : properties.chatModel(),
                degraded,
                Instant.now(clock));
        repository.insert(stored);

        log.info("Investigation {} for exception {}: model={}, degraded={}, sources={}",
                stored.id(), stored.exceptionId(), stored.modelName(), degraded, sources.size());
        return toResponse(stored);
    }

    public InvestigationResponse find(UUID investigationId) {
        return repository.findById(investigationId)
                .map(InvestigationService::toResponse)
                .orElseThrow(() -> new InvestigationNotFoundException(investigationId));
    }

    private <T> Optional<T> bounded(Callable<T> task, Duration timeout, String description) {
        Future<T> future = executor.submit(task);
        try {
            return Optional.ofNullable(future.get(timeout.toMillis(), TimeUnit.MILLISECONDS));
        } catch (TimeoutException timedOut) {
            future.cancel(true);
            log.warn("{} exceeded {} ms; using the fallback", description, timeout.toMillis());
            return Optional.empty();
        } catch (ExecutionException failed) {
            Throwable cause = failed.getCause() == null ? failed : failed.getCause();
            log.warn("{} failed ({}); using the fallback", description, cause.getClass().getSimpleName());
            return Optional.empty();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    private static String factsBlock(ExceptionFacts facts) {
        return """
                exception id: %s
                transaction reference: %s
                match status: %s
                expected amount: %s
                settled amount: %s
                recorded mismatch reason: %s
                severity: %s
                exception status: %s
                batch: %s
                raised at: %s
                """.formatted(
                facts.id(),
                text(facts.transactionReference()),
                text(facts.matchStatus()),
                money(facts.expectedAmount()),
                money(facts.actualAmount()),
                text(facts.mismatchReason()),
                text(facts.severity()),
                text(facts.status()),
                facts.batchId() == null ? "unknown" : facts.batchId().toString(),
                facts.createdAt() == null ? "unknown" : facts.createdAt().toString());
    }

    private static String contextBlock(List<SearchHit> hits) {
        if (hits.isEmpty()) {
            return "(no documentation was retrieved)";
        }
        StringBuilder block = new StringBuilder();
        for (int index = 0; index < hits.size() && index < MAX_HITS_IN_PROMPT; index++) {
            SearchHit hit = hits.get(index);
            if (index > 0) {
                block.append('\n');
            }
            block.append('[').append(index + 1).append("] ")
                    .append(hit.documentName()).append(" (").append(hit.documentType()).append(")\n")
                    .append(truncate(hit.chunkContent(), MAX_CHARS_PER_EXCERPT))
                    .append('\n');
        }
        return block.toString().strip();
    }

    private static List<String> contextLines(List<SearchHit> hits) {
        return hits.stream()
                .limit(MAX_HITS_IN_PROMPT)
                .map(hit -> "%s [similarity %.3f]: %s".formatted(
                        hit.documentName(), hit.similarity(),
                        truncate(hit.chunkContent(), MAX_CHARS_PER_STORED_EXCERPT)))
                .toList();
    }

    private String factsJson(ExceptionFacts facts) {
        try {
            return objectMapper.writeValueAsString(facts);
        } catch (Exception failure) {
            log.warn("Could not serialise the facts of exception {} for the audit log", facts.id());
            return "{}";
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }

    private static String text(String value) {
        return value == null || value.isBlank() ? "unknown" : value;
    }

    private static String money(java.math.BigDecimal amount) {
        return amount == null ? "unknown" : amount.toPlainString();
    }

    private static InvestigationResponse toResponse(StoredInvestigation stored) {
        return new InvestigationResponse(
                stored.id(),
                stored.exceptionId(),
                stored.category(),
                stored.summary(),
                stored.possibleCauses(),
                stored.recommendedActions(),
                stored.sources(),
                stored.degraded(),
                stored.modelName(),
                stored.createdAt());
    }
}
