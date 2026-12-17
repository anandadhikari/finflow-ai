/** Client-side limits mirroring backend validation. The backend remains the authority. */
export const LIMITS = {
  usernameMax: 100,
  passwordMax: 200,
  refreshTokenMax: 4096,
  idempotencyKeyMax: 100,
  pageSizeDefault: 20,
  pageSizeMax: 100,
  transactionAmountIntegerDigits: 17,
  transactionAmountFractionDigits: 2,
  paymentMethodMax: 30,
  sourceMax: 30,
  documentTypeMax: 30,
  categoryMax: 40,
  assignedToMax: 100,
  resolutionNotesMax: 1000,
  investigationQuestionMax: 1000,
  questionMax: 500,
  knowledgeQueryMax: 500,
  knowledgeDocumentNameMax: 200,
  knowledgeTopKMax: 20,
  requeueIdsMax: 100,
  replayMaxRecordsMax: 1000,
  replayDefaultMaxRecords: 100,
  insightsDaysMin: 1,
  insightsDaysMax: 90,
  insightsDaysDefault: 7,
  recentItemsMax: 10,
} as const;

export const INSIGHTS_DAY_OPTIONS = [7, 30, 90] as const;
export type InsightsDays = (typeof INSIGHTS_DAY_OPTIONS)[number];
