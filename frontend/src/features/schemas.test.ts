import { describe, expect, it } from 'vitest';

import { createTransactionSchema, parseTransactionFilters } from '@/features/transactions/schemas';
import {
  parseBatchResultsQuery,
  parseExceptionFilters,
  settlementUploadSchema,
  assignExceptionSchema,
  resolutionNotesSchema,
  reopenExceptionSchema,
  eventIdListSchema,
} from '@/features/reconciliation/schemas';
import {
  investigationSchema,
  knowledgeSearchSchema,
  knowledgeUploadSchema,
  questionSchema,
} from '@/features/ai/schemas';
import { loginSchema } from '@/features/auth/schemas/login.schema';
import { parseNotificationFilters } from '@/features/notifications/hooks';
import { IDS } from '@/test/mocks/data';

describe('login schema', () => {
  it('requires username and password within limits', () => {
    expect(loginSchema.safeParse({ username: ' operator ', password: 'secret' }).success).toBe(
      true,
    );
    expect(loginSchema.safeParse({ username: '', password: 'secret' }).success).toBe(false);
    expect(loginSchema.safeParse({ username: 'x'.repeat(101), password: 'secret' }).success).toBe(
      false,
    );
    expect(loginSchema.safeParse({ username: 'a', password: '' }).success).toBe(false);
  });
});

describe('transaction schemas', () => {
  it('accepts a valid create request and rejects bad values', () => {
    const valid = {
      customerId: IDS.customer,
      amount: '2500.00',
      currency: 'INR',
      paymentMethod: 'UPI',
    };
    expect(createTransactionSchema.safeParse(valid).success).toBe(true);
    expect(createTransactionSchema.safeParse({ ...valid, customerId: 'bad' }).success).toBe(false);
    expect(createTransactionSchema.safeParse({ ...valid, amount: '0' }).success).toBe(false);
    expect(createTransactionSchema.safeParse({ ...valid, amount: '1.234' }).success).toBe(false);
    expect(createTransactionSchema.safeParse({ ...valid, amount: '-5' }).success).toBe(false);
    expect(createTransactionSchema.safeParse({ ...valid, currency: 'inr' }).success).toBe(false);
    expect(createTransactionSchema.safeParse({ ...valid, paymentMethod: 'u' }).success).toBe(false);
  });

  it('parses transaction list filters with safe fallbacks', () => {
    const filters = parseTransactionFilters(
      new URLSearchParams(
        `status=FAILED&customerId=${IDS.customer}&createdFrom=2026-12-01T00:00:00Z&createdTo=bad&page=2&size=50`,
      ),
    );
    expect(filters.status).toBe('FAILED');
    expect(filters.customerId).toBe(IDS.customer);
    expect(filters.createdFrom).toBe('2026-12-01T00:00:00Z');
    expect(filters.createdTo).toBeUndefined();
    expect(filters.page).toBe(2);
    expect(filters.size).toBe(50);
    const bad = parseTransactionFilters(new URLSearchParams('status=NOPE&customerId=bad&size=7'));
    expect(bad.status).toBeUndefined();
    expect(bad.customerId).toBeUndefined();
    expect(bad.size).toBe(20);
    expect(bad.page).toBe(0);
  });
});

describe('reconciliation schemas', () => {
  it('validates settlement upload fields', () => {
    expect(
      settlementUploadSchema.safeParse({ source: 'GATEWAY_CSV', businessDate: '2026-12-17' })
        .success,
    ).toBe(true);
    expect(
      settlementUploadSchema.safeParse({ source: 'gateway', businessDate: '2026-12-17' }).success,
    ).toBe(false);
    expect(
      settlementUploadSchema.safeParse({ source: 'GATEWAY_CSV', businessDate: '17-12-2026' })
        .success,
    ).toBe(false);
  });

  it('validates exception actions', () => {
    expect(assignExceptionSchema.safeParse({ assignedTo: 'operator' }).success).toBe(true);
    expect(assignExceptionSchema.safeParse({ assignedTo: '' }).success).toBe(true);
    expect(assignExceptionSchema.safeParse({ assignedTo: 'x'.repeat(101) }).success).toBe(false);
    expect(resolutionNotesSchema.safeParse({ resolutionNotes: '   ' }).success).toBe(false);
    expect(resolutionNotesSchema.safeParse({ resolutionNotes: 'Fixed' }).success).toBe(true);
    expect(reopenExceptionSchema.safeParse({ reason: '' }).success).toBe(false);
    expect(eventIdListSchema.safeParse([]).success).toBe(false);
    expect(eventIdListSchema.safeParse([IDS.event]).success).toBe(true);
    expect(eventIdListSchema.safeParse(['bad']).success).toBe(false);
  });

  it('parses exception and batch filters', () => {
    const filters = parseExceptionFilters(
      new URLSearchParams(
        `status=OPEN&severity=HIGH&category=AMOUNT_MISMATCH&batchId=${IDS.batch}&page=1&size=100`,
      ),
    );
    expect(filters).toEqual({
      status: 'OPEN',
      severity: 'HIGH',
      category: 'AMOUNT_MISMATCH',
      batchId: IDS.batch,
      page: 1,
      size: 100,
    });
    const invalid = parseExceptionFilters(
      new URLSearchParams('status=NOPE&severity=X&batchId=bad&size=5'),
    );
    expect(invalid.status).toBeUndefined();
    expect(invalid.severity).toBeUndefined();
    expect(invalid.batchId).toBeUndefined();
    expect(invalid.size).toBe(20);
    expect(
      parseBatchResultsQuery(new URLSearchParams('matchStatus=MATCHED&page=1')).matchStatus,
    ).toBe('MATCHED');
    expect(
      parseBatchResultsQuery(new URLSearchParams('matchStatus=NOPE')).matchStatus,
    ).toBeUndefined();
  });

  it('parses notification filters', () => {
    const filters = parseNotificationFilters(new URLSearchParams('status=SENT&page=2&size=50'));
    expect(filters).toEqual({ status: 'SENT', page: 2, size: 50 });
    expect(parseNotificationFilters(new URLSearchParams('status=NOPE'))).toEqual({
      status: undefined,
      page: 0,
      size: 20,
    });
  });
});

describe('AI schemas', () => {
  it('validates investigation, question, search and upload values', () => {
    expect(investigationSchema.safeParse({ question: 'Why?' }).success).toBe(true);
    expect(investigationSchema.safeParse({ question: '   ' }).success).toBe(false);
    expect(investigationSchema.safeParse({ question: 'x'.repeat(1001) }).success).toBe(false);
    expect(questionSchema.safeParse({ question: 'Which?', days: '30' }).success).toBe(true);
    expect(questionSchema.safeParse({ question: 'Which?', days: 91 }).success).toBe(false);
    expect(knowledgeSearchSchema.safeParse({ query: 'mismatch', topK: '5' }).success).toBe(true);
    expect(knowledgeSearchSchema.safeParse({ query: '', topK: '5' }).success).toBe(false);
    expect(knowledgeSearchSchema.safeParse({ query: 'mismatch', topK: '21' }).success).toBe(false);
    expect(
      knowledgeUploadSchema.safeParse({
        documentType: 'RUNBOOK',
        documentName: '',
        roles: ['ADMIN'],
      }).success,
    ).toBe(true);
    expect(
      knowledgeUploadSchema.safeParse({
        documentType: 'runbook',
        documentName: '',
        roles: ['ADMIN'],
      }).success,
    ).toBe(false);
    expect(
      knowledgeUploadSchema.safeParse({ documentType: 'RUNBOOK', documentName: '', roles: [] })
        .success,
    ).toBe(false);
  });
});
