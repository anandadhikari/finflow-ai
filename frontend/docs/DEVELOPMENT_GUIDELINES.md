# Development Guidelines

Date: 2026-12-17. Applies from M3 onward. Read together with
[FRONTEND_ARCHITECTURE.md](FRONTEND_ARCHITECTURE.md), [FOLDER_STRUCTURE.md](FOLDER_STRUCTURE.md),
[UI_UX_DESIGN.md](UI_UX_DESIGN.md), [STATE_MANAGEMENT.md](STATE_MANAGEMENT.md) and
[SECURITY.md](SECURITY.md).

## 1. Language and tooling

- **TypeScript strict**: `strict`, `noUncheckedIndexedAccess`, `noImplicitOverride`,
  `exactOptionalPropertyTypes` (evaluate at M3; keep if libraries tolerate it), `noFallthroughCasesInSwitch`.
  No `any` (use `unknown` and narrow); no non-null assertion unless a comment justifies it; no
  `@ts-ignore` (use `@ts-expect-error` with reason and remove when fixed).
- **Node**: 22 LTS in CI/Docker; local Node 26 okay. npm scripts: `dev`, `build`, `preview`,
  `typecheck`, `lint`, `lint:fix`, `format`, `format:check`, `test`, `test:watch`, `test:coverage`,
  `test:e2e`, `test:e2e:live`.
- **ESLint 9 flat config** with typescript-eslint, react-hooks, jsx-a11y; Prettier 3; format on
  commit optional (no mandatory husky hook initially; CI checks).
- **Path alias**: `@/` maps to `src/`; inside one folder relative imports are fine. No deep imports
  into another feature's private files (`features/x` exports public API via `index.ts`).
- **No default exports** for components/hooks/utils; default export only if a route page needs it
  for `React.lazy`. Prefer named imports everywhere for refactor safety.
- **StrictMode** enabled in development.

## 2. Naming and file conventions

| Item | Convention | Example |
|---|---|---|
| Component files | `PascalCase.tsx`, one main component per file | `TransactionTable.tsx` |
| Hooks | `useCamelCase.ts` | `useTransactionDetail.ts` |
| API functions | `verbNoun` | `getTransactions`, `resolveException` |
| Query keys | feature factory | `transactionKeys.list(filters)` |
| Schemas | `camelCase.schema.ts` | `createTransaction.schema.ts` |
| Types/interfaces | `PascalCase`; API DTO interfaces mirror backend names | `TransactionResponse` |
| Constants | `UPPER_SNAKE` for primitive constants; objects grouped | `MAX_PAGE_SIZE` |
| Tests | `Thing.test.tsx` beside source | `TransactionCreatePage.test.tsx` |
| CSS tokens | kebab-case custom properties | `--surface-muted` |
| Enum values in code | Uppercase literals matching backend | `'AMOUNT_MISMATCH'` |
| UI labels | Sentence case, human readable | `"Open exceptions"` |

Use the word `Transaction` for transaction domain (not `Txn`), `Exception` for reconciliation
exceptions, `Batch` for settlement batch, `Investigation` for AI audit result. Avoid ambiguous
`item`/`data`/`obj` variable names; be specific.

## 3. TypeScript and API rules

- API DTO interfaces live in `features/<feature>/types` or for shared shapes `src/types/api.ts`.
  Every DTO field matches the backend JSON name and optionality exactly. Use `| null` where the
  backend can return null; do not mark fields optional because "usually present" if backend always
  returns the key with null. `PageResponse<T>` uses `items/page/size/totalElements/totalPages`.
- API functions:
  ```ts
  export async function getTransactions(query: TransactionListQuery): Promise<PageResponse<TransactionResponse>> {
    const { data } = await apiClient.get<PageResponse<TransactionResponse>>(endpoints.transactions.list, {
      params: cleanQuery(query),
    });
    return data;
  }
  ```
  Always type both response and request. Use helpers to drop undefined/empty query params. Avoid
  `any` casts; if response validation is needed for risky fixtures, use Zod parse only in tests or
  targeted boundary checks (do not add heavy runtime validation to every response unless decided).
- Error handling uses normalized `ApiError` from `lib/api/errors.ts`; components never inspect
  raw Axios errors. Server `fieldErrors` mapping helper: `applyFieldErrors(error, setError)`.
