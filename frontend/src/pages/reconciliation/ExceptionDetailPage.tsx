import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { toast } from 'sonner';

import { ConfirmDialog } from '@/components/common/ConfirmDialog';
import { CopyButton } from '@/components/common/CopyButton';
import { DateTime } from '@/components/common/DateTime';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { KeyValueList } from '@/components/common/KeyValueList';
import { LoadingState } from '@/components/common/LoadingState';
import { PageHeader } from '@/components/common/PageHeader';
import { SectionCard } from '@/components/common/SectionCard';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { FormField } from '@/components/ui/form-field';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import { InvestigationPanel } from '@/features/ai/components/InvestigationPanel';
import {
  ExceptionStatusBadge,
  MatchStatusBadge,
  PlainAmount,
  SeverityBadge,
} from '@/features/reconciliation/components';
import {
  useAssignExceptionMutation,
  useExceptionQuery,
  useIgnoreExceptionMutation,
  useReopenExceptionMutation,
  useResolveExceptionMutation,
} from '@/features/reconciliation/hooks';
import {
  assignExceptionSchema,
  reopenExceptionSchema,
  resolutionNotesSchema,
} from '@/features/reconciliation/schemas';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';
import { normalizeApiError } from '@/lib/api/errors';
import { enumLabel } from '@/lib/constants/enums';
import { LIMITS } from '@/lib/constants/limits';

type ActionKind = 'assign' | 'unassign' | 'resolve' | 'ignore' | 'reopen';

