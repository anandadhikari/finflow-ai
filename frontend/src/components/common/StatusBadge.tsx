import { CircleAlert, CircleCheck, Info, MinusCircle, TriangleAlert } from 'lucide-react';
import type { ReactNode } from 'react';

import { Badge, type BadgeProps } from '@/components/ui/badge';
import { cn } from '@/lib/utils/cn';

export type StatusTone = NonNullable<BadgeProps['tone']>;

const TONE_ICONS = {
  neutral: MinusCircle,
  info: Info,
  success: CircleCheck,
  warning: TriangleAlert,
  danger: CircleAlert,
} as const;

export interface StatusBadgeProps {
  tone: StatusTone;
  children: ReactNode;
  className?: string | undefined;
}

/** Status is always shown as icon + text, never colour alone. */
export function StatusBadge({ tone, children, className }: StatusBadgeProps) {
  const Icon = TONE_ICONS[tone];
  return (
    <Badge tone={tone} className={cn('whitespace-nowrap', className)}>
      <Icon className="size-3 shrink-0" aria-hidden="true" />
      <span>{children}</span>
    </Badge>
  );
}
