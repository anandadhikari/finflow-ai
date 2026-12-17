import type { FormEvent, ReactNode } from 'react';

import { Button } from '@/components/ui/button';
import { cn } from '@/lib/utils/cn';

export interface FilterBarProps {
  children: ReactNode;
  onApply?: (() => void) | undefined;
  onClear?: (() => void) | undefined;
  applyLabel?: string | undefined;
  clearLabel?: string | undefined;
  className?: string | undefined;
}

/** Responsive filter form. Pages own the URL sync; this component owns layout and actions. */
export function FilterBar({
  children,
  onApply,
  onClear,
  applyLabel = 'Apply',
  clearLabel = 'Clear',
  className,
}: FilterBarProps) {
  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    onApply?.();
  }

  return (
    <form
      onSubmit={handleSubmit}
      className={cn(
        'rounded-lg border border-border bg-surface p-4 shadow-[var(--shadow-card)]',
        className,
      )}
    >
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">{children}</div>
      {onApply || onClear ? (
        <div className="mt-4 flex flex-wrap items-center gap-2">
          {onApply ? (
            <Button type="submit" size="sm">
              {applyLabel}
            </Button>
          ) : null}
          {onClear ? (
            <Button type="button" variant="outline" size="sm" onClick={onClear}>
              {clearLabel}
            </Button>
          ) : null}
        </div>
      ) : null}
    </form>
  );
}
