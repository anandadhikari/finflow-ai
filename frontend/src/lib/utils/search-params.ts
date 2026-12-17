import { z } from 'zod';

import { LIMITS } from '@/lib/constants/limits';
import { PAGE_SIZE_OPTIONS } from '@/types/common';

/** Shared URL filter parsing helpers. Invalid values fall back to defaults. */
export const pageSchema = z.coerce.number().int().min(0).catch(0);

export const pageSizeSchema = z.coerce
  .number()
  .int()
  .refine((value) => (PAGE_SIZE_OPTIONS as readonly number[]).includes(value))
  .catch(LIMITS.pageSizeDefault);

export function readParam(params: URLSearchParams, key: string): string | undefined {
  const value = params.get(key);
  return value !== null && value.trim() !== '' ? value.trim() : undefined;
}

export function readNumberParam(
  params: URLSearchParams,
  key: string,
  fallback: number,
  options: { min?: number; max?: number; allowed?: readonly number[] } = {},
): number {
  const raw = readParam(params, key);
  if (raw === undefined) return fallback;
  const value = Number(raw);
  if (!Number.isInteger(value)) return fallback;
  if (options.allowed && !options.allowed.includes(value)) return fallback;
  if (options.min !== undefined && value < options.min) return fallback;
  if (options.max !== undefined && value > options.max) return fallback;
  return value;
}

export function readEnumParam<T extends string>(
  params: URLSearchParams,
  key: string,
  allowed: readonly T[],
): T | undefined {
  const raw = readParam(params, key);
  if (raw === undefined) return undefined;
  return (allowed as readonly string[]).includes(raw) ? (raw as T) : undefined;
}

/** Build a query string from sparse values; undefined, null and '' are omitted. */
export function buildQueryString(
  values: Record<string, string | number | null | undefined>,
): string {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(values)) {
    if (value === undefined || value === null || value === '') continue;
    params.set(key, String(value));
  }
  return params.toString();
}

/** Only allow same-origin absolute paths as post-login redirect targets. */
export function safeRedirect(from: string | null | undefined): string {
  if (!from) return '/dashboard';
  if (!from.startsWith('/') || from.startsWith('//') || from.startsWith('/\\')) return '/dashboard';
  if (from === '/login' || from.startsWith('/login?') || from.startsWith('/login/')) {
    return '/dashboard';
  }
  return from;
}
