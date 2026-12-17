import { useEffect, useState } from 'react';

import { CopyButton } from '@/components/common/CopyButton';
import { DateTime } from '@/components/common/DateTime';
import { LoadingState } from '@/components/common/LoadingState';
import { SectionCard } from '@/components/common/SectionCard';
import { StatusBadge } from '@/components/common/StatusBadge';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { FormField } from '@/components/ui/form-field';
import { Textarea } from '@/components/ui/textarea';
import { useCreateInvestigationMutation } from '@/features/ai/hooks';
import { investigationSchema } from '@/features/ai/schemas';
import { normalizeApiError } from '@/lib/api/errors';
import { LIMITS } from '@/lib/constants/limits';

const DEFAULT_QUESTION = 'Why did this transaction fail reconciliation?';

/** AI investigation for one exception. Model text is advisory; facts stay in the facts card. */
export function InvestigationPanel({ exceptionId }: { exceptionId: string }) {
  const [question, setQuestion] = useState(DEFAULT_QUESTION);
  const [validationError, setValidationError] = useState<string | null>(null);
  const [slowElapsed, setSlowElapsed] = useState(false);
  const mutation = useCreateInvestigationMutation();
  const slowHint = mutation.isPending && slowElapsed;

  useEffect(() => {
    if (!mutation.isPending || slowElapsed) return undefined;
    const timer = window.setTimeout(() => setSlowElapsed(true), 5000);
    return () => window.clearTimeout(timer);
  }, [mutation.isPending, slowElapsed]);

  function submit() {
    setValidationError(null);
    setSlowElapsed(false);
    const parsed = investigationSchema.safeParse({ question });
    if (!parsed.success) {
      setValidationError(parsed.error.issues[0]?.message ?? 'Check the question.');
      return;
    }
    mutation.mutate({ exceptionId, question: parsed.data.question });
  }

  const result = mutation.data;
  const error = mutation.error ? normalizeApiError(mutation.error) : null;

  return (
    <SectionCard
      title="AI investigation"
      description="Advisory only. Java facts from the reconciliation service are authoritative. Model text can be wrong."
    >
      <form
        noValidate
        className="space-y-3"
        onSubmit={(event) => {
          event.preventDefault();
          submit();
        }}
      >
        <FormField
          label="Question for the investigation"
          htmlFor="investigation-question"
          error={validationError ?? undefined}
          counter={{ current: question.length, max: LIMITS.investigationQuestionMax }}
          hint="Investigations can take several seconds. A fallback answer is returned if the model times out."
        >
          <Textarea
            id="investigation-question"
            value={question}
            rows={3}
            disabled={mutation.isPending}
            onChange={(event) => setQuestion(event.target.value)}
          />
        </FormField>
        <Button type="submit" isLoading={mutation.isPending} loadingLabel="Investigating…">
          {error ? 'Retry investigation' : 'Investigate'}
        </Button>
      </form>

      {mutation.isPending ? (
        <div className="mt-4 space-y-2">
          <LoadingState label="Waiting for the investigation…" rows={3} />
          {slowHint ? (
            <Alert tone="info">
              The model can take several seconds; a fallback answer will be returned if it times
              out.
            </Alert>
          ) : null}
        </div>
      ) : null}

      {error ? (
        <Alert
          tone="danger"
          title={error.isTimeout ? 'No answer within 30 s' : 'Investigation failed'}
          className="mt-4"
        >
          {error.isTimeout
            ? 'The backend may still finish, but there is no list to fetch the result later. Retry manually if you need an answer.'
            : error.message}
          {error.correlationId ? (
            <span className="mt-1 flex items-center gap-1 text-xs">
              Correlation ID: <span className="font-mono">{error.correlationId}</span>
              <CopyButton value={error.correlationId} label="Copy correlation ID" />
            </span>
          ) : null}
        </Alert>
      ) : null}

      {result ? (
        <div
          className="mt-5 space-y-4 rounded-lg border border-border bg-surface-muted p-4"
          role="status"
        >
          <div className="flex flex-wrap items-center gap-2">
            <StatusBadge tone={result.degraded ? 'warning' : 'success'}>
              {result.degraded ? 'Degraded fallback' : 'Model answer'}
            </StatusBadge>
            {result.cached ? <StatusBadge tone="info">Cached answer</StatusBadge> : null}
            <span className="text-xs text-text-muted">
              Model: <span className="font-mono">{result.modelName || '—'}</span> · Created{' '}
              <DateTime value={result.createdAt} />
            </span>
          </div>
          {result.degraded ? (
            <Alert tone="warning" title="Model unavailable or answer rejected">
              This is a deterministic fact-only fallback, not a model answer.
            </Alert>
          ) : null}

          <div>
            <h3 className="text-sm font-semibold text-text">Summary</h3>
            <p className="mt-1 whitespace-pre-wrap break-words text-sm text-text">
              {result.summary}
            </p>
          </div>

          <div>
            <h3 className="text-sm font-semibold text-text">Possible causes (hypotheses)</h3>
            {result.possibleCauses.length === 0 ? (
              <p className="mt-1 text-sm text-text-muted">No causes were listed.</p>
            ) : (
              <ul className="mt-1 list-disc space-y-1 pl-5 text-sm text-text">
                {result.possibleCauses.map((cause, index) => (
                  <li key={`${index}-${cause}`} className="whitespace-pre-wrap break-words">
                    {cause}
                  </li>
                ))}
              </ul>
            )}
          </div>

          <div>
            <h3 className="text-sm font-semibold text-text">Recommended actions</h3>
            {result.recommendedActions.length === 0 ? (
              <p className="mt-1 text-sm text-text-muted">No actions were recommended.</p>
            ) : (
              <ol className="mt-1 list-decimal space-y-1 pl-5 text-sm text-text">
                {result.recommendedActions.map((action, index) => (
                  <li key={`${index}-${action}`} className="whitespace-pre-wrap break-words">
                    {action}
                  </li>
                ))}
              </ol>
            )}
          </div>

          <div>
            <h3 className="text-sm font-semibold text-text">Sources</h3>
            {result.sources.length === 0 ? (
              <p className="mt-1 text-sm text-text-muted">No runbook sources retrieved.</p>
            ) : (
              <ul className="mt-1 list-disc space-y-1 pl-5 text-sm text-text">
                {result.sources.map((source, index) => (
                  <li key={`${index}-${source}`} className="break-words">
                    {source}
                  </li>
                ))}
              </ul>
            )}
          </div>

          <p className="flex items-center gap-1 font-mono text-xs text-text-muted">
            Investigation {result.investigationId}
            <CopyButton value={result.investigationId} label="Copy investigation ID" />
          </p>
        </div>
      ) : null}

      <p className="mt-4 text-xs text-text-muted">
        Notification history is not filterable by exception in this backend version.
      </p>
    </SectionCard>
  );
}
