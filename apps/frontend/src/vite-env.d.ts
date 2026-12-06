/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** URL de base de l'API Collector, par exemple http://localhost:18080. */
  readonly VITE_API_URL?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
