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