export default function ExceptionDetailPage() {
  const { id = '' } = useParams();
  const query = useExceptionQuery(id);
  const assignMutation = useAssignExceptionMutation(id);
  const resolveMutation = useResolveExceptionMutation(id);
  const ignoreMutation = useIgnoreExceptionMutation(id);
  const reopenMutation = useReopenExceptionMutation(id);

  const [action, setAction] = useState<ActionKind | null>(null);
  const [assignee, setAssignee] = useState('');
  const [notes, setNotes] = useState('');
  const [validationError, setValidationError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);

  useDocumentTitle(query.data ? `Exception ${query.data.transactionReference}` : 'Exception');

  function openAction(kind: ActionKind) {
    setAction(kind);
    setAssignee('');
    setNotes('');
    setValidationError(null);
    setActionError(null);
  }

  if (query.isLoading) {
    return (
      <>
        <PageHeader title="Exception" description="Loading exception details." />
        <LoadingState label="Loading exception…" rows={5} />
      </>
    );
  }

  if (query.error) {
    const error = normalizeApiError(query.error);
    if (error.status === 404) {
      return (
        <>
          <PageHeader title="Exception not found" description="No exception has this id." />
          <EmptyState
            title="Unknown exception"
            description="Check the id, or go back to the exception queue."
            action={
              <Button asChild variant="outline" size="sm">
                <Link to="/reconciliation/exceptions">Back to exceptions</Link>
              </Button>
            }
          />
        </>
      );
    }
    return (
      <>
        <PageHeader title="Exception" description="The exception could not be loaded." />
        <ErrorState
          message={error.message}
          correlationId={error.correlationId}
          onRetry={() => void query.refetch()}
        />
      </>
    );
  }

  const exception = query.data;
  if (!exception) return null;

  const isOpen = exception.status === 'OPEN';
  const busy =
    assignMutation.isPending ||
    resolveMutation.isPending ||
    ignoreMutation.isPending ||
    reopenMutation.isPending;

  function handleError(error: unknown) {
    const apiError = normalizeApiError(error);
    if (apiError.status === 409) {
      setActionError(
        `Exception changed or is already in another state. ${apiError.message} The page was refreshed; review it before trying again.`,
      );
    } else {
      setActionError(apiError.message);
    }
    void query.refetch();
  }

  async function submitAssign() {
    setValidationError(null);
    const parsed = assignExceptionSchema.safeParse({ assignedTo: assignee });
    if (!parsed.success) {
      setValidationError(parsed.error.issues[0]?.message ?? 'Check the value.');
      return;
    }
    if (parsed.data.assignedTo === '') {
      setValidationError('Enter a username or team name to assign this exception.');
      return;
    }
    try {
      const updated = await assignMutation.mutateAsync(parsed.data.assignedTo);
      toast.success('Exception assigned', {
        description: `Assigned to ${updated.assignedTo ?? '—'}.`,
      });
      setAction(null);
    } catch (error) {
      handleError(error);
    }
  }

  async function submitUnassign() {
    try {
      await assignMutation.mutateAsync(null);
      toast.success('Exception unassigned');
      setAction(null);
    } catch (error) {
      handleError(error);
      setAction(null);
    }
  }

  async function submitNotes(kind: 'resolve' | 'ignore') {
    setValidationError(null);
    const parsed = resolutionNotesSchema.safeParse({ resolutionNotes: notes });
    if (!parsed.success) {
      setValidationError(parsed.error.issues[0]?.message ?? 'Check the note.');
      return;
    }
    try {
      const mutation = kind === 'resolve' ? resolveMutation : ignoreMutation;
      await mutation.mutateAsync(parsed.data.resolutionNotes);
      toast.success(kind === 'resolve' ? 'Exception resolved' : 'Exception ignored');
      setAction(null);
    } catch (error) {
      handleError(error);
    }
  }

  async function submitReopen() {
    setValidationError(null);
    const parsed = reopenExceptionSchema.safeParse({ reason: notes });
    if (!parsed.success) {
      setValidationError(parsed.error.issues[0]?.message ?? 'Check the reason.');
      return;
    }
    try {
      await reopenMutation.mutateAsync(parsed.data.reason);
      toast.success('Exception reopened');
      setAction(null);
    } catch (error) {
      handleError(error);
    }
  }

  return (
    <>
      <PageHeader
        title={
          <span className="flex flex-wrap items-center gap-2">
            Exception <SeverityBadge severity={exception.severity} />
            <ExceptionStatusBadge status={exception.status} />
          </span>
        }
        description={
          <span className="flex flex-wrap items-center gap-2">
            <span>{enumLabel(exception.category)}</span>
            <span aria-hidden="true">·</span>
            <span className="font-mono text-xs">{exception.transactionReference}</span>
          </span>
        }
        actions={
          <>
            <Button variant="outline" size="sm" onClick={() => void query.refetch()}>
              Refresh
            </Button>
            <Button asChild variant="outline" size="sm">
              <Link to="/reconciliation/exceptions">Back to exceptions</Link>
            </Button>
          </>
        }
      />

      {actionError ? (
        <Alert tone="danger" title="Action failed" className="mb-4">
          {actionError}
        </Alert>
      ) : null}

      <div className="grid gap-6 xl:grid-cols-[minmax(0,7fr)_minmax(0,5fr)]">
        <div className="space-y-6">
          <SectionCard
            title="Verified facts"
            description="From the reconciliation service. These facts are authoritative."
          >
            <KeyValueList
              items={[
                {
                  label: 'Exception ID',
                  value: (
                    <span className="inline-flex items-center gap-1 font-mono text-xs">
                      {exception.id}
                      <CopyButton value={exception.id} label="Copy exception ID" />
                    </span>
                  ),
                },
                {
                  label: 'Batch',
                  value: (
                    <Link
                      to={`/reconciliation/batches/${exception.batchId}`}
                      className="break-all font-mono text-xs text-primary underline-offset-2 hover:underline"
                    >
                      {exception.batchId}
                    </Link>
                  ),
                },
                {
                  label: 'Reconciliation result',
                  value: (
                    <span className="font-mono text-xs">{exception.reconciliationResultId}</span>
                  ),
                },
                {
                  label: 'Match status',
                  value: <MatchStatusBadge status={exception.matchStatus} />,
                },
                {
                  label: 'Category',
                  value: enumLabel(exception.category),
                },
                {
                  label: 'Transaction reference',
                  value: (
                    <span className="inline-flex items-center gap-1 font-mono text-xs">
                      {exception.transactionReference}
                      <CopyButton
                        value={exception.transactionReference}
                        label="Copy transaction reference"
                      />
                    </span>
                  ),
                },
                {
                  label: 'Expected amount',
                  value: <PlainAmount value={exception.expectedAmount} />,
                },
                {
                  label: 'Actual amount',
                  value: <PlainAmount value={exception.actualAmount} />,
                },
                {
                  label: 'Mismatch reason',
                  value: exception.mismatchReason ?? '—',
                },
                {
                  label: 'Assigned to',
                  value: exception.assignedTo ?? '—',
                },
                { label: 'Created', value: <DateTime value={exception.createdAt} /> },
                {
                  label: 'Resolved at',
                  value: exception.resolvedAt ? <DateTime value={exception.resolvedAt} /> : '—',
                },
                { label: 'Resolved by', value: exception.resolvedBy ?? '—' },
                {
                  label: 'Resolution notes',
                  value: exception.resolutionNotes ? (
                    <span className="whitespace-pre-wrap break-words">
                      {exception.resolutionNotes}
                    </span>
                  ) : (
                    '—'
                  ),
                },
              ]}
            />
            <p className="mt-4 text-xs text-text-muted">
              Amounts are shown without a currency because the exception response has no currency
              field.
            </p>
          </SectionCard>

          <SectionCard
            title="Workflow actions"
            description="Each action is one-shot. A conflict returns 409 and refreshes this page."
          >
            {isOpen ? (
              <div className="space-y-4">
                <div className="flex flex-wrap gap-2">
                  <Button variant="outline" onClick={() => openAction('assign')}>
                    Assign
                  </Button>
                  <Button
                    variant="outline"
                    disabled={!exception.assignedTo}
                    onClick={() => openAction('unassign')}
                  >
                    Unassign
                  </Button>
                  <Button onClick={() => openAction('resolve')}>Resolve exception</Button>
                  <Button variant="outline" onClick={() => openAction('ignore')}>
                    Ignore exception
                  </Button>
                </div>
                <p className="text-xs text-text-muted">
                  Resolve and Ignore both need a note for the audit record. Assign uses last write
                  wins; Unassign clears the assignee.
                </p>
              </div>
            ) : (
              <div className="space-y-4">
                <Alert
                  tone={exception.status === 'RESOLVED' ? 'success' : 'info'}
                  title={`This exception is ${enumLabel(exception.status)}`}
                >
                  Closed exceptions can only be reopened with a reason.
                </Alert>
                <Button variant="outline" onClick={() => openAction('reopen')}>
                  Reopen exception
                </Button>
              </div>
            )}
          </SectionCard>
        </div>

        <InvestigationPanel exceptionId={exception.id} />
      </div>

      <ConfirmDialog
        open={action === 'unassign'}
        onOpenChange={(open) => setAction(open ? 'unassign' : null)}
        title="Unassign this exception?"
        description={`This clears the current assignee (${exception.assignedTo ?? 'none'}) and writes an audit record.`}
        confirmLabel="Unassign exception"
        onConfirm={submitUnassign}
      />

      {action === 'assign' || action === 'resolve' || action === 'ignore' || action === 'reopen' ? (
        <Dialog
          open
          onOpenChange={(open) => {
            if (!open && !busy) setAction(null);
          }}
        >
          <DialogContent
            onEscapeKeyDown={(event) => {
              if (busy) event.preventDefault();
            }}
            onInteractOutside={(event) => {
              if (busy) event.preventDefault();
            }}
          >
            <DialogHeader>
              <DialogTitle>
                {action === 'assign' && 'Assign exception'}
                {action === 'resolve' && 'Resolve exception'}
                {action === 'ignore' && 'Ignore exception'}
                {action === 'reopen' && 'Reopen exception'}
              </DialogTitle>
              <DialogDescription>
                {action === 'assign' &&
                  'Enter a username or team name. Last write wins if someone else assigns it at the same time.'}
                {action === 'resolve' &&
                  'This closes the exception as resolved with your identity as resolvedBy.'}
                {action === 'ignore' &&
                  'Ignore closes as expected without claiming a fix. Add a note for the audit record.'}
                {action === 'reopen' &&
                  'This reopens a resolved or ignored exception. Resolution details are cleared.'}
              </DialogDescription>
            </DialogHeader>

            {validationError ? (
              <Alert tone="danger" title="Check the form">
                {validationError}
              </Alert>
            ) : null}

            <form
              noValidate
              id="exception-action-form"
              className="space-y-3"
              onSubmit={(event) => {
                event.preventDefault();
                if (action === 'assign') void submitAssign();
                else if (action === 'resolve') void submitNotes('resolve');
                else if (action === 'ignore') void submitNotes('ignore');
                else void submitReopen();
              }}
            >
              {action === 'assign' ? (
                <FormField
                  label="Assigned to"
                  htmlFor="exception-assignee"
                  hint={`${LIMITS.assignedToMax} characters or fewer.`}
                  required
                >
                  <Input
                    id="exception-assignee"
                    value={assignee}
                    disabled={busy}
                    maxLength={LIMITS.assignedToMax}
                    onChange={(event) => setAssignee(event.target.value)}
                    placeholder="operator or team name"
                  />
                </FormField>
              ) : (
                <FormField
                  label={
                    action === 'reopen'
                      ? 'Reopen reason'
                      : action === 'ignore'
                        ? 'Ignore notes'
                        : 'Resolution notes'
                  }
                  htmlFor="exception-notes"
                  counter={{ current: notes.length, max: LIMITS.resolutionNotesMax }}
                  required
                >
                  <Textarea
                    id="exception-notes"
                    value={notes}
                    rows={4}
                    disabled={busy}
                    onChange={(event) => setNotes(event.target.value)}
                  />
                </FormField>
              )}
            </form>

            <DialogFooter>
              <Button variant="outline" disabled={busy} onClick={() => setAction(null)}>
                Cancel
              </Button>
              <Button
                type="submit"
                form="exception-action-form"
                variant={action === 'ignore' ? 'outline' : 'primary'}
                isLoading={busy}
                loadingLabel="Saving…"
              >
                {action === 'assign' && 'Assign exception'}
                {action === 'resolve' && 'Resolve exception'}
                {action === 'ignore' && 'Ignore exception'}
                {action === 'reopen' && 'Reopen exception'}
              </Button>
            </DialogFooter>
          </DialogContent>
        </Dialog>
      ) : null}
    </>
  );
}
