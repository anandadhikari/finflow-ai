import { useQuery } from '@tanstack/react-query';

import { getNotification, listNotifications } from '@/features/notifications/api';
import type { NotificationListQuery } from '@/features/notifications/types';
import { NOTIFICATION_STATUSES, type NotificationStatus } from '@/lib/constants/enums';
import { LIMITS } from '@/lib/constants/limits';
import { readEnumParam, readNumberParam } from '@/lib/utils/search-params';

export const notificationKeys = {
  all: ['notifications'] as const,
  list: (query: NotificationListQuery) => ['notifications', 'list', query] as const,
  detail: (id: string) => ['notifications', 'detail', id] as const,
};

export function useNotificationsQuery(query: NotificationListQuery) {
  return useQuery({
    queryKey: notificationKeys.list(query),
    queryFn: () => listNotifications(query),
    staleTime: 30_000,
    placeholderData: (previous) => previous,
  });
}

export function useNotificationQuery(id: string) {
  return useQuery({
    queryKey: notificationKeys.detail(id),
    queryFn: () => getNotification(id),
    enabled: id !== '',
    staleTime: 60_000,
  });
}

export function parseNotificationFilters(params: URLSearchParams): NotificationListQuery {
  const status = readEnumParam<NotificationStatus>(params, 'status', NOTIFICATION_STATUSES);
  const page = readNumberParam(params, 'page', 0, { min: 0 });
  const size = readNumberParam(params, 'size', LIMITS.pageSizeDefault, {
    allowed: [20, 50, 100],
  });
  return { status, page, size };
}
