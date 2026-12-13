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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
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

    public InvestigationResponse investigate(InvestigationRequest request, String role) {
        ExceptionFacts facts = factsProvider.fetch(request.exceptionId());
        String question = request.question().strip();
        String questionHash = questionHash(request.exceptionId(), question, role);
        Instant now = Instant.now(clock);

        Optional<StoredInvestigation> reusable = repository.findReusable(
                request.exceptionId(), questionHash, now.minus(properties.cacheTtl()));
        if (reusable.isPresent()) {
            StoredInvestigation previous = reusable.get();
            StoredInvestigation audit = new StoredInvestigation(
                    UUID.randomUUID(),
                    request.exceptionId(),
                    question,
                    questionHash,
                    facts.category() == null ? facts.matchStatus() : facts.category(),
                    previous.summary(),
                    previous.possibleCauses(),
                    previous.recommendedActions(),
                    previous.sources(),
                    previous.contextLines(),
                    factsJson(facts),
                    previous.modelName(),
                    false,
                    true,
                    now);
            repository.insert(audit);
            log.info("Investigation {} reused {} for exception {} (TTL {})",
                    audit.id(), previous.id(), request.exceptionId(), properties.cacheTtl());
            return toResponse(audit);
        }

        String retrievalQuery = (request.question() + ' '
                + (facts.matchStatus() == null ? "" : facts.matchStatus())).strip();
        List<SearchHit> hits = bounded(
                () -> searchService.searchContext(retrievalQuery, properties.defaultTopK(), role),
                properties.retrievalTimeout(),
                "vector retrieval")
                .orElseGet(List::of);

        String systemPrompt = prompts.systemPrompt(
                InvestigationPromptInputs.factsBlock(facts),
                InvestigationPromptInputs.contextBlock(
                        hits.stream().map(InvestigationPromptInputs.Excerpt::of).toList()));
        Optional<ParsedAnswer> generated = bounded(
                () -> answerGenerator.generate(systemPrompt, prompts.userPrompt(request.question())),
                properties.chatTimeout(),
                "chat model")
                .flatMap(parser::parse)
                .filter(answer -> agreesWithFacts(facts, answer));

        boolean degraded = generated.isEmpty();
        ParsedAnswer answer = generated.orElseGet(() -> playbook.degraded(facts));
        List<String> sources = hits.stream()
                .map(SearchHit::documentName)
                .distinct()
                .limit(InvestigationPromptInputs.MAX_HITS_IN_PROMPT)
                .toList();

        StoredInvestigation stored = new StoredInvestigation(
                UUID.randomUUID(),
                request.exceptionId(),
                question,
                questionHash,
                facts.category() == null ? facts.matchStatus() : facts.category(),
                answer.summary(),
                answer.possibleCauses(),
                answer.recommendedActions(),
                sources,
                contextLines(hits),
                factsJson(facts),
                degraded ? FALLBACK_MODEL : properties.chatModel(),
                degraded,
                false,
                now);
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

    /**
     * An answer that contradicts a recorded amount is discarded, not repaired: the deterministic fallback states the
     * facts instead (rule 1). The same check runs in the live evaluation, so the report shows what an operator
     * would actually receive.
     */
    private static boolean agreesWithFacts(ExceptionFacts facts, ParsedAnswer answer) {
        AnswerFactChecker.Result result = AnswerFactChecker.check(facts, answer);
        if (!result.consistent()) {
            log.warn("Discarding a model answer for exception {} because it contradicts the facts: {}",
                    facts.id(), result.contradictions());
            return false;
        }
        return true;
    }

    private static List<String> contextLines(List<SearchHit> hits) {
        return hits.stream()
                .limit(InvestigationPromptInputs.MAX_HITS_IN_PROMPT)
                .map(hit -> "%s [similarity %.3f]: %s".formatted(
                        hit.documentName(), hit.similarity(),
                        InvestigationPromptInputs.truncate(
                                hit.chunkContent(), InvestigationPromptInputs.MAX_CHARS_PER_STORED_EXCERPT)))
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

    /**
     * Stable key for "the same question about the same exception by a caller with the same retrieval role".
     * The role is part of the key so an answer whose sources were retrieved for an admin is never served to an
     * operator.
     */
    private static String questionHash(UUID exceptionId, String question, String role) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((exceptionId + "\n" + role + "\n" + question)
                    .getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 must be available on this JVM", unavailable);
        }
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
                stored.cached(),
                stored.modelName(),
                stored.createdAt());
    }
}
