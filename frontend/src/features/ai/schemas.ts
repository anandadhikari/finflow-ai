import { z } from 'zod';

import { LIMITS } from '@/lib/constants/limits';
import { UPPER_CODE_PATTERN } from '@/lib/utils/validation';

export const investigationSchema = z.object({
  question: z
    .string()
    .trim()
    .min(1, 'Enter a question for the investigation.')
    .max(
      LIMITS.investigationQuestionMax,
      `Use ${LIMITS.investigationQuestionMax} characters or fewer.`,
    ),
});

export const questionSchema = z.object({
  question: z
    .string()
    .trim()
    .min(1, 'Enter a question.')
    .max(LIMITS.questionMax, `Use ${LIMITS.questionMax} characters or fewer.`),
  days: z.coerce
    .number()
    .int()
    .min(LIMITS.insightsDaysMin)
    .max(LIMITS.insightsDaysMax)
    .default(LIMITS.insightsDaysDefault),
});

export const knowledgeSearchSchema = z.object({
  query: z
    .string()
    .trim()
    .min(1, 'Enter a search query.')
    .max(LIMITS.knowledgeQueryMax, `Use ${LIMITS.knowledgeQueryMax} characters or fewer.`),
  documentType: z
    .string()
    .trim()
    .max(LIMITS.documentTypeMax, `Use ${LIMITS.documentTypeMax} characters or fewer.`)
    .optional(),
  topK: z.coerce
    .number()
    .int()
    .min(1, 'Use a number from 1 to 20.')
    .max(LIMITS.knowledgeTopKMax, 'Use a number from 1 to 20.')
    .default(5),
});

export const knowledgeUploadSchema = z.object({
  documentType: z
    .string()
    .trim()
    .regex(UPPER_CODE_PATTERN, 'Use an uppercase code such as RUNBOOK (2–30 characters).'),
  documentName: z
    .string()
    .trim()
    .max(
      LIMITS.knowledgeDocumentNameMax,
      `Use ${LIMITS.knowledgeDocumentNameMax} characters or fewer.`,
    ),
  roles: z
    .array(z.enum(['OPERATOR', 'ADMIN']))
    .min(1, 'Choose at least one role that can read this document.'),
});

export type KnowledgeUploadValues = z.infer<typeof knowledgeUploadSchema>;

export const QUESTION_PRESETS = [
  'Summarize all high-priority unresolved exceptions',
  'Which category increased this week?',
  'Show similar/historical category counts',
] as const;
