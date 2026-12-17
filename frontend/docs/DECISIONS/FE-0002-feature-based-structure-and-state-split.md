# FE-0002 — Feature-based structure and server/client state split

- **Date:** 2026-12-17
- **Status:** Accepted
- **Scope:** source organization, state ownership, module boundaries

## Context

The backend has distinct domains (transactions, payments, reconciliation, notifications, AI, admin
operations) with different screens, DTOs and workflows. The frontend must stay maintainable as
features grow, avoid duplicated API/caching logic, and must never store financial state as a
client-owned truth. Filtering/pagination should be shareable through URLs.

## Decision

1. Organize by feature: `src/features/<feature>/` owns `api`, `hooks`, `schemas`, `types`,
   `components`, exported through `index.ts`. Route pages under `src/pages/` are thin compositions.
   Shared generic components live in `components/ui` and `components/common`; shared transport,
   auth, config and utilities live in `src/lib/`.
2. Use **TanStack Query 5** for all server state (caching, deduplication, invalidation, polling) and
   **Zustand 5** only for tiny client/global state (auth session, theme, sidebar). Forms use React
   Hook Form; filters/pagination live in URL query parameters.
3. Do not use optimistic updates for financial or admin state; mutate through API then update/
   invalidate cache from the server response.
4. Feature public surfaces only: cross-feature use goes through `features/<name>/index.ts` or
   composition at page level.

## Alternatives considered

- **Type-based folders** (`components/`, `hooks/`, `api/` flat): simple early, but features become
  tangled and cross-domain coupling grows.
- **Redux Toolkit (+ RTK Query):** heavier boilerplate for the same server-state needs; no complex
  client state warrants it.
- **SWR or manual `useEffect` fetching:** less mutation/polling/invalidation power than TanStack
  Query; manual effects cause duplication and race bugs.
- **Copying API data into global stores:** risks stale financial state and duplicated cache.

## Consequences

- Positive: clear ownership, easier code splitting, testable API/hook layers, URL-shareable views,
  one cache policy.
- Negative: mandatory discipline on query keys/invalidation and feature public exports; query key
  duplication must be prevented by factories.
- Rules: never mutate cache to invent financial state; never retry writes automatically; clear
  query cache on logout/user change.
