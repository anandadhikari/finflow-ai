import type { ReactNode } from 'react';

import { Card, CardContent } from '@/components/ui/card';

export interface StatCardProps {
  label: string;
  value: ReactNode;
  supporting?: ReactNode | undefined;
  action?: ReactNode | undefined;
  className?: string | undefined;
}

/** KPI card. Values come from the API; no fake deltas or invented trends. */
export function StatCard({ label, value, supporting, action, className }: StatCardProps) {
  return (
    <Card className={className}>
      <CardContent className="space-y-1.5 p-5">
        <div className="flex items-start justify-between gap-2">
          <p className="text-xs font-semibold uppercase tracking-wider text-text-muted">{label}</p>
          {action}
        </div>
        <div className="min-w-0 break-words text-2xl font-semibold tabular-nums leading-8 text-text">
          {value}
        </div>
        {supporting ? <div className="text-xs text-text-muted">{supporting}</div> : null}
      </CardContent>
    </Card>
  );
}
