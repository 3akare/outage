// The web tsconfig uses Workers types, not Node types, and @types/node is not an approved dependency.
// e2e-real-data.test.ts runs in Node (Vitest) and only needs these few calls, so they are declared here.
declare module 'node:fs' {
  export function mkdirSync(path: string, options?: { recursive?: boolean }): void;
  export function writeFileSync(path: string, data: string): void;
}
declare module 'node:path' {
  export function dirname(path: string): string;
  export function join(...parts: string[]): string;
}
declare module 'node:url' {
  export function fileURLToPath(url: string): string;
}
interface ImportMeta {
  url: string;
}
