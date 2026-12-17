import { useState } from 'react';

import { EmptyState } from '@/components/common/EmptyState';
import { LoadingState } from '@/components/common/LoadingState';
import { SectionCard } from '@/components/common/SectionCard';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { FormField } from '@/components/ui/form-field';
import { Input } from '@/components/ui/input';
import { NativeSelect } from '@/components/ui/native-select';
import { Textarea } from '@/components/ui/textarea';
import { useKnowledgeSearchMutation } from '@/features/ai/hooks';
import { knowledgeSearchSchema } from '@/features/ai/schemas';
import { normalizeApiError } from '@/lib/api/errors';
import { LIMITS } from '@/lib/constants/limits';

export function KnowledgeSearchCard() {
  const [query, setQuery] = useState('');
  const [documentType, setDocumentType] = useState('');
  const [topK, setTopK] = useState('5');
  const [validationError, setValidationError] = useState<string | null>(null);
  const mutation = useKnowledgeSearchMutation();

  function search() {
    setValidationError(null);
    const parsed = knowledgeSearchSchema.safeParse({
      query,
      documentType: documentType.trim() === '' ? undefined : documentType,
      topK,
    });
    if (!parsed.success) {
      setValidationError(parsed.error.issues[0]?.message ?? 'Check the search values.');
      return;
    }
    mutation.mutate({
      query: parsed.data.query,
      topK: parsed.data.topK,
      ...(parsed.data.documentType ? { documentType: parsed.data.documentType } : {}),
    });
  }

  const error = mutation.error ? normalizeApiError(mutation.error) : null;
  const data = mutation.data;

  return (
    <SectionCard
      title="Knowledge search"
      description="Results are already filtered by your role on the backend. Showing runbooks your role can read."
    >
      <form
        noValidate
        className="space-y-3"
        onSubmit={(event) => {
          event.preventDefault();
          search();
        }}
      >
        <FormField
          label="Search runbooks"
          htmlFor="knowledge-query"
          error={validationError ?? undefined}
          counter={{ current: query.length, max: LIMITS.knowledgeQueryMax }}
        >
          <Textarea
            id="knowledge-query"
            value={query}
            rows={2}
            disabled={mutation.isPending}
            onChange={(event) => setQuery(event.target.value)}
            placeholder="How do I handle an amount mismatch?"
          />
        </FormField>
        <div className="grid gap-3 sm:grid-cols-3">
          <FormField label="Document type" htmlFor="knowledge-type" hint="Optional, e.g. RUNBOOK.">
            <Input
              id="knowledge-type"
              value={documentType}
              disabled={mutation.isPending}
              onChange={(event) => setDocumentType(event.target.value)}
            />
          </FormField>
          <FormField label="Results (top K)" htmlFor="knowledge-topk" hint="1 to 20.">
            <NativeSelect
              id="knowledge-topk"
              value={topK}
              disabled={mutation.isPending}
              onChange={(event) => setTopK(event.target.value)}
            >
              {[3, 5, 10, 20].map((value) => (
                <option key={value} value={value}>
                  {value}
                </option>
              ))}
            </NativeSelect>
          </FormField>
          <div className="flex items-end">
            <Button type="submit" isLoading={mutation.isPending} loadingLabel="Searching…">
              Search
            </Button>
          </div>
        </div>
      </form>

      {error ? (
        <Alert tone="danger" title="Search failed" className="mt-4">
          {error.message}
        </Alert>
      ) : null}

      {mutation.isPending ? (
        <div className="mt-4">
          <LoadingState label="Searching runbooks…" rows={2} />
        </div>
      ) : null}

      {data ? (
        data.results.length === 0 ? (
          <EmptyState
            title="No matching runbooks"
            description="Try other words, or remove the document type filter."
            className="mt-4 py-6"
          />
        ) : (
          <ul className="mt-4 space-y-3" aria-live="polite">
            {data.results.map((hit) => (
              <li key={hit.chunkId} className="rounded-lg border border-border bg-surface p-3">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="font-medium text-text">{hit.documentName}</span>
                  <span className="rounded-full border border-border bg-surface-muted px-2 py-0.5 text-xs text-text-muted">
                    {hit.documentType}
                  </span>
                  <span className="text-xs text-text-muted">
                    Cosine similarity (0–1):{' '}
                    <span className="tabular-nums">{hit.similarity.toFixed(3)}</span>
                  </span>
                </div>
                <p className="mt-2 whitespace-pre-wrap break-words text-sm text-text">
                  {hit.chunkContent}
                </p>
              </li>
            ))}
          </ul>
        )
      ) : null}
    </SectionCard>
  );
}
