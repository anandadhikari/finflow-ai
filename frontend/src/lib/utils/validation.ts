export const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export const CURRENCY_PATTERN = /^[A-Z]{3}$/;
export const UPPER_CODE_PATTERN = /^[A-Z][A-Z_]{1,29}$/;
export const PAYMENT_METHOD_PATTERN = UPPER_CODE_PATTERN;
export const SOURCE_PATTERN = UPPER_CODE_PATTERN;
export const DOCUMENT_TYPE_PATTERN = UPPER_CODE_PATTERN;
export const CUSTOMER_ID_MESSAGE =
  'Enter a valid UUID, for example 1f0c2a9e-5c8d-4d61-9d5e-0b8c2f7a1e33.';

export function isValidUuid(value: string | null | undefined): boolean {
  return typeof value === 'string' && UUID_PATTERN.test(value.trim());
}

export function parseUuidList(input: string): { ids: string[]; invalid: string[] } {
  const parts = input
    .split(/[\s,;]+/)
    .map((part) => part.trim())
    .filter((part) => part !== '');
  const ids: string[] = [];
  const invalid: string[] = [];
  for (const part of parts) {
    if (UUID_PATTERN.test(part)) ids.push(part);
    else invalid.push(part);
  }
  return { ids, invalid };
}

/** Short UUID for tables and headers; the full value stays in the title/copy button. */
export function shortId(value: string | null | undefined, length = 8): string {
  if (!value) return '—';
  return value.length > length ? `${value.slice(0, length)}…` : value;
}

/** Convert a datetime-local value (local time) to an ISO-8601 UTC instant. */
export function localDateTimeToIso(value: string): string | null {
  if (!value) return null;
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return null;
  return date.toISOString();
}

/** Convert an ISO instant to the local datetime-local input format (YYYY-MM-DDTHH:mm). */
export function isoToLocalDateTimeInput(value: string | null | undefined): string {
  if (!value) return '';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '';
  const pad = (part: number) => String(part).padStart(2, '0');
  return `${String(date.getFullYear())}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}
