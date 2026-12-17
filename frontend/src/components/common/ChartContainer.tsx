import { useState, type ReactNode } from 'react';

import { EmptyState } from '@/components/common/EmptyState';
import { SectionCard } from '@/components/common/SectionCard';
import { Button } from '@/components/ui/button';

export interface ChartContainerProps {
  title: string;
  description?: ReactNode | undefined;
  empty?: boolean | undefined;
  emptyMessage?: string | undefined;
  table?: ReactNode | undefined;
  children: ReactNode;
  className?: string | undefined;
}

/** Chart wrapper with an explicit empty state and an accessible table alternative. */
export function ChartContainer({
  title,
  description,
  empty = false,
  emptyMessage = 'There is no data for this selection.',
  table,
  children,
  className,
}: ChartContainerProps) {
  const [showTable, setShowTable] = useState(false);

  if (empty) {
    return (
      <SectionCard title={title} description={description} className={className}>
        <EmptyState title="No chart data" description={emptyMessage} className="border-0 py-6" />
      </SectionCard>
    );
  }

  return (
    <SectionCard
      title={title}
      description={description}
      className={className}
      actions={
        table ? (
          <Button variant="ghost" size="sm" onClick={() => setShowTable((current) => !current)}>
            {showTable ? 'Show chart' : 'Show table'}
          </Button>
        ) : undefined
      }
    >
      {showTable && table ? (
        <div className="overflow-x-auto">{table}</div>
      ) : (
        <div role="img" aria-label={title} className="w-full">
          {children}
        </div>
      )}
    </SectionCard>
  );
}
