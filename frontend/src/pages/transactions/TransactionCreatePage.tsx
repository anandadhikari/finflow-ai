import { zodResolver } from '@hookform/resolvers/zod';
import { useState } from 'react';
import { useForm } from 'react-hook-form';
import { Link, useNavigate } from 'react-router';
import { toast } from 'sonner';

import { CopyButton } from '@/components/common/CopyButton';
import { PageHeader } from '@/components/common/PageHeader';
import { SectionCard } from '@/components/common/SectionCard';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { FormField } from '@/components/ui/form-field';
import { Input } from '@/components/ui/input';
import { useCreateTransactionMutation } from '@/features/transactions/hooks';
import {
  CURRENCY_OPTIONS,
  PAYMENT_METHOD_OPTIONS,
  createTransactionSchema,
  type CreateTransactionValues,
} from '@/features/transactions/schemas';
import { useCooldown } from '@/hooks/useCooldown';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';
import { fieldErrorMap, normalizeApiError } from '@/lib/api/errors';
import { generateIdempotencyKey } from '@/lib/utils/idempotency';

const KNOWN_FIELDS = ['customerId', 'amount', 'currency', 'paymentMethod'] as const;

export default function TransactionCreatePage() {
  useDocumentTitle('New transaction');
  const navigate = useNavigate();
  const mutation = useCreateTransactionMutation();
  const cooldown = useCooldown();
  const [idempotencyKey, setIdempotencyKey] = useState(generateIdempotencyKey);
  const [hasAttempted, setHasAttempted] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [retryable, setRetryable] = useState(false);

  const {
    register,
    handleSubmit,
    setError,
    formState: { errors },
  } = useForm<CreateTransactionValues>({
    resolver: zodResolver(createTransactionSchema),
    defaultValues: { customerId: '', amount: '', currency: 'INR', paymentMethod: 'UPI' },
  });

  const submitting = mutation.isPending || cooldown.isCoolingDown;

  async function submit(values: CreateTransactionValues) {
    setFormError(null);
    setRetryable(false);
    setHasAttempted(true);
    try {
      const transaction = await mutation.mutateAsync({
        payload: {
          customerId: values.customerId.trim(),
          amount: Number(values.amount),
          currency: values.currency.trim(),
          paymentMethod: values.paymentMethod.trim(),
        },
        idempotencyKey,
      });
      toast.success('Transaction created', { description: transaction.transactionRef });
      setIdempotencyKey(generateIdempotencyKey());
      navigate(`/transactions/${transaction.id}`);
    } catch (error) {
      const apiError = normalizeApiError(error);
      const fields = fieldErrorMap(apiError);
      let mapped = false;
      for (const field of KNOWN_FIELDS) {
        const message = fields[field];
        if (message) {
          setError(field, { type: 'server', message });
          mapped = true;
        }
      }
      if (apiError.status === 429) {
        cooldown.start(apiError.retryAfterSeconds ?? 60);
      }
      if (apiError.isNetworkError && !apiError.isTimeout) {
        setRetryable(true);
        setFormError(
          'The request may not have reached the server. Submit again to retry with the same idempotency key.',
        );
      } else if (apiError.isTimeout) {
        setRetryable(true);
        setFormError(
          'No response within 15 seconds. Submit again to retry with the same idempotency key.',
        );
      } else if (!mapped) {
        setFormError(apiError.message);
      }
    }
  }

  const canChangeKey = !submitting && (!hasAttempted || retryable);

  return (
    <>
      <PageHeader
        title="New transaction"
        description="Create a payment transaction. A payment starts automatically after creation."
        actions={
          <Button asChild variant="outline" size="sm">
            <Link to="/transactions">Back to transactions</Link>
          </Button>
        }
      />

      <div className="grid gap-6 xl:grid-cols-[minmax(0,1fr)_320px]">
        <SectionCard
          title="Transaction details"
          description="All fields follow backend validation."
        >
          {formError ? (
            <Alert tone="danger" title="Transaction not created" className="mb-4">
              {formError}
              {cooldown.isCoolingDown ? ` Try again in ${cooldown.remaining} s.` : ''}
            </Alert>
          ) : null}
          <form noValidate className="max-w-2xl space-y-4" onSubmit={handleSubmit(submit)}>
            <FormField
              label="Customer ID"
              htmlFor="tx-customer"
              error={errors.customerId?.message}
              hint="UUID of the customer."
              required
            >
              <Input id="tx-customer" disabled={submitting} {...register('customerId')} />
            </FormField>
            <div className="grid gap-4 sm:grid-cols-2">
              <FormField
                label="Amount"
                htmlFor="tx-amount"
                error={errors.amount?.message}
                hint="Greater than zero, up to 17 digits and 2 decimals."
                required
              >
                <Input
                  id="tx-amount"
                  inputMode="decimal"
                  placeholder="2500.00"
                  disabled={submitting}
                  {...register('amount')}
                />
              </FormField>
              <FormField
                label="Currency"
                htmlFor="tx-currency"
                error={errors.currency?.message}
                hint={`3 uppercase letters, e.g. ${CURRENCY_OPTIONS.join(', ')}.`}
                required
              >
                <Input
                  id="tx-currency"
                  list="currency-options"
                  disabled={submitting}
                  {...register('currency')}
                />
                <datalist id="currency-options">
                  {CURRENCY_OPTIONS.map((code) => (
                    <option key={code} value={code} />
                  ))}
                </datalist>
              </FormField>
            </div>
            <FormField
              label="Payment method"
              htmlFor="tx-method"
              error={errors.paymentMethod?.message}
              hint="Uppercase code, for example UPI, CARD, NEFT or NET_BANKING."
              required
            >
              <Input
                id="tx-method"
                list="payment-method-options"
                disabled={submitting}
                {...register('paymentMethod')}
              />
              <datalist id="payment-method-options">
                {PAYMENT_METHOD_OPTIONS.map((method) => (
                  <option key={method} value={method} />
                ))}
              </datalist>
            </FormField>

            <div className="flex flex-wrap gap-2">
              <Button
                type="submit"
                isLoading={mutation.isPending}
                loadingLabel="Creating…"
                disabled={submitting}
              >
                {cooldown.isCoolingDown
                  ? `Try again in ${cooldown.remaining} s`
                  : retryable
                    ? 'Retry with same key'
                    : 'Create transaction'}
              </Button>
              <Button asChild variant="outline">
                <Link to="/transactions">Cancel</Link>
              </Button>
            </div>
          </form>
        </SectionCard>

        <div className="space-y-4">
          <SectionCard
            title="Idempotency key"
            description="The key stays the same when you retry this form, so a repeated submit returns the original transaction."
          >
            <div className="flex items-center gap-2">
              <code className="min-w-0 flex-1 break-all rounded-sm bg-surface-muted px-2 py-1 font-mono text-xs">
                {idempotencyKey}
              </code>
              <CopyButton value={idempotencyKey} label="Copy idempotency key" />
            </div>
            <Button
              variant="outline"
              size="sm"
              className="mt-3"
              disabled={!canChangeKey}
              onClick={() => {
                setIdempotencyKey(generateIdempotencyKey());
                setHasAttempted(false);
              }}
            >
              New key
            </Button>
            <p className="mt-2 text-xs text-text-muted">
              You can request a new key before the first submit, or after a completed or failed
              submit. While a submit is in flight or uncertain, the key stays fixed.
            </p>
          </SectionCard>
          <Alert tone="info" title="Lifecycle">
            Cancel is possible while the transaction is Created or Processing. Refund is possible
            after it reaches Success.
          </Alert>
        </div>
      </div>
    </>
  );
}
