# AI answer evaluation

The AI assistant has a versioned evaluation corpus and a scoring harness. It runs in CI without a model server,
and it can also run against a local Ollama when you want real model answers.

## What is checked

The corpus is `services/ai-assistant-service/src/test/resources/evaluation/golden-set.json`. Its header records
the corpus version, the prompt template it targets and the chat model. Each case holds:

- verified `facts` (the only financial input the model gets),
- the retrieved runbook excerpts,
- one model answer,
- a rubric.

`AnswerEvaluator` scores each case on three levels:

| Check | Meaning |
|---|---|
| Contract | The real `InvestigationAnswerParser` must accept or reject the answer exactly as the corpus expects. A well-formed JSON answer is accepted even inside a code fence; prose, a missing cause/action list or a blank summary must fall back. |
| Content rubric | The summary must contain the required facts, a recommended action must contain the required step, and forbidden text must be absent. `evaluateContent` reports this on any answer text without looking at the parser outcome, so a live answer is scored on its content. |
| Grounding | Every amount, `TXN-…` reference and known status word in an accepted answer must exist in the facts or the retrieved context. The only derived number allowed is the absolute difference between the expected and the settled amount. |

The grounding check supports AGENTS.md rule 1: the model may explain the facts, but it may not introduce a
number, a reference or a state that Java did not supply. Two corpus cases deliberately break this rule (an
invented reference and an arithmetic slip) and the rubric requires the guard to catch them.

The content rubric is a completeness proxy, not an accuracy measure. It asks "does the answer state the
reference and the amounts and avoid forbidden text", not "is this answer correct". An answer can fail it with
correct wording in a different format, and an answer can pass it while still being a poor explanation.

## The prompt versions

| Prompt | Corpus | What changed | Recorded result |
|---|---|---|---|
| `investigation-v1.st` | `2026-12-12` | First template: facts, excerpts, JSON contract, no completeness rule. | No report in this repository. The run is not repeated here, so it has no number. |
| v2 | — | Added the batch and raised-at facts lines to the prompt. | Not in this repository. Only the files that survived the rewrite are listed; a v2 template and report are not present, so nothing is claimed for that run. |
| `investigation-v3.st` | `2026-12-12.6` | Adds the completeness rule (state the reference, state both amounts, do not claim that a settlement is confirmed), then field-level rules that require naming the reference and both amounts and copying the values exactly. | `reports/2026-12-12-llama3.2-prompt-v3.json` — two consecutive runs, each 8/10 rubric cases with 0 grounding violations. The first run on this prompt passed 4/10 because most summaries left out the reference and the amounts. |

| `investigation-v4.st` | — | Required the summary itself to state the duplicate or the pending condition. | **Rejected and deleted the same day.** The live run wrote "The settlement file lists this reference more than once" for a missing-internal and for a pending exception, which is false. Point agreement rose to 80.0%, but it rose because the model made a false statement, so the prompt is gone. `AnswerFactChecker` now rejects that claim unless the match status is `DUPLICATE_SETTLEMENT`. |

The production prompt and the live evaluation prompt are built by the same class,
`InvestigationPromptInputs`. Before that class existed the live helper had its own formatting and left out the
`batch` and `raised at` fact lines, so the model was evaluated on a prompt that production never sent. The live
helper now calls the same methods as `InvestigationService`.

## Run the offline harness

```bash
mvn -pl services/ai-assistant-service -am test \
  -Dtest=InvestigationEvaluationTest -Dsurefire.failIfNoSpecifiedTests=false
```

Measured on 2026-12-13 with corpus version `2026-12-12.6`:

```
AI evaluation corpus 2026-12-12.6: 12/12 cases passed (9 accepted, 3 fallback, 3 grounding violation(s), all expected by the corpus)
```

Corpus `2026-12-12.6` also holds two regression cases (`recorded-amount-mismatch-answer`,
`recorded-code-fence-answer`) that are answers llama3.2 actually wrote in a recorded run. A summary requirement can
name several accepted alternatives (`summaryAnyOf`), so the duplicate case accepts "appears twice", "more than
once" or "duplicate", and the pending case accepts "cannot be confirmed" or a statement that the transaction has
not reached SUCCESS. The check is then about the key state, not one exact sentence.

That is a result of the harness, not an accuracy score. The answers in the corpus are constructed fixtures that
cover the answer shapes and failure modes the pipeline must handle. They are not a recording of model output, so
this run proves the contract, the rubric and the guard, not the quality of a live model. Do not quote it as model
accuracy.

## Run against a live model

To collect real answers from a local Ollama, run the same corpus with the live mode turned on:

```bash
docker compose --profile ai up -d ollama

FINFLOW_EVAL_LIVE=true \
AI_EVAL_OLLAMA_URL=http://localhost:11434 \
AI_EVAL_MODEL=llama3.2 \
mvn -pl services/ai-assistant-service test -Dtest=LiveModelEvaluationTest \
  -Dsurefire.failIfNoSpecifiedTests=false -DargLine=-Xmx1500m
```

