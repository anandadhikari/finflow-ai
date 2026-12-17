const EMPTY = '—';

/**
 * Format a money amount for display only. The UI never adds, rounds or derives financial values.
 * The backend currently returns REST money fields as JSON numbers (gap G6); the string branch
 * avoids floating point arithmetic and keeps the raw decimal digits for display.
 */
export function formatMoney(
  value: number | string | null | undefined,
  currency: string | null | undefined,
  locale?: string,
): string {
  if (value === null || value === undefined || value === '' || !currency) return EMPTY;
  const amount = typeof value === 'string' ? Number(value) : value;
  if (!Number.isFinite(amount)) return EMPTY;
  try {
    return new Intl.NumberFormat(locale, {
      style: 'currency',
      currency,
      currencyDisplay: 'code',
    }).format(amount);
  } catch {
    return EMPTY;
  }
}

export interface DateTimeFormatOptions {
  locale?: string;
  timeZone?: string;
}

/** Format an ISO instant in local time (or the given time zone) with a readable fallback. */
export function formatDateTime(
  value: string | number | Date | null | undefined,
  options: DateTimeFormatOptions = {},
): string {
  if (value === null || value === undefined || value === '') return EMPTY;
  const date = value instanceof Date ? value : new Date(value);
  if (Number.isNaN(date.getTime())) return EMPTY;
  const formatOptions: Intl.DateTimeFormatOptions = {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    timeZoneName: 'short',
  };
  if (options.timeZone) formatOptions.timeZone = options.timeZone;
  try {
    return new Intl.DateTimeFormat(options.locale, formatOptions).format(date);
  } catch {
    return EMPTY;
  }
}

/** Format a byte count for file hints and upload summaries. */
export function formatBytes(bytes: number | null | undefined, locale?: string): string {
  if (bytes === null || bytes === undefined || !Number.isFinite(bytes) || bytes < 0) return EMPTY;
  if (bytes < 1024) {
    return `${new Intl.NumberFormat(locale).format(bytes)} B`;
  }
  const units = ['KB', 'MB', 'GB'] as const;
  let size = bytes / 1024;
  let unitIndex = 0;
  while (size >= 1024 && unitIndex < units.length - 1) {
    size /= 1024;
    unitIndex += 1;
  }
  const unit = units[unitIndex] ?? 'KB';
  return `${new Intl.NumberFormat(locale, { maximumFractionDigits: 1 }).format(size)} ${unit}`;
}
