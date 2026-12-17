import { apiClient } from '@/lib/api/client';
import { ENDPOINTS } from '@/lib/api/endpoints';
import { buildQueryString } from '@/lib/utils/search-params';
import type { PageResponse } from '@/types/api';
import type { NotificationListQuery, NotificationResponse } from '@/features/notifications/types';

export async function listNotifications(
  query: NotificationListQuery,
): Promise<PageResponse<NotificationResponse>> {
  const qs = buildQueryString({
    status: query.status,
    page: query.page,
    size: query.size,
  });
  const response = await apiClient.get<PageResponse<NotificationResponse>>(
    `${ENDPOINTS.notifications.list}?${qs}`,
  );
  return response.data;
}

export async function getNotification(id: string): Promise<NotificationResponse> {
  const response = await apiClient.get<NotificationResponse>(ENDPOINTS.notifications.detail(id));
  return response.data;
}
