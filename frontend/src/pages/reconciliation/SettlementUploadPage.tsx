import { zodResolver } from '@hookform/resolvers/zod';
import { useState } from 'react';
import { useForm } from 'react-hook-form';
import { Link, useNavigate } from 'react-router';
import { toast } from 'sonner';

import { CopyButton } from '@/components/common/CopyButton';
import { DateTime } from '@/components/common/DateTime';
import { FileUpload } from '@/components/common/FileUpload';
import { PageHeader } from '@/components/common/PageHeader';
import { SectionCard } from '@/components/common/SectionCard';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { FormField } from '@/components/ui/form-field';
import { Input } from '@/components/ui/input';
import { BatchStatusBadge } from '@/features/reconciliation/components';
import {
  clearRecentBatches,
  readRecentBatches,
  removeRecentBatch,
  saveRecentBatch,
  useRunReconciliationMutation,
  useUploadSettlementMutation,
} from '@/features/reconciliation/hooks';
import {
  settlementUploadSchema,
  type SettlementUploadValues,
} from '@/features/reconciliation/schemas';
import type {
  ReconciliationSummaryResponse,
  SettlementBatchResponse,
} from '@/features/reconciliation/types';
import { useCooldown } from '@/hooks/useCooldown';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';
import { fieldErrorMap, normalizeApiError } from '@/lib/api/errors';
import { env } from '@/lib/config/env';
import { isValidUuid } from '@/lib/utils/validation';

