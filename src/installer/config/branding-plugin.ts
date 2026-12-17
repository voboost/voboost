import type { Plugin } from 'vite';
import { publicBrandingAssets } from '../src/build/lib-branding.ts';

// The installer exposes the branding originals at the historical public URL
// paths /logo.svg and /logo-dark.svg without keeping duplicate tracked copies
// in the Vite public directory and without relying on symlinks. In the dev
// server the two URL paths are served directly from the single originals; in
// the frontend build the same derived bytes are emitted into the output
// directory, so the packaged app resources do not change.
export function installerBrandingPlugin(): Plugin {
    const contentTypes = new Map([
        ['/logo.svg', 'image/svg+xml'],
        ['/logo-dark.svg', 'image/svg+xml'],
    ]);
    const bytesFor = (urlPath: string): Buffer | undefined =>
        publicBrandingAssets().find((asset) => asset.urlPath === urlPath)?.bytes;

    return {
        name: 'voboost-installer-branding',
        configureServer(server) {
            server.middlewares.use((request, response, next) => {
                const contentType = contentTypes.get(request.url ?? '');
                const bytes = contentType ? bytesFor(request.url ?? '') : undefined;
                if (!contentType || bytes === undefined) {
                    next();
                    return;
                }
                response.writeHead(200, {
                    'content-type': contentType,
                    'content-length': String(bytes.byteLength),
                });
                response.end(bytes);
            });
        },
        generateBundle() {
            for (const asset of publicBrandingAssets()) {
                this.emitFile({
                    type: 'asset',
                    fileName: asset.urlPath.replace(/^\//u, ''),
                    source: asset.bytes,
                });
            }
        },
    };
}
