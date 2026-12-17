import type { ReactNode } from 'react';

import { cn } from '@/lib/utils/cn';

export interface KeyValueItem {
  label: string;
  value: ReactNode;
}

export interface KeyValueListProps {
  items: KeyValueItem[];
  className?: string | undefined;
}

/** Read-only facts grid used on detail pages. */
export function KeyValueList({ items, className }: KeyValueListProps) {
  return (
    <dl className={cn('grid gap-x-6 gap-y-3 sm:grid-cols-2', className)}>
      {items.map((item) => (
        <div key={item.label} className="min-w-0 space-y-0.5">
          <dt className="text-xs font-medium uppercase tracking-wide text-text-muted">
            {item.label}
          </dt>
          <dd className="break-words text-sm text-text">{item.value}</dd>
        </div>
      ))}
    </dl>
  );
}
