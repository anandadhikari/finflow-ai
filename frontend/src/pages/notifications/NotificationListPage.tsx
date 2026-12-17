import type { ColumnDef } from '@tanstack/react-table';
import { Link, useNavigate, useSearchParams } from 'react-router';

import { CopyButton } from '@/components/common/CopyButton';
import { DataTable } from '@/components/common/DataTable';
import { DateTime } from '@/components/common/DateTime';
import { ErrorState } from '@/components/common/ErrorState';
import { PageHeader } from '@/components/common/PageHeader';
import { PaginationBar } from '@/components/common/PaginationBar';
import { StatusBadge } from '@/components/common/StatusBadge';
import { Button } from '@/components/ui/button';
import { FormField } from '@/components/ui/form-field';
import { NativeSelect } from '@/components/ui/native-select';
import { parseNotificationFilters, useNotificationsQuery } from '@/features/notifications/hooks';
import type { NotificationResponse } from '@/features/notifications/types';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';
import { normalizeApiError } from '@/lib/api/errors';
import { NOTIFICATION_STATUSES, NOTIFICATION_STATUS_META } from '@/lib/constants/enums';
import { shortId } from '@/lib/utils/validation';

const columns: ColumnDef<NotificationResponse, unknown>[] = [
  {
    accessorKey: 'status',
    header: 'Status',
    cell: ({ row }) => {
      const meta = NOTIFICATION_STATUS_META[row.original.status] ?? {
        label: row.original.status,
        tone: 'neutral' as const,
      };
      return <StatusBadge tone={meta.tone}>{meta.label}</StatusBadge>;
    },
  },
  {
    accessorKey: 'channel',
    header: 'Channel',
    cell: ({ row }) => <span className="font-mono text-xs">{row.original.channel}</span>,
  },
  {
    accessorKey: 'recipient',
    header: 'Recipient',
    cell: ({ row }) => (
      <span className="block max-w-44 truncate" title={row.original.recipient ?? undefined}>
        {row.original.recipient ?? '—'}
      </span>
    ),
  },
  {
    accessorKey: 'subject',
    header: 'Subject',
    cell: ({ row }) => (
      <span className="block max-w-56 truncate" title={row.original.subject ?? undefined}>
        {row.original.subject ?? '—'}
      </span>
    ),
  },
  {
    accessorKey: 'transactionReference',
    header: 'Transaction ref',
    cell: ({ row }) => row.original.transactionReference ?? '—',
  },
  {
    accessorKey: 'exceptionId',
    header: 'Exception',
    cell: ({ row }) => (
      <span className="inline-flex items-center gap-1 font-mono text-xs">
        <Link
          to={`/reconciliation/exceptions/${row.original.exceptionId}`}
          className="text-primary underline-offset-2 hover:underline"
          title={row.original.exceptionId}
        >
          {shortId(row.original.exceptionId)}
        </Link>
        <CopyButton value={row.original.exceptionId} label="Copy exception ID" />
      </span>
    ),
  },
  {
    accessorKey: 'attempts',
    header: 'Attempts',
    cell: ({ row }) => <span className="tabular-nums">{row.original.attempts}</span>,
  },
  {
    accessorKey: 'createdAt',
    header: 'Created',
    cell: ({ row }) => <DateTime value={row.original.createdAt} />,
  },
  {
    accessorKey: 'sentAt',
    header: 'Sent',
    cell: ({ row }) => (row.original.sentAt ? <DateTime value={row.original.sentAt} /> : '—'),
  },
];

export default function NotificationListPage() {
  useDocumentTitle('Notifications');
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const query = parseNotificationFilters(searchParams);
  const notificationsQuery = useNotificationsQuery(query);

  function updateParam(key: string, value: string, resetPage = true) {
    const next = new URLSearchParams(searchParams);
    if (value === '') next.delete(key);
    else next.set(key, value);
    if (resetPage) next.delete('page');
    setSearchParams(next);
  }

  const error = notificationsQuery.error ? normalizeApiError(notificationsQuery.error) : null;

  return (
    <>
      <PageHeader
        title="Notifications"
        description="Delivery history for reconciliation notifications. Read-only; there is no send control."
      />

      <div className="mb-4 flex flex-wrap items-end gap-3">
        <FormField label="Status" htmlFor="notification-status" className="w-52">
          <NativeSelect
            id="notification-status"
            value={query.status ?? ''}
            onChange={(event) => updateParam('status', event.target.value)}
          >
            <option value="">All statuses</option>
            {NOTIFICATION_STATUSES.map((value) => (
              <option key={value} value={value}>
                {NOTIFICATION_STATUS_META[value].label}
              </option>
            ))}
          </NativeSelect>
        </FormField>
        <Button variant="outline" size="sm" onClick={() => void notificationsQuery.refetch()}>
          Refresh
        </Button>
      </div>

      <DataTable
        columns={columns}
        data={notificationsQuery.data?.items ?? []}
        caption="Notification delivery history, newest first"
        tableLabel="Notifications table"
        isLoading={notificationsQuery.isLoading}
        error={
          error ? (
            <ErrorState
              title="Notifications could not be loaded"
              message={error.message}
              correlationId={error.correlationId}
              onRetry={() => void notificationsQuery.refetch()}
            />
          ) : undefined
        }
        onRowClick={(row) => navigate(`/notifications/${row.id}`)}
        getRowId={(row) => row.id}
        emptyTitle={query.status ? 'No notifications with this status' : 'No notifications yet'}
        emptyDescription={
          query.status
            ? 'Choose another status or show all notifications.'
            : 'Notifications appear when reconciliation events are delivered.'
        }
        emptyAction={
          query.status ? (
            <Button variant="outline" size="sm" onClick={() => updateParam('status', '')}>
              Clear filter
            </Button>
          ) : undefined
        }
      />

      {notificationsQuery.data ? (
        <PaginationBar
          page={notificationsQuery.data.page}
          totalPages={notificationsQuery.data.totalPages}
          totalElements={notificationsQuery.data.totalElements}
          size={notificationsQuery.data.size}
          onPageChange={(page) => updateParam('page', page === 0 ? '' : String(page), false)}
          onSizeChange={(size) => updateParam('size', size === 20 ? '' : String(size))}
          itemLabel="notifications"
          className="mt-4"
        />
      ) : null}
    </>
  );
}
