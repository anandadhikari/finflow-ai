/// <reference types="vite/client" />

interface ImportMetaEnv {
  readonly VITE_API_BASE_URL?: string;
  readonly VITE_APP_VERSION?: string;
  readonly VITE_SETTLEMENT_MAX_FILE_MB?: string;
  readonly VITE_AI_MAX_FILE_MB?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
