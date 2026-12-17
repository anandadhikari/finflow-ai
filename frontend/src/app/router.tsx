import { lazy, Suspense, type ComponentType, type LazyExoticComponent } from 'react';
import { createBrowserRouter, type RouteObject } from 'react-router';

import { RouteErrorPage } from '@/app/error-boundary';
import { LoadingState } from '@/components/common/LoadingState';
import {
  HomeRedirect,
  PublicOnlyRoute,
  RequireAuth,
  RequireRole,
  RootRoute,
} from '@/features/auth/guards';
import { AppLayout } from '@/layouts/AppLayout';
import { AuthLayout } from '@/layouts/AuthLayout';

const LoginPage = lazy(() => import('@/pages/LoginPage'));
const DashboardPage = lazy(() => import('@/pages/DashboardPage'));
const ForbiddenPage = lazy(() => import('@/pages/ForbiddenPage'));
const NotFoundPage = lazy(() => import('@/pages/NotFoundPage'));
const TransactionListPage = lazy(() => import('@/pages/transactions/TransactionListPage'));
const TransactionCreatePage = lazy(() => import('@/pages/transactions/TransactionCreatePage'));
const TransactionDetailPage = lazy(() => import('@/pages/transactions/TransactionDetailPage'));
const PaymentLookupPage = lazy(() => import('@/pages/payments/PaymentLookupPage'));
const PaymentDetailPage = lazy(() => import('@/pages/payments/PaymentDetailPage'));
const SettlementUploadPage = lazy(() => import('@/pages/reconciliation/SettlementUploadPage'));
const BatchResultsPage = lazy(() => import('@/pages/reconciliation/BatchResultsPage'));
const ExceptionListPage = lazy(() => import('@/pages/reconciliation/ExceptionListPage'));
const ExceptionDetailPage = lazy(() => import('@/pages/reconciliation/ExceptionDetailPage'));
const InsightsPage = lazy(() => import('@/pages/reconciliation/InsightsPage'));
const AssistantPage = lazy(() => import('@/pages/ai/AssistantPage'));
const KnowledgePage = lazy(() => import('@/pages/ai/KnowledgePage'));
const NotificationListPage = lazy(() => import('@/pages/notifications/NotificationListPage'));
const NotificationDetailPage = lazy(() => import('@/pages/notifications/NotificationDetailPage'));
const OperationsPage = lazy(() => import('@/pages/admin/OperationsPage'));

function withSuspense(Page: LazyExoticComponent<ComponentType>) {
  return (
    <Suspense
      fallback={
        <div className="p-6">
          <LoadingState label="Loading page…" />
        </div>
      }
    >
      <Page />
    </Suspense>
  );
}

export const appRoutes: RouteObject[] = [
  {
    path: '/',
    element: <RootRoute />,
    errorElement: <RouteErrorPage />,
    children: [
      { index: true, element: <HomeRedirect /> },
      {
        element: <AuthLayout />,
        children: [
          {
            path: 'login',
            element: <PublicOnlyRoute>{withSuspense(LoginPage)}</PublicOnlyRoute>,
          },
        ],
      },
      {
        element: <RequireAuth />,
        children: [
          {
            element: <AppLayout />,
            children: [
              { path: 'dashboard', element: withSuspense(DashboardPage) },
              { path: 'transactions', element: withSuspense(TransactionListPage) },
              { path: 'transactions/new', element: withSuspense(TransactionCreatePage) },
              { path: 'transactions/:id', element: withSuspense(TransactionDetailPage) },
              { path: 'payments', element: withSuspense(PaymentLookupPage) },
              { path: 'payments/:id', element: withSuspense(PaymentDetailPage) },
              {
                path: 'reconciliation/exceptions',
                element: withSuspense(ExceptionListPage),
              },
              {
                path: 'reconciliation/exceptions/:id',
                element: withSuspense(ExceptionDetailPage),
              },
              {
                path: 'reconciliation/settlements',
                element: withSuspense(SettlementUploadPage),
              },
              {
                path: 'reconciliation/batches/:id',
                element: withSuspense(BatchResultsPage),
              },
              {
                path: 'reconciliation/insights',
                element: withSuspense(InsightsPage),
              },
              { path: 'ai', element: withSuspense(AssistantPage) },
              { path: 'ai/knowledge', element: withSuspense(KnowledgePage) },
              { path: 'notifications', element: withSuspense(NotificationListPage) },
              { path: 'notifications/:id', element: withSuspense(NotificationDetailPage) },
              {
                element: <RequireRole roles={['ADMIN']} />,
                children: [{ path: 'admin/operations', element: withSuspense(OperationsPage) }],
              },
              { path: 'forbidden', element: withSuspense(ForbiddenPage) },
              { path: '*', element: withSuspense(NotFoundPage) },
            ],
          },
        ],
      },
    ],
  },
];

export function createAppRouter() {
  return createBrowserRouter(appRoutes);
}
