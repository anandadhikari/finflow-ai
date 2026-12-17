import { isAxiosError } from 'axios';

import type { ApiErrorResponse, FieldError } from '@/types/api';

export interface ApiErrorInit {
  status: number;
  message: string;
  error?: string | undefined;
  path?: string | undefined;
  fieldErrors?: FieldError[] | undefined;
  correlationId?: string | undefined;
  retryAfterSeconds?: number | undefined;
  isNetworkError?: boolean | undefined;
  isTimeout?: boolean | undefined;
  isCanceled?: boolean | undefined;
}

/** Normalized error shape used by every page, hook and form. */
export class ApiError extends Error {
  readonly status: number;
  readonly error: string;
  readonly path: string;
  readonly fieldErrors: FieldError[];
  readonly correlationId: string | undefined;
  readonly retryAfterSeconds: number | undefined;
  readonly isNetworkError: boolean;
  readonly isTimeout: boolean;
  readonly isCanceled: boolean;

  constructor(init: ApiErrorInit) {
    super(init.message);
    this.name = 'ApiError';
    this.status = init.status;
    this.error = init.error ?? 'Request failed';
    this.path = init.path ?? '';
    this.fieldErrors = init.fieldErrors ?? [];
    this.correlationId = init.correlationId;
    this.retryAfterSeconds = init.retryAfterSeconds;
    this.isNetworkError = init.isNetworkError ?? false;
    this.isTimeout = init.isTimeout ?? false;
    this.isCanceled = init.isCanceled ?? false;
  }
}

export function parseRetryAfter(value: unknown, fallbackSeconds = 60): number {
  const raw = Array.isArray(value) ? value[0] : value;
  if (typeof raw === 'number' && Number.isFinite(raw)) return Math.max(0, Math.ceil(raw));
  if (typeof raw !== 'string' || raw.trim() === '') return fallbackSeconds;
  const seconds = Number(raw);
  if (Number.isFinite(seconds)) return Math.max(0, Math.ceil(seconds));
  const dateMs = Date.parse(raw);
  if (!Number.isNaN(dateMs)) return Math.max(0, Math.ceil((dateMs - Date.now()) / 1000));
  return fallbackSeconds;
}

function readHeader(headers: unknown, name: string): string | undefined {
  if (!headers || typeof headers !== 'object') return undefined;
  const getter = headers as { get?: (key: string) => unknown };
  if (typeof getter.get === 'function') {
    const value = getter.get(name);
    if (typeof value === 'string' && value !== '') return value;
  }
  const record = headers as Record<string, unknown>;
  const value = record[name] ?? record[name.toLowerCase()];
  return typeof value === 'string' && value !== '' ? value : undefined;
}

function isApiErrorBody(value: unknown): value is Partial<ApiErrorResponse> {
  return typeof value === 'object' && value !== null;
}

const STATUS_MESSAGES: Record<number, string> = {
  400: 'The request is not valid.',
  401: 'Your session has ended. Sign in again.',
  403: 'You do not have permission to do this.',
  404: 'The requested item was not found.',
  409: 'The item changed or is in another state. Refresh and review before trying again.',
  429: 'Too many requests. Wait a moment and try again.',
  500: 'The service hit an unexpected error.',
  503: 'The service is unavailable. Try again later.',
};

export function statusMessage(status: number): string {
  return STATUS_MESSAGES[status] ?? 'The request failed.';
}

/** Convert any thrown Axios/network error into an ApiError with backend message and headers. */
export function normalizeApiError(error: unknown): ApiError {
  if (error instanceof ApiError) return error;

  if (isAxiosError(error)) {
    const correlationId =
      readHeader(error.response?.headers, 'x-correlation-id') ??
      readHeader(error.config?.headers, 'x-correlation-id');
    if (error.code === 'ERR_CANCELED') {
      return new ApiError({ status: 0, message: 'The request was cancelled.', isCanceled: true });
    }
    if (error.code === 'ECONNABORTED' || /timeout/i.test(error.message)) {
      return new ApiError({
        status: 0,
        message: 'The request timed out. Check the connection and try again.',
        correlationId,
        isTimeout: true,
        isNetworkError: true,
      });
    }
    const response = error.response;
    if (!response) {
      return new ApiError({
        status: 0,
        message: 'Cannot reach the API gateway. Check the connection and try again.',
        correlationId,
        isNetworkError: true,
      });
    }
    const body: unknown = response.data;
    const parsed = isApiErrorBody(body) ? body : {};
    const status = typeof parsed.status === 'number' ? parsed.status : response.status;
    const message =
      typeof parsed.message === 'string' && parsed.message.trim() !== ''
        ? parsed.message
        : statusMessage(status);
    return new ApiError({
      status,
      message,
      error: typeof parsed.error === 'string' ? parsed.error : undefined,
      path: typeof parsed.path === 'string' ? parsed.path : undefined,
      fieldErrors: Array.isArray(parsed.fieldErrors) ? parsed.fieldErrors : [],
      correlationId,
      retryAfterSeconds:
        status === 429 ? parseRetryAfter(readHeader(response.headers, 'retry-after')) : undefined,
    });
  }

  if (error instanceof Error) {
    return new ApiError({
      status: 0,
      message: error.message || statusMessage(0),
      isNetworkError: true,
    });
  }
  return new ApiError({ status: 0, message: statusMessage(0), isNetworkError: true });
}

/** Field errors keyed by field name, for react-hook-form setError mapping. */
export function fieldErrorMap(error: unknown): Record<string, string> {
  const normalized = normalizeApiError(error);
  const map: Record<string, string> = {};
  for (const entry of normalized.fieldErrors) {
    if (entry && typeof entry.field === 'string' && !(entry.field in map)) {
      map[entry.field] = entry.message;
    }
  }
  return map;
}

export function toApiError(error: unknown): ApiError {
  return normalizeApiError(error);
}
