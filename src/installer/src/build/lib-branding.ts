import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';

// The three tracked originals under src/installer/branding are the single
// source of every installer logo form. There is exactly one tracked copy of
// each SVG byte sequence: the light UI logo equals the transparent-black
// original, the macOS icon source equals the full logo original, and the dark
// UI logo is derived from the transparent-white original by dropping its one
// trailing LF byte (the published dark form is the original minus that LF).
// No symlink and no second tracked copy is allowed anywhere in the tree.

const ROOT = path.resolve(import.meta.dirname, '..', '..');
export const BRANDING_DIRECTORY = path.join(ROOT, 'branding');

const ORIGINAL_LOGO = path.join(BRANDING_DIRECTORY, 'voboost-logo.svg');
const ORIGINAL_LOGO_TRANSPARENT_BLACK = path.join(
    BRANDING_DIRECTORY,
    'voboost-logo-transparent-black.svg'
);
const ORIGINAL_LOGO_TRANSPARENT_WHITE = path.join(
    BRANDING_DIRECTORY,
    'voboost-logo-transparent-white.svg'
);

// Canonical digests of the single originals and of the derived public forms.
// They keep independently edited copies from reappearing as duplicates and
// pin the derived dark form to the exact bytes the UI serves today.
export const BRANDING_SHA256 = {
    logo: '4dd0a2a5aee6f3df326102cf247d0dc77fe3793a520b644dc71371ff1e3c9920',
    transparentBlack: '39f65fae708f6c18fd094c3fb7fdf4d91d21066bb0e7f530ffd339baf6dde5e5',
    transparentWhite: 'b765de93aa4e14dee10dc29a29d081c393ad09712c6e68cbae029b02a106bd55',
    publicLogo: '39f65fae708f6c18fd094c3fb7fdf4d91d21066bb0e7f530ffd339baf6dde5e5',
    publicLogoDark: '06ffb841cc148bf8c69c073aff3c631b3ff243a4a270f4c5540be6741a3c4840',
} as const;

export interface PublicBrandingAsset {
    urlPath: string;
    bytes: Buffer;
}

function sha256(bytes: Buffer): string {
    return crypto.createHash('sha256').update(bytes).digest('hex');
}

type BrandingDigestKey = keyof typeof BRANDING_SHA256;

function readOriginal(file: string, digestKey: BrandingDigestKey): Buffer {
    const bytes = fs.readFileSync(file);
    if (sha256(bytes) !== BRANDING_SHA256[digestKey]) {
        throw new Error(
            `branding original ${path.basename(file)} no longer matches the canonical installer artwork`
        );
    }
    return bytes;
}

/** Bytes served at /logo.svg: the transparent-black original, unmodified. */
export function publicLogoBytes(): Buffer {
    return readOriginal(ORIGINAL_LOGO_TRANSPARENT_BLACK, 'transparentBlack');
}

/**
 * Bytes served at /logo-dark.svg. The dark form is not a separate original:
 * the transparent-white original ends with exactly one LF (0x0A) that the UI
 * variant historically omitted, so the derived form is the original with
 * that single trailing byte dropped. Nothing else may differ.
 */
export function publicDarkLogoBytes(): Buffer {
    const original = readOriginal(ORIGINAL_LOGO_TRANSPARENT_WHITE, 'transparentWhite');
    if (original.length === 0 || original.at(-1) !== 0x0a) {
        throw new Error('transparent-white branding original lost its trailing LF byte');
    }
    return original.subarray(0, original.length - 1);
}

/** Bytes of the macOS icon source: the full logo original, unmodified. */
export function macosIconSourceBytes(): Buffer {
    return readOriginal(ORIGINAL_LOGO, 'logo');
}

/** The exact asset list the frontend must expose at its public URL paths. */
export function publicBrandingAssets(): PublicBrandingAsset[] {
    const assets: PublicBrandingAsset[] = [
        { urlPath: '/logo.svg', bytes: publicLogoBytes() },
        { urlPath: '/logo-dark.svg', bytes: publicDarkLogoBytes() },
    ];
    for (const asset of assets) {
        const expected =
            asset.urlPath === '/logo.svg'
                ? BRANDING_SHA256.publicLogo
                : BRANDING_SHA256.publicLogoDark;
        if (sha256(asset.bytes) !== expected) {
            throw new Error(
                `derived branding bytes for ${asset.urlPath} diverged from the published form`
            );
        }
    }
    return assets;
}
