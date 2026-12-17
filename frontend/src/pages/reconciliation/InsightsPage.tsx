import { useSearchParams } from 'react-router';

import { ChartContainer } from '@/components/common/ChartContainer';
import { DateTime } from '@/components/common/DateTime';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { PageHeader } from '@/components/common/PageHeader';
import { SectionCard } from '@/components/common/SectionCard';
import { StatCard } from '@/components/common/StatCard';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { NativeSelect } from '@/components/ui/native-select';
import { QuestionPanel } from '@/features/ai/components/QuestionPanel';
import {
  CategoryChangeChart,
  CategoryChangeTable,
  SeverityChart,
  SeverityTable,
} from '@/features/reconciliation/components';
import { useExceptionInsightsQuery } from '@/features/reconciliation/hooks';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';
import { normalizeApiError } from '@/lib/api/errors';
import { enumLabel } from '@/lib/constants/enums';
import { INSIGHTS_DAY_OPTIONS, LIMITS } from '@/lib/constants/limits';
import { readNumberParam } from '@/lib/utils/search-params';

export default function InsightsPage() {
  useDocumentTitle('Insights');
  const [searchParams, setSearchParams] = useSearchParams();
  const days = readNumberParam(searchParams, 'days', LIMITS.insightsDaysDefault, {
    allowed: INSIGHTS_DAY_OPTIONS,
  });
  const query = useExceptionInsightsQuery(days);
  const error = query.error ? normalizeApiError(query.error) : null;
  const insights = query.data;

  function updateDays(value: number) {
    const next = new URLSearchParams(searchParams);
    if (value === LIMITS.insightsDaysDefault) next.delete('days');
    else next.set('days', String(value));
    setSearchParams(next);
  }

  const severityEmpty =
    !insights || Object.values(insights.openBySeverity).every((value) => value === 0);
  const categoryEmpty =
    !insights ||
    (Object.values(insights.openedThisWindowByCategory).every((value) => value === 0) &&
      Object.values(insights.openedPreviousWindowByCategory).every((value) => value === 0));

  return (
    <>
      <PageHeader
        title="Reconciliation insights"
        description="Exception counts and category trends from the reconciliation service. No client-side totals."
        actions={
          <div className="flex items-end gap-2">
            <label htmlFor="insights-days" className="sr-only">
              Insights window
            </label>
            <NativeSelect
              id="insights-days"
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
            <Button variant="outline" size="sm" onClick={() => void query.refetch()}>
              Refresh
            </Button>
          </div>
        }
      />

      {query.isLoading ? <LoadingState label="Loading insights…" rows={5} /> : null}

      {error ? (
        <ErrorState
          title="Insights could not be loaded"
          message={error.message}
          correlationId={error.correlationId}
          onRetry={() => void query.refetch()}
        />
      ) : null}

      {insights ? (
        <>
          <div className="mb-6 grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
            <StatCard label="Open total" value={insights.openTotal} supporting="All severities" />
            <StatCard
              label="High open"
              value={insights.openBySeverity.HIGH ?? 0}
              supporting="Needs attention first"
            />
            <StatCard
              label="Medium open"
              value={insights.openBySeverity.MEDIUM ?? 0}
              supporting="Review in the queue"
            />
            <StatCard
              label="Oldest open"
              value={
                insights.oldestOpenAt ? (
                  <span className="text-base font-semibold">
                    <DateTime value={insights.oldestOpenAt} className="whitespace-normal" />
                  </span>
                ) : (
                  'None'
                )
              }
              supporting={
                <>
                  Window {insights.windowDays} days ·{' '}
                  <DateTime value={insights.generatedAt} className="whitespace-normal" />
                </>
              }
            />
          </div>

          <div className="mb-6 grid gap-6 xl:grid-cols-2">
            <ChartContainer
              title="Open exceptions by severity"
              description="Open counts returned in openBySeverity."
              empty={severityEmpty}
              emptyMessage="No open exceptions in the current data."
              table={<SeverityTable openBySeverity={insights.openBySeverity} />}
            >
              <SeverityChart openBySeverity={insights.openBySeverity} />
            </ChartContainer>

            <ChartContainer
              title="Newly opened by category: this window vs previous"
              description={`Window: ${insights.windowDays} days. Values come from openedThisWindowByCategory and openedPreviousWindowByCategory.`}
              empty={categoryEmpty}
              emptyMessage="No exceptions were opened in either window."
              table={
                <CategoryChangeTable
                  openedThisWindowByCategory={insights.openedThisWindowByCategory}
                  openedPreviousWindowByCategory={insights.openedPreviousWindowByCategory}
                />
              }
            >
              <CategoryChangeChart
                openedThisWindowByCategory={insights.openedThisWindowByCategory}
                openedPreviousWindowByCategory={insights.openedPreviousWindowByCategory}
              />
            </ChartContainer>
          </div>

          <div className="mb-6 grid gap-6 xl:grid-cols-2">
            <SectionCard
              title="Open exceptions by category"
              description="Direct values from openByCategory."
            >
              {Object.keys(insights.openByCategory).length === 0 ? (
                <Alert tone="info">No open categories in the backend response.</Alert>
              ) : (
                <ul className="divide-y divide-border text-sm">
                  {Object.entries(insights.openByCategory).map(([category, count]) => (
                    <li key={category} className="flex items-center justify-between py-2">
                      <span>{enumLabel(category)}</span>
                      <span className="tabular-nums font-medium">{count}</span>
                    </li>
                  ))}
                </ul>
              )}
            </SectionCard>
            <SectionCard
              title="Category change values"
              description="Direct values from categoryChange. Not recalculated in the browser."
            >
              {Object.keys(insights.categoryChange).length === 0 ? (
                <Alert tone="info">No category change values in the backend response.</Alert>
              ) : (
                <ul className="divide-y divide-border text-sm">
                  {Object.entries(insights.categoryChange).map(([category, change]) => (
                    <li key={category} className="flex items-center justify-between py-2">
                      <span>{enumLabel(category)}</span>
                      <span className="tabular-nums font-medium">{change}</span>
                    </li>
                  ))}
                </ul>
              )}
            </SectionCard>
          </div>

          <QuestionPanel defaultDays={days} />
        </>
      ) : null}
    </>
  );
}