The run sends the real prompt template (`prompts/investigation-v3.st`) with each case's facts and excerpts to
`POST /api/chat` with `stream=false`, `format=json` and temperature 0.1. It applies the parser, the content rubric
and the grounding check, and writes every answer and check to
`services/ai-assistant-service/target/ai-eval/report.json`.

The live test asserts only that the model answered; it does not gate the build on answer wording, because a live
answer varies between runs. A case in the report is `passed` only when the answer parsed, the content rubric
passed, and it had zero grounding violations. The fixture's expected violation count does not apply to a live
answer: a live answer must have zero violations. Inspect the report, promote the answers you accept into the
corpus with a new corpus version, and keep the report as evidence with the model name and date.

### Corpus 6 live run (model latency)

`reports/2026-12-13-llama3.2-prompt-v3-corpus-6.json` holds one run on 2026-12-13 over corpus `2026-12-12.6`:
12 cases, 10 passed, 0 grounding violations, 0 rejected answers. The two misses are the duplicate and pending
summaries, which name the reference and the amounts but do not state the duplicate or the pending state in any
accepted wording.

The same report holds the first measured model latency: the 12 `/api/chat` calls took 89.4 s in total, with a
minimum of 4.1 s, a median of 7.4 s and a maximum of 14.7 s. This is model-call time, not the latency of
`POST /api/v1/ai/investigations` (which adds fact loading, retrieval, validation and the audit write). The endpoint
latency was measured separately on 2026-12-14 (median 13.88 s over nine calls, first call falling back after the
20 s chat timeout); see `docs/performance/ai-2026-12-14.md`.

### Corpus 6 live run on 2026-12-14

`reports/2026-12-14-llama3.2-prompt-v3-corpus-6.json` holds a second run over the same corpus: 12 cases, 10 passed,
0 grounding violations, 0 rejected answers. The 12 `/api/chat` calls took 79.1 s in total: minimum 4.28 s, median
6.95 s, maximum 7.77 s. The same
two summaries miss: the duplicate case does not say the reference appears twice in any accepted wording, and the
pending case does not say the outcome cannot be confirmed. Both answers name the reference and the amounts.

### The prompt-v3 run

`reports/2026-12-12-llama3.2-prompt-v3.json` holds two consecutive live runs on 2026-12-13: llama3.2 through
Ollama in Docker on one host, 10 cases each. Both runs passed 8 of 10 content-rubric cases with 0 grounding
violations, every answer parsed, and every summary names the transaction reference and both amounts.

The first run of v3 passed only 4 of 10. The model wrote a generic summary and left out the transaction reference
and the two amounts, so the completeness rule had no effect. The prompt was then tightened: the summary rules now
require the reference and both amounts, say to copy each value exactly as the facts block writes it, and give
separate rules for a duplicate reference and a pending status.

The same two exact-phrase items miss in both runs: the duplicate summary does not contain "appears twice", and
the pending summary does not contain "cannot be confirmed".

An earlier run wrote "The settled amount is not recorded" although the facts contain 1200.00. That false sentence
has no number in it, so the grounding check did not flag it. Java now checks the summary against the facts in
`AnswerFactChecker`: if the facts record an amount, a summary that calls that amount absent is discarded and the
deterministic fallback is returned. The same check now also rejects a summary that states a money value which is
neither recorded amount nor their difference, so a wrong amount cannot reach an operator either. The live test applies the same check and records `rejected` with the
contradictions. Neither of the two recorded runs produced such an answer, so the guard was not exercised live; it
is proven by `AnswerFactCheckerTest` and the integration test
`fallsBackWhenTheModelSaysARecordedAmountIsNotRecorded`. This is a recorded result, not an accuracy percentage.

## The labelled question and answer set

`services/ai-assistant-service/src/test/resources/evaluation/labelled-qa.json` holds a second, smaller set: ten
cases with verified facts, a **reference answer** and the points that answer must state. Unlike the corpus, the
reference answer is written out, so a model answer can be scored on how much of it the model states:

```
points stated / points in the set = point agreement
```

`LabelledAnswerEvaluationTest` checks the labels offline before any model runs: every reference answer must parse,
state every point and invent no amount, reference or status, and a vague answer must fail the same check. That
test runs in CI with the rest of the module's tests. With `FINFLOW_EVAL_LIVE=true` the same test sends the
ten questions to a local model and writes `target/ai-eval/labelled-report.json`.

**The owner reviewed the ten reference answers and their required points and accepted them as written on
2026-12-16.** Buffy wrote the draft from the facts; the owner made no corrections, so the text is unchanged and
the set version is now `2026-12-16.1` (`labelledBy` stays `Buffy`). A score from this set is **point agreement
with the reviewed label set**, not an accuracy figure, and only that wording may be used when it is quoted. Any
later change to a reference answer or a point must bump `version` and repeat the review.

Measured with llama3.2 through Ollama:

