import { ChevronDown } from 'lucide-react';
import type { ComponentPropsWithRef } from 'react';

import { cn } from '@/lib/utils/cn';

/** Styled native select for compact filter bars and dialogs (simple form value handling). */
export function NativeSelect({ className, children, ...props }: ComponentPropsWithRef<'select'>) {
  return (
    <span className={cn('relative block', className)}>
      <select
        className="h-10 w-full appearance-none rounded-sm border border-border bg-surface py-2 pl-3 pr-8 text-sm text-text disabled:cursor-not-allowed disabled:opacity-60"
        {...props}
      >
        {children}
      </select>
      <ChevronDown
        aria-hidden="true"
        className="pointer-events-none absolute right-2.5 top-1/2 size-4 -translate-y-1/2 text-text-muted"
      />
    </span>
  );
}
