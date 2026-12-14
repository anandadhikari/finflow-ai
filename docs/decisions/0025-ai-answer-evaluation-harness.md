# ADR 0025 — Evaluate AI answers with a versioned corpus and a deterministic rubric

**Date:** 2026-12-12
**Status:** Accepted

## Context

Milestone 18 required an AI evaluation harness: a versioned golden set run in CI that reports pass/fail instead of
a one-off demo. No evaluation existed, and `AGENTS.md` §19 recorded the blocker: GitHub-hosted runners have no
Ollama, and rule 9 forbids claiming accuracy that was never measured.

Two different questions were mixed in that item:

1. Does the pipeline accept only valid answers and reject or fall back on invalid ones?
2. Are the answers of a specific model good?

The first question is deterministic, needs no model, and can gate CI. The second needs a fixed model, a recorded
answer set and human judgement; it cannot run on a hosted runner without a model server.

## Decision

Split the item:

1. **A checked-in corpus and a scoring harness.** `services/ai-assistant-service/src/test/resources/evaluation/golden-set.json`
   is versioned, names the prompt template and the target model, and holds cases with facts, retrieved excerpts,
   an answer and a rubric. `InvestigationEvaluationTest` runs the real `InvestigationAnswerParser` and
   `AnswerEvaluator` over it. It gates CI on parser contract, required facts and actions, forbidden text, and
   grounding.
2. **Grounding is machine-checked.** Every amount, `TXN-…` reference and known status word in an accepted answer
   must exist in the verified facts or the retrieved context; the only derived number allowed is the absolute
   difference between expected and settled amount. A fabricated reference, amount or status fails the case. This
   is the executable form of rule 1 for the answer layer.
3. **Live model runs are recording runs, not CI gates.** `LiveModelEvaluationTest` is enabled only by
   `FINFLOW_EVAL_LIVE=true`, calls Ollama with the real prompt template and writes answers plus violations to
   `target/ai-eval/report.json`. It asserts that the model answered and the answer parsed, not that the wording is
   correct. A human inspects the report and promotes accepted answers into the next corpus version.
4. **No accuracy claim is made from the corpus.** The checked-in answers are constructed fixtures covering the
   answer shapes the pipeline must handle. The reported number is a harness result ("10/10 rubric cases passed"),
   not model accuracy, and it is documented as such.

## Consequences

- CI now fails when the parser contract, the prompt's required outputs or the grounding guard regress, with no
  model server and no new dependency.
- Answer quality of a live model remains unmeasured until a live run is inspected. The exact command and report
  path are in `docs/evaluation/README.md`; the docs keep saying that no accuracy number exists.
- The corpus lives in test resources, so it cannot leak into a production artifact. Changing a prompt or model
  needs a new corpus version, which records what was evaluated.
- The live test does not assert answer wording, so it can pass with a poor answer. That is deliberate: a gating
  assertion on a non-deterministic model would make the build flaky and would tempt a fabricated threshold.

## Revision 2026-12-13 — content rubric, shared prompt inputs and a live v3 run

The harness was extended in three places:

1. **A content rubric beside the contract.** `AnswerEvaluator.evaluateContent(case, answerText, parser)` scores
   the answer text against the corpus rubric (required summary facts, required text, required actions, forbidden
   text) and returns the pass flag with the failed items. It does not check the parser outcome, so a live answer is
   scored on its content and its grounding separately from whether the pipeline would accept it.
2. **One prompt builder for production and evaluation.** `InvestigationPromptInputs` renders the facts block and
   the context block for both `InvestigationService` and `LiveModelEvaluationTest`. Before this change the live
   helper had its own copy and left out the `batch` and `raised at` fact lines, so the evaluated prompt was not the
   prompt production sends. That gap is closed.
3. **Prompt v3 and corpus version `2026-12-12.5`.** `prompts/investigation-v3.st` adds a completeness rule: state
   the reference, state both amounts, and do not claim that a settlement is confirmed. After the first live run
   ignored that rule, the summary rules became field-level: name the reference and both amounts, copy each value
   exactly as the facts block writes it, and handle a duplicate reference, a pending status and a missing settled
   amount explicitly. The wire test
   `OllamaAnswerGeneratorTest` starts a JDK `HttpServer` and checks the real Spring AI request: `format=json`,
   `stream=false`, model `llama3.2`, system and user messages.

The live runs under v3 are recorded in `docs/evaluation/reports/2026-12-12-llama3.2-prompt-v3.json`. The first
run passed 4 of 10 content-rubric cases: most summaries omitted the reference and the amounts, so the completeness
rule did not take effect. The prompt was then tightened to require the reference and both amounts and to copy the
values exactly. Two consecutive runs each passed 8 of 10 cases with 0 grounding violations, and every summary
names the reference and both amounts. The same two exact-phrase items miss in both runs: the duplicate summary
lacks "appears twice", and the pending summary lacks "cannot be confirmed".

Corpus `2026-12-12.6` replaces exact summary phrases with accepted alternatives (`summaryAnyOf`): the duplicate
case accepts "appears twice", "more than once" or "duplicate", and the pending case accepts "cannot be
confirmed" or a statement that the transaction has not reached SUCCESS. Two cases are answers llama3.2 wrote in a
recorded run, kept as regression cases. The check is now about the key state, not one sentence.

A run on 2026-12-13 also wrote "The settled amount is not recorded" in the duplicate case, where the facts
contain 1200.00. That false sentence names no number, so the grounding check could not catch it. Java now checks
the summary against the facts in `AnswerFactChecker` and discards an answer that claims an amount is absent while
the facts record it; the caller returns the deterministic fallback. The live test applies the same check and
records `rejected` and the contradictions. Two runs after the change each passed 8 of 10 cases with 0 grounding
violations and no rejected answer, so the guard is proven by `AnswerFactCheckerTest` and
`AiAssistantIntegrationTest.fallsBackWhenTheModelSaysARecordedAmountIsNotRecorded`, not by a live occurrence.
The report file holds the second run; both runs are listed in its header.

Corpus `2026-12-12.7` and label set `2026-12-14.2` widen the accepted wording again ("listed twice", "repeated",
"two lines", "not yet confirmed", "no final status"). A live run scored the same 21 of 30 points as before, so the
miss is not the choice of words: the model leaves the condition out of the summary.

A prompt `investigation-v4.st` tried the other half of the same change and required the summary itself to state
the condition. It was rejected and deleted the same day. The live run wrote "The settlement file lists this
reference more than once" for a missing-internal and for a pending exception, which is false, and the point score
rose to 24 of 30 because of it. A sentence that asserts a condition but no number passes the grounding check, so
`AnswerFactChecker` now rejects it unless the match status is `DUPLICATE_SETTLEMENT`; `AnswerFactCheckerTest`
covers the rejected pending case and the accepted duplicate case. A score is only useful when the guard rejects
the statements that make it rise.

**Limit, recorded on purpose:** the exact-phrase rubric is a completeness proxy, not an accuracy measure. It
rewards an answer that states the required facts and avoids forbidden text; it cannot tell whether the explanation
is correct or useful. The live run therefore records a rubric result and a grounding result, and makes no accuracy
claim. A live answer must have zero grounding violations; the fixture's expected violation count does not apply to
a live answer.
