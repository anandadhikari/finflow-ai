# UI/UX Design

Date: 2026-12-17. Status: design specification; the M3 shell, tokens and shared components are
implemented, while feature pages arrive in M5+. This document defines the visual language,
information architecture, pages, states, responsive behavior and accessibility targets. All data
shown must come from the real backend API described in
[API_INTEGRATION.md](API_INTEGRATION.md).

## 1. Product character

FinFlow AI is an operations console for payments and reconciliation staff. It must feel calm,
precise and trustworthy: clear hierarchy, strong data typography, restrained colour, explicit
status labels, no playful gimmicks. "Verified facts" from Java and "AI hypotheses" from the model
must be visually distinct. Financial actions are deliberate: confirm dialogs, exact amounts and
references, and clear result states.

Design goals:

- An operator can see open exception risk and recent activity in one screen.
- Creating a transaction, uploading a settlement and working an exception take few clicks.
- Errors explain what happened and what to do next, using backend messages and correlation ids.
- Nothing looks like a real metric if the backend did not return it.

## 2. Layout and navigation

### 2.1 App shell (desktop ≥1024px)

```
┌──────────────────────────────────────────────────────────────────────────────┐
│ Header (56px): [☰] Breadcrumb                       [Theme] [User menu ▾]    │
├───────────────────┬──────────────────────────────────────────────────────────┤
│ Sidebar (248px)   │ Main content (max-width 1440px, padding 24-32px)         │
│ Brand / logo      │ ┌ PageHeader: title, subtitle, primary actions ────────┐ │
│                   │ └───────────────────────────────────────────────────────┘ │
│ OVERVIEW          │                                                          │
│  Dashboard        │  Page sections / cards / tables                          │
│ PAYMENTS          │                                                          │
│  Transactions     │                                                          │
│  Payments         │                                                          │
│ RECONCILIATION    │                                                          │
│  Exceptions       │                                                          │
│  Settlements      │                                                          │
│  Insights         │                                                          │
│ INTELLIGENCE      │                                                          │
│  AI Assistant     │                                                          │
│  Knowledge        │                                                          │
│ OPERATIONS        │                                                          │
│  Notifications    │                                                          │
│  Admin (ADMIN)    │                                                          │
│                   │                                                          │
│ Footer: version   │                                                          │
└───────────────────┴──────────────────────────────────────────────────────────┘
```

- **Sidebar:** brand mark "FinFlow AI" with small "Operations" subtitle; grouped navigation with
  section labels; active item uses accent left bar + subtle surface + bold text; icons from Lucide;
  collapsed state (72px icon rail, tooltip labels) toggled from header; state persisted in
  localStorage (`finflow:ui:sidebar`). Hidden admin section for non-ADMIN.
- **Header:** menu button (collapse on desktop, opens sheet on mobile), breadcrumb trail, theme
  toggle (light/dark/system), user dropdown showing username, role badges, session expiry hint and
  "Sign out". No fake notification bell/status dot.
- **Footer:** small text "FinFlow AI · frontend vX.Y.Z · internal operations console"; no external
  links needed; optional API base display in admin page, not header.
- **Mobile (<768px):** sidebar becomes a left sheet drawer opened by menu button; header stays
  sticky; content padding 16px; tables become horizontally scrollable with sticky first column or
  stacked record cards; action buttons wrap below title; dialogs become full-width sheets/dialogs
  with scroll.

### 2.2 Auth layout

