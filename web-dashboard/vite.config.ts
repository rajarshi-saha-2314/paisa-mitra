import { realpathSync } from 'node:fs';
import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

// Windows: a lower-case drive letter in the working directory (c:\ vs C:\) makes Vitest load two copies of itself
// ("failed to find the current suite"). The canonical real path avoids it on every shell.
const root = realpathSync.native(process.cwd());

export default defineConfig({
  root,
  plugins: [react()],
  server: { port: 5173, strictPort: true },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    css: false,
  },
});
