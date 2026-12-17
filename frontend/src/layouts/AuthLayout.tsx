import { Outlet } from 'react-router';

import { APP_NAME, APP_VERSION } from '@/lib/config/app';

export function AuthLayout() {
  return (
    <div className="flex min-h-screen flex-col items-center justify-center bg-background px-4 py-10">
      <a href="#main" className="skip-link">
        Skip to content
      </a>
      <main id="main" tabIndex={-1} className="w-full max-w-md focus-visible:outline-none">
        <div className="mb-6 flex items-center justify-center gap-2">
          <div
            aria-hidden="true"
            className="flex size-9 items-center justify-center rounded-md bg-primary text-base font-bold text-primary-foreground"
          >
            F
          </div>
          <div>
            <p className="text-lg font-semibold leading-6 text-text">{APP_NAME}</p>
            <p className="text-xs text-text-muted">Operations console</p>
          </div>
        </div>
        <Outlet />
      </main>
      <p className="mt-8 text-xs text-text-muted">
        {APP_NAME} · frontend v{APP_VERSION}
      </p>
    </div>
  );
}
