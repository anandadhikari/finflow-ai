import type { ComponentPropsWithRef } from 'react';

import { cn } from '@/lib/utils/cn';

export function Skeleton({ className, ...props }: ComponentPropsWithRef<'div'>) {
  return (
    <div
      aria-hidden="true"
      className={cn('animate-pulse rounded-sm bg-surface-muted', className)}
      {...props}
    />
  );
}
