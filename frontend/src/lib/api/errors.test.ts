import { AxiosError, AxiosHeaders } from 'axios';
import { describe, expect, it } from 'vitest';

import {
  ApiError,
  fieldErrorMap,
  normalizeApiError,
  parseRetryAfter,
  statusMessage,
} from '@/lib/api/errors';

function axiosWithResponse(status: number, data: unknown, headers: Record<string, string> = {}) {
  const response = {
    status,
    data,
    statusText: 'Error',
    headers: new AxiosHeaders(headers),
    config: { headers: new AxiosHeaders() },
  };
  return new AxiosError('Request failed', 'ERR_BAD_REQUEST', response.config, undefined, response);
}

describe('normalizeApiError', () => {
  it('keeps the backend message, field errors, correlation id and Retry-After', () => {
    const error = normalizeApiError(
      axiosWithResponse(
        429,
        {
          status: 429,
          error: 'Too Many Requests',
          message: 'Rate limit exceeded',
          path: '/api/v1/transactions',
          fieldErrors: [{ field: 'amount', message: 'must be greater than zero' }],
        },
        { 'x-correlation-id': 'corr-1', 'retry-after': '45' },
      ),
    );
    expect(error).toBeInstanceOf(ApiError);
    expect(error.status).toBe(429);
    expect(error.message).toBe('Rate limit exceeded');
    expect(error.correlationId).toBe('corr-1');
    expect(error.retryAfterSeconds).toBe(45);
    expect(error.fieldErrors).toHaveLength(1);
    expect(fieldErrorMap(error)).toEqual({ amount: 'must be greater than zero' });
  });

  it('falls back to a status message when the body has no message', () => {
    const error = normalizeApiError(axiosWithResponse(503, {}));
    expect(error.status).toBe(503);
    expect(error.message).toBe(statusMessage(503));
  });

  it('classifies timeout, network and canceled errors', () => {
    const timeout = new AxiosError('timeout of 15000ms exceeded', 'ECONNABORTED');
    expect(normalizeApiError(timeout).isTimeout).toBe(true);
    expect(normalizeApiError(timeout).status).toBe(0);
    const network = new AxiosError('Network Error', 'ERR_NETWORK');
    expect(normalizeApiError(network).isNetworkError).toBe(true);
    const canceled = new AxiosError('canceled', 'ERR_CANCELED');
    expect(normalizeApiError(canceled).isCanceled).toBe(true);
    expect(normalizeApiError(new Error('boom')).message).toBe('boom');
    expect(normalizeApiError('oops').status).toBe(0);
  });

  it('returns the same instance for an ApiError', () => {
    const existing = new ApiError({ status: 404, message: 'Not found' });
    expect(normalizeApiError(existing)).toBe(existing);
  });
});

describe('parseRetryAfter', () => {
  it('parses seconds, dates, arrays and falls back', () => {
    expect(parseRetryAfter('30')).toBe(30);
    expect(parseRetryAfter(12.2)).toBe(13);
    expect(parseRetryAfter(['7'])).toBe(7);
    expect(parseRetryAfter(undefined)).toBe(60);
    expect(parseRetryAfter('not a date')).toBe(60);
    const future = new Date(Date.now() + 5000).toUTCString();
    const parsed = parseRetryAfter(future);
    expect(parsed).toBeGreaterThanOrEqual(0);
    expect(parsed).toBeLessThanOrEqual(6);
  });
});
