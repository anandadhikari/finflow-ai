import { act, renderHook } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';

import { applyTheme, resolveIsDark, useThemeEffect } from '@/hooks/useTheme';
import { useUiStore } from '@/stores/ui-store';

function mockSystemDark(matches: boolean) {
  const matchMediaMock: (query: string) => MediaQueryList = (query) => ({
    matches,
    media: query,
    onchange: null,
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
    addListener: () => undefined,
    removeListener: () => undefined,
    dispatchEvent: () => false,
  });
  vi.spyOn(window, 'matchMedia').mockImplementation(matchMediaMock);
}

describe('theme helpers', () => {
  it('resolves dark mode from explicit theme or the system preference', () => {
    expect(resolveIsDark('dark', false)).toBe(true);
    expect(resolveIsDark('light', true)).toBe(false);
    expect(resolveIsDark('system', true)).toBe(true);
    expect(resolveIsDark('system', false)).toBe(false);
  });

  it('applies and removes the dark class on the document element', () => {
    mockSystemDark(true);
    applyTheme('system');
    expect(document.documentElement).toHaveClass('dark');
    expect(document.documentElement.style.colorScheme).toBe('dark');

    applyTheme('light');
    expect(document.documentElement).not.toHaveClass('dark');
    expect(document.documentElement.style.colorScheme).toBe('light');
  });

  it('updates the dark class when the store theme changes', () => {
    mockSystemDark(false);
    useUiStore.setState({ theme: 'light' });
    const { unmount } = renderHook(() => useThemeEffect());
    expect(document.documentElement).not.toHaveClass('dark');

    act(() => useUiStore.setState({ theme: 'dark' }));
    expect(document.documentElement).toHaveClass('dark');
    unmount();
  });
});
