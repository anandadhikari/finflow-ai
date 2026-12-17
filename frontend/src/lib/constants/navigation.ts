import {
  Activity,
  Bell,
  BookOpen,
  ChartColumn,
  CreditCard,
  FileUp,
  LayoutDashboard,
  ShieldCheck,
  Sparkles,
  TriangleAlert,
  type LucideIcon,
} from 'lucide-react';

import { hasAnyRole, type AppRole } from '@/lib/auth/roles';

export interface NavItem {
  label: string;
  to: string;
  icon: LucideIcon;
  roles: readonly AppRole[];
}

export interface NavGroup {
  label: string;
  items: readonly NavItem[];
}

/** Sidebar navigation model. `roles` are UI visibility rules; the backend enforces access. */
export const NAV_GROUPS: readonly NavGroup[] = [
  {
    label: 'Overview',
    items: [{ label: 'Dashboard', to: '/dashboard', icon: LayoutDashboard, roles: ['OPERATOR'] }],
  },
  {
    label: 'Payments',
    items: [
      {
        label: 'Transactions',
        to: '/transactions',
        icon: Activity,
        roles: ['OPERATOR'],
      },
      { label: 'Payments', to: '/payments', icon: CreditCard, roles: ['OPERATOR'] },
    ],
  },
  {
    label: 'Reconciliation',
    items: [
      {
        label: 'Exceptions',
        to: '/reconciliation/exceptions',
        icon: TriangleAlert,
        roles: ['OPERATOR'],
      },
      {
        label: 'Settlements',
        to: '/reconciliation/settlements',
        icon: FileUp,
        roles: ['OPERATOR'],
      },
      {
        label: 'Insights',
        to: '/reconciliation/insights',
        icon: ChartColumn,
        roles: ['OPERATOR'],
      },
    ],
  },
  {
    label: 'Intelligence',
    items: [
      { label: 'AI Assistant', to: '/ai', icon: Sparkles, roles: ['OPERATOR'] },
      { label: 'Knowledge', to: '/ai/knowledge', icon: BookOpen, roles: ['OPERATOR'] },
    ],
  },
  {
    label: 'Operations',
    items: [
      { label: 'Notifications', to: '/notifications', icon: Bell, roles: ['OPERATOR'] },
      {
        label: 'Admin operations',
        to: '/admin/operations',
        icon: ShieldCheck,
        roles: ['ADMIN'],
      },
    ],
  },
];

export function getVisibleNavigation(roles: readonly string[]): NavGroup[] {
  return NAV_GROUPS.map((group) => ({
    label: group.label,
    items: group.items.filter((item) => hasAnyRole(roles, item.roles)),
  })).filter((group) => group.items.length > 0);
}

const ROUTE_TITLES: Readonly<Record<string, string>> = {
  '/dashboard': 'Dashboard',
  '/transactions': 'Transactions',
  '/transactions/new': 'New transaction',
  '/payments': 'Payments',
  '/reconciliation/exceptions': 'Exceptions',
  '/reconciliation/settlements': 'Settlements',
  '/reconciliation/insights': 'Insights',
  '/ai': 'AI Assistant',
  '/ai/knowledge': 'Knowledge',
  '/notifications': 'Notifications',
  '/admin/operations': 'Admin operations',
  '/forbidden': 'Access denied',
};

export interface Breadcrumb {
  label: string;
  to: string | undefined;
}

export function getBreadcrumbs(pathname: string): Breadcrumb[] {
  if (pathname === '/dashboard' || pathname === '/') return [{ label: 'Dashboard', to: undefined }];

  const trail: Breadcrumb[] = [{ label: 'Dashboard', to: '/dashboard' }];
  const known = ROUTE_TITLES[pathname];
  if (known) {
    trail.push({ label: known, to: undefined });
    return trail;
  }

  if (pathname.startsWith('/transactions/')) {
    trail.push({ label: 'Transactions', to: '/transactions' }, { label: 'Details', to: undefined });
    return trail;
  }
  if (pathname.startsWith('/payments/')) {
    trail.push({ label: 'Payments', to: '/payments' }, { label: 'Details', to: undefined });
    return trail;
  }
  if (pathname.startsWith('/reconciliation/exceptions/')) {
    trail.push(
      { label: 'Exceptions', to: '/reconciliation/exceptions' },
      { label: 'Details', to: undefined },
    );
    return trail;
  }
  if (pathname.startsWith('/reconciliation/batches/')) {
    trail.push(
      { label: 'Settlements', to: '/reconciliation/settlements' },
      { label: 'Batch results', to: undefined },
    );
    return trail;
  }
  if (pathname.startsWith('/notifications/')) {
    trail.push(
      { label: 'Notifications', to: '/notifications' },
      { label: 'Details', to: undefined },
    );
    return trail;
  }

  trail.push({ label: 'Page', to: undefined });
  return trail;
}
