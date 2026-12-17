import { useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router';

import { DataTable } from '@/components/common/DataTable';
import { DateTime } from '@/components/common/DateTime';
import { ErrorState } from '@/components/common/ErrorState';
import { FilterBar } from '@/components/common/FilterBar';
import { PageHeader } from '@/components/common/PageHeader';
import { PaginationBar } from '@/components/common/PaginationBar';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { FormField } from '@/components/ui/form-field';
import { Input } from '@/components/ui/input';
import { NativeSelect } from '@/components/ui/native-select';
import { transactionColumns } from '@/features/transactions/components';
import { useTransactionsQuery } from '@/features/transactions/hooks';
import {
  parseTransactionFilters,
  transactionFilterFormSchema,
} from '@/features/transactions/schemas';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';
import { normalizeApiError } from '@/lib/api/errors';
import { TRANSACTION_STATUS_META, TRANSACTION_STATUSES } from '@/lib/constants/enums';
import { isoToLocalDateTimeInput, isValidUuid, localDateTimeToIso } from '@/lib/utils/validation';

export default function TransactionListPage() {
  useDocumentTitle('Transactions');
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const filters = parseTransactionFilters(searchParams);

  const [status, setStatus] = useState(filters.status ?? '');
  const [customerId, setCustomerId] = useState(filters.customerId ?? '');
  const [createdFrom, setCreatedFrom] = useState(isoToLocalDateTimeInput(filters.createdFrom));
  const [createdTo, setCreatedTo] = useState(isoToLocalDateTimeInput(filters.createdTo));
  const [formError, setFormError] = useState<string | null>(null);

  // Adjust the filter inputs when the URL changes (back/forward navigation or Clear).
  const urlKey = searchParams.toString();
  const [syncedKey, setSyncedKey] = useState(urlKey);
  if (syncedKey !== urlKey) {
    setSyncedKey(urlKey);
    setStatus(filters.status ?? '');
    setCustomerId(filters.customerId ?? '');
    setCreatedFrom(isoToLocalDateTimeInput(filters.createdFrom));
    setCreatedTo(isoToLocalDateTimeInput(filters.createdTo));
    setFormError(null);
  }

  const query = useTransactionsQuery(filters);
  const hasFilters = Boolean(
    filters.status || filters.customerId || filters.createdFrom || filters.createdTo,
  );

  function applyFilters() {
    setFormError(null);
    const parsed = transactionFilterFormSchema.safeParse({ customerId });
    if (!parsed.success) {
      setFormError(parsed.error.issues[0]?.message ?? 'Check the filter values.');
      return;
    }
    const fromIso = localDateTimeToIso(createdFrom);
    const toIso = localDateTimeToIso(createdTo);
    if (createdFrom && !fromIso) {
      setFormError('Created from is not a valid date and time.');
      return;
    }
    if (createdTo && !toIso) {
      setFormError('Created to is not a valid date and time.');
      return;
    }
    if (fromIso && toIso && Date.parse(fromIso) > Date.parse(toIso)) {
      setFormError('Created from must be before Created to.');
      return;
    }
    const next = new URLSearchParams();
    if (status) next.set('status', status);
    if (customerId.trim()) next.set('customerId', customerId.trim());
    if (fromIso) next.set('createdFrom', fromIso);
    if (toIso) next.set('createdTo', toIso);
    if (filters.size !== 20) next.set('size', String(filters.size));
    setSearchParams(next);
  }

  function clearFilters() {
    setFormError(null);
    setStatus('');
    setCustomerId('');
    setCreatedFrom('');
    setCreatedTo('');
    setSearchParams({});
  }

  function updatePage(page: number) {
    const next = new URLSearchParams(searchParams);
    if (page === 0) next.delete('page');
    else next.set('page', String(page));
    setSearchParams(next);
  }

  function updateSize(size: number) {
    const next = new URLSearchParams(searchParams);
    if (size === 20) next.delete('size');
    else next.set('size', String(size));
    next.delete('page');
    setSearchParams(next);
  }

  const error = query.error ? normalizeApiError(query.error) : null;

  return (
    <>
      <PageHeader
        title="Transactions"
        description="Create and track payment transactions."
        actions={
          <Button asChild>
            <Link to="/transactions/new">New transaction</Link>
          </Button>
        }
      />

      <FilterBar onApply={applyFilters} onClear={clearFilters}>
        <FormField label="Status" htmlFor="filter-status">
          <NativeSelect
            id="filter-status"
            value={status}
            onChange={(event) => setStatus(event.target.value)}
          >
            <option value="">All statuses</option>
            {TRANSACTION_STATUSES.map((value) => (
              <option key={value} value={value}>
                {TRANSACTION_STATUS_META[value].label}
              </option>
            ))}
          </NativeSelect>
        </FormField>
        <FormField
          label="Customer ID"
          htmlFor="filter-customer"
          hint="UUID. Leave blank for all customers."
          error={formError && customerId && !isValidUuid(customerId) ? formError : undefined}
        >
          <Input
            id="filter-customer"
            value={customerId}
            onChange={(event) => setCustomerId(event.target.value)}
            placeholder="1f0c2a9e-5c8d-4d61-9d5e-0b8c2f7a1e33"
          />
        </FormField>
        <FormField
          label="Created from"
          htmlFor="filter-from"
          hint="Local time; sent as a UTC instant."
        >
          <Input
            id="filter-from"
            type="datetime-local"
            value={createdFrom}
            onChange={(event) => setCreatedFrom(event.target.value)}
          />
        </FormField>
        <FormField label="Created to" htmlFor="filter-to" hint="Local time; sent as a UTC instant.">
          <Input
            id="filter-to"
            type="datetime-local"
            value={createdTo}
            onChange={(event) => setCreatedTo(event.target.value)}
          />
        </FormField>
      </FilterBar>

      {formError ? (
        <Alert tone="danger" className="mb-4" title="Filter not applied">
          {formError}
        </Alert>
      ) : null}

      <div className="mb-3 flex flex-wrap items-center gap-2 text-xs text-text-muted">
        {filters.createdFrom ? (
          <span className="rounded-full border border-border bg-surface px-2 py-1">
            From: <DateTime value={filters.createdFrom} />
          </span>
        ) : null}
        {filters.createdTo ? (
          <span className="rounded-full border border-border bg-surface px-2 py-1">
            To: <DateTime value={filters.createdTo} />
          </span>
        ) : null}
        {hasFilters ? (
          <Button variant="ghost" size="sm" onClick={clearFilters}>
            Clear filters
          </Button>
        ) : null}
      </div>

      <DataTable
        columns={transactionColumns()}
        data={query.data?.items ?? []}
        caption="Transactions, newest first"
        tableLabel="Transactions table"
        isLoading={query.isLoading}
        error={
          error ? (
            <ErrorState
              title="Transactions could not be loaded"
              message={error.message}
              correlationId={error.correlationId}
              onRetry={() => void query.refetch()}
            />
          ) : undefined
        }
        onRowClick={(row) => navigate(`/transactions/${row.id}`)}
        getRowId={(row) => row.id}
        emptyTitle={hasFilters ? 'No matches for these filters' : 'No transactions yet'}
        emptyDescription={
          hasFilters
            ? 'Adjust or clear the filters to see more transactions.'
            : 'Create the first transaction to start the payment flow.'
        }
        emptyAction={
          hasFilters ? (
            <Button variant="outline" size="sm" onClick={clearFilters}>
              Clear filters
            </Button>
          ) : (
            <Button asChild size="sm">
              <Link to="/transactions/new">New transaction</Link>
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
          onPageChange={updatePage}
          onSizeChange={updateSize}
          itemLabel="transactions"
          className="mt-4"
        />
      ) : null}
    </>
  );
}