export default function SettlementUploadPage() {
  useDocumentTitle('Settlements');
  const navigate = useNavigate();
  const uploadMutation = useUploadSettlementMutation();
  const runMutation = useRunReconciliationMutation();
  const cooldown = useCooldown();
  const [file, setFile] = useState<File | null>(null);
  const [fileError, setFileError] = useState<string | undefined>(undefined);
  const [formError, setFormError] = useState<string | null>(null);
  const [result, setResult] = useState<{
    batch: SettlementBatchResponse;
    duplicate: boolean;
  } | null>(null);
  const [summary, setSummary] = useState<ReconciliationSummaryResponse | null>(null);
  const [recent, setRecent] = useState(() => readRecentBatches());
  const [lookupId, setLookupId] = useState('');
  const [lookupError, setLookupError] = useState<string | null>(null);

  const {
    register,
    handleSubmit,
    setError,
    formState: { errors },
  } = useForm<SettlementUploadValues>({
    resolver: zodResolver(settlementUploadSchema),
    defaultValues: { source: '', businessDate: '' },
  });

  const submitting = uploadMutation.isPending || cooldown.isCoolingDown;

  function rememberBatch(batch: SettlementBatchResponse) {
    setRecent(
      saveRecentBatch({
        id: batch.id,
        batchReference: batch.batchReference,
        source: batch.source,
        businessDate: batch.businessDate,
        createdAt: batch.createdAt,
      }),
    );
  }

  async function submit(values: SettlementUploadValues) {
    setFormError(null);
    setSummary(null);
    setResult(null);
    if (!file) {
      setFileError('Choose a CSV file to upload.');
      return;
    }
    setFileError(undefined);
    const formData = new FormData();
    formData.append('file', file);
    formData.append('source', values.source.trim());
    formData.append('businessDate', values.businessDate.trim());
    try {
      const { batch, duplicate } = await uploadMutation.mutateAsync(formData);
      setResult({ batch, duplicate });
      rememberBatch(batch);
      toast.success(duplicate ? 'Existing batch found' : 'Settlement uploaded', {
        description: batch.batchReference,
      });
    } catch (error) {
      const apiError = normalizeApiError(error);
      const fields = fieldErrorMap(apiError);
      let mapped = false;
      for (const field of ['source', 'businessDate'] as const) {
        const message = fields[field];
        if (message) {
          setError(field, { type: 'server', message });
          mapped = true;
        }
      }
      if (apiError.status === 429) cooldown.start(apiError.retryAfterSeconds ?? 60);
      if (!mapped) setFormError(apiError.message);
    }
  }

  async function runBatch(batchId: string) {
    setFormError(null);
    try {
      const response = await runMutation.mutateAsync(batchId);
      setSummary(response);
      setResult((current) =>
        current
          ? {
              ...current,
              batch: {
                ...current.batch,
                status: response.status,
                matchedRecords: response.matchedRecords,
                unmatchedRecords: response.unmatchedRecords,
                completedAt: response.completedAt,
              },
            }
          : current,
      );
      toast.success('Reconciliation completed', { description: response.batchReference });
    } catch (error) {
      setFormError(normalizeApiError(error).message);
    }
  }

  function openBatchById() {
    const trimmed = lookupId.trim();
    if (!isValidUuid(trimmed)) {
      setLookupError('Enter a valid batch UUID.');
      return;
    }
    setLookupError(null);
    navigate(`/reconciliation/batches/${trimmed}`);
  }

  return (
    <>
      <PageHeader
        title="Settlements"
        description="Upload a settlement CSV and run reconciliation against internal transactions."
        actions={
          <Button asChild variant="outline" size="sm">
            <Link to="/reconciliation/exceptions">Exceptions queue</Link>
          </Button>
        }
      />

      <div className="grid gap-6 xl:grid-cols-[minmax(0,1fr)_360px]">
        <div className="space-y-6">
          <SectionCard
            title="Upload settlement file"
            description={`CSV up to ${env.settlementMaxFileMb} MB. Validation is all-or-nothing: one bad row rejects the whole file.`}
          >
            {formError ? (
              <Alert tone="danger" title="Upload or run failed" className="mb-4">
                {formError}
                {cooldown.isCoolingDown ? ` Try again in ${cooldown.remaining} s.` : ''}
              </Alert>
            ) : null}
            <form noValidate className="space-y-4" onSubmit={handleSubmit(submit)}>
              <FileUpload
                accept={['.csv']}
                maxSizeMb={env.settlementMaxFileMb}
                value={file}
                onChange={(next) => {
                  setFile(next);
                  setFileError(undefined);
                }}
                error={fileError}
                label="Choose a CSV file or drop it here"
                disabled={submitting}
              />
              <div className="grid gap-4 sm:grid-cols-2">
                <FormField
                  label="Source"
                  htmlFor="settlement-source"
                  error={errors.source?.message}
                  hint="Uppercase code, for example GATEWAY_CSV."
                  required
                >
                  <Input
                    id="settlement-source"
                    placeholder="GATEWAY_CSV"
                    disabled={submitting}
                    {...register('source')}
                  />
                </FormField>
                <FormField
                  label="Business date"
                  htmlFor="settlement-date"
                  error={errors.businessDate?.message}
                  hint="Format YYYY-MM-DD."
                  required
                >
                  <Input
                    id="settlement-date"
                    type="date"
                    disabled={submitting}
                    {...register('businessDate')}
                  />
                </FormField>
              </div>

              <details className="rounded-md border border-border bg-surface-muted p-3 text-sm">
                <summary className="cursor-pointer font-medium text-text">CSV format help</summary>
                <div className="mt-2 space-y-2 text-xs text-text-muted">
                  <p>
                    Columns (header optional; any order with a header):{' '}
                    <code className="font-mono">
                      external_reference, transaction_reference, amount, currency, settlement_status
                    </code>
                    .
                  </p>
                  <p>
                    Canonical order without a header is the same. Use RFC 4180 quoting for commas,
                    newlines and doubled quotes. Status is <code>SETTLED</code> or{' '}
                    <code>PENDING</code>. Amount is positive with up to two decimals; currency is
                    three uppercase letters.
                  </p>
                  <pre className="overflow-x-auto rounded-sm bg-surface p-2 font-mono text-xs text-text">
                    {'EXT-1,TXN-1001,2500.00,INR,SETTLED\nEXT-2,TXN-1002,199.50,USD,PENDING'}
                  </pre>
                  <p>One bad row rejects the whole file and the server names the line number.</p>
                </div>
              </details>

              <Button
                type="submit"
                isLoading={uploadMutation.isPending}
                loadingLabel="Uploading…"
                disabled={submitting}
              >
                {cooldown.isCoolingDown
                  ? `Try again in ${cooldown.remaining} s`
                  : 'Upload settlement'}
              </Button>
            </form>
          </SectionCard>

          {result ? (
            <Card role="status" aria-live="polite">
              <CardContent className="space-y-4 p-5">
                <Alert
                  tone={result.duplicate ? 'info' : 'success'}
                  title={result.duplicate ? 'Existing batch returned' : 'Settlement uploaded'}
                >
                  {result.duplicate
                    ? 'Identical file already uploaded for this source and date; showing the existing batch.'
                    : 'The batch is stored with status Received. Run reconciliation to create findings and exceptions.'}
                </Alert>
                <div className="flex flex-wrap items-center gap-2">
                  <span className="text-base font-semibold">{result.batch.batchReference}</span>
                  <BatchStatusBadge status={result.batch.status} />
                </div>
                <dl className="grid gap-3 text-sm sm:grid-cols-3">
                  <div>
                    <dt className="text-xs text-text-muted">Source</dt>
                    <dd className="font-mono text-xs">{result.batch.source}</dd>
                  </div>
                  <div>
                    <dt className="text-xs text-text-muted">Business date</dt>
                    <dd>{result.batch.businessDate}</dd>
                  </div>
                  <div>
                    <dt className="text-xs text-text-muted">Total records</dt>
                    <dd className="tabular-nums">{result.batch.totalRecords}</dd>
                  </div>
                  <div>
                    <dt className="text-xs text-text-muted">Matched</dt>
                    <dd className="tabular-nums">{result.batch.matchedRecords}</dd>
                  </div>
                  <div>
                    <dt className="text-xs text-text-muted">Unmatched</dt>
                    <dd className="tabular-nums">{result.batch.unmatchedRecords}</dd>
                  </div>
                  <div>
                    <dt className="text-xs text-text-muted">Checksum</dt>
                    <dd className="flex items-center gap-1 font-mono text-xs">
                      {result.batch.fileChecksum.slice(0, 16)}…
                      <CopyButton value={result.batch.fileChecksum} label="Copy checksum" />
                    </dd>
                  </div>
                </dl>
                <div className="flex flex-wrap gap-2">
                  <Button
                    size="sm"
                    isLoading={runMutation.isPending}
                    disabled={result.batch.status === 'COMPLETED' || runMutation.isPending}
                    onClick={() => void runBatch(result.batch.id)}
                  >
                    Run reconciliation
                  </Button>
                  <Button asChild variant="outline" size="sm">
                    <Link to={`/reconciliation/batches/${result.batch.id}`}>
                      Open batch results
                    </Link>
                  </Button>
                  <Button asChild variant="ghost" size="sm">
                    <Link to={`/reconciliation/exceptions?batchId=${result.batch.id}`}>
                      View exceptions for this batch
                    </Link>
                  </Button>
                </div>
                {summary ? (
                  <Alert
                    tone={summary.status === 'COMPLETED' ? 'success' : 'info'}
                    title="Run summary"
                  >
                    Total {summary.totalRecords}, matched {summary.matchedRecords}, unmatched{' '}
                    {summary.unmatchedRecords}, exceptions created {summary.exceptionsCreated}.
                    {summary.completedAt ? (
                      <>
                        {' '}
                        Completed <DateTime value={summary.completedAt} />.
                      </>
                    ) : null}
                  </Alert>
                ) : null}
              </CardContent>
            </Card>
          ) : null}
        </div>

        <div className="space-y-6">
          <SectionCard
            title="Open batch by id"
            description="The backend has no batch list endpoint. Enter a known batch id."
          >
            <form
              noValidate
              className="space-y-3"
              onSubmit={(event) => {
                event.preventDefault();
                openBatchById();
              }}
            >
              <FormField label="Batch ID" htmlFor="batch-lookup" error={lookupError ?? undefined}>
                <Input
                  id="batch-lookup"
                  value={lookupId}
                  onChange={(event) => setLookupId(event.target.value)}
                  placeholder="UUID"
                />
              </FormField>
              <Button type="submit" variant="outline">
                Open batch
              </Button>
            </form>
          </SectionCard>

          <SectionCard
            title="Recent batches"
            description="Saved in this browser only; the backend has no batch list endpoint."
            actions={
              recent.length > 0 ? (
                <Button
                  variant="outline"
                  size="sm"
                  onClick={() => {
                    clearRecentBatches();
                    setRecent([]);
                  }}
                >
                  Clear list
                </Button>
              ) : undefined
            }
          >
            {recent.length === 0 ? (
              <p className="text-sm text-text-muted">
                No recent batches. Upload a settlement to add one here.
              </p>
            ) : (
              <ul className="space-y-3">
                {recent.map((batch) => (
                  <li
                    key={batch.id}
                    className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-border p-2.5"
                  >
                    <div className="min-w-0">
                      <Link
                        to={`/reconciliation/batches/${batch.id}`}
                        className="font-medium text-primary underline-offset-2 hover:underline"
                      >
                        {batch.batchReference}
                      </Link>
                      <p className="text-xs text-text-muted">
                        {batch.source} · {batch.businessDate}
                      </p>
                    </div>
                    <Button
                      variant="ghost"
                      size="sm"
                      aria-label={`Remove ${batch.batchReference} from recent list`}
                      onClick={() => setRecent(removeRecentBatch(batch.id))}
                    >
                      Remove
                    </Button>
                  </li>
                ))}
              </ul>
            )}
          </SectionCard>
        </div>
      </div>
    </>
  );
}
