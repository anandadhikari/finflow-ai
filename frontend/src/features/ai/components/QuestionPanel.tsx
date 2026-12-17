import { useState } from 'react';

import { CopyButton } from '@/components/common/CopyButton';
import { DateTime } from '@/components/common/DateTime';
import { SectionCard } from '@/components/common/SectionCard';
import { StatusBadge } from '@/components/common/StatusBadge';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { FormField } from '@/components/ui/form-field';
import { NativeSelect } from '@/components/ui/native-select';
import { Textarea } from '@/components/ui/textarea';
import { InsightsFactsTable, SeverityTable } from '@/features/reconciliation/components';
import { useAskQuestionMutation } from '@/features/ai/hooks';
import { QUESTION_PRESETS, questionSchema } from '@/features/ai/schemas';
import { normalizeApiError } from '@/lib/api/errors';
import { LIMITS, INSIGHTS_DAY_OPTIONS } from '@/lib/constants/limits';

export interface QuestionPanelProps {
  defaultDays?: number;
  description?: string;
}

/** Deterministic portfolio questions. Advisory answers backed by Java aggregates. */
export function QuestionPanel({ defaultDays = 7, description }: QuestionPanelProps) {
  const [question, setQuestion] = useState('');
  const [days, setDays] = useState(defaultDays);
  const [validationError, setValidationError] = useState<string | null>(null);
  const mutation = useAskQuestionMutation();

  function ask(text: string) {
    setValidationError(null);
    const parsed = questionSchema.safeParse({ question: text, days });
    if (!parsed.success) {
      setValidationError(parsed.error.issues[0]?.message ?? 'Check the question.');
      return;
    }
    mutation.mutate({ question: parsed.data.question, days: parsed.data.days });
  }

  const error = mutation.error ? normalizeApiError(mutation.error) : null;
  const result = mutation.data;

  return (
    <SectionCard
      title="Portfolio questions"
      description={
        description ??
        'Answers come from deterministic reconciliation facts. The backend matches three keyword intents; other text returns a general summary.'
      }
    >
      <div className="flex flex-wrap gap-2">
        {QUESTION_PRESETS.map((preset) => (
          <Button
            key={preset}
            variant="outline"
            size="sm"
            className="h-auto max-w-full whitespace-normal py-1.5 text-left"
            disabled={mutation.isPending}
            onClick={() => {
              setQuestion(preset);
              ask(preset);
            }}
          >
            {preset}
          </Button>
        ))}
      </div>

      <form
        noValidate
        className="mt-4 space-y-3"
        onSubmit={(event) => {
          event.preventDefault();
          ask(question);
        }}
      >
        <FormField
          label="Ask a question"
          htmlFor="portfolio-question"
          error={validationError ?? undefined}
          counter={{ current: question.length, max: LIMITS.questionMax }}
        >
          <Textarea
            id="portfolio-question"
            value={question}
            rows={2}
            disabled={mutation.isPending}
            onChange={(event) => setQuestion(event.target.value)}
            placeholder="Summarize all high-priority unresolved exceptions"
          />
        </FormField>
        <div className="flex flex-wrap items-end gap-3">
          <FormField label="Question window" htmlFor="portfolio-days" className="w-36">
            <NativeSelect
              id="portfolio-days"
              value={String(days)}
              disabled={mutation.isPending}
              onChange={(event) => setDays(Number(event.target.value))}
            >
              {INSIGHTS_DAY_OPTIONS.map((value) => (
                <option key={value} value={value}>
                  {value} days
                </option>
              ))}
            </NativeSelect>
          </FormField>
          <Button type="submit" isLoading={mutation.isPending} loadingLabel="Asking…">
            Ask
          </Button>
        </div>
      </form>

      {error ? (
        <Alert tone="danger" title="Question failed" className="mt-4">
          {error.message}
        </Alert>
      ) : null}

      {result ? (
        <div
          className="mt-5 space-y-4 rounded-lg border border-border bg-surface-muted p-4"
          role="status"
        >
          <div className="flex flex-wrap items-center gap-2">
            <StatusBadge tone="info">{result.generatedBy}</StatusBadge>
            <span className="text-xs text-text-muted">
              Facts generated <DateTime value={result.insights.generatedAt} /> · window{' '}
              {result.insights.windowDays} days
            </span>
          </div>
          <p className="whitespace-pre-wrap break-words text-sm text-text">{result.answer}</p>
          <details className="rounded-md border border-border bg-surface p-3">
            <summary className="cursor-pointer text-sm font-medium text-text">
              Show insights facts
            </summary>
            <div className="mt-3 space-y-4">
              <p className="text-xs text-text-muted">
                Verified aggregate facts returned with the answer. No client-side calculation.
              </p>
              <InsightsFactsTable insights={result.insights} />
              <SeverityTable openBySeverity={result.insights.openBySeverity} />
            </div>
          </details>
          <CopyButton value={result.answer} label="Copy answer" copiedMessage="Answer copied" />
        </div>
      ) : null}
    </SectionCard>
  );
}
