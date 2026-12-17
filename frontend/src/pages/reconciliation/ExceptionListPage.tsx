import { useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router';

import { DataTable } from '@/components/common/DataTable';
import { ErrorState } from '@/components/common/ErrorState';
import { FilterBar } from '@/components/common/FilterBar';
import { PageHeader } from '@/components/common/PageHeader';
import { PaginationBar } from '@/components/common/PaginationBar';
import { SectionCard } from '@/components/common/SectionCard';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { FormField } from '@/components/ui/form-field';
import { Input } from '@/components/ui/input';
import { NativeSelect } from '@/components/ui/native-select';
import { ExceptionInsightsStrip, exceptionColumns } from '@/features/reconciliation/components';
import { useExceptionInsightsQuery, useExceptionsQuery } from '@/features/reconciliation/hooks';
import { parseExceptionFilters } from '@/features/reconciliation/schemas';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';
import { normalizeApiError } from '@/lib/api/errors';
import {
  EXCEPTION_CATEGORIES,
  EXCEPTION_STATUSES,
  EXCEPTION_STATUS_META,
  SEVERITIES,
  SEVERITY_META,
} from '@/lib/constants/enums';
import { LIMITS } from '@/lib/constants/limits';
import { isValidUuid } from '@/lib/utils/validation';

export default function ExceptionListPage() {
  useDocumentTitle('Exceptions');
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const filters = parseExceptionFilters(searchParams);
  const insightsQuery = useExceptionInsightsQuery(7);
  const query = useExceptionsQuery(filters);

  const [status, setStatus] = useState(filters.status ?? '');
  const [severity, setSeverity] = useState(filters.severity ?? '');
  const [category, setCategory] = useState(filters.category ?? '');
  const [batchId, setBatchId] = useState(filters.batchId ?? '');
  const [formError, setFormError] = useState<string | null>(null);

  // Adjust the filter inputs when the URL changes (back/forward navigation or Clear).
  const urlKey = searchParams.toString();
  const [syncedKey, setSyncedKey] = useState(urlKey);
  if (syncedKey !== urlKey) {
    setSyncedKey(urlKey);
    setStatus(filters.status ?? '');
    setSeverity(filters.severity ?? '');
    setCategory(filters.category ?? '');
    setBatchId(filters.batchId ?? '');
    setFormError(null);
  }

  const hasFilters = Boolean(
    filters.status || filters.severity || filters.category || filters.batchId,
  );

  function applyFilters() {
    setFormError(null);
    if (batchId.trim() !== '' && !isValidUuid(batchId.trim())) {
      setFormError('Batch ID must be a valid UUID.');
      return;
    }
    if (category.trim().length > LIMITS.categoryMax) {
      setFormError(`Category must be ${LIMITS.categoryMax} characters or fewer.`);
      return;
    }
    const next = new URLSearchParams();
    if (status) next.set('status', status);
    if (severity) next.set('severity', severity);
    if (category.trim()) next.set('category', category.trim());
    if (batchId.trim()) next.set('batchId', batchId.trim());
    if (filters.size !== 20) next.set('size', String(filters.size));
    setSearchParams(next);
  }

  function clearFilters() {
    setFormError(null);
    setStatus('');
    setSeverity('');
    setCategory('');
    setBatchId('');
    setSearchParams({});
  }

  function updateParam(key: string, value: string, resetPage = true) {
    const next = new URLSearchParams(searchParams);
    if (value === '') next.delete(key);
    else next.set(key, value);
    if (resetPage) next.delete('page');
    setSearchParams(next);
  }

  const error = query.error ? normalizeApiError(query.error) : null;
  const insightsError = insightsQuery.error ? normalizeApiError(insightsQuery.error) : null;

  return (
    <>
      <PageHeader
        title="Exceptions"
        description="Work the reconciliation exception queue. Newest first."
        actions={
          <>
            <Button asChild variant="outline" size="sm">
              <Link to="/reconciliation/insights">Reconciliation insights</Link>
            </Button>
            <Button asChild variant="outline" size="sm">
              <Link to="/reconciliation/settlements">Settlements</Link>
            </Button>
          </>
        }
      />

      <SectionCard
        title="Open exception risk"
        description="Verified counts for the last 7 days from the reconciliation service."
        className="mb-6"
      >
        {insightsQuery.isLoading ? (
          <p className="text-sm text-text-muted">Loading insights…</p>
        ) : insightsError ? (
          <Alert tone="warning" title="Insights could not be loaded">
            {insightsError.message}
          </Alert>
        ) : insightsQuery.data ? (
          <>
            <ExceptionInsightsStrip insights={insightsQuery.data} />
            <p className="mt-3 text-xs text-text-muted">
              Oldest open:{' '}
              {insightsQuery.data.oldestOpenAt
                ? new Date(insightsQuery.data.oldestOpenAt).toLocaleString()
                : 'None'}
            </p>
          </>
        ) : null}
      </SectionCard>

      <FilterBar onApply={applyFilters} onClear={clearFilters}>
        <FormField label="Status" htmlFor="ex-status">
          <NativeSelect
            id="ex-status"
            value={status}
            onChange={(event) => setStatus(event.target.value)}
          >
            <option value="">All statuses</option>
            {EXCEPTION_STATUSES.map((value) => (
              <option key={value} value={value}>
                {EXCEPTION_STATUS_META[value].label}
              </option>
            ))}
          </NativeSelect>
        </FormField>
        <FormField label="Severity" htmlFor="ex-severity">
          <NativeSelect
            id="ex-severity"
            value={severity}
            onChange={(event) => setSeverity(event.target.value)}
          >
            <option value="">All severities</option>
            {SEVERITIES.map((value) => (
              <option key={value} value={value}>
                {SEVERITY_META[value].label}
              </option>
            ))}
          </NativeSelect>
        </FormField>
        <FormField label="Category" htmlFor="ex-category" hint="Choose a known value or type one.">
          <Input
            id="ex-category"
            list="exception-categories"
            value={category}
            maxLength={LIMITS.categoryMax}
            onChange={(event) => setCategory(event.target.value.toUpperCase())}
            placeholder="AMOUNT_MISMATCH"
          />
          <datalist id="exception-categories">
            {EXCEPTION_CATEGORIES.map((value) => (
              <option key={value} value={value} />
            ))}
          </datalist>
        </FormField>
        <FormField label="Batch ID" htmlFor="ex-batch" hint="UUID. Set by a batch results link.">
          <Input
            id="ex-batch"
            value={batchId}
            onChange={(event) => setBatchId(event.target.value)}
            placeholder="UUID"
          />
        </FormField>
      </FilterBar>

      {formError ? (
        <Alert tone="danger" title="Filter not applied" className="mb-4">
          {formError}
        </Alert>
      ) : null}

      {filters.batchId ? (
        <div className="mb-3 flex flex-wrap items-center gap-2 text-xs">
          <span className="rounded-full border border-border bg-surface px-2 py-1">
            Filtered to batch <span className="font-mono">{filters.batchId}</span>
          </span>
          <Button variant="ghost" size="sm" onClick={() => updateParam('batchId', '')}>
            Clear batch filter
          </Button>
        </div>
      ) : null}

      {hasFilters ? (
        <div className="mb-3">
          <Button variant="ghost" size="sm" onClick={clearFilters}>
            Clear filters
          </Button>
        </div>
      ) : null}

      <DataTable
        columns={exceptionColumns()}
        data={query.data?.items ?? []}
        caption="Reconciliation exceptions, newest first"
        tableLabel="Exceptions table"
        isLoading={query.isLoading}
        error={
          error ? (
            <ErrorState
              title="Exceptions could not be loaded"
              message={error.message}
              correlationId={error.correlationId}
              onRetry={() => void query.refetch()}
            />
          ) : undefined
        }
        onRowClick={(row) => navigate(`/reconciliation/exceptions/${row.id}`)}
        getRowId={(row) => row.id}
        emptyTitle={hasFilters ? 'No exceptions match these filters' : 'No exceptions yet'}
        emptyDescription={
          hasFilters
            ? 'Adjust or clear the filters to see more exceptions.'
            : 'Exceptions appear here after reconciliation finds unmatched or mismatched records.'
        }
        emptyAction={
          hasFilters ? (
            <Button variant="outline" size="sm" onClick={clearFilters}>
              Clear filters
            </Button>
          ) : (
            <Button asChild size="sm">
              <Link to="/reconciliation/settlements">Upload settlement</Link>
            </Button>
          )
        }
      />

      {query.data ? (
        <PaginationBar
          page={query.data.page}
          totalPages={query.data.totalPages}
          totalElements={query.data.totalElements}
          size={query.data.size}
          onPageChange={(page) => updateParam('page', page === 0 ? '' : String(page), false)}
          onSizeChange={(size) => updateParam('size', size === 20 ? '' : String(size))}
          itemLabel="exceptions"
          className="mt-4"
        />
      ) : null}
    </>
  );
}
