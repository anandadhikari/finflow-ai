import type { ComponentPropsWithRef } from 'react';

import { cn } from '@/lib/utils/cn';

export function Table({ className, ...props }: ComponentPropsWithRef<'table'>) {
  return (
    <table
      className={cn('w-full border-collapse text-left text-sm text-text', className)}
      {...props}
    />
  );
}

export function TableCaption({ className, ...props }: ComponentPropsWithRef<'caption'>) {
  return <caption className={cn('sr-only', className)} {...props} />;
}

export function TableHeader({ className, ...props }: ComponentPropsWithRef<'thead'>) {
  return (
    <thead
      className={cn('bg-surface-muted text-xs uppercase tracking-wide text-text-muted', className)}
      {...props}
    />
  );
}

export function TableBody({ className, ...props }: ComponentPropsWithRef<'tbody'>) {
  return <tbody className={cn('divide-y divide-border', className)} {...props} />;
}

export function TableRow({ className, ...props }: ComponentPropsWithRef<'tr'>) {
  return <tr className={cn('transition-colors hover:bg-surface-muted/60', className)} {...props} />;
}

export function TableHead({ className, scope = 'col', ...props }: ComponentPropsWithRef<'th'>) {
  return (
    <th
      scope={scope}
      className={cn('whitespace-nowrap px-4 py-2.5 font-medium', className)}
      {...props}
    />
  );
}

export function TableCell({ className, ...props }: ComponentPropsWithRef<'td'>) {
  return <td className={cn('px-4 py-2.5 align-top', className)} {...props} />;
}
