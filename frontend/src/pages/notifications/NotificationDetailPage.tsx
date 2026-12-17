import { Link, useParams } from 'react-router';

import { CopyButton } from '@/components/common/CopyButton';
import { DateTime } from '@/components/common/DateTime';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { KeyValueList } from '@/components/common/KeyValueList';
import { LoadingState } from '@/components/common/LoadingState';
import { PageHeader } from '@/components/common/PageHeader';
import { SectionCard } from '@/components/common/SectionCard';
import { StatusBadge } from '@/components/common/StatusBadge';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { useNotificationQuery } from '@/features/notifications/hooks';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';
import { normalizeApiError } from '@/lib/api/errors';
import { NOTIFICATION_STATUS_META } from '@/lib/constants/enums';

export default function NotificationDetailPage() {
  const { id = '' } = useParams();
  const query = useNotificationQuery(id);
  useDocumentTitle('Notification');

  if (query.isLoading) {
    return (
      <>
        <PageHeader title="Notification" description="Loading notification details." />
        <LoadingState label="Loading notification…" rows={4} />
      </>
    );
  }

  if (query.error) {
    const error = normalizeApiError(query.error);
    if (error.status === 404) {
      return (
        <>
          <PageHeader title="Notification not found" description="No notification has this id." />
          <EmptyState
            title="Unknown notification"
            description="Check the id, or go back to the notification history."
            action={
              <Button asChild variant="outline" size="sm">
                <Link to="/notifications">Back to notifications</Link>
              </Button>
            }
          />
        </>
      );
    }
    return (
      <>
        <PageHeader title="Notification" description="The notification could not be loaded." />
        <ErrorState
          message={error.message}
          correlationId={error.correlationId}
          onRetry={() => void query.refetch()}
        />
      </>
    );
  }

  const notification = query.data;
  if (!notification) return null;
  const meta = NOTIFICATION_STATUS_META[notification.status] ?? {
    label: notification.status,
    tone: 'neutral' as const,
  };

  return (
    <>
      <PageHeader
        title={
          <span className="flex flex-wrap items-center gap-2">
            Notification <StatusBadge tone={meta.tone}>{meta.label}</StatusBadge>
          </span>
        }
        description="Read-only delivery record. There is no send or edit control."
        actions={
          <Button asChild variant="outline" size="sm">
            <Link to="/notifications">Back to notifications</Link>
          </Button>
        }
      />

      {notification.lastError ? (
        <Alert tone="danger" title="Delivery failure" className="mb-4">
          <span className="whitespace-pre-wrap break-words">{notification.lastError}</span>
        </Alert>
      ) : null}

      <div className="grid gap-6 xl:grid-cols-2">
        <SectionCard title="Delivery facts" description="From the notification service.">
          <KeyValueList
            items={[
              {
                label: 'Notification ID',
                value: (
                  <span className="inline-flex items-center gap-1 font-mono text-xs">
                    {notification.id}
                    <CopyButton value={notification.id} label="Copy notification ID" />
                  </span>
                ),
              },
              {
                label: 'Status',
                value: <StatusBadge tone={meta.tone}>{meta.label}</StatusBadge>,
              },
              {
                label: 'Channel',
                value: <span className="font-mono text-xs">{notification.channel}</span>,
              },
              { label: 'Attempts', value: notification.attempts },
              { label: 'Recipient', value: notification.recipient ?? '—' },
              { label: 'Subject', value: notification.subject ?? '—' },
              {
                label: 'Transaction reference',
                value: notification.transactionReference ?? '—',
              },
              {
                label: 'Event ID',
                value: (
                  <span className="inline-flex items-center gap-1 font-mono text-xs">
                    {notification.eventId}
                    <CopyButton value={notification.eventId} label="Copy event ID" />
                  </span>
                ),
              },
              {
                label: 'Exception',
                value: (
                  <span className="flex flex-wrap items-center gap-1 font-mono text-xs">
                    <Link
                      to={`/reconciliation/exceptions/${notification.exceptionId}`}
                      className="text-primary underline-offset-2 hover:underline"
                    >
                      Open exception {notification.exceptionId}
                    </Link>
                    <CopyButton value={notification.exceptionId} label="Copy exception ID" />
                  </span>
                ),
              },
              { label: 'Created', value: <DateTime value={notification.createdAt} /> },
              {
                label: 'Sent',
                value: notification.sentAt ? <DateTime value={notification.sentAt} /> : '—',
              },
            ]}
          />
        </SectionCard>

        <SectionCard
          title="Message body"
          description="Plain text from the backend. It is never rendered as HTML."
        >
          <pre className="max-h-96 overflow-auto whitespace-pre-wrap break-words rounded-md border border-border bg-surface-muted p-3 font-sans text-sm text-text">
            {notification.body}
          </pre>
          <div className="mt-3">
            <CopyButton value={notification.body} label="Copy body" copiedMessage="Body copied" />
          </div>
        </SectionCard>
      </div>
    </>
  );
}
