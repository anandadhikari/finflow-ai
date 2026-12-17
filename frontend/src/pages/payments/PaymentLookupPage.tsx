import { useState } from 'react';
import { Link, useNavigate } from 'react-router';

import { PageHeader } from '@/components/common/PageHeader';
import { SectionCard } from '@/components/common/SectionCard';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { FormField } from '@/components/ui/form-field';
import { Input } from '@/components/ui/input';
import { clearRecentPaymentIds, readRecentPaymentIds } from '@/features/payments/hooks';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';
import { isValidUuid } from '@/lib/utils/validation';

export default function PaymentLookupPage() {
  useDocumentTitle('Payments');
  const navigate = useNavigate();
  const [paymentId, setPaymentId] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [recent, setRecent] = useState<string[]>(() => readRecentPaymentIds());

  function openPayment(id: string) {
    const trimmed = id.trim();
    if (!isValidUuid(trimmed)) {
      setError('Enter a valid payment UUID.');
      return;
    }
    setError(null);
    navigate(`/payments/${trimmed}`);
  }

  return (
    <>
      <PageHeader title="Payments" description="Inspect and retry a payment by its id." />

      <div className="grid gap-6 xl:grid-cols-2">
        <SectionCard
          title="Open a payment"
          description="The backend has no payment list endpoint yet. Enter a payment id to inspect it."
        >
          <form
            noValidate
            className="space-y-4"
            onSubmit={(event) => {
              event.preventDefault();
              openPayment(paymentId);
            }}
          >
            <FormField label="Payment ID" htmlFor="payment-id" error={error ?? undefined} required>
              <Input
                id="payment-id"
                value={paymentId}
                onChange={(event) => setPaymentId(event.target.value)}
                placeholder="1f0c2a9e-5c8d-4d61-9d5e-0b8c2f7a1e33"
              />
            </FormField>
            <Button type="submit">Open payment</Button>
          </form>
          <Alert tone="info" className="mt-4">
            A transaction response does not include a payment id. Payments are driven by transaction
            events; use an id you already know.
          </Alert>
        </SectionCard>

        <SectionCard
          title="Recent payment ids"
          description="Saved in this browser only. The backend has no payment list endpoint."
          actions={
            recent.length > 0 ? (
              <Button
                variant="outline"
                size="sm"
                onClick={() => {
                  clearRecentPaymentIds();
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
              No recent payment ids. Open a payment and it will be listed here for quick access.
            </p>
          ) : (
            <ul className="space-y-2">
              {recent.map((id) => (
                <li key={id} className="flex items-center justify-between gap-2">
                  <Link
                    to={`/payments/${id}`}
                    className="min-w-0 break-all font-mono text-xs text-primary underline-offset-2 hover:underline"
                  >
                    {id}
                  </Link>
                </li>
              ))}
            </ul>
          )}
        </SectionCard>
      </div>
    </>
  );
}
