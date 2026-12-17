import { execFileSync, spawnSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { buildMacDmg } from '../src/build/offline-package.ts';
import { offlinePackageFixture } from './offline-package-fixture';

const root = path.resolve(import.meta.dirname, '..');
const metadata = JSON.parse(fs.readFileSync(path.join(root, 'package.json'), 'utf8')) as {
    version: string;
    scripts: Record<string, string>;
};

function fixture(run: (cwd: string) => void) {
    const parent = path.join(root, 'build/tests');
    fs.mkdirSync(parent, { recursive: true });
    const cwd = fs.mkdtempSync(path.join(parent, 'installer-'));
    try {
        run(cwd);
    } finally {
        fs.rmSync(cwd, { recursive: true, force: true });
    }
}

describe('installer entrypoints', () => {
    const read = (file: string) => fs.readFileSync(path.join(root, file), 'utf8');

    it('binds every installer identity surface to the beta1 product release', () => {
        const product = /^release = "([^"]+)"$/mu.exec(read('../../release/version.toml'))?.[1];
        const tauri = JSON.parse(read('src-tauri/tauri.conf.json'));
        const cargo = JSON.parse(
            execFileSync(
                'cargo',
                ['metadata', '--locked', '--offline', '--no-deps', '--format-version=1'],
                {
                    cwd: path.join(root, 'src-tauri'),
                    encoding: 'utf8',
                }
            )
        ) as { packages: { name: string; version: string }[] };
        expect(product).toBe('1.0.0-beta1');
        expect(metadata.version).toBe(product);
        expect(tauri.version).toBe(product);
        expect(cargo.packages.find((pkg) => pkg.name === 'voboost-installer')?.version).toBe(
            product
        );
    });

    it('builds both pinned thin targets and verifies one lipo application with exact roots', () => {
        fixture((cwd) => {
            // Run the real entrypoint in an isolated package with recording toolchain shims.
            const script = metadata.scripts['build:macos-universal-app'];
            const output = path.join(cwd, 'Voboost Installer.app');
            for (const name of [
                script,
                'package.json',
                'src-tauri/Cargo.toml',
                'src-tauri/tauri.conf.json',
            ]) {
                fs.mkdirSync(path.dirname(path.join(cwd, name)), { recursive: true });
                fs.copyFileSync(path.join(root, name), path.join(cwd, name));
            }
            const tool = (name: string, commands: string) => {
                const target = path.join(cwd, name);
                fs.mkdirSync(path.dirname(target), { recursive: true });
                fs.writeFileSync(target, `#!/bin/sh\nset -eu\n${commands}\n`, { mode: 0o755 });
            };
            const env: Record<string, string> = {
                PATH: `${cwd}:/usr/bin:/bin`,
                VOBOOST_PRODUCT_VERSION: metadata.version,
                VOBOOST_OBSERVATION_DIRECTORY: cwd,
                FIXTURE: cwd,
                NODE: process.execPath,
            };
            const roles = ['PRODUCT_MANIFEST', 'RESTORE', 'NATIVE_EXECUTABLE'];
            for (const role of roles)
                for (const kind of ['PUBLIC_KEY_PEM', 'ROLE_FIXTURE_SIGNATURE']) {
                    const key = `VOBOOST_${role}_${kind}`;
                    env[key] = path.join(cwd, key);
                    fs.writeFileSync(env[key], role);
                }
            tool('uname', 'echo Darwin');
            tool(
                'node',
                `case "$1" in
                -e) exec "$NODE" "$@" ;;
                */source-inputs.ts) exit 0 ;;
                */run-build-resources.ts) mkdir -p "$VOBOOST_STAGED_RESOURCES_DIRECTORY"
                    printf 'voboost-adb-resources-v1\\nplatform\\tdarwin\\n' > "$VOBOOST_STAGED_RESOURCES_DIRECTORY/adb-resources-v1.txt" ;;
                *) exit 3 ;;
            esac`
            );
            tool('node_modules/.bin/vite', 'test "$1" = build');
            tool('scripts/bundle-macos-icon.sh', 'test -d "$1/Contents/Resources"');
            tool('plutil', 'printf "%s\\n" "$*" >> "$FIXTURE/plist"');
            tool(
                'rustup',
                `test "$*" = '+1.98.0 target list --installed'
                printf '%s\\n' aarch64-apple-darwin x86_64-apple-darwin`
            );
            tool(
                'cargo',
                `test "$1 $2 $3 $4" = '+1.98.0 build --release --locked'
                test "$7" = --target
                echo "$8" >> "$FIXTURE/targets"
                printf '%s\\n' "$RELEASE_CATALOG_PUBLIC_KEY" "$RESTORE_PUBLIC_KEY" "$NATIVE_EXECUTABLE_PUBLIC_KEY" > "$FIXTURE/$8.keys"
                dir="$CARGO_TARGET_DIR/$8/release"; mkdir -p "$dir"
                cp "$FIXTURE/installer" "$dir/voboost-installer"`
            );
            tool(
                'installer',
                `case "$1" in
                --adb-backend) echo direct ;;
                --verify-embedded-role-roots) shift; printf '%s\\n' "$@" > "$FIXTURE/verified" ;;
                *) exit 3 ;;
            esac`
            );
            tool(
                'lipo',
                `case "$1:$2" in
                -create:*) test -x "$2" && test -x "$3" && test "$4" = -output
                    printf '%s\\n' "$2" "$3" > "$FIXTURE/merged"; cp "$2" "$5" ;;
                -archs:*/aarch64-apple-darwin/*) echo arm64 ;;
                -archs:*/x86_64-apple-darwin/*) echo x86_64 ;;
                -archs:*/Contents/MacOS/*) echo 'x86_64 arm64' ;;
                *) exit 3 ;;
            esac`
            );
            const lines = (name: string) =>
                fs.readFileSync(path.join(cwd, name), 'utf8').trimEnd().split('\n');
            execFileSync('/bin/sh', [script, output], { cwd, env });
            const targets = ['aarch64-apple-darwin', 'x86_64-apple-darwin'];
            expect(lines('targets')).toEqual(targets);
            expect(lines('merged')).toEqual(
                targets.map((t) => `${output}.build/target/${t}/release/voboost-installer`)
            );
            for (const target of targets)
                expect(lines(`${target}.keys`)).toEqual(
                    roles.map((role) => env[`VOBOOST_${role}_PUBLIC_KEY_PEM`])
                );
            expect(lines('verified')).toEqual(
                roles.map((role) => env[`VOBOOST_${role}_ROLE_FIXTURE_SIGNATURE`])
            );
            expect(lines('plist')).toContain(
                `-insert VoboostReleaseIdentity -string ${metadata.version} ${output}.partial/Contents/Info.plist`
            );
            expect(fs.existsSync(path.join(output, 'Contents/MacOS/voboost-installer'))).toBe(true);
        });
    });

    it('stops before image creation when ad-hoc application signing fails', () => {
        fixture((cwd) => {
            const { closure, publicKey, roleFixtureSignatures } = offlinePackageFixture(cwd);
            const application = path.join(cwd, 'input.app');
            const executable = path.join(application, 'Contents/MacOS/voboost-installer');
            fs.mkdirSync(path.dirname(executable), { recursive: true });
            fs.writeFileSync(executable, 'universal', { mode: 0o755 });
            fs.writeFileSync(path.join(application, 'Contents/Info.plist'), '<plist/>');
            const output = path.join(cwd, `voboost-installer-${metadata.version}.dmg`);
            const signing: string[][] = [];
            const refusal = new Error('signer refused');
            expect(() =>
                buildMacDmg({
                    application,
                    closure,
                    manifestPublicKey: publicKey,
                    roleFixtureSignatures,
                    output,
                    runCommand(command, args) {
                        if (command === 'lipo')
                            return { status: 0, stdout: 'arm64 x86_64\n', stderr: '' };
                        if (args.includes('--adb-backend'))
                            return { status: 0, stdout: 'direct\n', stderr: '' };
                        signing.push([command, ...args]);
                        throw refusal;
                    },
                })
            ).toThrow(refusal);
            expect(signing).toEqual([
                [
                    'codesign',
                    '--force',
                    '--options',
                    'runtime',
                    '--sign',
                    '-',
                    expect.stringMatching(/\/Voboost Installer\.app$/u),
                ],
            ]);
            expect(fs.existsSync(output)).toBe(false);
        });
    });

    it('passes the resolved identity input and seven DMG arguments without signing', () => {
        fixture((cwd) => {
            fs.writeFileSync(path.join(cwd, 'node'), '#!/bin/sh\nprintf "%s\\n" "$@"\n', {
                mode: 0o755,
            });
            const args = execFileSync('/bin/sh', ['-c', metadata.scripts['package:macos']], {
                cwd,
                env: { PATH: cwd },
                encoding: 'utf8',
            });
            expect(args.trimEnd().split('\n')).toEqual([
                'src/build/with-product-version.ts',
                '--inputs',
                'build/package-inputs',
                'node',
                'src/build/offline-package.ts',
                'build-mac-dmg',
                'build/universal/Voboost Installer.app',
                'build/package-closure',
                'roots/product.pem',
                'roots/product.fixture.sig',
                'roots/restore.fixture.sig',
                'roots/native-executable.fixture.sig',
                `build/packages/voboost-installer-${metadata.version}.dmg`,
            ]);
            expect(
                fs.statSync(path.join(root, 'scripts/verify-linux-cli.sh')).mode & 0o111
            ).not.toBe(0);
        });
    });

    it('accepts the installed init policy and rejects early startup and incomplete closures', () => {
        fixture((cwd) => {
            const put = (name: string, contents = 'fixture') => {
                const file = path.join(cwd, name);
                fs.mkdirSync(path.dirname(file), { recursive: true });
                fs.writeFileSync(file, contents, { mode: 0o755 });
            };
            const policy = fs.readFileSync(path.join(root, '../inject/config/voboost.rc'), 'utf8');
            const script = fs
                .readFileSync(path.join(root, 'scripts/verify-install.sh'), 'utf8')
                .replaceAll('/data/', './data/')
                .replaceAll('/system/etc/', './system/etc/')
                .replaceAll('/proc/', './proc/');
            const runtime = 'data/voboost/';
            const generation = `${runtime}generations/current-id/`;
            put('proc/42/attr/current', 'u:r:voboost:s0');
            put(`${runtime}voboost-daemon`);
            put(`${runtime}voboost-uninstall`, '#!/bin/sh\ntest "$1" = --check-committed\n');
            put(`${runtime}status.json`, '{"state":"ready","killed":false,"panic":false}');
            put(`${runtime}vehicle.json`, '{}');
            put(`${runtime}generations/current`, 'current-id');
            put(`${generation}agents.json`, '{}');
            put(`${generation}agents.json.sig`, 'x'.repeat(64));
            put(`${generation}agent-fixture.dex`);
            fs.mkdirSync(path.join(cwd, runtime, 'logs'));
            const required = [
                `${generation}agent-common.dex`,
                `${runtime}libimplant-arm64-v8a.so`,
                `${runtime}libimplant-armeabi-v7a.so`,
                `${runtime}voboost.json`,
                `${runtime}voboost.json.sig`,
            ];
            for (const name of required) put(name, 'x'.repeat(64));
            const run = (rc: string, enforcing = 'Enforcing') => {
                put('system/etc/init/voboost.rc', rc.replaceAll('/data/', './data/'));
                const result = spawnSync('/bin/sh', ['-s'], {
                    cwd,
                    env: { PATH: '/usr/bin:/bin', STATE: enforcing },
                    encoding: 'utf8',
                    input: `
getenforce() { echo "$STATE"; }
pidof() { echo 42; }
readlink() { echo ./data/voboost/voboost-daemon; }
ls() {
    case "$2" in
        */voboost-daemon) echo voboost_exec ;;
        */voboost-uninstall) echo voboost_uninstall_exec ;;
        */voboost-selinux) echo u:object_r:system_file:s0 ;;
    esac
}
stat() { case "$3" in */logs) echo 0:0:700:2 ;; *) echo 0:0:755:1 ;; esac; }
pm() { test "$*" = 'path ru.voboost'; }
${script}`,
                });
                expect(result.stderr).toBe('');
                return result;
            };
            const valid = run(policy);
            expect(valid.status, valid.stdout).toBe(0);
            expect(run(policy, 'Permissive').status).toBe(1);
            for (const invalid of [
                policy.replace('on property:voboost.relabel.ready=1', 'on boot'),
                policy.replace('service voboost-daemon ', 'service voboost-daemon /system/bin/sh '),
                policy.replace(
                    '    seclabel u:r:voboost:s0',
                    '    oneshot\n    seclabel u:r:voboost:s0'
                ),
                policy.replace(/disabled\s+seclabel u:r:voboost:s0/u, 'seclabel u:r:voboost:s0'),
                policy.replace(
                    /oneshot\s+seclabel u:r:voboost_uninstall:s0/u,
                    'seclabel u:r:voboost_uninstall:s0'
                ),
            ]) {
                expect(invalid).not.toBe(policy);
                expect(run(invalid).status).toBe(1);
            }
            for (const name of required) {
                put(name, '');
                expect(run(policy).status, name).toBe(1);
                put(name, 'x'.repeat(64));
            }
        });
    });
});
