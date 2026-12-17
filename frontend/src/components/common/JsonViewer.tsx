import type { ReactNode } from 'react';

import { CopyButton } from '@/components/common/CopyButton';
import { cn } from '@/lib/utils/cn';

export interface JsonViewerProps {
  data: unknown;
  summary?: ReactNode | undefined;
  defaultOpen?: boolean | undefined;
  className?: string | undefined;
}

function stringifyData(data: unknown): string {
  try {
    return JSON.stringify(data, null, 2) ?? String(data);
  } catch {
    return String(data);
  }
}

/** Safely renders JSON as escaped text. Never injects markup. */
export function JsonViewer({
  data,
  summary = 'View JSON',
  defaultOpen = false,
  className,
}: JsonViewerProps) {
  const text = stringifyData(data);
  return (
    <details
      open={defaultOpen}
      className={cn('rounded-md border border-border bg-surface-muted', className)}
    >
      <summary className="cursor-pointer px-3 py-2 text-sm font-medium text-text">
        {summary}
      </summary>
      <div className="relative border-t border-border">
        <pre className="max-h-80 overflow-auto whitespace-pre-wrap break-words p-3 pr-12 font-mono text-xs leading-5 text-text">
          {text}
        </pre>
        <CopyButton
          value={text}
          label="Copy JSON"
          copiedMessage="JSON copied"
          className="absolute right-1.5 top-1.5"
        />
      </div>
    </details>
  );
}
