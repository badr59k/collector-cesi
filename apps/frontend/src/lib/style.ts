import type { CSSProperties } from "react";

/** Écart entre les enfants d'un .row ou d'un .stack, en pixels. */
export function ecart(px: number): CSSProperties {
  return { "--gap": `${px}px` } as CSSProperties;
}
