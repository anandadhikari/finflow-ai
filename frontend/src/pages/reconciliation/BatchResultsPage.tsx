import type { ColumnDef } from '@tanstack/react-table';
import { useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router';
import { toast } from 'sonner';

import { ChartContainer } from '@/components/common/ChartContainer';
import { ConfirmDialog } from '@/components/common/ConfirmDialog';
import { CopyButton } from '@/components/common/CopyButton';
import { DataTable } from '@/components/common/DataTable';
import { DateTime } from '@/components/common/DateTime';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { KeyValueList } from '@/components/common/KeyValueList';
import { LoadingState } from '@/components/common/LoadingState';
import { PageHeader } from '@/components/common/PageHeader';
import { PaginationBar } from '@/components/common/PaginationBar';
import { SectionCard } from '@/components/common/SectionCard';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { FormField } from '@/components/ui/form-field';
import { NativeSelect } from '@/components/ui/native-select';
import {
  BatchStatusBadge,
  FindingsBarChart,
  FindingsTable,
  MatchStatusBadge,
  PlainAmount,
} from '@/features/reconciliation/components';
import {
  useBatchResultsQuery,
  useRunReconciliationMutation,
} from '@/features/reconciliation/hooks';
import { parseBatchResultsQuery } from '@/features/reconciliation/schemas';
import type {
  ReconciliationResultResponse,
  ReconciliationSummaryResponse,
} from '@/features/reconciliation/types';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';
import { normalizeApiError } from '@/lib/api/errors';
import { MATCH_STATUSES, MATCH_STATUS_META } from '@/lib/constants/enums';
import { shortId } from '@/lib/utils/validation';

const resultColumns: ColumnDef<ReconciliationResultResponse, unknown>[] = [
  {
    accessorKey: 'transactionReference',
    header: 'Transaction ref',
    cell: ({ row }) => <span className="font-medium">{row.original.transactionReference}</span>,
  },
  {
    accessorKey: 'matchStatus',
    header: 'Match status',
    cell: ({ row }) => <MatchStatusBadge status={row.original.matchStatus} />,
  },
  {
    id: 'expectedAmount',
    header: () => <span className="block text-right">Expected</span>,
    cell: ({ row }) => (
      <div className="text-right">
        <PlainAmount value={row.original.expectedAmount} />
      </div>
    ),
  },
  {
    id: 'actualAmount',
    header: () => <span className="block text-right">Actual</span>,
    cell: ({ row }) => (
      <div className="text-right">
        <PlainAmount value={row.original.actualAmount} />
      </div>
    ),
  },
  {
    accessorKey: 'mismatchReason',
    header: 'Mismatch reason',
    cell: ({ row }) => (
      <span className="block max-w-64 truncate" title={row.original.mismatchReason ?? undefined}>
        {row.original.mismatchReason ?? '—'}
      </span>
    ),
  },
  {
    accessorKey: 'createdAt',
    header: 'Created',
    cell: ({ row }) => <DateTime value={row.original.createdAt} />,
  },
];

export default function BatchResultsPage() {
  const { id = '' } = useParams();
  const [searchParams, setSearchParams] = useSearchParams();
  const query = parseBatchResultsQuery(searchParams);
  const resultsQuery = useBatchResultsQuery(id, query);
  const runMutation = useRunReconciliationMutation();
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [summary, setSummary] = useState<ReconciliationSummaryResponse | null>(null);
  const [runError, setRunError] = useState<string | null>(null);

  useDocumentTitle(
    resultsQuery.data ? `Batch ${resultsQuery.data.batch.batchReference}` : 'Batch results',
  );

  if (resultsQuery.isLoading) {
    return (
      <>
        <PageHeader title="Batch results" description="Loading reconciliation batch." />
        <LoadingState label="Loading batch results…" rows={5} />
      </>
    );
  }

  if (resultsQuery.error) {
    const error = normalizeApiError(resultsQuery.error);
    if (error.status === 404) {
      return (
        <>
          <PageHeader title="Batch not found" description="No settlement batch has this id." />
          <EmptyState
            title="Unknown batch"
            description="Check the batch id, or upload a settlement to create a batch."
            action={
              <Button asChild variant="outline" size="sm">
                <Link to="/reconciliation/settlements">Back to settlements</Link>
              </Button>
            }
          />
        </>
      );
    }
    return (
      <>
        <PageHeader title="Batch results" description="The batch could not be loaded." />
        <ErrorState
          message={error.message}
          correlationId={error.correlationId}
          onRetry={() => void resultsQuery.refetch()}
        />
      </>
    );
  }

  const data = resultsQuery.data;
  if (!data) return null;
  const { batch, findingsByStatus, results } = data;
  const findingKeys = Object.keys(findingsByStatus);

  function updateParam(key: string, value: string, resetPage = true) {
    const next = new URLSearchParams(searchParams);
    if (value === '') next.delete(key);
    else next.set(key, value);
    if (resetPage) next.delete('page');
    setSearchParams(next);
  }

  async function runBatch() {
    setRunError(null);
    try {
      const response = await runMutation.mutateAsync(id);
      setSummary(response);
      toast.success('Reconciliation completed', { description: response.batchReference });
      void resultsQuery.refetch();
    } catch (error) {
      const apiError = normalizeApiError(error);
      setRunError(apiError.message);
      void resultsQuery.refetch();
    }
  }

  return (
    <>
      <PageHeader
        title={
          <span className="flex flex-wrap items-center gap-2">
            {batch.batchReference}
            <BatchStatusBadge status={batch.status} />
          </span>
        }
        description="Reconciliation batch header, findings and results."
        actions={
          <>
            <Button variant="outline" size="sm" onClick={() => void resultsQuery.refetch()}>
              Refresh
            </Button>
            {batch.status === 'RECEIVED' ? (
              <Button size="sm" onClick={() => setConfirmOpen(true)}>
                Run reconciliation
              </Button>
            ) : null}
          </>
        }
      />

      {runError ? (
        <Alert tone="danger" title="Run failed" className="mb-4">
          {runError}
        </Alert>
      ) : null}

      {summary ? (
        <Alert tone="success" title="Reconciliation summary" className="mb-4">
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

      <div className="mb-6 grid gap-6 xl:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]">
        <SectionCard
          title="Batch header"
          description="Verified facts from the reconciliation service."
        >
          <KeyValueList
            items={[
              {
                label: 'Source',
                value: <span className="font-mono text-xs">{batch.source}</span>,
              },
              { label: 'Business date', value: batch.businessDate },
              { label: 'Status', value: <BatchStatusBadge status={batch.status} /> },
              {
                label: 'Batch ID',
                value: (
                  <span className="inline-flex items-center gap-1 font-mono text-xs">
                    {batch.id}
                    <CopyButton value={batch.id} label="Copy batch ID" />
                  </span>
                ),
              },
              {
                label: 'File checksum',
                value: (
                  <span className="inline-flex items-center gap-1 break-all font-mono text-xs">
                    {batch.fileChecksum}
                    <CopyButton value={batch.fileChecksum} label="Copy checksum" />
                  </span>
                ),
              },
              { label: 'Total records', value: batch.totalRecords },
              { label: 'Matched records', value: batch.matchedRecords },
              { label: 'Unmatched records', value: batch.unmatchedRecords },
              { label: 'Created', value: <DateTime value={batch.createdAt} /> },
              {
                label: 'Completed',
                value: batch.completedAt ? <DateTime value={batch.completedAt} /> : '—',
              },
            ]}
          />
          {batch.status === 'RECEIVED' ? (
            <Alert tone="info" className="mt-4">
              This batch is Received and has not been matched yet. Run reconciliation to create
              findings and exceptions.
            </Alert>
          ) : null}
        </SectionCard>

        <ChartContainer
          title="Findings by match status"
          description="Counts returned by the backend for this batch."
          empty={findingKeys.length === 0}
          emptyMessage="No findings yet. Run reconciliation to see match status counts."
          table={<FindingsTable findingsByStatus={findingsByStatus} />}
        >
          <FindingsBarChart findingsByStatus={findingsByStatus} />
        </ChartContainer>
      </div>

      <div className="mb-4 flex flex-wrap items-end gap-3">
        <FormField label="Filter match status" htmlFor="batch-match-status" className="w-56">
          <NativeSelect
            id="batch-match-status"
            value={query.matchStatus ?? ''}
            onChange={(event) => updateParam('matchStatus', event.target.value)}
          >
            <option value="">All match statuses</option>
            {MATCH_STATUSES.map((status) => (
              <option key={status} value={status}>
                {MATCH_STATUS_META[status].label}
              </option>
            ))}
          </NativeSelect>
        </FormField>
        <Button asChild variant="outline" size="sm">
          <Link to={`/reconciliation/exceptions?batchId=${batch.id}`}>
            View exceptions for this batch
          </Link>
        </Button>
      </div>

      <DataTable
        columns={resultColumns}
        data={results.items}
        caption="Reconciliation results, newest first"
        tableLabel="Reconciliation results table"
        isLoading={resultsQuery.isFetching && !resultsQuery.data}
        emptyTitle={
          batch.status === 'RECEIVED'
            ? 'No results yet — run reconciliation'
            : query.matchStatus
              ? 'No results match this filter'
              : 'No results in this batch'
        }
        emptyDescription={
          batch.status === 'RECEIVED'
            ? 'Use Run reconciliation to match the settlement records.'
            : 'Change or clear the match status filter.'
        }
        getRowId={(row) => row.id}
      />

      <PaginationBar
        page={results.page}
        totalPages={results.totalPages}
        totalElements={results.totalElements}
        size={results.size}
        onPageChange={(page) => updateParam('page', page === 0 ? '' : String(page), false)}
        onSizeChange={(size) => updateParam('size', size === 20 ? '' : String(size))}
        itemLabel="results"
        className="mt-4"
      />

      <ConfirmDialog
        open={confirmOpen}
        onOpenChange={setConfirmOpen}
        title="Run reconciliation for this batch?"
        description={`Matching is deterministic and idempotent. If the batch is already completed, the backend returns the stored summary for ${shortId(batch.id)}.`}
        confirmLabel="Run reconciliation"
        onConfirm={runBatch}
      />
    </>
  );
}
