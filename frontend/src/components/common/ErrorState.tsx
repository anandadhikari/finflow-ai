import { RotateCw } from 'lucide-react';

import { CopyButton } from '@/components/common/CopyButton';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';

export interface ErrorStateProps {
  title?: string | undefined;
  message?: string | undefined;
  correlationId?: string | undefined;
  onRetry?: (() => void) | undefined;
  retryLabel?: string | undefined;
  className?: string | undefined;
}

export function ErrorState({
  title = 'Could not load data',
  message = 'Check your connection and try again.',
  correlationId,
  onRetry,
  retryLabel = 'Try again',
  className,
}: ErrorStateProps) {
  return (
    <Alert
      tone="danger"
      title={title}
      className={className}
      action={
        onRetry ? (
          <Button variant="outline" size="sm" onClick={onRetry}>
            <RotateCw aria-hidden="true" />
            {retryLabel}
          </Button>
        ) : undefined
      }
    >
      <div className="space-y-2">
        <p>{message}</p>
        {correlationId ? (
          <p className="flex flex-wrap items-center gap-1 text-xs text-text-muted">
            <span>Correlation ID:</span>
            <code className="font-mono text-text">{correlationId}</code>
            <CopyButton
              value={correlationId}
              label="Copy correlation ID"
              copiedMessage="Correlation ID copied"
            />
          </p>
        ) : null}
      </div>
    </Alert>
  );
}
