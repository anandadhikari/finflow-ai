import { LIMITS } from '@/lib/constants/limits';

function readString(raw: unknown): string | undefined {
  return typeof raw === 'string' && raw.trim() !== '' ? raw.trim() : undefined;
}

function readPositiveNumber(raw: unknown, fallback: number): number {
  const text = readString(raw);
  if (!text) return fallback;
  const value = Number(text);
  return Number.isFinite(value) && value > 0 ? value : fallback;
}

export function normalizeBaseUrl(value: string): string {
  return value.replace(/\/+$/, '');
}

export function isHttpUrl(value: string): boolean {
  try {
    const url = new URL(value);
    return url.protocol === 'http:' || url.protocol === 'https:';
  } catch {
    return false;
  }
}

const rawBaseUrl = readString(import.meta.env.VITE_API_BASE_URL) ?? 'http://localhost:8080';

/** Build-time public configuration. VITE_* values are public in the bundle; never put secrets here. */
export const env = {
  apiBaseUrl: normalizeBaseUrl(rawBaseUrl),
  appVersion: readString(import.meta.env.VITE_APP_VERSION) ?? '0.1.0',
  settlementMaxFileMb: readPositiveNumber(import.meta.env.VITE_SETTLEMENT_MAX_FILE_MB, 5),
  aiMaxFileMb: readPositiveNumber(import.meta.env.VITE_AI_MAX_FILE_MB, 2),
  isDev: Boolean(import.meta.env.DEV),
} as const;

/** Validate the configured API base URL. Returns a list of human-readable problems. */
export function validateEnv(apiBaseUrl: string = env.apiBaseUrl): string[] {
  const problems: string[] = [];
  if (!isHttpUrl(apiBaseUrl)) {
    problems.push('VITE_API_BASE_URL must be an http(s) URL without a trailing slash.');
  }
  return problems;
}

export const envProblems = validateEnv();
if (envProblems.length > 0) {
  console.warn(`Frontend configuration: ${envProblems.join(' ')}`);
}

export { LIMITS };
