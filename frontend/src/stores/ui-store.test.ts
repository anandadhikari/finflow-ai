import { beforeEach, describe, expect, it } from 'vitest';

import { SIDEBAR_STORAGE_KEY, THEME_STORAGE_KEY, useUiStore } from '@/stores/ui-store';

describe('ui store', () => {
  beforeEach(() => {
    useUiStore.setState({ theme: 'system', sidebarCollapsed: false });
  });

  it('defaults to light/dark system theme and expanded sidebar', () => {
    expect(useUiStore.getState().theme).toBe('system');
    expect(useUiStore.getState().sidebarCollapsed).toBe(false);
  });

  it('persists the selected theme and cycles light -> dark -> system -> light', () => {
    const store = useUiStore.getState();
    store.setTheme('light');
    expect(useUiStore.getState().theme).toBe('light');
    expect(window.localStorage.getItem(THEME_STORAGE_KEY)).toBe('"light"');

    store.cycleTheme();
    expect(useUiStore.getState().theme).toBe('dark');
    expect(window.localStorage.getItem(THEME_STORAGE_KEY)).toBe('"dark"');

    store.cycleTheme();
    expect(useUiStore.getState().theme).toBe('system');
    store.cycleTheme();
    expect(useUiStore.getState().theme).toBe('light');
  });

  it('persists the collapsed sidebar preference', () => {
    useUiStore.getState().toggleSidebar();
    expect(useUiStore.getState().sidebarCollapsed).toBe(true);
    expect(window.localStorage.getItem(SIDEBAR_STORAGE_KEY)).toBe('true');

    useUiStore.getState().setSidebarCollapsed(false);
    expect(useUiStore.getState().sidebarCollapsed).toBe(false);
    expect(window.localStorage.getItem(SIDEBAR_STORAGE_KEY)).toBe('false');
  });
});
