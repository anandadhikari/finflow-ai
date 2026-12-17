import { useEffect, useState } from 'react';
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
import {
  saveRecentPaymentId,
  usePaymentQuery,
  useRetryPaymentMutation,
} from '@/features/payments/hooks';
import type { PaymentStatus } from '@/features/payments/types';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';
import { normalizeApiError } from '@/lib/api/errors';
import { PAYMENT_STATUS_META } from '@/lib/constants/enums';

function PaymentStatusBadge({ status }: { status: PaymentStatus }) {
  const meta = PAYMENT_STATUS_META[status] ?? { label: status, tone: 'neutral' as const };
  return <StatusBadge tone={meta.tone}>{meta.label}</StatusBadge>;
}

export default function PaymentDetailPage() {
  const { id = '' } = useParams();
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  const query = usePaymentQuery(id);
  const retryMutation = useRetryPaymentMutation(id);

  useDocumentTitle('Payment');

  useEffect(() => {
    if (id && query.data) saveRecentPaymentId(id);
  }, [id, query.data]);

  if (query.isLoading) {
    return (
      <>
        <PageHeader title="Payment" description="Loading payment details." />
        <LoadingState label="Loading payment…" rows={5} />
      </>
    );
  }

  if (query.error) {
    const error = normalizeApiError(query.error);
    if (error.status === 404) {
      return (
        <>
          <PageHeader title="Payment not found" description="No payment has this id." />
          <EmptyState
            title="Unknown payment"
            description="Check the id, or look up another payment."
            action={
              <Button asChild variant="outline" size="sm">
                <Link to="/payments">Back to payment lookup</Link>
              </Button>
            }
          />
        </>
      );
    }
    return (
      <>
        <PageHeader title="Payment" description="The payment could not be loaded." />
        <ErrorState
          message={error.message}
          correlationId={error.correlationId}
          onRetry={() => void query.refetch()}
        />
      </>
    );
  }

  const data = query.data;
  if (!data) return null;
  const { payment, attempts } = data;
  const canRetry = payment.status === 'FAILED' || payment.status === 'PENDING';

  async function handleRetry() {
    setActionError(null);
    try {
      const updated = await retryMutation.mutateAsync();
      toast.success('Payment retry requested', {
        description: `Payment status is now ${updated.status}.`,
      });
    } catch (error) {
      const apiError = normalizeApiError(error);
      if (apiError.status === 503) {
        setActionError(
          'Payment gateway is unavailable; nothing was charged and the payment stays PENDING. Try again later.',
        );
      } else if (apiError.status === 409) {
        setActionError(`Conflict: ${apiError.message} The payment was refreshed; review it first.`);
      } else {
        setActionError(apiError.message);
      }
      void query.refetch();
    }
  }

  return (
    <>
      <PageHeader
        title={
          <span className="flex flex-wrap items-center gap-2">
            Payment <PaymentStatusBadge status={payment.status} />
          </span>
        }
        description="Payment details and completed gateway attempts."
        actions={
          <>
            <Button variant="outline" size="sm" onClick={() => void query.refetch()}>
              Refresh
            </Button>
            {canRetry ? (
              <Button variant="primary" size="sm" onClick={() => setConfirmOpen(true)}>
                Retry payment
              </Button>
            ) : null}
          </>
        }
      />

      {actionError ? (
        <Alert tone="danger" title="Retry failed" className="mb-4">
          {actionError}
        </Alert>
      ) : null}

      {!canRetry ? (
        <Alert tone="info" className="mb-4">
          This payment is {PAYMENT_STATUS_META[payment.status]?.label ?? payment.status} and cannot
          be retried.
        </Alert>
      ) : null}

      <div className="grid gap-6 xl:grid-cols-2">
        <SectionCard title="Payment summary" description={`Payment id ${payment.id}`}>
          <KeyValueList
            items={[
              {
                label: 'Amount',
                value: (
                  <span className="text-base font-semibold">
                    <Money value={payment.amount} currency={payment.currency} />
                  </span>
                ),
              },
              { label: 'Status', value: <PaymentStatusBadge status={payment.status} /> },
              {
                label: 'Transaction',
                value: (
                  <span className="flex flex-wrap items-center gap-2">
                    <Link
                      to={`/transactions/${payment.transactionId}`}
                      className="text-primary underline-offset-2 hover:underline"
                    >
                      {payment.transactionRef}
                    </Link>
                    <CopyButton value={payment.transactionId} label="Copy transaction ID" />
                  </span>
                ),
              },
              {
                label: 'Transaction ID',
                value: (
                  <span className="inline-flex items-center gap-1 font-mono text-xs">
                    {payment.transactionId}
                    <CopyButton value={payment.transactionId} label="Copy transaction ID" />
                  </span>
                ),
              },
              {
                label: 'Customer ID',
                value: (
                  <span className="inline-flex items-center gap-1 font-mono text-xs">
                    {payment.customerId}
                    <CopyButton value={payment.customerId} label="Copy customer ID" />
                  </span>
                ),
              },
              { label: 'Gateway reference', value: payment.gatewayReference || '—' },
              { label: 'Attempt number', value: payment.attemptNumber },
              { label: 'Failure code', value: payment.failureCode ?? '—' },
              { label: 'Failure reason', value: payment.failureReason ?? '—' },
              { label: 'Created', value: <DateTime value={payment.createdAt} /> },
              { label: 'Updated', value: <DateTime value={payment.updatedAt} /> },
              {
                label: 'Refunded at',
                value: payment.refundedAt ? <DateTime value={payment.refundedAt} /> : '—',
              },
              { label: 'Refund reference', value: payment.refundReference ?? '—' },
            ]}
          />
        </SectionCard>

        <SectionCard
          title="Gateway attempts"
          description="Completed attempts in the order the backend returned them."
        >
          {attempts.length === 0 ? (
            <EmptyState
              title="No completed gateway attempts yet"
              description="Attempts appear after the payment gateway responds."
              className="border-0 py-6"
            />
          ) : (
            <ol className="space-y-4">
              {attempts.map((attempt) => (
                <li
                  key={`${attempt.attemptNumber}-${attempt.attemptedAt}`}
                  className="border-l-2 border-border pl-3"
                >
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-medium text-text">Attempt {attempt.attemptNumber}</span>
                    <StatusBadge tone={attempt.status === 'SUCCEEDED' ? 'success' : 'danger'}>
                      {attempt.status === 'SUCCEEDED' ? 'Succeeded' : 'Failed'}
                    </StatusBadge>
                  </div>
                  <p className="mt-1 text-xs text-text-muted">
                    Attempted <DateTime value={attempt.attemptedAt} />
                  </p>
                  <div className="mt-2 space-y-2">
                    <JsonViewer data={attempt.requestPayload} summary="View request payload" />
                    <JsonViewer data={attempt.responsePayload} summary="View response payload" />
                  </div>
                </li>
              ))}
            </ol>
          )}
        </SectionCard>
      </div>

      <ConfirmDialog
        open={confirmOpen}
        onOpenChange={setConfirmOpen}
        title="Retry this payment?"
        description={
          payment.status === 'FAILED'
            ? `Retries are bounded by the payment attempt budget. This sends a new retry for ${payment.transactionRef}.`
            : `Recovery retry for a payment parked after a dead-lettered event. This is not budget-bounded. The payment stays PENDING if the gateway circuit is open.`
        }
        confirmLabel="Retry payment"
        onConfirm={handleRetry}
      />
    </>
  );
}
