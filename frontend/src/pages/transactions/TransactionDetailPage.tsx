import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { toast } from 'sonner';

import { ConfirmDialog } from '@/components/common/ConfirmDialog';
import { CopyButton } from '@/components/common/CopyButton';
import { DateTime } from '@/components/common/DateTime';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { JsonViewer } from '@/components/common/JsonViewer';
import { KeyValueList } from '@/components/common/KeyValueList';
import { LoadingState } from '@/components/common/LoadingState';
import { Money } from '@/components/common/Money';
import { PageHeader } from '@/components/common/PageHeader';
import { SectionCard } from '@/components/common/SectionCard';
import { StatusBadge } from '@/components/common/StatusBadge';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { TransactionStatusBadge } from '@/features/transactions/components';
import {
  useCancelTransactionMutation,
  useRefundTransactionMutation,
  useTransactionEventsQuery,
  useTransactionQuery,
} from '@/features/transactions/hooks';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';
import { normalizeApiError } from '@/lib/api/errors';

export default function TransactionDetailPage() {
  const { id = '' } = useParams();
  const [dialog, setDialog] = useState<'cancel' | 'refund' | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const transactionQuery = useTransactionQuery(id);
  const transaction = transactionQuery.data;
  const isNonTerminal = transaction?.status === 'CREATED' || transaction?.status === 'PROCESSING';
  const eventsQuery = useTransactionEventsQuery(id, { enabled: Boolean(transaction) });
  const events = eventsQuery.data ?? [];
  const hasUnpublished = events.some((event) => event.publishedAt === null);
  const cancelMutation = useCancelTransactionMutation(id);
  const refundMutation = useRefundTransactionMutation(id);

  useDocumentTitle(transaction ? `Transaction ${transaction.transactionRef}` : 'Transaction');

  if (transactionQuery.isLoading) {
    return (
      <>
        <PageHeader title="Transaction" description="Loading transaction details." />
        <LoadingState label="Loading transaction…" rows={5} />
      </>
    );
  }

  if (transactionQuery.error) {
    const error = normalizeApiError(transactionQuery.error);
    if (error.status === 404) {
      return (
        <>
          <PageHeader title="Transaction not found" description="No transaction has this id." />
          <EmptyState
            title="Unknown transaction"
            description="Check the id, or go back to the transaction list."
            action={
              <Button asChild variant="outline" size="sm">
                <Link to="/transactions">Back to transactions</Link>
              </Button>
            }
          />
        </>
      );
    }
    return (
      <>
        <PageHeader title="Transaction" description="The transaction could not be loaded." />
        <ErrorState
          message={error.message}
          correlationId={error.correlationId}
          onRetry={() => void transactionQuery.refetch()}
        />
      </>
    );
  }

  if (!transaction) return null;

  const sortedEvents = [...events].sort(
    (a, b) => Date.parse(a.occurredAt) - Date.parse(b.occurredAt),
  );

  async function runAction(kind: 'cancel' | 'refund') {
    setActionError(null);
    try {
      const mutation = kind === 'cancel' ? cancelMutation : refundMutation;
      const updated = await mutation.mutateAsync();
      toast.success(kind === 'cancel' ? 'Transaction cancelled' : 'Refund requested', {
        description: `${updated.transactionRef} is now ${updated.status}.`,
      });
    } catch (error) {
      const apiError = normalizeApiError(error);
      setActionError(
        apiError.status === 409
          ? `Conflict: ${apiError.message} The transaction was refreshed; review its current state.`
          : apiError.message,
      );
      void transactionQuery.refetch();
      void eventsQuery.refetch();
    }
  }

  const canCancel = transaction.status === 'CREATED' || transaction.status === 'PROCESSING';
  const canRefund = transaction.status === 'SUCCESS';

  return (
    <>
      <PageHeader
        title={
          <span className="flex flex-wrap items-center gap-2">
            {transaction.transactionRef}
            <TransactionStatusBadge status={transaction.status} />
            {transaction.refundedAt ? <StatusBadge tone="neutral">Refunded</StatusBadge> : null}
          </span>
        }
        description="Verified facts from the transaction service."
        actions={
          <>
            <Button
              variant="outline"
              size="sm"
              onClick={() => {
                void transactionQuery.refetch();
                void eventsQuery.refetch();
              }}
            >
              Refresh
            </Button>
            <Button
              variant="outline"
              size="sm"
              disabled={!canCancel}
              onClick={() => setDialog('cancel')}
            >
              Cancel transaction
            </Button>
            <Button
              variant="destructive"
              size="sm"
              disabled={!canRefund}
              onClick={() => setDialog('refund')}
            >
              Refund transaction
            </Button>
          </>
        }
      />

      {actionError ? (
        <Alert tone="danger" title="Action failed" className="mb-4">
          {actionError}
        </Alert>
      ) : null}

      {isNonTerminal ? (
        <Alert tone="info" className="mb-4">
          Updating automatically every 3 seconds while the transaction is {transaction.status}.
        </Alert>
      ) : null}

      <div className="grid gap-6 xl:grid-cols-2">
        <SectionCard
          title="Transaction summary"
          description="No client-side calculations are made from these values."
        >
          <KeyValueList
            items={[
              {
                label: 'Amount',
                value: (
                  <span className="text-base font-semibold">
                    <Money value={transaction.amount} currency={transaction.currency} />
                  </span>
                ),
              },
              { label: 'Status', value: <TransactionStatusBadge status={transaction.status} /> },
              {
                label: 'Payment method',
                value: <span className="font-mono text-xs">{transaction.paymentMethod}</span>,
              },
              {
                label: 'Transaction ID',
                value: (
                  <span className="inline-flex items-center gap-1 font-mono text-xs">
                    {transaction.id}
                    <CopyButton value={transaction.id} label="Copy transaction ID" />
                  </span>
                ),
              },
              {
                label: 'Customer ID',
                value: (
                  <span className="inline-flex items-center gap-1 font-mono text-xs">
                    {transaction.customerId}
                    <CopyButton value={transaction.customerId} label="Copy customer ID" />
                  </span>
                ),
              },
              { label: 'Created', value: <DateTime value={transaction.createdAt} /> },
              { label: 'Updated', value: <DateTime value={transaction.updatedAt} /> },
              {
                label: 'Refunded at',
                value: transaction.refundedAt ? <DateTime value={transaction.refundedAt} /> : '—',
              },
            ]}
          />
        </SectionCard>

        <SectionCard
          title="Event history"
          description="Oldest first. An event with no publish time is still waiting for Kafka."
        >
          {eventsQuery.isLoading ? (
            <LoadingState label="Loading events…" rows={3} />
          ) : eventsQuery.error ? (
            <ErrorState
              message={normalizeApiError(eventsQuery.error).message}
              onRetry={() => void eventsQuery.refetch()}
            />
          ) : sortedEvents.length === 0 ? (
            <EmptyState
              title="No events yet"
              description="Events appear here when the transaction service records them."
              className="py-6"
            />
          ) : (
            <ol className="space-y-4">
              {sortedEvents.map((event) => (
                <li key={event.eventId} className="border-l-2 border-border pl-3">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-medium text-text">{event.eventType}</span>
                    {event.publishedAt ? (
                      <StatusBadge tone="success">Published</StatusBadge>
                    ) : (
                      <StatusBadge tone="warning">Waiting for Kafka</StatusBadge>
                    )}
                  </div>
                  <p className="mt-1 text-xs text-text-muted">
                    Occurred <DateTime value={event.occurredAt} />
                    {event.publishedAt ? (
                      <>
                        {' · '}Published <DateTime value={event.publishedAt} />
                      </>
                    ) : null}
                  </p>
                  <p className="mt-1 flex items-center gap-1 font-mono text-xs text-text-muted">
                    {event.eventId}
                    <CopyButton value={event.eventId} label="Copy event ID" />
                  </p>
                  <JsonViewer data={event.payload} summary="View event payload" className="mt-2" />
                </li>
              ))}
            </ol>
          )}
          {hasUnpublished && !isNonTerminal ? (
            <p className="mt-3 text-xs text-text-muted">
              At least one event is not published yet. Use Refresh to check again.
            </p>
          ) : null}
        </SectionCard>
      </div>

      <Alert tone="info" className="mt-6" title="Payment link">
        Payments are driven by transaction events. The transaction response has no payment id, so
        open a payment by id from the Payments page if you have it.
      </Alert>

      <ConfirmDialog
        open={dialog === 'cancel'}
        onOpenChange={(open) => setDialog(open ? 'cancel' : null)}
        title="Cancel this transaction?"
        description={`This cancels ${transaction.transactionRef}. The backend only allows cancel while the transaction is Created or Processing. This cannot be undone here.`}
        confirmLabel="Cancel transaction"
        tone="destructive"
        onConfirm={() => runAction('cancel')}
      />
      <ConfirmDialog
        open={dialog === 'refund'}
        onOpenChange={(open) => setDialog(open ? 'refund' : null)}
        title="Refund this transaction?"
        description={`This requests a refund for ${transaction.transactionRef} and moves it to Cancelled. Refunded time is set when the gateway confirms. Only Success transactions can be refunded.`}
        confirmLabel="Refund transaction"
        tone="destructive"
        onConfirm={() => runAction('refund')}
      />
    </>
  );
}