- Do not call `apiClient` from components directly; use feature hooks/mutations. No API calls in
  `useEffect`; use TanStack Query.
- Mutation functions return response data; hooks handle toasts/navigation in components or via
  `onSuccess` callbacks passed from pages for UI concerns, keeping query invalidation inside hooks.
- Never send `amount` through floating-point arithmetic. Form state stores decimal string; convert
  safely at the API boundary per the M3 contract check (see gap G6). Use `Intl.NumberFormat` for
  display; no manual currency symbols or rounding for claims.
- Dates: input/format with explicit timezone rules. `<input type="datetime-local">` values convert
  to ISO instants (`new Date(localValue).toISOString()`) and back for display; `businessDate` stays
  local date string `YYYY-MM-DD` without timezone shift (do not pass through `Date` UTC conversion
  that can shift day). Format via shared `format.ts` helpers.
- No business logic in components that changes financial truth; status labels/tones are
  presentation maps only.

## 4. React and component rules

- Functional components and hooks only. Props interfaces named `ThingProps`; avoid `React.FC`
  (unnecessary implicit children/typing issues). Use `children?: ReactNode` when needed.
- Keep components focused; extract when > ~200 lines or when a reusable piece emerges. Pages are
  composition and routing glue; feature components hold feature UI.
- Do not duplicate server data into `useState`/`useEffect`; derive from query data. Local state for
  modal open, form draft (RHF), selected file, tab/drawer state.
- Keys: stable IDs from backend, never array index for dynamic lists with actions.
- Event handlers named `handleX`; pass stable callbacks where needed; avoid premature
  `useMemo`/`useCallback` (only for measured or referential needs).
- Use shared components (`Button`, `Input`, `Dialog`, `DataTable`, `EmptyState`, etc.) instead of
  raw HTML with ad-hoc styles; add variants to `components/ui` rather than per-page CSS.
- Styling: Tailwind utilities + `cn`; tokens via CSS variables; no arbitrary hex colors; responsive
  mobile-first classes; no inline `style` except dynamic values (e.g. chart dimensions/token
  variables) with comment.
- Prefer composition over giant prop lists; slots (`actions`, `header`, `empty`) where flexible.

## 5. Forms

- Define Zod schema per form in `features/<name>/schemas`; derive `type FormValues = z.infer<typeof schema>`;
  export limits from `lib/constants/limits.ts` and reference them in schema and UI hints.
- Use RHF `useForm({ resolver: zodResolver(schema), mode: 'onSubmit' })`; validate on blur optional
  but keep messages consistent. Map server `fieldErrors` to fields; clear a field's server error on
  edit or next submit.
- Submit button disabled while `isSubmitting`; prevent double submit; show spinner and label change
  ("Creating…"). Errors focusable and announced.
- Destructive/financial forms use `ConfirmDialog` with clear title/description; confirmation button
  label is the action verb; never use "OK" alone.
- Character counters for bounded text fields show `current/max` and turn danger near/over limit
  (also enforced by schema).

## 6. Error, loading, empty state rules

- Every query consumer handles `isPending`, `isError`, empty result and success. Use shared
  `LoadingState`/skeletons, `ErrorState` with Retry, `EmptyState` with next action.
- Handle `ApiError` by status with consistent mapping (see API_INTEGRATION). Display `message` from
  server when safe/present; include correlation id copy button on errors; do not swallow errors in
  empty catch blocks.
- Toasts: success/error after mutation; page-level errors inline; no toast per failed background
  query.
- `window.confirm`/`alert`/`prompt` are not used; use `ConfirmDialog`/`Alert`.
- No `console.log` in production code; use a small logger that respects `import.meta.env.DEV` and
  never logs tokens/headers/response bodies. ESLint can ban `console.log` except tests/logger.

## 7. State and hooks

- Query hooks: name `useThingQuery` or `useThings`; mutations `useCreateThing`. Encapsulate query
  keys, API calls and invalidation. Components never hardcode query key arrays.
- `staleTime`, polling and retry rules from `STATE_MANAGEMENT.md`; do not add ad-hoc intervals in
  components—use TanStack Query options.
