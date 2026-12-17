# FE-0006 — TanStack Table and Recharts

- **Date:** 2026-12-17
- **Status:** Accepted
- **Scope:** tables, pagination, charts and visualizations

## Context

The console needs server-paginated tables for transactions, reconciliation results, exceptions and
notifications, filter bars with URL state, and a small number of operations charts on the
dashboard, insights page and batch results. Backend lists are fixed newest-first with `page`/`size`
(max 100) and no `sort` parameter; exceptions/notifications have no text search. Charts must use
only backend aggregates (exception insights and findingsByStatus) and be accessible.

## Decision

- **TanStack Table 8 (headless)** for all data tables, rendered through one shared `DataTable`
  component using real table semantics, a skip-caption, sticky header, loading/empty/error slots
  and an accessible horizontal scroll region. Pagination is server-side through `PaginationBar`;
  page/filter state lives in URL query params. No client-side fetching of all pages to mimic
  totals or sorting.
- **Recharts** for a limited set of charts:
  - exception severity mix (open work),
  - newly opened by category: current vs previous window (grouped bars),
  - batch findings distribution.
  Charts are lazy-loaded on dashboard/insights/batch routes, use design tokens, and always have a
  text summary and an accessible table toggle. Empty data shows an explicit empty state, not a
  misleading empty plot.
- No chart/metric exists without backend data; no client-side percentage/trend invention.
- Optional advanced table UX (column tooltips, sticky first column, filter chips) in M6 without
  adding a heavy grid library.

## Alternatives considered

- **MUI DataGrid / AG Grid:** powerful built-in sorting/filtering/virtualization, but heavier
  bundle, styling lock-in and licensing concerns for advanced features; backend fixed pagination
  does not need client-side grid features.
- **Plain HTML tables per page:** duplicates pagination/loading/empty logic and accessibility
  details; a shared wrapper is better.
- **Apache ECharts / Chart.js:** ECharts very capable but canvas-based, heavier config/bundle;
  Chart.js less React-idiomatic. Recharts is sufficient for the small ops chart set and renders
  SVG with React.
- **Client-side sorting/filtering for lists:** conflicts with server pagination and backend data
  size; rejected.

## Consequences

- Positive: accessible table semantics under our control, consistent state handling, small
  dependency footprint, charts themeable with tokens and lazily loaded.
- Negative: we own table toolbar/pagination/empty/error code and chart accessibility fallback;
  Recharts bundle size must be checked at M8; if React 19 peer support issue appears at M3, use
  Recharts 2.x or revisit via a new ADR rather than forcing peer overrides.
