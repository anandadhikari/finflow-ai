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

`AnswerEvaluator` scores each case on two levels:

| Check | Meaning |
|---|---|
| Contract | The real `InvestigationAnswerParser` must accept or reject the answer exactly as the corpus expects. A well-formed JSON answer is accepted even inside a code fence; prose, a missing cause/action list or a blank summary must fall back. |
| Rubric | The summary must contain the required facts, a recommended action must contain the required step, and forbidden text must be absent. |
| Grounding | Every amount, `TXN-…` reference and known status word in an accepted answer must exist in the facts or the retrieved context. The only derived number allowed is the absolute difference between the expected and the settled amount. |

The grounding check supports AGENTS.md rule 1: the model may explain the facts, but it may not introduce a
number, a reference or a state that Java did not supply. Two corpus cases deliberately break this rule (an
invented reference and an arithmetic slip) and the rubric requires the guard to catch them.

## Run it

```bash
mvn -pl services/ai-assistant-service -am test \
  -Dtest=InvestigationEvaluationTest -Dsurefire.failIfNoSpecifiedTests=false
```

Measured on 2026-12-12 with corpus version `2026-12-12`:

```
AI evaluation corpus 2026-12-12: 10/10 cases passed (7 accepted, 3 fallback, 3 grounding violation(s), all expected by the corpus)
```

That is a result of the harness, not an accuracy score. The answers in the corpus are constructed fixtures that
cover the answer shapes and failure modes the pipeline must handle. They are not a recording of model output, so
this run proves the contract and the guard, not the quality of a live model. Do not quote it as model accuracy.

## Live model run

To collect real answers from a local Ollama, run the same corpus with the live mode turned on:

```bash
FINFLOW_EVAL_LIVE=true \
AI_EVAL_OLLAMA_URL=http://localhost:11434 \
AI_EVAL_MODEL=llama3.2 \
mvn -pl services/ai-assistant-service test -Dtest=LiveModelEvaluationTest
```

The run sends the real prompt template (`prompts/investigation-v1.st`) with each case's facts and excerpts to
`POST /api/chat`, then applies the parser and the grounding check. It writes every answer and its violations to
`services/ai-assistant-service/target/ai-eval/report.json`.

The live test asserts only that the model answered; it does not gate the build on answer wording or on the
parser accepting it, because a live answer varies between runs. Inspect the report, promote the answers you accept
into the corpus with a new corpus version, and keep the report as evidence with the model name and date. No
accuracy percentage exists until such a run is inspected and recorded.

The live test is skipped unless `FINFLOW_EVAL_LIVE=true`, so CI never needs a model server.

## Changing the corpus

- Bump `version` when a case or a rubric changes.
- Change `promptTemplate` or `model` when the harness moves to a new prompt or model; never reuse a version for
  different inputs.
- A new answer shape needs a case: accepted, fallback or an expected grounding violation.
- Keep at least one case that proves a fabricated number or state is caught.
