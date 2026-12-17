# FE-0003 — Tailwind CSS 4 + Radix/shadcn UI system

- **Date:** 2026-12-17
- **Status:** Accepted
- **Scope:** styling, component primitives, design tokens, accessibility

## Context

The console needs a consistent, modern, accessible design with light/dark themes, dense data
screens, dialogs, forms, tables and mobile support. The team wants control over appearance without
maintaining a heavy component library theme, and needs accessible keyboard/focus behavior for
dialogs, menus, selects, tabs and tooltips.

## Decision

Use Tailwind CSS 4 with CSS variable design tokens for light/dark themes, plus shadcn/ui-style
components copied into the repository on top of Radix UI primitives and Lucide icons. Components
live in `src/components/ui` and are owned by the repo. Shared complex components in
`src/components/common` compose these primitives. Statuses use text + icon + tokenized tone, not
colour alone.

## Alternatives considered

- **MUI:** mature and accessible, but large bundle, Material look and theme overrides fight custom
  ops design; adds runtime styling dependencies.
- **Ant Design:** strong enterprise tables/forms, but distinctive look and heavier CSS/vendor
  lock-in; customizing tokens is more constrained.
- **Chakra UI:** good DX, but fewer direct Radix-level controls; chosen stack is more transparent
  and uses fewer runtime layers.
- **Hand-rolled CSS/components only:** more work for accessible dialogs/menus and easier to create
  inconsistency or keyboard defects.

## Consequences

- Positive: accessible primitives, full styling control, token consistency, small runtime surface,
  easy to match design spec and dark mode.
- Negative: copied components are our code to maintain; Tailwind class strings need conventions and
  shared wrappers; Radix requires correct labelling/descriptions; no built-in data grid (solved by
  TanStack Table, FE-0006).
- Note: Tailwind 4 CSS-first tokens align with `styles/tokens.css`; exact shadcn component
  implementations must be reviewed for a11y and not copied blindly.
