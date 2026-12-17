import { cn } from '@/lib/utils/cn';
import { formatMoney } from '@/lib/utils/format';

export interface MoneyProps {
  value: number | string | null | undefined;
  currency: string | null | undefined;
  locale?: string | undefined;
  className?: string | undefined;
}

/** Display-only money formatting. It never adds, rounds or derives a financial value. */
export function Money({ value, currency, locale, className }: MoneyProps) {
  const text = formatMoney(value, currency, locale);
  const rawTitle = text === '—' ? undefined : `${String(value)} ${currency ?? ''}`.trim();
  return (
    <span
      className={cn('whitespace-nowrap tabular-nums', className)}
      title={rawTitle}
      data-raw-value={value ?? undefined}
    >
      {text}
    </span>
  );
}
