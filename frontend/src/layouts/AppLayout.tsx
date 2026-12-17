import {
  Menu,
  Monitor,
  Moon,
  PanelLeftClose,
  PanelLeftOpen,
  Sun,
  type LucideIcon,
} from 'lucide-react';
import { useEffect, useRef, useState } from 'react';
import { Link, NavLink, Outlet, useLocation } from 'react-router';

import { UserMenu } from '@/features/auth/components/UserMenu';
import { Button } from '@/components/ui/button';
import { Sheet, SheetContent, SheetDescription, SheetTitle } from '@/components/ui/sheet';
import { getBreadcrumbs, getVisibleNavigation, type NavGroup } from '@/lib/constants/navigation';
import { APP_NAME, APP_VERSION } from '@/lib/config/app';
import { cn } from '@/lib/utils/cn';
import { useAuthStore } from '@/stores/auth-store';
import { useUiStore, type Theme } from '@/stores/ui-store';

const THEME_META: Record<Theme, { label: string; icon: LucideIcon }> = {
  light: { label: 'Light', icon: Sun },
  dark: { label: 'Dark', icon: Moon },
  system: { label: 'System', icon: Monitor },
};

interface SidebarContentProps {
  collapsed?: boolean;
  onNavigate?: (() => void) | undefined;
}

function SidebarContent({ collapsed = false, onNavigate }: SidebarContentProps) {
  const roles = useAuthStore((state) => state.roles);
  const groups = getVisibleNavigation(roles);
  return (
    <div className="flex h-full flex-col">
      <div
        className={cn(
          'flex h-14 items-center gap-2 border-b border-border px-4',
          collapsed && 'justify-center px-2',
        )}
      >
        <div
          aria-hidden="true"
          className="flex size-8 shrink-0 items-center justify-center rounded-md bg-primary text-sm font-bold text-primary-foreground"
        >
          F
        </div>
        {!collapsed ? (
          <div className="min-w-0">
            <p className="truncate text-sm font-semibold leading-5 text-text">{APP_NAME}</p>
            <p className="truncate text-xs leading-4 text-text-muted">Operations</p>
          </div>
        ) : null}
      </div>

      <nav aria-label="Primary" className="flex-1 space-y-4 overflow-y-auto px-2 py-4">
        {groups.map((group: NavGroup) => (
          <div key={group.label} className="space-y-1">
            {collapsed ? (
              <span className="sr-only">{group.label}</span>
            ) : (
              <p className="px-2 pb-1 text-[11px] font-semibold uppercase tracking-wider text-text-muted">
                {group.label}
              </p>
            )}
            <ul className="space-y-0.5">
              {group.items.map((item) => {
                const Icon = item.icon;
                return (
                  <li key={item.to}>
                    <NavLink
                      to={item.to}
                      title={collapsed ? item.label : undefined}
                      onClick={onNavigate}
                      className={({ isActive }) =>
                        cn(
                          'flex items-center gap-3 rounded-sm border-l-2 border-transparent px-2.5 py-2 text-sm font-medium text-text-muted transition-colors hover:bg-surface-muted hover:text-text',
                          isActive && 'border-primary bg-surface-muted font-semibold text-primary',
                          collapsed && 'justify-center px-0',
                        )
                      }
                    >
                      <Icon className="size-4 shrink-0" aria-hidden="true" />
                      {collapsed ? (
                        <span className="sr-only">{item.label}</span>
                      ) : (
                        <span className="truncate">{item.label}</span>
                      )}
                    </NavLink>
                  </li>
                );
              })}
            </ul>
          </div>
        ))}
      </nav>

      <div
        className={cn(
          'border-t border-border px-4 py-3 text-xs text-text-muted',
          collapsed && 'px-2 text-center',
        )}
      >
        {collapsed ? (
          <span aria-label={`Version ${APP_VERSION}`}>v{APP_VERSION}</span>
        ) : (
          `v${APP_VERSION}`
        )}
      </div>
    </div>
  );
}

