import { useMutation } from '@tanstack/react-query';

import { rebuildProjection, replayDlt, requeueOutbox } from '@/features/admin/api';
import type { OutboxOwner, ReplayConsumer } from '@/features/admin/types';

export function useRequeueOutboxMutation() {
  return useMutation({
    mutationFn: (variables: { owner: OutboxOwner; eventIds: string[] }) =>
      requeueOutbox(variables.owner, variables.eventIds),
  });
}

export function useReplayDltMutation() {
  return useMutation({
    mutationFn: (variables: { consumer: ReplayConsumer; maxRecords: number | undefined }) =>
      replayDlt(variables.consumer, variables.maxRecords),
  });
}

export function useRebuildProjectionMutation() {
  return useMutation({ mutationFn: rebuildProjection });
}
