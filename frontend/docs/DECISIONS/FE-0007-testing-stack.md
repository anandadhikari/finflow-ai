# FE-0007 — Testing stack and quality gates

- **Date:** 2026-12-17
- **Status:** Accepted
- **Scope:** unit, component, integration, E2E, accessibility testing and CI checks

## Context

The backend has strong Testcontainers/failure-path tests and this frontend must meet a similar
quality bar without a real backend for every PR. Many UI behaviors are contract-sensitive:
pagination envelope shape (`items/page/size/...`), error body/fieldErrors, `409` conflicts, `429`
Retry-After, `401` refresh single-flight, role rules and AI degraded responses. Tests must be fast,
deterministic and catch contract drift early.

## Decision

- **Vitest + jsdom + React Testing Library + user-event** for unit and component tests; queries by
  role/label/text, behavior-focused. **MSW 2** mocks HTTP at the network boundary using hand-written
  handlers that copy the exact backend contracts and fixtures; `onUnhandledRequest: 'error'` to catch
  missing contract coverage.
- **Playwright** for E2E priority journeys in real browser; default suite mocks or uses a
  deterministic API where needed; `@live` tagged smoke suite runs manually/nightly against local
  backend accounts from env (never committed credentials).
- **axe-core** (`@axe-core/playwright` and/or vitest-axe) for automated accessibility checks on
  main routes/states; manual keyboard/screen-reader/zoom checks in M7.
- **TypeScript strict + ESLint 9 (typescript-eslint, react-hooks, jsx-a11y) + Prettier 3** as
  static gates. Coverage targets: >=70% overall statements/lines, >=85% on `src/lib` and feature
  schemas (configured in Vitest; adjusted only with documented reason, never weakened to hide gaps).
- CI gate sequence: `npm ci`, `typecheck`, `lint`, `test --run --coverage`, `build`, plus Playwright
  smoke where runner supports it. Live E2E stays optional/manual until a CI backend exists.
- Before claiming any check passed, run it and record actual observed results; do not invent
  coverage or pass counts. Fixtures contain no real secrets/PII/tokens.

## Alternatives considered

- **Jest:** workable, but more ESM/TypeScript/Vite config overhead; Vitest integrates with the Vite
  config.
- **Cypress:** good E2E, but Playwright offers better multi-browser/trace/axe ecosystem and is the
  current default choice.
- **Mocking hooks/API modules:** faster in isolation but misses request/response contract issues
  (headers, status codes, pagination shapes); MSW catches these.
- **Storybook as a requirement:** not needed for MVP; optional component catalogue later if useful.

## Consequences

- Positive: fast deterministic tests, contract-level mocks, real-browser confidence for key flows,
  measurable coverage gates, accessibility automation.
- Negative: MSW handlers/fixtures must be maintained with backend contracts; E2E live tests need
  local backend environment; test setup (jsdom, MSW, providers) is upfront work in M3. Flaky tests
  are fixed/quarantined, not hidden with retries.
