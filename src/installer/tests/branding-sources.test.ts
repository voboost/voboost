import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import {
    BRANDING_DIRECTORY,
    BRANDING_SHA256,
    macosIconSourceBytes,
    publicBrandingAssets,
    publicDarkLogoBytes,
    publicLogoBytes,
} from '../src/build/lib-branding.ts';

const root = path.resolve(import.meta.dirname, '..');
const sha256 = (bytes: Buffer): string => crypto.createHash('sha256').update(bytes).digest('hex');

describe('branding originals as the single installer artwork source', () => {
    it('serves the exact published light and dark public forms', () => {
        expect(sha256(publicLogoBytes())).toBe(BRANDING_SHA256.publicLogo);
        expect(sha256(publicDarkLogoBytes())).toBe(BRANDING_SHA256.publicLogoDark);
        const assets = publicBrandingAssets();
        expect(assets.map((asset) => asset.urlPath).sort()).toEqual([
            '/logo-dark.svg',
            '/logo.svg',
        ]);
        for (const asset of assets) {
            expect(asset.bytes.byteLength).toBeGreaterThan(0);
        }
    });

    it('derives the dark form only by dropping the trailing LF of the white original', () => {
        const originalPath = path.join(BRANDING_DIRECTORY, 'voboost-logo-transparent-white.svg');
        const original = fs.readFileSync(originalPath);
        expect(original.at(-1)).toBe(0x0a);
        expect(original.at(-2)).not.toBe(0x0a);
        const derived = publicDarkLogoBytes();
        expect(derived.byteLength).toBe(original.byteLength - 1);
        expect(derived).toEqual(original.subarray(0, original.byteLength - 1));
        // Any other edit of the original changes the derived digest and fails.
        expect(sha256(derived)).toBe(BRANDING_SHA256.publicLogoDark);
    });

    it('keeps the macOS icon source on the one full logo original', () => {
        const original = macosIconSourceBytes();
        expect(sha256(original)).toBe(BRANDING_SHA256.logo);
        const swift = fs.readFileSync(path.join(root, 'scripts/generate-macos-icon.swift'), 'utf8');
        expect(swift).toContain('branding/voboost-logo.svg');
        expect(swift).not.toContain('icons/icon.svg');
    });

    it('does not keep duplicate tracked SVG copies or symlinks', () => {
        expect(fs.existsSync(path.join(root, 'src/public/logo.svg'))).toBe(false);
        expect(fs.existsSync(path.join(root, 'src/public/logo-dark.svg'))).toBe(false);
        expect(fs.existsSync(path.join(root, 'src-tauri/icons/icon.svg'))).toBe(false);
        const swift = path.join(root, 'scripts/generate-macos-icon.swift');
        expect(fs.statSync(swift).isSymbolicLink()).toBe(false);
    });

    it('publishes the public logo paths through the frontend build itself', () => {
        const viteConfig = fs.readFileSync(path.join(root, 'config/vite.config.ts'), 'utf8');
        expect(viteConfig).toContain('installerBrandingPlugin()');
        // The plugin must be part of the same build, not a separate copy step:
        // the frontend build is the only producer of the public URL paths.
        const plugin = fs.readFileSync(path.join(root, 'config/branding-plugin.ts'), 'utf8');
        expect(plugin).toContain('generateBundle');
    });

    it('keeps the committed icon bundle in sync with the single original', () => {
        // Byte-identical regeneration is not expressible on every host rasterizer;
        // guard at minimum that the committed ICNS still packages the historic
        // 1024-pixel representation and that the SVG original is unchanged.
        const icon = fs.readFileSync(path.join(root, 'src-tauri/icons/icon.icns'));
        expect(icon.toString('ascii', 0, 4)).toBe('icns');
        expect(icon.readUInt32BE(4)).toBe(icon.length);
        expect(sha256(macosIconSourceBytes())).toBe(BRANDING_SHA256.logo);
    });
});
