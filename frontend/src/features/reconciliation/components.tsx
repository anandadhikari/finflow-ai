import type { ColumnDef } from '@tanstack/react-table';
import { Link } from 'react-router';
import {
  Bar,
  BarChart,
  CartesianGrid,
  Cell,
  Legend,
  ResponsiveContainer,
  Tooltip as ChartTooltip,
  XAxis,
  YAxis,
} from 'recharts';

import { CopyButton } from '@/components/common/CopyButton';
import { DateTime } from '@/components/common/DateTime';
import { StatusBadge } from '@/components/common/StatusBadge';
import {
  Table,
  TableBody,
  TableCaption,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table';
import type {
  BatchStatus,
  ExceptionInsightsResponse,
  ExceptionResponse,
  ExceptionSeverity,
  ExceptionStatus,
  MatchStatus,
} from '@/features/reconciliation/types';
import {
  BATCH_STATUS_META,
  EXCEPTION_STATUS_META,
  MATCH_STATUS_META,
  SEVERITY_META,
  enumLabel,
} from '@/lib/constants/enums';
import { shortId } from '@/lib/utils/validation';

export function BatchStatusBadge({ status }: { status: BatchStatus }) {
  const meta = BATCH_STATUS_META[status] ?? { label: status, tone: 'neutral' as const };
  return <StatusBadge tone={meta.tone}>{meta.label}</StatusBadge>;
}

export function MatchStatusBadge({ status }: { status: MatchStatus | string }) {
  const meta = MATCH_STATUS_META[status as MatchStatus] ?? {
    label: enumLabel(status),
    tone: 'neutral' as const,
  };
  return <StatusBadge tone={meta.tone}>{meta.label}</StatusBadge>;
}

export function ExceptionStatusBadge({ status }: { status: ExceptionStatus }) {
  const meta = EXCEPTION_STATUS_META[status] ?? { label: status, tone: 'neutral' as const };
  return <StatusBadge tone={meta.tone}>{meta.label}</StatusBadge>;
}

export function SeverityBadge({ severity }: { severity: ExceptionSeverity | string }) {
  const meta = SEVERITY_META[severity as ExceptionSeverity] ?? {
    label: enumLabel(severity),
    tone: 'neutral' as const,
  };
  return <StatusBadge tone={meta.tone}>{meta.label}</StatusBadge>;
}

/** Amounts without a currency (ExceptionResponse and results have no currency field). */
export function PlainAmount({ value }: { value: number | string | null | undefined }) {
  if (value === null || value === undefined || value === '') return <>—</>;
  return <span className="tabular-nums">{String(value)}</span>;
}

export interface ChartDatum {
  name: string;
  value: number;
}

export function toChartData(map: Record<string, number>): ChartDatum[] {
  return Object.entries(map)
    .map(([name, value]) => ({
      name: enumLabel(name),
      value: typeof value === 'number' ? value : 0,
    }))
    .sort((a, b) => b.value - a.value || a.name.localeCompare(b.name));
}

const SEVERITY_COLOURS: Record<string, string> = {
  High: 'var(--danger)',
  Medium: 'var(--warning)',
  Low: 'var(--border)',
};

/** Findings by status as horizontal bars; values come directly from findingsByStatus. */
export function FindingsBarChart({
  findingsByStatus,
}: {
  findingsByStatus: Record<string, number>;
}) {
  const data = toChartData(findingsByStatus).filter((item) => item.value > 0);
  return (
    <ResponsiveContainer width="100%" height={Math.max(180, data.length * 42)}>
      <BarChart data={data} layout="vertical" margin={{ left: 8, right: 24, top: 4, bottom: 4 }}>
        <CartesianGrid strokeDasharray="3 3" stroke="var(--border)" horizontal={false} />
        <XAxis
          type="number"
          allowDecimals={false}
          tick={{ fontSize: 12, fill: 'var(--text-muted)' }}
        />
        <YAxis
          type="category"
          dataKey="name"
          width={160}
          tick={{ fontSize: 12, fill: 'var(--text-muted)' }}
        />
        <ChartTooltip
          contentStyle={{
            background: 'var(--surface)',
            border: '1px solid var(--border)',
            color: 'var(--text)',
            fontSize: 12,
          }}
        />
        <Bar dataKey="value" name="Findings" radius={[0, 4, 4, 0]}>
          {data.map((entry) => (
            <Cell key={entry.name} fill="var(--primary)" />
          ))}
        </Bar>
      </BarChart>
    </ResponsiveContainer>
  );
}

export function FindingsTable({ findingsByStatus }: { findingsByStatus: Record<string, number> }) {
  const data = toChartData(findingsByStatus);
  return (
    <Table>
      <TableCaption>Findings by match status</TableCaption>
      <TableHeader>
        <TableRow>
          <TableHead>Match status</TableHead>
          <TableHead className="text-right">Count</TableHead>
        </TableRow>
      </TableHeader>
      <TableBody>
        {data.map((row) => (
          <TableRow key={row.name}>
            <TableCell>{row.name}</TableCell>
            <TableCell className="text-right tabular-nums">{row.value}</TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  );
}

export function SeverityChart({ openBySeverity }: { openBySeverity: Record<string, number> }) {
  const data = toChartData(openBySeverity);
  return (
    <ResponsiveContainer width="100%" height={240}>
      <BarChart data={data} layout="vertical" margin={{ left: 8, right: 24, top: 4, bottom: 4 }}>
        <CartesianGrid strokeDasharray="3 3" stroke="var(--border)" horizontal={false} />
        <XAxis
          type="number"
          allowDecimals={false}
          tick={{ fontSize: 12, fill: 'var(--text-muted)' }}
        />
        <YAxis
          type="category"
          dataKey="name"
          width={90}
          tick={{ fontSize: 12, fill: 'var(--text-muted)' }}
        />
        <ChartTooltip
          contentStyle={{
            background: 'var(--surface)',
            border: '1px solid var(--border)',
            color: 'var(--text)',
            fontSize: 12,
          }}
        />
        <Bar dataKey="value" name="Open exceptions" radius={[0, 4, 4, 0]}>
          {data.map((entry) => (
            <Cell key={entry.name} fill={SEVERITY_COLOURS[entry.name] ?? 'var(--primary)'} />
          ))}
        </Bar>
      </BarChart>
    </ResponsiveContainer>
  );
}

export function CategoryChangeChart({
  openedThisWindowByCategory,
  openedPreviousWindowByCategory,
}: {
  openedThisWindowByCategory: Record<string, number>;
  openedPreviousWindowByCategory: Record<string, number>;
}) {
  const categories = Array.from(
    new Set([
      ...Object.keys(openedThisWindowByCategory),
      ...Object.keys(openedPreviousWindowByCategory),
    ]),
  );
  const data = categories.map((key) => ({
    name: enumLabel(key),
    thisWindow: openedThisWindowByCategory[key] ?? 0,
    previousWindow: openedPreviousWindowByCategory[key] ?? 0,
  }));
  return (
    <ResponsiveContainer width="100%" height={280}>
      <BarChart data={data} margin={{ left: 0, right: 8, top: 4, bottom: 48 }}>
        <CartesianGrid strokeDasharray="3 3" stroke="var(--border)" vertical={false} />
        <XAxis
          dataKey="name"
          interval={0}
          angle={-20}
          textAnchor="end"
          height={70}
          tick={{ fontSize: 11, fill: 'var(--text-muted)' }}
        />
        <YAxis allowDecimals={false} tick={{ fontSize: 12, fill: 'var(--text-muted)' }} />
        <ChartTooltip
          contentStyle={{
            background: 'var(--surface)',
            border: '1px solid var(--border)',
            color: 'var(--text)',
            fontSize: 12,
          }}
        />
        <Legend wrapperStyle={{ fontSize: 12 }} />
        <Bar dataKey="thisWindow" name="This window" fill="var(--primary)" radius={[4, 4, 0, 0]} />
        <Bar
          dataKey="previousWindow"
          name="Previous window"
          fill="var(--border)"
          radius={[4, 4, 0, 0]}
        />
      </BarChart>
    </ResponsiveContainer>
  );
}

export function CategoryChangeTable({
  openedThisWindowByCategory,
  openedPreviousWindowByCategory,
}: {
  openedThisWindowByCategory: Record<string, number>;
  openedPreviousWindowByCategory: Record<string, number>;
}) {
  const categories = Array.from(
    new Set([
      ...Object.keys(openedThisWindowByCategory),
      ...Object.keys(openedPreviousWindowByCategory),
    ]),
  );
  return (
    <Table>
      <TableCaption>Newly opened exceptions by category</TableCaption>
      <TableHeader>
        <TableRow>
          <TableHead>Category</TableHead>
          <TableHead className="text-right">This window</TableHead>
          <TableHead className="text-right">Previous window</TableHead>
        </TableRow>
      </TableHeader>
      <TableBody>
        {categories.map((key) => (
          <TableRow key={key}>
            <TableCell>{enumLabel(key)}</TableCell>
            <TableCell className="text-right tabular-nums">
              {openedThisWindowByCategory[key] ?? 0}
            </TableCell>
            <TableCell className="text-right tabular-nums">
              {openedPreviousWindowByCategory[key] ?? 0}
            </TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  );
}

export function SeverityTable({ openBySeverity }: { openBySeverity: Record<string, number> }) {
  const data = toChartData(openBySeverity);
  return (
    <Table>
      <TableCaption>Open exceptions by severity</TableCaption>
      <TableHeader>
        <TableRow>
          <TableHead>Severity</TableHead>
          <TableHead className="text-right">Open count</TableHead>
        </TableRow>
      </TableHeader>
      <TableBody>
        {data.map((row) => (
          <TableRow key={row.name}>
            <TableCell>{row.name}</TableCell>
            <TableCell className="text-right tabular-nums">{row.value}</TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  );
}

/** Text summary of an insights object; shown next to charts and on the insights page. */
export function InsightsFactsTable({ insights }: { insights: ExceptionInsightsResponse }) {
  return (
    <Table>
      <TableCaption>Exception insights facts for the selected window</TableCaption>
      <TableHeader>
        <TableRow>
          <TableHead>Metric</TableHead>
          <TableHead className="text-right">Value</TableHead>
        </TableRow>
      </TableHeader>
      <TableBody>
        <TableRow>
          <TableCell>Window days</TableCell>
          <TableCell className="text-right">{insights.windowDays}</TableCell>
        </TableRow>
        <TableRow>
          <TableCell>Open total</TableCell>
          <TableCell className="text-right">{insights.openTotal}</TableCell>
        </TableRow>
        <TableRow>
          <TableCell>Oldest open</TableCell>
          <TableCell className="text-right">
            {insights.oldestOpenAt ? <DateTime value={insights.oldestOpenAt} /> : 'None'}
          </TableCell>
        </TableRow>
        <TableRow>
          <TableCell>Generated at</TableCell>
          <TableCell className="text-right">
            <DateTime value={insights.generatedAt} />
          </TableCell>
        </TableRow>
      </TableBody>
    </Table>
  );
}

export function ExceptionInsightsStrip({ insights }: { insights: ExceptionInsightsResponse }) {
  return (
    <div className="grid gap-3 sm:grid-cols-4">
      <div className="rounded-lg border border-border bg-surface p-3">
        <p className="text-xs uppercase tracking-wide text-text-muted">Open total</p>
        <p className="text-xl font-semibold tabular-nums">{insights.openTotal}</p>
      </div>
      {(['HIGH', 'MEDIUM', 'LOW'] as const).map((severity) => (
        <div key={severity} className="rounded-lg border border-border bg-surface p-3">
          <p className="text-xs uppercase tracking-wide text-text-muted">{severity} open</p>
          <p className="text-xl font-semibold tabular-nums">
            {insights.openBySeverity[severity] ?? 0}
          </p>
        </div>
      ))}
    </div>
  );
}

export function exceptionColumns(): ColumnDef<ExceptionResponse, unknown>[] {
  return [
    {
      accessorKey: 'severity',
      header: 'Severity',
      cell: ({ row }) => <SeverityBadge severity={row.original.severity} />,
    },
    {
      accessorKey: 'status',
      header: 'Status',
      cell: ({ row }) => <ExceptionStatusBadge status={row.original.status} />,
    },
    {
      accessorKey: 'category',
      header: 'Category',
      cell: ({ row }) => (
        <span className="whitespace-nowrap">{enumLabel(row.original.category)}</span>
      ),
    },
    {
      accessorKey: 'transactionReference',
      header: 'Transaction ref',
      cell: ({ row }) => (
        <div className="flex items-center gap-1">
          <Link
            to={`/reconciliation/exceptions/${row.original.id}`}
            className="font-medium text-primary underline-offset-2 hover:underline"
          >
            {row.original.transactionReference || shortId(row.original.id)}
          </Link>
          <CopyButton
            value={row.original.transactionReference}
            label="Copy transaction reference"
          />
        </div>
      ),
    },
    {
      id: 'amounts',
      header: 'Expected / Actual',
      cell: ({ row }) => (
        <span className="whitespace-nowrap text-xs">
          <PlainAmount value={row.original.expectedAmount} /> /{' '}
          <PlainAmount value={row.original.actualAmount} />
        </span>
      ),
    },
    {
      accessorKey: 'mismatchReason',
      header: 'Mismatch reason',
      cell: ({ row }) => (
        <span className="block max-w-56 truncate" title={row.original.mismatchReason ?? undefined}>
          {row.original.mismatchReason ?? '—'}
        </span>
      ),
    },
    {
      accessorKey: 'assignedTo',
      header: 'Assigned to',
      cell: ({ row }) => row.original.assignedTo ?? '—',
    },
    {
      accessorKey: 'createdAt',
      header: 'Created',
      cell: ({ row }) => <DateTime value={row.original.createdAt} />,
    },
    {
      accessorKey: 'resolvedAt',
      header: 'Resolved at',
      cell: ({ row }) =>
        row.original.resolvedAt ? <DateTime value={row.original.resolvedAt} /> : '—',
    },
  ];
}
