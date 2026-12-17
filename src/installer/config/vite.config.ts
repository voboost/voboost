import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';
import path from 'path';
import { installerBrandingPlugin } from './branding-plugin.js';
import { installerMarkdownPlugin } from './markdown-plugin.js';

const host = process.env.TAURI_DEV_HOST;

export default defineConfig({
    plugins: [react(), installerBrandingPlugin(), installerMarkdownPlugin()],

    root: './src',
    publicDir: './public',

    // Explicitly define the envDir so Vite reads .env, .env.local, etc. from here
    envDir: import.meta.dirname,

    // Prevent vite from obscuring rust errors
    clearScreen: false,

    server: {
        port: 5173,
        strictPort: true,
        host: host || false,
        hmr: host
            ? {
                  protocol: 'ws',
                  host,
                  port: 5174,
              }
            : undefined,
        watch: {
            ignored: ['**/src-tauri/**'],
        },
    },

    build: {
        // Output from src to src-tauri
        outDir: '../src-tauri/dist',
        emptyOutDir: true,
        // Tauri ships an evergreen WebView (Chromium on Windows, WKWebView on
        // macOS); ES2022 is parsed natively by both, so esbuild never has to
        // lower modern syntax.
        target: 'es2022',
        // Don't minify for debug builds
        minify: !process.env.TAURI_ENV_DEBUG ? 'esbuild' : false,
        // Produce sourcemaps for debug builds
        sourcemap: !!process.env.TAURI_ENV_DEBUG,
        chunkSizeWarningLimit: 1000,
    },

    envPrefix: ['VITE_', 'TAURI_ENV_'],

    test: {
        // The app build roots at ./src, but the test suite lives at the
        // repository root (tests/), so resolve test paths from there.
        root: path.resolve(import.meta.dirname, '..'),
        environment: 'node',
        globals: true,
        setupFiles: ['./tests/setup.ts'],
        include: ['./tests/**/*.{test,spec}.{js,cjs,ts,mts,cts,jsx,tsx}'],
        exclude: ['**/node_modules/**', '**/.git/**'],
        // Resource tests share staging paths. Do not let another build-tool
        // test replace the tree while it is being verified.
        fileParallelism: false,
        coverage: {
            provider: 'v8',
            reporter: ['text', 'html'],
            exclude: ['node_modules/', './tests/', '**/*.d.ts'],
            thresholds: {
                statements: 85,
                branches: 70,
                functions: 85,
                lines: 85,
            },
        },
    },
});
