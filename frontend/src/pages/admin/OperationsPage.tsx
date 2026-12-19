import { useState } from 'react';

import { ConfirmDialog } from '@/components/common/ConfirmDialog';
import { CopyButton } from '@/components/common/CopyButton';
import { PageHeader } from '@/components/common/PageHeader';
import { SectionCard } from '@/components/common/SectionCard';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { FormField } from '@/components/ui/form-field';
import { Input } from '@/components/ui/input';
import { NativeSelect } from '@/components/ui/native-select';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { Textarea } from '@/components/ui/textarea';
import { REBUILD_TIMEOUT_MS, REPLAY_OPTIONS } from '@/features/admin/api';
import {
  useRebuildProjectionMutation,
  useReplayDltMutation,
  useRequeueOutboxMutation,
} from '@/features/admin/hooks';
import type {
  DltReplayResponse,
  OutboxOwner,
  OutboxRequeueResponse,
  ProjectionRebuildResponse,
  ReplayConsumer,
} from '@/features/admin/types';
import { eventIdListSchema } from '@/features/reconciliation/schemas';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';
import { normalizeApiError } from '@/lib/api/errors';
import { LIMITS } from '@/lib/constants/limits';
import { parseUuidList } from '@/lib/utils/validation';

export default function OperationsPage() {
  useDocumentTitle('Admin operations');

  const [outboxOwner, setOutboxOwner] = useState<OutboxOwner>('transactions');
  const [outboxInput, setOutboxInput] = useState('');
  const [outboxError, setOutboxError] = useState<string | null>(null);
  const [outboxResult, setOutboxResult] = useState<OutboxRequeueResponse | null>(null);
  const [pendingOutbox, setPendingOutbox] = useState<{ owner: OutboxOwner; ids: string[] } | null>(
    null,
  );

  const [consumer, setConsumer] = useState<ReplayConsumer>('payment-service');
  const [maxRecords, setMaxRecords] = useState('');
  const [replayError, setReplayError] = useState<string | null>(null);
  const [replayResult, setReplayResult] = useState<DltReplayResponse | null>(null);
  const [pendingReplay, setPendingReplay] = useState<{
    consumer: ReplayConsumer;
    maxRecords: number | undefined;
  } | null>(null);

  const [rebuildError, setRebuildError] = useState<{ message: string; timedOut: boolean } | null>(
    null,
  );
  const [rebuildResult, setRebuildResult] = useState<ProjectionRebuildResponse | null>(null);
  const [rebuildConfirm, setRebuildConfirm] = useState(false);

  const outboxMutation = useRequeueOutboxMutation();
  const replayMutation = useReplayDltMutation();
  const rebuildMutation = useRebuildProjectionMutation();

  const selectedReplay =
    REPLAY_OPTIONS.find((option) => option.value === consumer) ?? REPLAY_OPTIONS[0];

  function prepareOutbox() {
    setOutboxError(null);
    setOutboxResult(null);
    const { ids, invalid } = parseUuidList(outboxInput);
    if (invalid.length > 0) {
      setOutboxError(
        `Invalid UUID values: ${invalid.slice(0, 3).join(', ')}${invalid.length > 3 ? '…' : ''}`,
      );
      return;
    }
    const parsed = eventIdListSchema.safeParse(ids);
    if (!parsed.success) {
      setOutboxError(parsed.error.issues[0]?.message ?? 'Check the event ids.');
      return;
    }
    setPendingOutbox({ owner: outboxOwner, ids: parsed.data });
  }

  function prepareReplay() {
    setReplayError(null);
    setReplayResult(null);
    const trimmed = maxRecords.trim();
    let value: number | undefined;
    if (trimmed !== '') {
      const numberValue = Number(trimmed);
      if (
        !Number.isInteger(numberValue) ||
        numberValue < 1 ||
        numberValue > LIMITS.replayMaxRecordsMax
      ) {
        setReplayError(
          `maxRecords must be a whole number from 1 to ${LIMITS.replayMaxRecordsMax}.`,
        );
        return;
      }
      value = numberValue;
    }
    setPendingReplay({ consumer, maxRecords: value });
  }

  async function executeOutbox() {
    if (!pendingOutbox) return;
    setOutboxError(null);
    try {
      const result = await outboxMutation.mutateAsync({
        owner: pendingOutbox.owner,
        eventIds: pendingOutbox.ids,
      });
      setOutboxResult(result);
      setPendingOutbox(null);
    } catch (error) {
      const apiError = normalizeApiError(error);
      setOutboxError(
        apiError.correlationId
          ? `${apiError.message} (correlation ${apiError.correlationId})`
          : apiError.message,
      );
      setPendingOutbox(null);
    }
  }

  async function executeReplay() {
    if (!pendingReplay) return;
    setReplayError(null);
    try {
      const result = await replayMutation.mutateAsync(pendingReplay);
      setReplayResult(result);
      setPendingReplay(null);
    } catch (error) {
      const apiError = normalizeApiError(error);
      setReplayError(
        apiError.correlationId
          ? `${apiError.message} (correlation ${apiError.correlationId})`
          : apiError.message,
      );
      setPendingReplay(null);
    }
  }

  async function executeRebuild() {
    setRebuildError(null);
    try {
      const result = await rebuildMutation.mutateAsync();
      setRebuildResult(result);
    } catch (error) {
      const apiError = normalizeApiError(error);
      const message = apiError.isTimeout
        ? `The request timed out after ${REBUILD_TIMEOUT_MS / 1000} s. The backend may still finish the rebuild; check the backend logs and rebuild audit before retrying.`
        : apiError.message;
      setRebuildError({
        message: apiError.correlationId
          ? `${message} (correlation ${apiError.correlationId})`
          : message,
        timedOut: apiError.isTimeout,
      });
    }
    setRebuildConfirm(false);
  }

  return (
    <>
      <PageHeader
        title="Admin operations"
        description="Outbox requeue, dead-letter replay and projection rebuild."
      />

      <Alert tone="warning" title="Admin actions change backend state" className="mb-6">
        Every action on this page is audited with your identity. Each action runs once on confirm
        and is never retried automatically. There is no audit-log listing endpoint in this backend
        version; each result panel states that the action was audited.
      </Alert>

      <Tabs defaultValue="outbox">
        <TabsList aria-label="Admin operation groups">
          <TabsTrigger value="outbox">Outbox requeue</TabsTrigger>
          <TabsTrigger value="replay">Dead-letter replay</TabsTrigger>
          <TabsTrigger value="rebuild">Projection rebuild</TabsTrigger>
        </TabsList>

        <TabsContent value="outbox">
          <SectionCard
            title="Outbox requeue"
            description="Only terminal FAILED outbox rows change. Other ids are counted as notFailed or notFound."
          >
            {outboxError ? (
              <Alert tone="danger" title="Requeue failed" className="mb-4">
                {outboxError}
              </Alert>
            ) : null}
            <form
              noValidate
              className="space-y-4"
              onSubmit={(event) => {
                event.preventDefault();
                prepareOutbox();
              }}
            >
              <FormField label="Outbox owner" htmlFor="outbox-owner" className="max-w-xs">
                <NativeSelect
                  id="outbox-owner"
                  value={outboxOwner}
                  onChange={(event) => setOutboxOwner(event.target.value as OutboxOwner)}
                >
                  <option value="transactions">Transactions</option>
                  <option value="payments">Payments</option>
                  <option value="reconciliation">Reconciliation</option>
                </NativeSelect>
              </FormField>
              <FormField
                label="Event IDs"
                htmlFor="outbox-ids"
                hint={`One UUID per line or comma separated. 1 to ${LIMITS.requeueIdsMax} entries.`}
                counter={{
                  current: parseUuidList(outboxInput).ids.length,
                  max: LIMITS.requeueIdsMax,
                }}
              >
                <Textarea
                  id="outbox-ids"
                  rows={5}
                  value={outboxInput}
                  onChange={(event) => setOutboxInput(event.target.value)}
                  placeholder="1f0c2a9e-5c8d-4d61-9d5e-0b8c2f7a1e33"
                />
              </FormField>
              <Button type="submit" isLoading={outboxMutation.isPending} loadingLabel="Requeuing…">
                Requeue outbox events
              </Button>
            </form>
            {outboxResult ? (
              <Alert tone="success" title="Requeue completed (audited)" className="mt-4">
                <dl className="grid grid-cols-2 gap-2 sm:grid-cols-4">
                  <div>
                    <dt className="text-xs text-text-muted">Requested</dt>
                    <dd className="font-semibold tabular-nums">{outboxResult.requested}</dd>
                  </div>
                  <div>
                    <dt className="text-xs text-text-muted">Requeued</dt>
                    <dd className="font-semibold tabular-nums">{outboxResult.requeued}</dd>
                  </div>
                  <div>
                    <dt className="text-xs text-text-muted">Not failed</dt>
                    <dd className="font-semibold tabular-nums">{outboxResult.notFailed}</dd>
                  </div>
                  <div>
                    <dt className="text-xs text-text-muted">Not found</dt>
                    <dd className="font-semibold tabular-nums">{outboxResult.notFound}</dd>
                  </div>
                </dl>
              </Alert>
            ) : null}
          </SectionCard>
        </TabsContent>

        <TabsContent value="replay">
          <SectionCard
            title="Dead-letter replay"
            description="DLT means dead-letter topic. Consumers dedupe by event id. Replay never runs automatically."
          >
            {replayError ? (
              <Alert tone="danger" title="Replay failed" className="mb-4">
                {replayError}
              </Alert>
            ) : null}
            <form
              noValidate
              className="space-y-4"
              onSubmit={(event) => {
                event.preventDefault();
                prepareReplay();
              }}
            >
              <FormField label="Consumer mapping" htmlFor="replay-consumer">
                <NativeSelect
                  id="replay-consumer"
                  value={consumer}
                  onChange={(event) => setConsumer(event.target.value as ReplayConsumer)}
                >
                  {REPLAY_OPTIONS.map((option) => (
                    <option key={option.value} value={option.value}>
                      {option.service} consumes {option.topic}
                    </option>
                  ))}
                </NativeSelect>
              </FormField>
              {selectedReplay ? (
                <p className="text-xs text-text-muted">
                  Endpoint: <span className="font-mono">{selectedReplay.endpoint}</span>
                </p>
              ) : null}
              <FormField
                label="Max records"
                htmlFor="replay-max"
                hint={`Optional. Leave blank for the backend default (${LIMITS.replayDefaultMaxRecords}). Range 1 to ${LIMITS.replayMaxRecordsMax}.`}
                className="max-w-xs"
              >
                <Input
                  id="replay-max"
                  inputMode="numeric"
                  value={maxRecords}
                  onChange={(event) => setMaxRecords(event.target.value)}
                  placeholder="100"
                />
              </FormField>
              <Button type="submit" isLoading={replayMutation.isPending} loadingLabel="Replaying…">
                Replay records
              </Button>
            </form>
            {replayResult ? (
              <Alert
                tone={replayResult.failed > 0 ? 'warning' : 'success'}
                title="Replay completed (audited)"
                className="mt-4"
              >
                <dl className="grid grid-cols-2 gap-2 sm:grid-cols-3">
                  <div className="sm:col-span-3">
                    <dt className="text-xs text-text-muted">Topics</dt>
                    <dd className="font-mono text-xs">
                      {replayResult.sourceTopic} → {replayResult.dltTopic}
                    </dd>
                  </div>
                  <div>
                    <dt className="text-xs text-text-muted">Requested</dt>
                    <dd className="font-semibold tabular-nums">{replayResult.requested}</dd>
                  </div>
                  <div>
                    <dt className="text-xs text-text-muted">Replayed</dt>
                    <dd className="font-semibold tabular-nums">{replayResult.replayed}</dd>
                  </div>
                  <div>
                    <dt className="text-xs text-text-muted">Failed</dt>
                    <dd className="font-semibold tabular-nums">{replayResult.failed}</dd>
                  </div>
                </dl>
              </Alert>
            ) : null}
          </SectionCard>
        </TabsContent>

        <TabsContent value="rebuild">
          <SectionCard
            title="Projection rebuild"
            description="Rebuilds internal_transactions from transaction-events. This action is audited."
          >
            {rebuildError ? (
              <Alert
                tone={rebuildError.timedOut ? 'warning' : 'danger'}
                title={rebuildError.timedOut ? 'Rebuild request timed out' : 'Rebuild failed'}
                className="mb-4"
              >
                {rebuildError.message}
              </Alert>
            ) : null}
            <p className="mb-4 max-w-2xl text-sm text-text-muted">
              The rebuild reads transaction events and rebuilds the reconciliation projection. It
              can take time on a large event store. Confirm only when you intend to change
              projection state.
            </p>
            <Button
              variant="destructive"
              isLoading={rebuildMutation.isPending}
              loadingLabel="Rebuilding…"
              onClick={() => setRebuildConfirm(true)}
            >
              Rebuild projection
            </Button>
            {rebuildResult ? (
              <div className="mt-4 space-y-3" role="status">
                {rebuildResult.failedEvents > 0 ? (
                  <Alert tone="danger" title="Rebuild finished with failed events">
                    {rebuildResult.failedEvents} event(s) failed to apply. Check the server logs;
                    this UI has no log access.
                  </Alert>
                ) : (
                  <Alert tone="success" title="Projection rebuild completed (audited)">
                    No failed events were reported.
                  </Alert>
                )}
                <dl className="grid grid-cols-2 gap-2 text-sm sm:grid-cols-4">
                  <div>
                    <dt className="text-xs text-text-muted">Status</dt>
                    <dd className="font-medium">{rebuildResult.status}</dd>
                  </div>
                  <div>
                    <dt className="text-xs text-text-muted">Events applied</dt>
                    <dd className="font-semibold tabular-nums">{rebuildResult.eventsApplied}</dd>
                  </div>
                  <div>
                    <dt className="text-xs text-text-muted">Failed events</dt>
                    <dd className="font-semibold tabular-nums">{rebuildResult.failedEvents}</dd>
                  </div>
                  <div>
                    <dt className="text-xs text-text-muted">Rebuild ID</dt>
                    <dd className="flex items-center gap-1 font-mono text-xs">
                      {rebuildResult.rebuildId}
                      <CopyButton value={rebuildResult.rebuildId} label="Copy rebuild ID" />
                    </dd>
                  </div>
                </dl>
              </div>
            ) : null}
          </SectionCard>
        </TabsContent>
      </Tabs>

      <ConfirmDialog
        open={Boolean(pendingOutbox)}
        onOpenChange={(open) => {
          if (!open) setPendingOutbox(null);
        }}
        title="Requeue outbox events?"
        description={
          pendingOutbox
            ? `This requeues ${pendingOutbox.ids.length} event id(s) in the ${pendingOutbox.owner} outbox. The action is audited with your identity. Only terminal FAILED rows change.`
            : ''
        }
        confirmLabel="Requeue outbox events"
        onConfirm={executeOutbox}
      />

      <ConfirmDialog
        open={Boolean(pendingReplay)}
        onOpenChange={(open) => {
          if (!open) setPendingReplay(null);
        }}
        title="Replay dead-letter records?"
        description={
          pendingReplay
            ? `This replays records from ${REPLAY_OPTIONS.find((option) => option.value === pendingReplay.consumer)?.topic ?? 'the dead-letter topic'} for ${pendingReplay.consumer}${pendingReplay.maxRecords ? ` (max ${pendingReplay.maxRecords} records)` : ' (backend default max records)'}. The action is audited with your identity.`
            : ''
        }
        confirmLabel="Replay records"
        onConfirm={executeReplay}
      />

      <ConfirmDialog
        open={rebuildConfirm}
        onOpenChange={setRebuildConfirm}
        title="Rebuild the reconciliation projection?"
        description="This rebuilds internal_transactions from transaction-events and is audited with your identity. It changes backend state."
        confirmLabel="Rebuild projection"
        tone="destructive"
        onConfirm={executeRebuild}
      />
    </>
  );
}
