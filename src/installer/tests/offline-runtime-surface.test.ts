import { execFileSync } from 'node:child_process';
import { readFileSync, readdirSync } from 'node:fs';
import { build } from 'vite';
import { describe, expect, it } from 'vitest';

interface ResolvedPackage {
    id: string;
    features: string[];
    deps: { pkg: string }[];
}

interface Graph {
    packages: { id: string; name: string }[];
    resolve: { root: string; nodes: ResolvedPackage[] };
}

// Resolve features for this host, without compiling crates or running build scripts.
function graph(features: string[]): Graph {
    const host = execFileSync('rustc', ['-vV'], { encoding: 'utf8' })
        .split('\n')
        .find((line) => line.startsWith('host: '))
        ?.slice(6);
    if (!host) throw new Error('Cannot determine the Rust host');
    return JSON.parse(
        execFileSync(
            'cargo',
            [
                'metadata',
                '--format-version=1',
                '--locked',
                '--offline',
                '--filter-platform',
                host,
                ...features,
            ],
            { cwd: 'src-tauri', encoding: 'utf8', maxBuffer: 32 * 1024 * 1024 }
        )
    ) as Graph;
}

function resolved(features: string[]) {
    const { packages, resolve } = graph(features);
    const names = new Map(packages.map(({ id, name }) => [id, name]));
    const root = resolve.nodes.find(({ id }) => id === resolve.root);
    if (!root || names.get(root.id) !== 'voboost-installer') throw new Error('No installer root');
    return {
        direct: root.deps.map(({ pkg }) => names.get(pkg)),
        all: resolve.nodes.map(({ id }) => names.get(id)),
        tauri: resolve.nodes.filter(({ id }) => names.get(id) === 'tauri'),
    };
}

describe('offline installer runtime surface', () => {
    // Grants describe the GUI boundary, not physical absence of old modules or
    // offline operation of a packaged build. The Rust archive_has_exact_safe_names
    // test exercises the system tar/XZ writer and reads back its actual output.
    it('grants the GUI log export but no catalog, local import or product download', () => {
        const directory = new URL('../src-tauri/capabilities/', import.meta.url);
        const scopes = readdirSync(directory)
            .filter((name) => name.endsWith('.json'))
            .map(
                (name) =>
                    JSON.parse(readFileSync(new URL(name, directory), 'utf8')) as {
                        windows: string[];
                        permissions: (string | { identifier: string })[];
                    }
            );
        const appPermissions = scopes.flatMap(({ permissions }) =>
            permissions
                .map((grant) => (typeof grant === 'string' ? grant : grant.identifier))
                .filter((name) => !name.includes(':'))
        );
        expect(scopes.flatMap(({ windows }) => windows).sort()).toEqual(['licenses', 'main']);
        expect(
            appPermissions.filter((name) => /catalog|release|import|download/.test(name))
        ).toEqual(['allow-download-logs']);
        expect(appPermissions).toContain('allow-run-device-install');
        expect(appPermissions).not.toContain('default');
    });

    it('ships the offline wizard without release selection or download modules', async () => {
        // Inspect the modules in all emitted chunks, including lazy screens. This
        // measures what ships, not unreferenced files or erased type definitions.
        const modules = new Set<string>();
        await build({
            configFile: 'config/vite.config.ts',
            logLevel: 'error',
            build: { write: false },
            plugins: [
                {
                    name: 'inspect-offline-wizard',
                    generateBundle(_, bundle) {
                        for (const chunk of Object.values(bundle)) {
                            if (chunk.type !== 'chunk') continue;
                            for (const id of chunk.moduleIds) modules.add(id.replaceAll('\\', '/'));
                        }
                    },
                },
            ],
        });
        const shipped = [...modules];
        for (const screen of ['Welcome', 'Connection', 'Install', 'Complete']) {
            expect(shipped.some((id) => id.endsWith(`/${screen}Screen.tsx`))).toBe(true);
        }
        expect(
            shipped.filter((id) =>
                /\/(DownloadScreen|ReleaseCard|ReleaseSelector|services\/(download|release|catalog)(Service)?)(\/|\.)/iu.test(
                    id
                )
            )
        ).toEqual([]);
    }, 60000);

    it.each([false, true])('resolves production dependencies for CLI=%s', (cli) => {
        const graph = resolved(cli ? ['--no-default-features', '--features=cli'] : []);
        expect(graph.direct).toContain('voboost-contract-core');
        for (const name of ['reqwest', 'futures-util', 'zip', 'tar', 'flate2']) {
            expect(graph.direct).not.toContain(name);
        }
        for (const name of ['tauri-plugin-cli', 'tauri-plugin-wdio-webdriver']) {
            expect(graph.all).not.toContain(name);
        }
        expect(graph.tauri).toHaveLength(cli ? 0 : 1);
        if (cli) {
            expect(graph.all).not.toContain('tauri-build');
        } else {
            expect(graph.direct).toContain('tauri-build');
            expect(graph.tauri[0].features).toContain('wry');
            for (const feature of ['dynamic-acl', 'devtools', 'compression']) {
                expect(graph.tauri[0].features).not.toContain(feature);
            }
        }
    });
});
