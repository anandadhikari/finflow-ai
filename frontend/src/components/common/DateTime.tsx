import { cn } from '@/lib/utils/cn';
import { formatDateTime } from '@/lib/utils/format';

export interface DateTimeProps {
  value: string | number | Date | null | undefined;
  locale?: string | undefined;
  timeZone?: string | undefined;
  className?: string | undefined;
}

/** Local date/time text with the exact ISO instant in the tooltip. */
export function DateTime({ value, locale, timeZone, className }: DateTimeProps) {
  const text = formatDateTime(value, {
    ...(locale ? { locale } : {}),
    ...(timeZone ? { timeZone } : {}),
  });
  if (text === '—') {
    return <span className={cn('text-text-muted', className)}>—</span>;
  }
  const date = value instanceof Date ? value : new Date(value as string | number);
  const iso = date.toISOString();
  return (
    <time
      dateTime={iso}
      title={`${iso} (UTC)`}
      className={cn('whitespace-nowrap tabular-nums', className)}
    >
      {text}
    </time>
  );
}
