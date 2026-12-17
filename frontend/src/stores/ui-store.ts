import { create } from 'zustand';

export type Theme = 'light' | 'dark' | 'system';

export const THEME_STORAGE_KEY = 'finflow:ui:theme';
export const SIDEBAR_STORAGE_KEY = 'finflow:ui:sidebar';
export const THEME_ORDER: readonly Theme[] = ['light', 'dark', 'system'];

function readTheme(): Theme {
  try {
    const raw = window.localStorage.getItem(THEME_STORAGE_KEY);
    if (!raw) return 'system';
    const value: unknown = JSON.parse(raw);
    return value === 'light' || value === 'dark' || value === 'system' ? value : 'system';
  } catch {
    return 'system';
  }
}

function readSidebarCollapsed(): boolean {
  try {
    return window.localStorage.getItem(SIDEBAR_STORAGE_KEY) === 'true';
  } catch {
    return false;
  }
}

function writeStorage(key: string, value: string): void {
  try {
    window.localStorage.setItem(key, value);
  } catch {
    // Storage can be unavailable (private mode or quota). The in-memory preference still works.
  }
}

interface UiState {
  theme: Theme;
  sidebarCollapsed: boolean;
  setTheme: (theme: Theme) => void;
  cycleTheme: () => void;
  setSidebarCollapsed: (collapsed: boolean) => void;
  toggleSidebar: () => void;
}

export const useUiStore = create<UiState>((set, get) => ({
  theme: readTheme(),
  sidebarCollapsed: readSidebarCollapsed(),
  setTheme: (theme) => {
    writeStorage(THEME_STORAGE_KEY, JSON.stringify(theme));
    set({ theme });
  },
  cycleTheme: () => {
    const currentIndex = THEME_ORDER.indexOf(get().theme);
    const next = THEME_ORDER[(currentIndex + 1) % THEME_ORDER.length] ?? 'system';
    get().setTheme(next);
  },
  setSidebarCollapsed: (collapsed) => {
    writeStorage(SIDEBAR_STORAGE_KEY, String(collapsed));
    set({ sidebarCollapsed: collapsed });
  },
  toggleSidebar: () => {
    get().setSidebarCollapsed(!get().sidebarCollapsed);
  },
}));
