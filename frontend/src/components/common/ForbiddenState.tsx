import { ShieldX } from 'lucide-react';
import type { ReactNode } from 'react';

import { EmptyState } from '@/components/common/EmptyState';

export interface ForbiddenStateProps {
  title?: string | undefined;
  description?: ReactNode | undefined;
  action?: ReactNode | undefined;
}

export function ForbiddenState({
  title = 'You do not have access',
  description = 'Your account does not have the role this page needs. Ask an administrator if you need access.',
  action,
}: ForbiddenStateProps) {
  return <EmptyState icon={ShieldX} title={title} description={description} action={action} />;
}
