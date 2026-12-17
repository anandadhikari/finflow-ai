import { Component, type ReactNode } from 'react';

import { Button } from '@/components/ui/button';
import { RootErrorLayout } from '@/layouts/RootErrorLayout';

export function RouteErrorPage() {
  return (
    <RootErrorLayout>
      <h1 className="text-xl font-semibold text-text">Something went wrong</h1>
      <p className="mt-2 text-sm text-text-muted">
        This page could not be shown. Reload the page or go back to the dashboard.
      </p>
      <div className="mt-5 flex flex-wrap gap-2">
        <Button onClick={() => window.location.reload()}>Reload page</Button>
        <Button asChild variant="outline">
          <a href="/dashboard">Go to dashboard</a>
        </Button>
      </div>
    </RootErrorLayout>
  );
}

interface AppErrorBoundaryProps {
  children: ReactNode;
}

interface AppErrorBoundaryState {
  hasError: boolean;
}

/** Catches render errors outside the router. Error details are not logged or shown. */
export class AppErrorBoundary extends Component<AppErrorBoundaryProps, AppErrorBoundaryState> {
  override state: AppErrorBoundaryState = { hasError: false };

  static getDerivedStateFromError(): AppErrorBoundaryState {
    return { hasError: true };
  }

  override render() {
    if (this.state.hasError) return <RouteErrorPage />;
    return this.props.children;
  }
}