Centered card on a subtle tokenized background, brand mark, title "Sign in to FinFlow AI",
username/password fields, submit button with spinner, inline error alert for `401`, session-expired
notice when redirected with `?reason=session-expired`, and a small environment hint ("API:
http://localhost:8080" only in development). No self-registration/password reset links because the
backend has no such endpoints. Password manager autocomplete attributes (`username`,
`current-password`).

### 2.3 Navigation hierarchy and page map

| Nav group | Page | Route | Roles | Primary backend capability |
|---|---|---|---|---|
| Overview | Dashboard | `/dashboard` | O/A | insights, recent lists |
| Payments | Transactions | `/transactions` | O/A | GET transactions |
| Payments | New transaction | `/transactions/new` | O/A | POST transaction |
| Payments | Transaction detail | `/transactions/:id` | O/A | GET transaction, events, cancel, refund |
| Payments | Payments | `/payments` | O/A | lookup by id (no list API) |
| Payments | Payment detail | `/payments/:id` | O/A | GET payment, retry |
| Reconciliation | Exceptions | `/reconciliation/exceptions` | O/A | GET exceptions, insights summary |
| Reconciliation | Exception detail | `/reconciliation/exceptions/:id` | O/A | GET exception, PATCH actions, AI investigation |
| Reconciliation | Settlements | `/reconciliation/settlements` | O/A | POST upload, run, batch lookup |
| Reconciliation | Batch results | `/reconciliation/batches/:id` | O/A | GET batch results, POST run |
| Reconciliation | Insights | `/reconciliation/insights` | O/A | GET insights, POST AI questions |
| Intelligence | AI Assistant | `/ai` | O/A | questions, knowledge search |
| Intelligence | Knowledge | `/ai/knowledge` | O/A search; A upload | POST search, POST upload |
| Operations | Notifications | `/notifications` | O/A | GET notifications |
| Operations | Notification detail | `/notifications/:id` | O/A | GET notification |
| Operations | Admin operations | `/admin/operations` | A only | requeue, DLT replay, rebuild |

## 3. Page designs

### 3.1 Dashboard (`/dashboard`)

Purpose: immediate operational picture with only real data.

- Greeting/page header "Operations overview" with subtitle "Verified facts from the services" and
  refresh button (invalidates dashboard queries). Optional date/time of last fetch shown.
- **KPI row (4 cards):**
  1. Open exceptions (`openTotal` from insights) with HIGH/MEDIUM/LOW breakdown text.
  2. Oldest open exception age (`oldestOpenAt`, relative time; "None" if null) and link to queue.
  3. Failed notifications count from `GET /notifications?status=FAILED&size=1` `totalElements`;
     link to filtered notifications.
  4. Recent transactions count context: show latest transaction timestamp or count from
     `GET /transactions?size=1` `totalElements` labelled "Transactions (all time)".
  No fake trends/percentages.
- **Charts row:** two cards using exception insights for selected 7/30/90-day window (segmented
  control; default 7):
  - "Open exceptions by severity" horizontal bar or donut with legend and counts.
  - "Newly opened by category: this window vs previous" grouped bar for categories with activity;
    if empty, empty state.
  Each chart has accessible table toggle/summary.
- **Work queue preview:** table of up to 5 open HIGH/MEDIUM exceptions (`status=OPEN`, sorted
  newest first, link "View all").
- **Recent activity row:** latest 5 transactions card (ref, amount, status, created) + latest 5
  notifications card (status, subject/recipient summary, created) + Quick actions (New transaction,
  Upload settlement, Ask assistant) with role-appropriate visibility.
- **Insight question strip:** input/select with the three preset aggregate prompts (see 3.8) that
  calls `POST /api/v1/ai/questions` for the chosen window and shows the deterministic answer inline
  or links to Insights. Keep dashboard usable if this call fails.

### 3.2 Transactions list (`/transactions`)

- Page header: "Transactions", subtitle "Create and track payment transactions", primary button
  "New transaction".
- Filter bar (URL-synced): status select (all + enum), customerId UUID input (validate on apply,
  show inline error), createdFrom/createdTo date-time inputs (HTML datetime-local converted to
  ISO instant UTC; show timezone note), Apply/Clear. Invalid UUID/date blocks apply.
- Table columns: Reference (`transactionRef`, copyable), Customer (short UUID + copy), Amount
  (right-aligned, currency), Method, Status badge, Created (local time), Updated. Row click opens
  detail. Empty state differentiates "No transactions yet" (link New transaction) vs "No matches
  for these filters" (Clear filters). Pagination: page, page size 20/50/100, total count.
  Loading skeleton rows; error state with retry and correlation id.
- Refetch policy: stale 15 s; keep previous page data while fetching next; no auto polling on list.

### 3.3 New transaction (`/transactions/new`)

- Card form with fields: Customer ID (UUID input, paste friendly, validation message), Amount
  (decimal text input `inputMode="decimal"`, placeholder `2500.00`, validation >0, max 17 integer
  digits, max 2 decimals), Currency (3-letter ISO; default `INR`, select with common values
  INR/USD/EUR/GBP + custom option validated `^[A-Z]{3}$`), Payment method (select UPI, CARD, NEFT,
  NET_BANKING + custom uppercase pattern).
- Sidebar/help card explains lifecycle and idempotency: "A payment starts automatically after
  creation. A retry of this form reuses the same idempotency key." Show generated idempotency key
  (shortened with copy) and "New key" secondary action only before first submit or after success;
  do not allow changing key while the same submission is in flight/uncertain.
- Client generates UUID v4 key on form mount. On submit, disable inputs; `201` -> success toast,
  navigate to detail with response; `200` -> info toast "Idempotency key already used; showing the
  original transaction" and navigate to detail; network error -> keep form and key, show error with
  retry that reuses key; `400` -> map fieldErrors to fields; other errors -> alert with correlation
  id.
- No cancel action here.

### 3.4 Transaction detail (`/transactions/:id`)

- Breadcrumb: Transactions / `<transactionRef or short id>`.
- Header with reference, copy id, status badge, refundedAt badge if present, actions:
  - Cancel (secondary/destructive-outline) enabled only when status is `CREATED` or `PROCESSING`.
  - Refund (destructive) enabled only when status is `SUCCESS`.
  - Actions open confirmation dialogs stating the exact effect and that it cannot be undone here;
    backend `409` triggers refetch + conflict alert.
- Summary card: amount/currency prominent, payment method, customer id, transaction id, createdAt,
  updatedAt, refundedAt. No local calculations.
- Event history card: vertical timeline oldest first from `GET /{id}/events`; each entry shows
  eventType, occurredAt, publishedAt or "Waiting for Kafka" badge, eventId; payload in collapsible
  `JsonViewer` (safely rendered plain text/JSON, syntax colours, copy). When transaction is
  `CREATED`/`PROCESSING`, poll detail and events every 3 s (stop on terminal status; stop when tab
  hidden). Show "Updating automatically" hint with pause/refresh control.
- Payment note: backend transaction response has no payment id; show a note "Payments are driven by
  transaction events. Open a payment by id from Payments if you have it." Do not fabricate a
  payment link. When backend adds `paymentId` or lookup endpoint, replace note with link
  (documented gap G2).

### 3.5 Payments (`/payments` lookup and `/payments/:id`)

- **Lookup page:** explains "The backend has no payment list endpoint yet. Enter a payment id to
  inspect it." Form with UUID input, validation, button "Open payment"; recent payment ids can be
  stored in localStorage after navigation as a convenience (label "This browser only"). No fake
  list.
- **Detail page:** header "Payment" + id copy + status badge; summary card with transactionId,
  transactionRef (link to `/transactions/:id` — transaction id is in payment response), customerId,
  amount, currency, gatewayReference, status, failureCode/reason, attemptNumber, refundedAt,
  refundReference, timestamps.
- Action `Retry payment`: show for `FAILED` and `PENDING`; explanatory text differs:
  - `FAILED`: "Retries are bounded by the payment attempt budget."
  - `PENDING`: "Recovery retry for a payment parked after a dead-lettered event. This is not
    budget-bounded."
  Hide for `SUCCEEDED`/`REFUNDED` (show info that it cannot be retried). Confirm dialog; `503`
  shows "Payment gateway is unavailable; nothing was charged and the payment stays PENDING. Try
  again later." `409` shows conflict and refetches.
- Attempts timeline: attempt number, status badge, attemptedAt, request/response payload in
  collapsible `JsonViewer` (redact nothing backend doesn't send; do not display secrets). If no
  attempts, empty state "No completed gateway attempts yet".

### 3.6 Settlements (`/reconciliation/settlements`)

- Page header "Settlements" + link "Open batch by id".
- Upload card:
  - Dropzone/file input accepting `.csv,text/csv`, max size 5 MB default (read from `limits.ts`,
    env override if configured); shows file name/size and clear button.
  - Fields: Source (uppercase pattern; default empty, placeholder `GATEWAY_CSV`), Business date
    (`<input type="date">`, required, hint `YYYY-MM-DD`), optional link/expandable CSV format help
    with canonical columns `external_reference, transaction_reference, amount, currency,
    settlement_status`, quoting note, sample row, and note that one bad row rejects the whole file.
  - Submit "Upload settlement"; progress state. `201`: success banner with batch summary card and
    primary action "Run reconciliation" and link to batch results. `200`: info "Identical file
    already uploaded for this source and date; showing the existing batch" + same actions.
    `400`: server message including line numbers, shown in alert (and raw text preserved);
    fieldErrors mapped. Other errors: alert + correlation id.
  - Max 5 MB / CSV validation errors are client hints only; server remains authority.
- Recent batches on this browser: from localStorage list of `{id, batchReference, source,
  businessDate, createdAt}` stored after upload/search; each links to batch results, with clear
  label "Saved in this browser only; the backend has no batch list endpoint." Remove entries on
  demand. Empty state explains upload or lookup.
- Batch lookup: input UUID + "Open batch".

### 3.7 Batch results (`/reconciliation/batches/:id`)

- Backend call `GET /reconciliation/batches/{id}` with `matchStatus` filter, `page`, `size`.
- Header: batch reference, source, business date, status badge (`RECEIVED`/`COMPLETED`), checksum
  copy, created/completed timestamps.
- If status `RECEIVED`: prominent action "Run reconciliation" with confirmation ("Matching is
  deterministic and idempotent"); on success show summary from response and invalidate batch.
  If `COMPLETED`, show summary card: total/matched/unmatched records, exceptionsCreated (if just
  run; otherwise from stored? BatchResultsResponse does not include exceptionsCreated; show what
  is available and findings counts), completedAt. Do not invent `exceptionsCreated` if absent.
- Findings chart: horizontal bars from `findingsByStatus` map (`MATCHED`, mismatches, missing,
  duplicates, pending). Include text summary and table.
- Results table: columns transactionReference, matchStatus badge, expectedAmount, actualAmount,
  mismatchReason, createdAt; filter by matchStatus; paginate; empty state "No results yet — run
  reconciliation" for RECEIVED or "No results match this filter". Link "View exceptions for this
  batch" -> `/reconciliation/exceptions?batchId=<id>`.

### 3.8 Exceptions queue (`/reconciliation/exceptions`)

- Page header "Exceptions" + "Reconciliation insights" link.
- Compact insights strip from `GET /reconciliation/exceptions/insights?days=7` (window selector
  7/30/90 can live on Insights page; queue shows openTotal and HIGH/MEDIUM/LOW counts with link to
  Insights).
- Filter bar URL-synced: Status (all/OPEN/RESOLVED/IGNORED), Severity (all/LOW/MEDIUM/HIGH),
  Category select (all + match-status-like categories: AMOUNT_MISMATCH, MISSING_INTERNAL,
  MISSING_IN_SETTLEMENT, DUPLICATE_SETTLEMENT, PENDING_TRANSACTION, PENDING_SETTLEMENT; category
  values are strings from backend — backend returns category strings; if custom values appear,
  show them as option chips or text filter? Use select with known categories plus an "Other"
  text input? Simpler: text/select with known values and allow free text max 40 matching backend),
  Batch ID UUID (prefilled from query param, chip "Filtered to batch X" with clear). Pagination.
- Table: Severity badge (HIGH red with icon, MEDIUM amber, LOW neutral — text always shown),
  Status badge, Category (human label derived from value), Transaction reference, Expected vs
  Actual amounts, Mismatch reason truncated with tooltip, Assigned to, Created, Resolved at.
  Row opens detail. No row quick-actions that mutate without confirmation.
- Empty states: no exceptions at all vs no matches for filters. Loading skeleton, error retry.

### 3.9 Exception detail (`/reconciliation/exceptions/:id`)

Two-column layout on desktop (facts/actions left 7/12, AI panel right 5/12) and stacked on smaller
screens.

- Header: exception id copy, severity + status badges, category label, transaction reference.
- **Verified facts card** (always visible, from `GET /exceptions/{id}`): batch id link to batch,
  reconciliation result id, match status, expected/actual amounts with currency? ExceptionResponse
  has no currency field; show amounts without inventing currency, mismatchReason, createdAt,
  resolvedAt, resolvedBy, assignedTo, resolutionNotes (when closed). Clearly labelled "Verified
  facts (from reconciliation service)".
- **Workflow card/actions:**
  - OPEN: Assign/Unassign dialog (assignedTo input max 100; Unassign sends blank/null; explain
    last write wins), Resolve dialog (required notes max 1000, counter), Ignore dialog (required
    notes max 1000, distinct copy "Ignore closes as expected without claiming a fix").
  - RESOLVED or IGNORED: show resolution info and Reopen dialog (required reason max 1000).
  - Every action calls PATCH, shows success toast, updates query cache with returned exception and
    invalidates lists/insights. `409`: alert "Exception changed or is already in another state" and
    refetch; no automatic retry.
- **AI investigation panel** (see 3.10): question textarea prefilled with "Why did this transaction
  fail reconciliation?", char counter max 1000, "Investigate" button. While loading show a slow
  progress hint after 5 s ("The model can take several seconds; a fallback answer will be returned
  if it times out."). Result card:
  - Top badges: `degraded` -> prominent amber banner "Model unavailable or answer rejected — this
    is a deterministic fact-only fallback"; `cached` -> info badge "Reused cached answer";
    `modelName`, `createdAt`.
  - Sections: Summary (model/fallback text, plain text), Possible causes (list, labelled
    hypotheses), Recommended actions (list), Sources (list; "No runbook sources retrieved" if
    empty).
  - Do not show `verifiedFacts` field (not in response); facts stay in the left card and the card
    is labelled as verified. Never render AI text as HTML/markdown with raw HTML; plain text with
    line breaks.
  - Loading disables form and shows skeleton card. Client timeout 30 s: on timeout show "No answer
    within 30 s" with retry button (manual); backend may have stored an investigation but without
    its id UI cannot fetch it (gap G4). Retrieval of stored investigation by id is only possible
    if id is known; no list API.
- Link "Notifications for this exception" only if notification list supports filtering by exception
  (it does not yet; gap G14): omit or link to `/notifications` with text note; better show
  "Notification history is not filterable by exception in this backend version." in help text.

### 3.10 AI Assistant (`/ai`)

- Header "AI Assistant" with subtitle "Advisory only — Java facts are authoritative."
- **Portfolio questions card:** preset chips for the three supported intents:
  "Summarize all high-priority unresolved exceptions", "Which category increased this week?",
  "Show similar/historical category counts" plus free-text input (max 500) and window select
  7/30/90 days. Note that intent is keyword-based on the backend; free text patterns not matching
  the three intents return a general summary. Result: deterministic answer text, `generatedBy`
  badge (`deterministic-reconciliation-facts`), expandable insights table/cards from returned
  `insights` (same fields as exception insights). Error -> inline alert; no auto retry.
- **Knowledge search card:** query input (max 500), documentType optional, topK 1..20 default 5;
  results list: documentName, documentType, similarity score labelled "Cosine similarity (0–1)",
  chunkContent in readable preformatted text; "No matching runbooks" empty state. The results are
  already filtered by the caller's role on the backend; show a hint "Showing runbooks your role can
  read."
- Link to Knowledge page for admins; operators can still search here.

### 3.11 Knowledge (`/ai/knowledge`)

- For all O/A: knowledge search (same component as Assistant or dedicated larger area).
- For ADMIN only: upload card with file input accepting `.md,.markdown,.txt,.pdf`, max 2 MB
  default; documentType default `RUNBOOK` (uppercase pattern), documentName optional max 200
  (defaults to filename on backend), roles checkboxes OPERATOR and ADMIN (both checked by default,
  at least one required; if both unchecked client validation blocks). Submit "Upload document".
  `201`: show response summary (documentName, type, allowedRoles, chunks, characters) and suggest
  searching it. `409`: "A document with this name already exists." `400`: show server message
  (including scan/PDF text error). Non-admin: no upload form, show info that upload is admin-only;
  direct URL `/ai/knowledge` still allows search for operators.
- No document list endpoint currently; do not show a fake library list. Mention that uploaded
  documents can be found by search; exact duplicate name gives 409.

### 3.12 Notifications (`/notifications`, `/notifications/:id`)

- List: filter status (all/PENDING/SENT/FAILED), pagination; columns status badge, channel
  (EMAIL/WEBHOOK), recipient (truncate with tooltip), subject, transactionReference, exceptionId
  (short/copy), attempts, createdAt, sentAt. Newest first. Read-only; no send/edit controls.
- Detail: all `NotificationResponse` fields, body in scrollable plain text card, delivery failure
  `lastError` in alert, attempts count, eventId + exceptionId + transactionReference with copy;
  no links to exception unless lookup by id is offered ("Open exception by id" link using
  exceptionId -> `/reconciliation/exceptions/<id>`; this is valid since exception GET by id
  exists). Also transactionReference has no lookup API; display text only.

### 3.13 Admin operations (`/admin/operations`, ADMIN only)

- Page header "Admin operations" with warning banner: "Every action below is audited with your
  identity and changes backend state."
- Tabs or stacked cards:
  1. **Outbox requeue** — choose owner (transactions / payments / reconciliation), textarea for
     event IDs (one UUID per line or comma separated; client parses, validates UUIDs, 1–100
     entries); confirm dialog; POST corresponding endpoint; result panel shows requested,
     requeued, notFailed, notFound with tone; explain only terminal FAILED rows change.
  2. **Dead-letter replay** — choose consumer mapping from the four real endpoints:
     - transaction-service consumes `payment-events.DLT` -> `POST /api/v1/admin/dlt/payment-events/replay`
     - payment-service consumes `transaction-events.DLT` -> `POST /api/v1/admin/dlt/replay`
     - reconciliation-service consumes `transaction-events.DLT` -> `POST /api/v1/admin/dlt/transaction-events/replay`
     - notification-service consumes `reconciliation-events.DLT` -> `POST /api/v1/admin/dlt/reconciliation-events/replay`
     Input maxRecords optional 1–1000 (blank = backend default 100); confirm dialog; show
     sourceTopic, dltTopic, requested, replayed, failed. Explain consumers dedupe by event id.
  3. **Projection rebuild** — warning copy: rebuilds `internal_transactions` from
     `transaction-events` and is audited; confirm dialog; show rebuildId, eventsApplied,
     failedEvents, status. If failedEvents > 0 show error alert referencing server logs (UI has no
     log access).
- No audit-log table because no backend listing endpoint; result panels state that the action was
  audited.

### 3.14 Error pages

- `404`: "Page not found" + link Dashboard; unknown ids on entity pages show a resource-specific
  not-found state with back link.
- `403`: "You do not have access" + current role hint + link Dashboard; shown when a role reaches
  an admin route directly (guard redirects or page shows state; guard is primary).
- Route error boundary: unexpected render error -> friendly panel with Reload and Home, no stack
  trace in production, correlation id if available from last error toast.
- Session expired banner on login.

## 4. Visual design system

### 4.1 Design principles for tokens

- All colours defined as CSS custom properties in `styles/tokens.css`, consumed by Tailwind
  utilities and components. No raw hex values in components.
- Light and dark themes; toggle applies `.dark` class on `<html>`, preference `light | dark |
  system` stored in localStorage (`finflow:ui:theme`), respects `prefers-color-scheme` when system.
- Contrast target: text 4.5:1, large text 3:1, UI borders/controls 3:1 against adjacent colours,
  focus indicators clearly visible. Verify with automated axe and manual checks at M7; do not
  claim measured contrast until checked.
- Financial data uses tabular numerals (`font-variant-numeric: tabular-nums`) and right alignment.

### 4.2 Colour tokens (starting palette, verify at M7)

| Token | Light | Dark | Use |
|---|---|---|---|
| `--background` | `#F6F8FB` | `#0B1220` | App canvas |
| `--surface` | `#FFFFFF` | `#111A2B` | Cards, tables |
| `--surface-muted` | `#F1F5F9` | `#16233A` | Table headers, subtle fills |
| `--border` | `#CBD5E1` | `#26364F` | Dividers, inputs |
| `--text` | `#0F172A` | `#E6EDF7` | Primary text |
| `--text-muted` | `#475569` | `#9FB0C7` | Secondary text |
| `--primary` | `#0F766E` | `#2DD4BF` | Primary actions, active nav |
| `--primary-foreground` | `#FFFFFF` | `#042F2E` | Text on primary |
| `--primary-hover` | `#115E59` | `#5EEAD4` | Hover |
| `--focus` | `#0284C7` | `#38BDF8` | Focus ring |
| `--success` | `#047857` | `#34D399` | Succeeded/SENT |
| `--warning` | `#B45309` | `#FBBF24` | Degraded, medium, pending |
| `--danger` | `#BE123C` | `#FB7185` | Failed, high, destructive |
| `--info` | `#0369A1` | `#7DD3FC` | Info notices |

Status tones map consistently and always include text + icon/shape:

| Domain status | Tone | Label |
|---|---|---|
| Transaction `CREATED` | neutral | Created |
| `PROCESSING` | info | Processing |
| `SUCCESS` | success | Success |
| `FAILED` | danger | Failed |
| `CANCELLED` | neutral/dark outline | Cancelled (+ "Refunded" indicator if `refundedAt`) |
| Payment `PENDING` | warning/info | Pending |
| `SUCCEEDED` | success | Succeeded |
| `FAILED` | danger | Failed |
| `REFUNDED` | neutral | Refunded |
| Batch `RECEIVED` | info | Received |
| `COMPLETED` | success | Completed |
| Exception `OPEN` | warning | Open |
| `RESOLVED` | success | Resolved |
| `IGNORED` | neutral | Ignored |
| Severity `HIGH` | danger | High |
| `MEDIUM` | warning | Medium |
| `LOW` | neutral | Low |
| Notification `PENDING` | info | Pending |
| `SENT` | success | Sent |
| `FAILED` | danger | Failed |

### 4.3 Typography

- Font: Inter variable (self-hosted via `@fontsource-variable/inter` or bundled woff2) with system
  UI fallback; monospace JetBrains Mono variable for UUIDs, amounts in tables optional, JSON viewer,
  code.
- Scale: display 32/40, h1 24/32 semibold, h2 20/28 semibold, h3 16/24 semibold, body 14/22,
  small 12/18, micro 11/16 uppercase labels with letter spacing. Base 14px for dense operations
  UI, line height 1.5 for prose.
- Weights: 400 regular, 500 medium, 600 semibold, 700 bold (amounts/headings). Avoid long
  uppercase sentences.

### 4.4 Spacing, radius, elevation

- Spacing scale: 4px base (`0, 4, 8, 12, 16, 20, 24, 32, 40, 48, 64`); page padding 16 mobile,
  24 tablet, 32 desktop; card padding 20–24; form field gap 16; table cell padding 10–12 vertical,
  16 horizontal.
- Radius: 6px controls, 10px cards, 999px pills/badges.
- Elevation: cards get 1px border and subtle shadow (`0 1px 2px rgba(15,23,42,.06)`); dialogs and
  sheets use overlay + stronger shadow; no heavy drop shadows.
- Layout widths: sidebar 248px (72 collapsed); content max-width 1440px; forms max 720px;
  detail AI panel 380–460px on desktop.

### 4.5 Motion

- Transitions 150–200 ms ease for hover/focus/dialog; respect `prefers-reduced-motion: reduce`
  (disable non-essential animation). Loading skeletons pulse softly; spinners for actions only.
  No auto-playing animation that distracts from data.

## 5. Component specifications (shared)

| Component | Key behavior | Accessibility / states |
|---|---|---|
| `Button` | Variants primary, secondary, outline, ghost, destructive; sizes sm/md/lg; loading spinner + disabled | `type="button"` default except submit; focus ring; aria-busy while loading; min height 36/40, touch 44 on mobile |
| `FormField` + `Input/Textarea/Select` | Label, optional hint, error text, char counter; controlled RHF field props | `<label for>`, `aria-invalid`, `aria-describedby` linking hint/error; server fieldErrors merged |
| `FilterBar` | Responsive grid of filters with Apply/Clear; URL sync done by page | Labels visible; keyboard submit; active filter chips with remove buttons |
| `DataTable` | TanStack Table; sticky header; row click optional with keyboard-accessible row link; loading skeleton, empty, error slots; horizontal scroll wrapper with `role="region"` + tabindex/label | Real `<table>` semantics, `<caption class="sr-only">`, `scope="col"`, sortable header buttons if used; row click must also have a visible link |
| `PaginationBar` | Page x of y, total, prev/next, size select 20/50/100 | Disabled boundary buttons, aria-live polite total text, buttons labelled |
| `StatusBadge` | Tone + icon + label; optional tooltip for meaning | Text always present; contrast; not colour-only |
| `StatCard` | Label, big value, supporting text, optional icon/link | Values come from API; label plain language; no fake delta unless API provides |
| `SectionCard` | Title, description, actions slot, children | Heading levels h2/h3; landmark not needed |
| `Alert` | Tone info/success/warning/danger; title, body, actions, dismiss optional | `role="status"` for info/success, `role="alert"` for errors, not spammy |
| `EmptyState` | Icon, title, explanation, primary/secondary action | Explains why empty and next step |
| `ErrorState` | Title, message, correlation id copy, Retry button | `role="alert"`, retry labelled |
| `LoadingState` | Skeleton rows/cards; spinner for buttons | `aria-busy` on region; no layout jump |
| `Dialog` / `ConfirmDialog` | Radix dialog; title, description, Cancel + confirm; destructive confirmation requires explicit action; busy state | Focus trap, Esc close unless submitting, labelled description, returns focus to trigger; mobile full-width |
| `Sheet` | Mobile address/detail slide-over for nav/filters | Same focus rules as dialog |
| `DropdownMenu` | User menu, row actions | Keyboard arrows/Enter/Esc, ARIA menu roles via Radix |
| `Tooltip` | Short hints for icon-only buttons/truncated text | Trigger focusable, content not only source of info |
| `Tabs` | URL-synced for main tabs; Radix | Arrow key navigation, selected state |
| `Toast` (sonner) | Mutation success/error; top-right desktop, bottom mobile; auto-dismiss errors slower | `role=status/alert`; never only feedback for critical error (inline too) |
| `Timeline` | Vertical events/attempts; status icon + connector line | Ordered list semantics; timestamps local time with ISO tooltip |
| `JsonViewer` | Collapsible pretty JSON, copy button, long values wrap/scroll | `<pre>` text escaped; copy announces via toast; no HTML injection |
| `Money` | Formats amount + currency with Intl; tabular numerals; raw value in title/copy | Never sums/rounds for claim; handles null as "—"; sign shown for negative if ever present |
| `DateTime` | Local formatted date/time with ISO tooltip and optional relative | `<time datetime>`; UTC option in tooltip |
| `UuidText` | Short UUID + copy button, full in title, monospace | Copy button accessible label includes what is copied |
| `FileUpload` | Drag/drop + click, accept list, size/type error before submit, selected file display | Keyboard accessible button, hidden input labelled; error text linked |
| `ChartContainer` | Title, chart, accessible table/summary toggle, empty state | SVG role img with title/desc or hidden decorative + text summary; data table available |
| `InvestigationAnswerCard` | Degraded/cached/model metadata, summary, causes, actions, sources | Clear headings and plain text; degraded banner `role=status` |
| `QuestionPresets` | Buttons for three supported questions + custom | Buttons accessible; selected window control labelled |

## 6. Forms and validation summary

| Form | Fields and client validation | Backend error handling |
|---|---|---|
| Login | username required <=100, password required <=200 | `401` generic inline message; `400` fieldErrors |
| Create transaction | UUID, amount decimal >0 <=17 int + <=2 frac, currency 3 uppercase, method pattern | map `fieldErrors`; `200` replay info; network keeps idempotency key |
| Transaction filters | status enum, UUID if present, ISO instants, page>=0, size 20/50/100 | invalid input blocked client-side; API errors shown |
| Payment lookup | UUID required | invalid disabled submit; 404 shows not found |
| Settlement upload | file required .csv <=5MB, source uppercase pattern, businessDate valid date | server `400` message with lines; `409` not expected; `200/201` handled |
| Batch filter | matchStatus enum optional | client-side only |
| Exception filters | enums, category <=40, batchId UUID, page/size | client validation |
| Assign/Unassign | assignedTo <=100 (blank allowed for unassign) | `409` conflict alert + refetch |
| Resolve/Ignore | notes required <=1000 trimmed | `409` conflict |
| Reopen | reason required <=1000 trimmed | `409` open conflict |
| AI investigation | question required <=1000 | 404 exception missing; 503/500 alert; timeout message |
| Question | question required <=500, days 1..90 UI select | client-side |
| Knowledge search | query required <=500, topK 1..20, documentType <=50 | client-side |
| Knowledge upload | file `.md/.markdown/.txt/.pdf` <=2MB, type uppercase pattern, name <=200, roles at least one | `409` duplicate name, `400` PDF/validation message |
| Admin requeue | owner select, IDs 1..100 valid UUIDs | API errors shown, result counts |
| Admin replay | consumer select, maxRecords 1..1000 optional | API errors shown; result counts |
| Projection rebuild | confirmation only | result panel status/failedEvents |

Client limits live in `lib/constants/limits.ts`; keep them next to backend limits with a comment
and unit test. When backend changes a limit, update the constant and tests.

## 7. State and feedback rules

- Loading: skeleton for initial load; small inline spinner for refresh; keep previous table rows
  while paginating (dimmed) to avoid flicker.
- Empty: always explain why and offer the next valid action; distinguish "nothing exists" from
  "filtered out".
- Success: mutation toast + updated data; critical outcomes (settlement uploaded, batch run,
  exception closed, admin operation result) also show a result panel/card because toasts can be
  missed.
- Error: field-level for validation; page/section inline alert for load failures; toast for
  mutation failures only as a supplement; always keep server message and correlation id.
- Destructive actions: explicit confirmation copy naming the entity/amount/reference and effect;
  button labels state action ("Cancel transaction", "Refund transaction", "Ignore exception",
  "Reopen exception", "Replay records", "Rebuild projection").
- Polling: only transaction detail/events while non-terminal; pause when tab hidden; manual refresh
  button on every data page.
- AI: never pretend the model is instant; progress hint after 5 s; degraded state clearly marked;
  cached state marked; no auto-retry on timeout; sources always visible.

## 8. Responsive design

| Breakpoint | Width | Behavior |
|---|---|---|
| Mobile | <640px | Single column; sidebar drawer; stacked cards; tables horizontal scroll or card list; filters in sheet/accordion; sticky primary action where safe; dialogs full width; header compact |
| Small tablet | 640–767px | Two-column KPI grid; stacked detail panels |
| Tablet | 768–1023px | Sidebar collapsed icon rail or drawer; 2-column cards; tables full width with horizontal scroll |
| Desktop | 1024–1439px | Full sidebar 248px; two-column detail layouts; 4 KPI cards |
| Wide | >=1440px | Content max-width 1440px centered within remaining space; no stretched forms |

Touch targets minimum 44×44px on touch breakpoints. No hover-only actions; tooltips have keyboard
and focus equivalents or the info is available inline.

## 9. Accessibility requirements (target WCAG 2.2 AA)

- Semantic landmarks: `header`, `nav aria-label`, `main`, `footer`; skip-to-content link first in
  tab order.
- One `h1` per page via `PageHeader`; logical heading hierarchy; document title updated per route.
- Every input has a visible label (placeholder is not a label); errors use `aria-invalid` and
  `aria-describedby`; required fields marked and explained; character counts accessible.
- Dialogs/sheets: Radix focus management, Escape closes unless busy, initial focus in dialog,
  return focus to trigger; confirmation buttons clearly labelled; no focus trap in toasts.
- Keyboard: all actions reachable; logical tab order; visible 2px focus ring (`--focus`) with
  offset; skip link; table row links are focusable.
- Status and severity always have text/icon, not colour alone; charts have text summaries/data
  table alternative; images/icons decorative `aria-hidden`, meaningful icons labelled.
- Live regions: toasts and async result banners `role="status"`/`alert`; loading regions
  `aria-busy`; avoid duplicate announcements for polling updates (only announce user-triggered).
- Forms: server errors announced and focus moved to first invalid field; error summary at top for
  multi-field CSV/server errors.
- Motion respects `prefers-reduced-motion`; no flashing; auto-refresh paused while tab hidden and
  has visible manual refresh.
- Plain-language labels and messages; avoid unexplained acronyms (expand DLT: dead-letter topic).
- Target checks in M7: axe-core on every route/state (no serious/critical), keyboard walkthrough,
  screen-reader smoke on login/form/dialog/table, zoom 200% and 400% reflow, high-contrast/forced
  colours check.

## 10. Content and labelling guidelines

- Use backend domain words consistently: Transaction, Payment, Settlement batch, Reconciliation,
  Exception, Investigation, Knowledge document, Dead-letter replay, Outbox requeue.
- Status labels sentence case in UI (`Processing`, `Succeeded`), while raw enum values used in
  URLs/filters/API remain uppercase.
- Explain security and AI clearly: "AI is advisory. Verified facts come from the reconciliation
  service." "This action is audited." "The gateway revoked this token."
- Do not show technical jargon without help: "DLT (dead-letter topic)" with short tooltip/help
  text on the admin page.
- Empty/help text tells what to do next, not just "No data".
