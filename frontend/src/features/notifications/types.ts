import type { NotificationChannel, NotificationStatus } from '@/lib/constants/enums';

export type { NotificationChannel, NotificationStatus };

export interface NotificationResponse {
  id: string;
  eventId: string;
  exceptionId: string;
  transactionReference: string | null;
  channel: NotificationChannel;
  recipient: string | null;
  subject: string | null;
  body: string;
  status: NotificationStatus;
  attempts: number;
  lastError: string | null;
  createdAt: string;
  sentAt: string | null;
}

export interface NotificationListQuery {
  status?: NotificationStatus | undefined;
  page: number;
  size: number;
}