| Run | Prompt | Cases stating every point | Points stated | Grounding violations | Timed out |
|---|---|---|---|---|---|
| `2026-12-14-labelled-qa-10.json` | v3, 300 s timeout | 3/10 | 21/30 (70.0%) | 0 | 1 |
| `2026-12-14-labelled-qa-10-v4.json` | v4, 300 s timeout | 6/10 | 24/30 (80.0%) | 0 | 1 |
| `2026-12-14-labelled-qa-10-v3-widened.json` | v3, 180 s timeout, wider wording | 3/10 | 21/30 (70.0%) | 0 | 1 |
| `2026-12-17-labelled-qa-10.json` | v3, 120 s timeout, max 512 tokens, repeat penalty 1.3 | 4/10 | 24/30 (80.0%) | 0 | 0 |

The first line is label set `2026-12-14.1`; the other two use `2026-12-14.2`, which accepts more wording for the
duplicate and the pending point ("listed twice", "repeated", "two lines", "not yet confirmed", "no final status")
and targets corpus `2026-12-12.7` with the same wider wording.

The v4 line does not mean the answers were better. v4 told the model to state the condition in the summary, and
the model then wrote "The settlement file lists this reference more than once" in cases that are not duplicates.
The point score sees the sentence and the grounding check does not flag it, because it carries no number. Compare
the three duplicate and missing answers in the v4 report to see it. That is why v4 is deleted and why
`AnswerFactChecker` now treats that sentence as a contradiction unless the match status is `DUPLICATE_SETTLEMENT`.

The first three runs were made while the set was still a draft (then versioned `2026-12-14.1` / `2026-12-14.2`).
The reference answers and points are the same text that the owner accepted on 2026-12-16 (`2026-12-16.1`), so the
figures are point agreement with the reviewed label set, not an accuracy figure.

The 2026-12-17 run is the first live run after the review, on label set `2026-12-16.1`. It stated 24 of 30 points
(80.0%) in 4 of 10 cases, with 0 grounding violations, 0 rejected answers and 0 model errors, in 53.4 s of total
model time. The three 2026-12-14 runs each had one timeout on `amount-mismatch-small`; that case now answers
3/3 in 4.3 s. The other cases still miss the duplicate and pending conditions, which the model leaves out of
the summary; every answer names the transaction reference and both amounts.

The wider wording did not change the v3 score. The misses are not a choice of words: the model leaves the
duplicate and the pending condition out of the summary.

One case, `amount-mismatch-small` ("How far apart are the two amounts?"), timed out in all three 2026-12-14 runs
while every other case answered in 4 to 10 s. The cause was a model repetition loop in `possibleCauses`
(`...gateway's gateway's...`) that ran until the client timeout. The chat call now caps output at 512 tokens
(`AI_CHAT_MAX_TOKENS`, default 512) and raises Ollama's `repeat_penalty` to 1.3 (`AI_CHAT_REPEAT_PENALTY`), the
same options the live harness sends. On 2026-12-17 the case parsed and met all three points in 4.3 s.

## Open items - status

This list held the items that were open after the 2026-12-13 check. All of them are now closed:

| Item | State | Reason |
|---|---|---|
| ~~Broker-drop / chaos test on Kubernetes~~ | Closed | Run on minikube on 2026-12-16: API accepted the transaction while Kafka was down, the outbox row stayed `PENDING`, and after recovery the transaction settled `SUCCESS`. `docs/operations/releases.md`. |
| ~~Live canary exercise~~ | Closed | Run on minikube on 2026-12-16: weight 0 → 0 of 20, weight 50 → 7 of 20 requests to the canary; promotion and rollback passed. `infrastructure/kubernetes/canary/README.md`. |
| ~~AI latency measurement~~ | Closed | Measured on 2026-12-14: median 13.88 s end to end over nine calls through the gateway, one cold-start fallback. `docs/performance/ai-2026-12-14.md`. |
| ~~Owner review of the labelled answers~~ | Closed | The owner reviewed all ten reference answers and required points and accepted them as written on 2026-12-16. The set is now version `2026-12-16.1`; `labelledBy` stays `Buffy`. |
| ~~Accept the labelled set as accuracy evidence~~ | Closed | Owner decision on 2026-12-16: results may be quoted as point agreement with the reviewed label set, not as an accuracy figure. |

A note from 2026-12-13 said the checks were blocked by only about 1.4 GB of free space on `C:`. That was no
longer true: `C:` had about 160 GB free on 2026-12-13. The end-to-end Compose trace was captured and inspected on
2026-12-13 (`docs/observability/end-to-end-trace-2026-12-13.md`). The only item that stays external is the GitHub
Actions `deploy.yml` run, which needs a `KUBE_CONFIG` secret for a cluster that GitHub can reach (`README.md`,
Known blockers).

## Changing the corpus

- Bump `version` when a case or a rubric changes.
- Change `promptTemplate` or `model` when the harness moves to a new prompt or model; never reuse a version for
  different inputs.
- A new answer shape needs a case: accepted, fallback or an expected grounding violation.
- Keep at least one case that proves a fabricated number or state is caught.
