import { useEffect } from 'react';

import { useUiStore, type Theme } from '@/stores/ui-store';

const DARK_MEDIA_QUERY = '(prefers-color-scheme: dark)';

export function resolveIsDark(theme: Theme, systemPrefersDark: boolean): boolean {
  return theme === 'dark' || (theme === 'system' && systemPrefersDark);
}

export function applyTheme(theme: Theme): void {
  const systemPrefersDark = window.matchMedia(DARK_MEDIA_QUERY).matches;
  const isDark = resolveIsDark(theme, systemPrefersDark);
  document.documentElement.classList.toggle('dark', isDark);
  document.documentElement.style.colorScheme = isDark ? 'dark' : 'light';
}

/** Apply the saved theme before React renders, so the first paint uses the right theme. */
export function applyStoredTheme(): void {
  applyTheme(useUiStore.getState().theme);
}

/** Keep the `.dark` class in sync with the store and the OS preference. */
export function useThemeEffect(): void {
  const theme = useUiStore((state) => state.theme);

  useEffect(() => {
    const media = window.matchMedia(DARK_MEDIA_QUERY);
    const sync = () => applyTheme(theme);
    sync();
    media.addEventListener('change', sync);
    return () => media.removeEventListener('change', sync);
  }, [theme]);
}
