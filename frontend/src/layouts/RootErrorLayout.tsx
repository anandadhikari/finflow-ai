import type { ReactNode } from 'react';

import { APP_NAME } from '@/lib/config/app';

export function RootErrorLayout({ children }: { children: ReactNode }) {
  return (
    <div className="flex min-h-screen flex-col items-center justify-center bg-background px-4 py-10">
      <main id="main" className="w-full max-w-lg">
        <div className="rounded-lg border border-border bg-surface p-6 text-text shadow-[var(--shadow-card)]">
          {children}
        </div>
        <p className="mt-6 text-center text-xs text-text-muted">{APP_NAME}</p>
      </main>
    </div>
  );
}
