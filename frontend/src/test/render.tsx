import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, type RenderResult } from '@testing-library/react';
import { useState, type ReactElement, type ReactNode } from 'react';
import { createMemoryRouter, MemoryRouter, RouterProvider } from 'react-router';
import { Toaster } from 'sonner';

import { appRoutes } from '@/app/router';
import { TooltipProvider } from '@/components/ui/tooltip';
import { useThemeEffect } from '@/hooks/useTheme';

export function createTestQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: { retry: false, gcTime: 0 },
      mutations: { retry: false },
    },
  });
}

function TestProviders({ children }: { children: ReactNode }) {
  const [queryClient] = useState(createTestQueryClient);
  useThemeEffect();
  return (
    <QueryClientProvider client={queryClient}>
      <TooltipProvider delayDuration={0}>
        {children}
        <Toaster />
      </TooltipProvider>
    </QueryClientProvider>
  );
}

export interface RenderWithProvidersOptions {
  route?: string | undefined;
}

/** Render one component with a fresh QueryClient, MemoryRouter and TooltipProvider. */
export function renderWithProviders(
  ui: ReactElement,
  options: RenderWithProvidersOptions = {},
): RenderResult {
  return render(
    <TestProviders>
      <MemoryRouter initialEntries={[options.route ?? '/']}>{ui}</MemoryRouter>
    </TestProviders>,
  );
}

export interface RenderAppResult extends RenderResult {
  router: ReturnType<typeof createMemoryRouter>;
}

/** Render the real route table with a memory router (for shell, guards and route tests). */
export function renderApp(initialEntries: string[] = ['/']): RenderAppResult {
  const router = createMemoryRouter(appRoutes, { initialEntries });
  const result = render(
    <TestProviders>
      <RouterProvider router={router} />
    </TestProviders>,
  );
  return { ...result, router };
}
