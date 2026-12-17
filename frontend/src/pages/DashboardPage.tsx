import { Link, useNavigate, useSearchParams } from 'react-router';

import { ChartContainer } from '@/components/common/ChartContainer';
import { DataTable } from '@/components/common/DataTable';
import { DateTime } from '@/components/common/DateTime';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { Money } from '@/components/common/Money';
import { PageHeader } from '@/components/common/PageHeader';
import { SectionCard } from '@/components/common/SectionCard';
import { StatCard } from '@/components/common/StatCard';
import { StatusBadge } from '@/components/common/StatusBadge';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { NativeSelect } from '@/components/ui/native-select';
import { QuestionPanel } from '@/features/ai/components/QuestionPanel';
import { useNotificationsQuery } from '@/features/notifications/hooks';
import {
  CategoryChangeChart,
  CategoryChangeTable,
  SeverityChart,
  SeverityTable,
  exceptionColumns,
} from '@/features/reconciliation/components';
import { useExceptionInsightsQuery, useExceptionsQuery } from '@/features/reconciliation/hooks';
import { TransactionStatusBadge } from '@/features/transactions/components';
import { useTransactionsQuery } from '@/features/transactions/hooks';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';
import { normalizeApiError } from '@/lib/api/errors';
import { NOTIFICATION_STATUS_META } from '@/lib/constants/enums';
import { INSIGHTS_DAY_OPTIONS, LIMITS } from '@/lib/constants/limits';
import { readNumberParam } from '@/lib/utils/search-params';