export function AppLayout() {
  const location = useLocation();
  const [mobileOpen, setMobileOpen] = useState(false);
  const mainRef = useRef<HTMLElement>(null);
  const sidebarCollapsed = useUiStore((state) => state.sidebarCollapsed);
  const toggleSidebar = useUiStore((state) => state.toggleSidebar);
  const theme = useUiStore((state) => state.theme);
  const cycleTheme = useUiStore((state) => state.cycleTheme);

  const breadcrumbs = getBreadcrumbs(location.pathname);
  const ThemeIcon = THEME_META[theme].icon;
  const themeLabel = THEME_META[theme].label;

  useEffect(() => {
    // Move focus to main content after route changes for keyboard and screen reader users.
    mainRef.current?.focus({ preventScroll: false });
  }, [location.pathname]);

  return (
    <div className="flex min-h-screen bg-background">
      <a href="#main" className="skip-link">
        Skip to content
      </a>

      <aside
        className={cn(
          'hidden shrink-0 border-r border-border bg-surface lg:flex lg:flex-col',
          sidebarCollapsed ? 'w-[72px]' : 'w-[248px]',
        )}
      >
        <SidebarContent collapsed={sidebarCollapsed} />
      </aside>

      <div className="flex min-w-0 flex-1 flex-col">
        <header className="sticky top-0 z-30 flex h-14 items-center gap-2 border-b border-border bg-surface px-3 sm:px-4">
          <Button
            variant="ghost"
            size="icon"
            className="size-9 lg:hidden"
            aria-label="Open navigation"
            onClick={() => setMobileOpen(true)}
          >
            <Menu aria-hidden="true" />
          </Button>
          <Button
            variant="ghost"
            size="icon"
            className="hidden size-9 lg:inline-flex"
            aria-label={sidebarCollapsed ? 'Expand sidebar' : 'Collapse sidebar'}
            aria-pressed={sidebarCollapsed}
            onClick={toggleSidebar}
          >
            {sidebarCollapsed ? (
              <PanelLeftOpen aria-hidden="true" />
            ) : (
              <PanelLeftClose aria-hidden="true" />
            )}
          </Button>

          <nav aria-label="Breadcrumb" className="min-w-0 flex-1">
            <ol className="flex flex-wrap items-center gap-1.5 text-sm text-text-muted">
              {breadcrumbs.map((crumb, index) => {
                const isLast = index === breadcrumbs.length - 1;
                return (
                  <li
                    key={`${crumb.label}-${String(index)}`}
                    className="flex min-w-0 items-center gap-1.5"
                  >
                    {index > 0 ? (
                      <span aria-hidden="true" className="text-text-muted/60">
                        /
                      </span>
                    ) : null}
                    {crumb.to && !isLast ? (
                      <Link to={crumb.to} className="truncate rounded-sm hover:text-text">
                        {crumb.label}
                      </Link>
                    ) : (
                      <span
                        aria-current={isLast ? 'page' : undefined}
                        className={cn('truncate', isLast && 'font-medium text-text')}
                      >
                        {crumb.label}
                      </span>
                    )}
                  </li>
                );
              })}
            </ol>
          </nav>

          <Button
            variant="ghost"
            size="sm"
            aria-label={`Theme: ${themeLabel}. Switch theme`}
            title={`Theme: ${themeLabel}`}
            onClick={cycleTheme}
          >
            <ThemeIcon aria-hidden="true" />
            <span className="hidden sm:inline">{themeLabel}</span>
          </Button>

          <UserMenu />
        </header>

        <main
          id="main"
          ref={mainRef}
          tabIndex={-1}
          className="min-w-0 flex-1 px-4 py-6 focus-visible:outline-none md:px-6 lg:px-8"
        >
          <div className="mx-auto w-full max-w-[1440px]">
            <Outlet />
          </div>
        </main>

        <footer className="border-t border-border px-4 py-3 text-xs text-text-muted md:px-6 lg:px-8">
          {APP_NAME} · frontend v{APP_VERSION} · internal operations console
        </footer>
      </div>

      <Sheet open={mobileOpen} onOpenChange={setMobileOpen}>
        <SheetContent side="left" className="w-72 p-0">
          <SheetTitle className="sr-only">Navigation</SheetTitle>
          <SheetDescription className="sr-only">Main navigation for FinFlow AI</SheetDescription>
          <SidebarContent onNavigate={() => setMobileOpen(false)} />
        </SheetContent>
      </Sheet>
    </div>
  );
}
