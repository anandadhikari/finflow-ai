import { useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef } from 'react';
import { Navigate, Outlet, useLocation, useNavigate } from 'react-router';

import { LoadingState } from '@/components/common/LoadingState';
import { bootstrapSession } from '@/lib/auth/bootstrap';
import { subscribeSessionExpired } from '@/lib/auth/session-events';
import { hasAnyRole, type AppRole } from '@/lib/auth/roles';
import { useAuthStore } from '@/stores/auth-store';

function FullPageLoading() {
  return (
    <div className="flex min-h-screen items-center justify-center bg-background p-6">
      <LoadingState label="Restoring session…" rows={2} className="w-full max-w-md" />
    </div>
  );
}

/** Root route: restores the session once and reacts to a failed refresh. */
export function RootRoute() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const started = useRef(false);

  useEffect(() => {
    if (started.current) return;
    started.current = true;
    void bootstrapSession();
  }, []);

  useEffect(() => {
    return subscribeSessionExpired(() => {
      queryClient.clear();
      navigate('/login?reason=session-expired', { replace: true });
    });
  }, [navigate, queryClient]);

  return <Outlet />;
}

export function HomeRedirect() {
  const status = useAuthStore((state) => state.status);
  if (status === 'bootstrapping') return <FullPageLoading />;
  return <Navigate to={status === 'authenticated' ? '/dashboard' : '/login'} replace />;
}

/** Signed-in users visiting /login go to the safe `from` target or the dashboard. */
export function PublicOnlyRoute({ children }: { children: React.ReactNode }) {
  const status = useAuthStore((state) => state.status);
  const location = useLocation();
  if (status === 'bootstrapping') return <FullPageLoading />;
  if (status === 'authenticated') {
    const from = new URLSearchParams(location.search).get('from');
    const target = from && from.startsWith('/') && !from.startsWith('//') ? from : '/dashboard';
    return <Navigate to={target.startsWith('/login') ? '/dashboard' : target} replace />;
  }
  return <>{children}</>;
}

/** Protected route layout: requires a valid in-memory session. */
export function RequireAuth() {
  const status = useAuthStore((state) => state.status);
  const location = useLocation();
  if (status === 'bootstrapping') return <FullPageLoading />;
  if (status !== 'authenticated') {
    const from = `${location.pathname}${location.search}`;
    const target =
      from && from !== '/' && !from.startsWith('/login') && !from.startsWith('/forbidden')
        ? `/login?from=${encodeURIComponent(from)}`
        : '/login';
    return <Navigate to={target} replace />;
  }
  return <Outlet />;
}

/** Role-guarded route layout. UI only; the backend enforces access on every request. */
export function RequireRole({ roles }: { roles: readonly AppRole[] }) {
  const userRoles = useAuthStore((state) => state.roles);
  if (!hasAnyRole(userRoles, roles)) {
    return <Navigate to="/forbidden" replace />;
  }
  return <Outlet />;
}