export default function DashboardPage() {
  useDocumentTitle('Dashboard');
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const days = readNumberParam(searchParams, 'days', LIMITS.insightsDaysDefault, {
    allowed: INSIGHTS_DAY_OPTIONS,
  });

  const insightsQuery = useExceptionInsightsQuery(days);
  const failedNotificationsQuery = useNotificationsQuery({ status: 'FAILED', page: 0, size: 1 });
  const transactionsTotalQuery = useTransactionsQuery({ page: 0, size: 1 });
  const recentTransactionsQuery = useTransactionsQuery({ page: 0, size: 5 });
  const recentNotificationsQuery = useNotificationsQuery({ page: 0, size: 5 });
  const openExceptionsQuery = useExceptionsQuery({ status: 'OPEN', page: 0, size: 5 });

  const insights = insightsQuery.data;
  const insightsError = insightsQuery.error ? normalizeApiError(insightsQuery.error) : null;

  const severityEmpty =
    !insights || Object.values(insights.openBySeverity).every((value) => value === 0);
  const categoryEmpty =
    !insights ||
    (Object.values(insights.openedThisWindowByCategory).every((value) => value === 0) &&
      Object.values(insights.openedPreviousWindowByCategory).every((value) => value === 0));

  function updateDays(value: number) {
    const next = new URLSearchParams(searchParams);
    if (value === LIMITS.insightsDaysDefault) next.delete('days');
    else next.set('days', String(value));
    setSearchParams(next);
  }

  function refreshAll() {
    void insightsQuery.refetch();
    void failedNotificationsQuery.refetch();
    void transactionsTotalQuery.refetch();
    void recentTransactionsQuery.refetch();
    void recentNotificationsQuery.refetch();
    void openExceptionsQuery.refetch();
  }

  return (
    <>
      <PageHeader
        title="Operations overview"
        description="Verified facts from the services. No client-invented metrics or trends."
        actions={
          <>
            <label htmlFor="dashboard-days" className="sr-only">
              Insights window
            </label>
            <NativeSelect
              id="dashboard-days"
              value={String(days)}
              onChange={(event) => updateDays(Number(event.target.value))}
              className="w-36"
            >
              {INSIGHTS_DAY_OPTIONS.map((value) => (
                <option key={value} value={value}>
                  Last {value} days
                </option>
              ))}
            </NativeSelect>
            <Button variant="outline" size="sm" onClick={refreshAll}>
              Refresh
            </Button>
          </>
        }
      />

      {insightsError ? (
        <Alert tone="warning" title="Exception insights could not be loaded" className="mb-6">
          {insightsError.message} Other dashboard sections may still work.
        </Alert>
      ) : null}

      <div className="mb-6 grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        {insightsQuery.isLoading ? (
          <div className="sm:col-span-2 xl:col-span-4">
            <LoadingState label="Loading exception KPIs…" rows={2} />
          </div>
        ) : insights ? (
          <>
            <StatCard
              label="Open exceptions"
              value={insights.openTotal}
              supporting={`High ${insights.openBySeverity.HIGH ?? 0} · Medium ${insights.openBySeverity.MEDIUM ?? 0} · Low ${insights.openBySeverity.LOW ?? 0}`}
              action={
                <Button asChild variant="ghost" size="sm">
                  <Link to="/reconciliation/exceptions?status=OPEN">Queue</Link>
                </Button>
              }
            />
            <StatCard
              label="Oldest open exception"
              value={
                insights.oldestOpenAt ? (
                  <span className="text-base font-semibold">
                    <DateTime value={insights.oldestOpenAt} className="whitespace-normal" />
                  </span>
                ) : (
                  'None'
                )
              }
              supporting={`Window ${insights.windowDays} days`}
            />
          </>
        ) : (
          <div className="sm:col-span-2 xl:col-span-2">
            <ErrorState
              title="Exception KPIs unavailable"
              message={insightsError?.message ?? 'No insights data.'}
              onRetry={() => void insightsQuery.refetch()}
            />
          </div>
        )}

        <StatCard
          label="Failed notifications"
          value={
            failedNotificationsQuery.isLoading
              ? '…'
              : failedNotificationsQuery.error
                ? '—'
                : (failedNotificationsQuery.data?.totalElements ?? 0)
          }
          supporting={
            failedNotificationsQuery.error
              ? 'Could not load failed notifications.'
              : 'Total failed delivery records'
          }
          action={
            <Button asChild variant="ghost" size="sm">
              <Link to="/notifications?status=FAILED">View</Link>
            </Button>
          }
        />
        <StatCard
          label="Transactions (all time)"
          value={
            transactionsTotalQuery.isLoading
              ? '…'
              : transactionsTotalQuery.error
                ? '—'
                : (transactionsTotalQuery.data?.totalElements ?? 0)
          }
          supporting={
            transactionsTotalQuery.error
              ? 'Could not load the transaction count.'
              : 'Count from the paged transaction API'
          }
          action={
            <Button asChild variant="ghost" size="sm">
              <Link to="/transactions">View</Link>
            </Button>
          }
        />
      </div>

      <div className="mb-6 grid gap-6 xl:grid-cols-2">
        <ChartContainer
          title="Open exceptions by severity"
          description="Open counts returned in openBySeverity."
          empty={severityEmpty}
          emptyMessage="No open exceptions in the current data."
          table={insights ? <SeverityTable openBySeverity={insights.openBySeverity} /> : undefined}
        >
          {insights ? <SeverityChart openBySeverity={insights.openBySeverity} /> : <p>Loading…</p>}
        </ChartContainer>
        <ChartContainer
          title="Newly opened by category: this window vs previous"
          description={`Window: ${days} days. Values come from openedThisWindowByCategory and openedPreviousWindowByCategory.`}
          empty={categoryEmpty}
          emptyMessage="No exceptions were opened in either window."
          table={
            insights ? (
              <CategoryChangeTable
                openedThisWindowByCategory={insights.openedThisWindowByCategory}
                openedPreviousWindowByCategory={insights.openedPreviousWindowByCategory}
              />
            ) : undefined
          }
        >
          {insights ? (
            <CategoryChangeChart
              openedThisWindowByCategory={insights.openedThisWindowByCategory}
              openedPreviousWindowByCategory={insights.openedPreviousWindowByCategory}
            />
          ) : (
            <p>Loading…</p>
          )}
        </ChartContainer>
      </div>

      <SectionCard
        title="Open exceptions preview"
        description="Newest open exceptions from the queue API (up to 5). Assignees and actions are on the exception page."
        className="mb-6"
        actions={
          <Button asChild variant="outline" size="sm">
            <Link to="/reconciliation/exceptions?status=OPEN">View all open</Link>
          </Button>
        }
      >
        <DataTable
          columns={exceptionColumns()}
          data={openExceptionsQuery.data?.items ?? []}
          caption="Newest open exceptions, up to 5"
          tableLabel="Open exceptions preview table"
          isLoading={openExceptionsQuery.isLoading}
          error={
            openExceptionsQuery.error ? (
              <ErrorState
                title="Open exceptions could not be loaded"
                message={normalizeApiError(openExceptionsQuery.error).message}
                onRetry={() => void openExceptionsQuery.refetch()}
              />
            ) : undefined
          }
          onRowClick={(row) => navigate(`/reconciliation/exceptions/${row.id}`)}
          getRowId={(row) => row.id}
          emptyTitle="No open exceptions"
          emptyDescription="There are no open exceptions in the queue right now."
        />
      </SectionCard>

      <div className="mb-6 grid gap-6 xl:grid-cols-3">
        <SectionCard
          title="Recent transactions"
          description="Latest 5 transactions."
          actions={
            <Button asChild variant="ghost" size="sm">
              <Link to="/transactions">All transactions</Link>
            </Button>
          }
        >
          {recentTransactionsQuery.isLoading ? (
            <LoadingState label="Loading transactions…" rows={3} />
          ) : recentTransactionsQuery.error ? (
            <ErrorState
              title="Transactions unavailable"
              message={normalizeApiError(recentTransactionsQuery.error).message}
              onRetry={() => void recentTransactionsQuery.refetch()}
            />
          ) : (recentTransactionsQuery.data?.items.length ?? 0) === 0 ? (
            <EmptyState
              title="No transactions yet"
              description="Create a transaction to start the payment flow."
              className="border-0 py-4"
            />
          ) : (
            <ul className="divide-y divide-border text-sm">
              {recentTransactionsQuery.data?.items.map((transaction) => (
                <li
                  key={transaction.id}
                  className="flex flex-wrap items-center justify-between gap-2 py-2"
                >
                  <div className="min-w-0">
                    <Link
                      to={`/transactions/${transaction.id}`}
                      className="font-medium text-primary underline-offset-2 hover:underline"
                    >
                      {transaction.transactionRef}
                    </Link>
                    <p className="text-xs text-text-muted">
                      <Money value={transaction.amount} currency={transaction.currency} /> ·{' '}
                      <DateTime value={transaction.createdAt} />
                    </p>
                  </div>
                  <TransactionStatusBadge status={transaction.status} />
                </li>
              ))}
            </ul>
          )}
        </SectionCard>

        <SectionCard
          title="Recent notifications"
          description="Latest 5 delivery records."
          actions={
            <Button asChild variant="ghost" size="sm">
              <Link to="/notifications">All notifications</Link>
            </Button>
          }
        >
          {recentNotificationsQuery.isLoading ? (
            <LoadingState label="Loading notifications…" rows={3} />
          ) : recentNotificationsQuery.error ? (
            <ErrorState
              title="Notifications unavailable"
              message={normalizeApiError(recentNotificationsQuery.error).message}
              onRetry={() => void recentNotificationsQuery.refetch()}
            />
          ) : (recentNotificationsQuery.data?.items.length ?? 0) === 0 ? (
            <EmptyState
              title="No notifications yet"
              description="Delivery records appear after reconciliation events."
              className="border-0 py-4"
            />
          ) : (
            <ul className="divide-y divide-border text-sm">
              {recentNotificationsQuery.data?.items.map((notification) => {
                const meta = NOTIFICATION_STATUS_META[notification.status] ?? {
                  label: notification.status,
                  tone: 'neutral' as const,
                };
                return (
                  <li
                    key={notification.id}
                    className="flex flex-wrap items-center justify-between gap-2 py-2"
                  >
                    <div className="min-w-0">
                      <Link
                        to={`/notifications/${notification.id}`}
                        className="font-medium text-primary underline-offset-2 hover:underline"
                      >
                        {notification.subject || notification.recipient || notification.channel}
                      </Link>
                      <p className="text-xs text-text-muted">
                        <DateTime value={notification.createdAt} />
                      </p>
                    </div>
                    <StatusBadge tone={meta.tone}>{meta.label}</StatusBadge>
                  </li>
                );
              })}
            </ul>
          )}
        </SectionCard>

        <SectionCard title="Quick actions" description="Common operator tasks.">
          <div className="flex flex-col gap-2">
            <Button asChild variant="outline" className="justify-start">
              <Link to="/transactions/new">New transaction</Link>
            </Button>
            <Button asChild variant="outline" className="justify-start">
              <Link to="/reconciliation/settlements">Upload settlement</Link>
            </Button>
            <Button asChild variant="outline" className="justify-start">
              <Link to="/ai">Ask AI assistant</Link>
            </Button>
            <Button asChild variant="outline" className="justify-start">
              <Link to="/payments">Look up a payment</Link>
            </Button>
          </div>
        </SectionCard>
      </div>

      <SectionCard
        title="Exception insights facts"
        description="Verified aggregate figures for the selected window."
      >
        {insights ? (
          <dl className="grid gap-4 text-sm sm:grid-cols-3">
            <div>
              <dt className="text-xs uppercase tracking-wide text-text-muted">Window days</dt>
              <dd className="font-semibold tabular-nums">{insights.windowDays}</dd>
            </div>
            <div>
              <dt className="text-xs uppercase tracking-wide text-text-muted">Open total</dt>
              <dd className="font-semibold tabular-nums">{insights.openTotal}</dd>
            </div>
            <div>
              <dt className="text-xs uppercase tracking-wide text-text-muted">Generated at</dt>
              <dd>
                <DateTime value={insights.generatedAt} />
              </dd>
            </div>
          </dl>
        ) : (
          <p className="text-sm text-text-muted">
            Insights are not available yet. The question strip below still works on its own.
          </p>
        )}
      </SectionCard>

      <div className="mt-6">
        <QuestionPanel
          defaultDays={days}
          description="Ask the deterministic reconciliation questions. This section stays usable if other dashboard data fails."
        />
      </div>
    </>
  );
}