- Zustand stores: use selectors to avoid re-renders; keep actions inside store; no async API calls
  in UI store; auth store token not persisted.
- Custom reusable hooks only in `src/hooks` if generic; feature-specific hooks in feature folder.
- Abort/ignore stale responses handled by TanStack Query; for manual async triggers (AI investigation)
  use mutation with cancellation on unmount if appropriate; do not call `setState` after unmount.

## 8. Imports and module hygiene

Order imports: React/third-party, then `@/` absolute, then relative; blank line groups. No unused
imports (ESLint/tsc). No wildcard imports. No circular feature dependencies; if two features need
shared logic, promote generic pieces to `lib`/`components/common` or compose at page/feature public
API. Avoid barrel file cycles (`index.ts` exports components/hooks only, no side effects).

## 9. Accessibility and responsive implementation rules

- Use semantic elements first (`button`, `nav`, `main`, `table`, `label`, headings); ARIA only
  when semantics are insufficient. Every icon-only button has `aria-label`; decorative icons
  `aria-hidden="true"`.
- All inputs wired with `FormField` (label `htmlFor`, hint/error ids, `aria-invalid`). Errors have
  text, not just red border. Status badges include text and icon.
- Dialogs use Radix with `DialogTitle` and `DialogDescription`; never remove focus trap/close
  behavior. Test keyboard flow for every interactive component.
- Tables: use real table elements, `<caption class="sr-only">`, `scope="col"`; row click target is
  a visible link with accessible name; horizontal overflow wrapper focusable with label.
- Charts: provide text summary/table alternative and accessible name; do not rely on colour legend
  alone.
- Mobile-first CSS; verify at 375px, 768px, 1024px, 1280px; no horizontal page scroll except inside
  designated table wrappers; forms stack cleanly; touch targets >=44px on mobile.

## 10. Testing rules

- Add/update tests with each feature change; see [TESTING_STRATEGY.md](TESTING_STRATEGY.md).
- Prefer behavior assertions (`screen.getByRole`, `findByText`) over implementation details/state;
  test user flows and error paths.
- Use MSW handlers for API; do not mock hooks/API modules when MSW can model the HTTP contract.
  Override handlers per test with `server.use` and reset after each test.
- Tests must not depend on network, real Docker, or current time; use fixed dates where needed
  and fake timers sparingly (polling/AI slow hint). No real credentials/tokens in fixtures.
- Before marking a task done: `npm run typecheck`, `npm run lint`, targeted tests and build (when
  relevant) pass; record actual commands/results in the task/PR notes.

## 11. Git, docs and review

- Small, focused commits/PRs per feature slice; commit message style: `feat(frontend): ...`,
  `fix(frontend): ...`, `docs(frontend): ...`, `test(frontend): ...` (match repo's conventional
  style). The project owner's commit footer rule from root `AGENTS.md` applies when committing.
- Do not push/merge without request; keep `.env.local`, tokens and generated artifacts
  (`dist`, `coverage`, `playwright-report`, `test-results`) untracked.
- Update docs when contracts/architecture/decisions change: ADRs in `DECISIONS/`, `API_INTEGRATION`
  for contract changes, `PROJECT_ROADMAP` status for tasks/milestones. Do not tick a roadmap task or
  milestone until acceptance criteria are met and verified; record only measured results.
- Review checklist: role visibility + backend errors, loading/empty/error states, validation and
  server fieldErrors, keyboard/a11y labels/focus, responsive widths, no token/PII in logs/URLs, no
  raw HTML injection, tests updated, docs updated.
- Do not install new dependencies without checking `TECH_STACK.md` and adding/updating an ADR when
  architecture changes.

## 12. Local development workflow (from M3)

```bash
cd frontend
npm ci
cp .env.example .env.local
npm run dev            # Vite on http://localhost:5173; gateway CORS default allows it
# In another terminal, run backend stack/gateway on http://localhost:8080
npm run typecheck
npm run lint
npm run test -- --run
npm run build
```

If port 5173 is busy Vite picks another port; then set `CORS_ALLOWED_ORIGINS` on the gateway to
the actual origin or start Vite with `--port 5173 --strictPort`. Never disable CORS checks in the
browser or add wildcard origins.
