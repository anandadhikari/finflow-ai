const EMPTY = '—';

/**
 * Format a money amount for display only. The UI never adds, rounds or derives financial values.
 * Digits are kept as decimal text, so amounts above Number.MAX_SAFE_INTEGER keep every digit.
 * The backend returns REST money fields as JSON numbers (gap G6); strings are handled exactly.
 */
export function formatMoney(
  value: number | string | null | undefined,
  currency: string | null | undefined,
  locale?: string,
): string {
  if (value === null || value === undefined || value === '' || !currency) return EMPTY;
  if (typeof value === 'number' && !Number.isFinite(value)) return EMPTY;
  const match = /^(-?)(\d+)(?:\.(\d+))?$/.exec(String(value).trim());
  if (!match) return EMPTY;
  const negative = match[1] === '-';
  const integerText = (match[2] ?? '0').replace(/^0+(?=\d)/, '');
  const fractionText = match[3] ? match[3].padEnd(2, '0') : '00';
  try {
    const pattern = new Intl.NumberFormat(locale, {
      style: 'currency',
      currency,
      currencyDisplay: 'code',
      minimumFractionDigits: 2,
      maximumFractionDigits: 2,
    }).formatToParts(0);
    const groupedInteger = new Intl.NumberFormat(locale, {
      useGrouping: true,
      maximumFractionDigits: 0,
    }).format(BigInt(integerText));
    let result = '';
    let digitsAdded = false;
    for (const part of pattern) {
      if (part.type === 'currency') result += currency;
      else if (part.type === 'literal' || part.type === 'decimal') result += part.value;
      else if (part.type === 'fraction') result += fractionText;
      else if (part.type === 'integer' || part.type === 'group') {
        if (!digitsAdded) {
          result += negative ? '-' : '';
          result += groupedInteger;
          digitsAdded = true;
        }
      }
    }
    return result;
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
