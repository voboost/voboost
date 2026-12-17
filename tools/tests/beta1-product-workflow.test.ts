import assert from "node:assert/strict";
import { execFileSync, spawnSync } from "node:child_process";
import {
    chmodSync,
    existsSync,
    mkdirSync,
    mkdtempSync,
    readFileSync,
    readdirSync,
    realpathSync,
    rmSync,
    statSync,
    symlinkSync,
    unlinkSync,
    writeFileSync,
} from "node:fs";
import { tmpdir } from "node:os";
import { join, resolve } from "node:path";
import test from "node:test";
import { parseReleaseDefinition } from "../release/release-identity.ts";
import { buildNativeCapture } from "../release/native-capture.ts";

const root = resolve(import.meta.dirname, "../..");
const definition = readFileSync(join(root, "release/1.0.0-beta1.toml"), "utf8");
const trust = readFileSync(join(root, "release/1.0.0-beta1-trust.json"), "utf8");
const localBuild = readFileSync(join(root, "release/build-local-beta1.sh"), "utf8");
// Local and CI constructors must enforce the same production profile.
const authorityInit = readFileSync(join(root, "release/init-local-test-authority.sh"), "utf8");
const localBuildPaths = readFileSync(join(root, "release/local-build-paths.sh"), "utf8");
const packageInputs = readFileSync(join(root, "release/prepare-package-inputs.sh"), "utf8");

test("the release definition and the authoring input parse as their own schemas", () => {
    assert.equal(parseReleaseDefinition(definition).schema, 1);
    const input = readFileSync(join(root, "release/version.toml"), "utf8");
    assert.equal(parseReleaseDefinition(input, "authoring").schema, 2);
    assert.throws(() => parseReleaseDefinition(input));
});

test("product wire corpus is byte-identical in every component mirror", () => {
    const authority = join(root, "release/fixtures/wire");
    const expected = readdirSync(authority).sort();
    assert.deepEqual(expected, [
        "SHA256SUMS",
        "installed-healthy.json",
        "installed-unknown-no-version.json",
        "operation-install-complete.json",
        "startup-mode-hidden.json",
        "status-interface.json",
        "status-none.json",
        "uninstall-absence.json",
    ]);
    for (const mirror of [
        resolve(root, "src/inject/test/fixtures/wire"),
        resolve(root, "src/installer/src-tauri/tests/fixtures/wire"),
    ]) {
        assert.deepEqual(readdirSync(mirror).sort(), expected);
        for (const name of expected) {
            assert.deepEqual(readFileSync(join(mirror, name)), readFileSync(join(authority, name)), `${mirror}/${name}`);
        }
    }
});

test("wire synchronization updates only the closed corpus and refuses unexpected entries", () => {
    const workspace = mkdtempSync(join(tmpdir(), "voboost-wire-sync-"));
    const product = join(workspace, "product");
    const mirrors = [
        join(product, "src/inject/test/fixtures/wire"),
        join(product, "src/installer/src-tauri/tests/fixtures/wire"),
    ];
    try {
        for (const mirror of mirrors) mkdirSync(mirror, { recursive: true });
        const authority = join(product, "release/fixtures/wire");
        mkdirSync(authority, {recursive:true});
        for (const name of readdirSync(join(root, "release/fixtures/wire"))) writeFileSync(join(authority,name), name);
        const script = join(product, "release/sync-wire-fixtures.sh");
        writeFileSync(script, readFileSync(join(root, "release/sync-wire-fixtures.sh")), {mode:0o700});
        execFileSync(script, [workspace]);
        assert.notEqual(spawnSync(script,[product]).status,0);
        for (const mirror of mirrors) {
            assert.deepEqual(readdirSync(mirror).sort(), readdirSync(authority).sort());
            for (const name of readdirSync(authority)) {
                assert.deepEqual(
                    readFileSync(join(mirror, name)),
                    readFileSync(join(authority, name)),
                );
            }
        }

        const foreign = join(mirrors[0], "foreign.json");
        writeFileSync(foreign, "do not delete\n");
        const rejected = spawnSync(script, [workspace], {
            encoding: "utf8",
        });
        assert.notEqual(rejected.status, 0);
        assert.equal(readFileSync(foreign, "utf8"), "do not delete\n");
    } finally {
        rmSync(workspace, { recursive: true, force: true });
    }
});

test("local beta1 captures build-android and exports only its accepted unsigned files", async () => {
    const workspace = realpathSync(mkdtempSync(join(tmpdir(), "beta1 capture ")));
    const product = join(workspace, "product");
    const inject = join(product, "src/inject");
    mkdirSync(inject, { recursive: true });
    try {
        const token = "ab".repeat(64);
        const registry = join(inject, "registry.rs");
        const target = join(inject, "target");
        const output = join(inject, "unsigned");
        mkdirSync(join(inject, "tools"));
        writeFileSync(join(inject, "Makefile"), [
            "default:\n\t@exit 1",
            "build-android:",
            '\t@test -z "$${VOBOOST_RELEASE_CAPTURE+x}"',
            '\t@printf "%s\\n" "$$NATIVE_REGISTRY" "$$CARGO_TARGET_DIR" "$$RESTORE_PUBLIC_KEY_PEM" > inputs',
            `\t@echo VOBOOST_RELEASE_CAPTURE=${token}`,
            "",
        ].join("\n"));
        writeFileSync(join(inject, "tools/release-units.ts"), `
            import fs from "node:fs";
            const [step, directory, capture] = process.argv.slice(2);
            if (step === "--target") console.log(${JSON.stringify(target)});
            else if (step === "--accepted") console.log(fs.readFileSync("accepted", "utf8"));
            else if (step === "--export" && capture === process.env.VOBOOST_RELEASE_CAPTURE)
                fs.writeFileSync("exported", JSON.stringify([directory, capture]));
            else process.exit(1);
        `);
        writeFileSync(join(inject, "tools/prepare-beta1-unsigned.sh"),
            'set -eu\nmkdir "$1"\nprintf %s "$VOBOOST_RELEASE_CAPTURE" > "$1/adapter"\n', { mode: 0o700 });
        const build = () => buildNativeCapture(inject, inject, registry, inject);
        writeFileSync(join(inject, "accepted"), "cd".repeat(64));
        await assert.rejects(build, /differs from caller handoff/u);
        assert.equal(existsSync(output), false);
        writeFileSync(join(inject, "accepted"), token);
        const publish = await build();
        assert.equal(readFileSync(join(inject, "inputs"), "utf8"),
            `${registry}\n${target}\n${join(inject, "restore.pem")}\n`);
        await publish(output, "sh");
        assert.equal(readFileSync(join(output, "adapter"), "utf8"), token);
        assert.deepEqual(JSON.parse(readFileSync(join(inject, "exported"), "utf8")), [output, token]);

        // Also exercise the real shell caller and CLI in a disposable product.
        // Stub unrelated producers and stop at the first consumer. No signing,
        // real SDK, authority material or product build is involved.
        const script = (path: string, body: string) => writeFileSync(join(product, path),
            `#!/bin/sh\nset -eu\n${body}\n`, { mode: 0o700 });
        const bin = join(product, "bin");
        const keys = join(workspace, "fixture keys");
        for (const dir of ["release", "bin", "tools/release", "src/app/scripts", "src/agents/build/agents-bundle",
            "src/installer/scripts", "sdk/build-tools/34.0.0"]) mkdirSync(join(product, dir), { recursive: true });
        for (const file of ["release/build-local-beta1.sh", "tools/checked-libtest.ts", "tools/release/native-capture.ts",
            "tools/release/process.ts", "tools/release/product-source.ts"]) {
            writeFileSync(join(product, file), readFileSync(join(root, file)));
        }
        writeFileSync(join(product, "release/local-build-paths.sh"), [
            'canonical_new_durable_path() { printf "%s\\n" "$2"; }',
            'validate_local_test_authority() { printf "%s\\n" "$2"; }',
        ].join("\n"));
        writeFileSync(join(inject, "tools/lib.ts"),
            'export const releaseEnvironment = () => ({ home: process.cwd() }); if (import.meta.main) console.log(process.cwd());');
        for (const name of ["installer-version", "release-identity", "local-source-admission"]) {
            writeFileSync(join(product, `tools/release/${name}.ts`), "");
        }
        for (const name of ["bin/keytool", "release/local-beta1-ci.sh", "src/installer/scripts/build-macos-universal-app.sh",
            "sdk/build-tools/34.0.0/apksigner", "sdk/build-tools/34.0.0/aapt2"]) script(name, "exit 0");
        script("bin/git", 'printf "%s\\n" "$2"');
        script("bin/jq", "echo fixture");
        script("bin/cargo", `case "$*" in
          *verify-release-inject-profile*) exit 43;;
          *"--features android-integration verify::tests::pinned_android_tools_extract_identity_from_exact_signed_apk -- --exact")
            echo 'test verify::tests::pinned_android_tools_extract_identity_from_exact_signed_apk ... ok'
            echo 'test result: ok. 1 passed; 0 failed; 0 ignored; 0 measured; 42 filtered out;'
            ;;
        esac`);
        script("src/app/scripts/prepare-beta1-unsigned.sh", ': > "$1"');
        script("src/agents/gradlew", 'touch build/agents-bundle/agents.json build/agents-bundle/agent-common.dex');
        const destination = join(workspace, "test result");
        const unsigned = `${destination}.work/native-unsigned`;
        const shell = spawnSync("bash", [join(product, "release/build-local-beta1.sh"), workspace, keys, destination], {
            cwd: product, encoding: "utf8",
            env: { PATH: `${bin}:${process.env.PATH}`, ANDROID_SDK_ROOT: join(product, "sdk"), VOBOOST_RELEASE_CAPTURE: "stale" },
        });
        assert.equal(shell.status, 43, shell.stderr);
        assert.equal(readFileSync(join(inject, "inputs"), "utf8"),
            `${join(product, "src/agents/build/native/registry.rs")}\n${target}\n${join(keys, "restore.pem")}\n`);
        assert.equal(readFileSync(join(unsigned, "adapter"), "utf8"), token);
        assert.deepEqual(JSON.parse(readFileSync(join(inject, "exported"), "utf8")), [unsigned, token]);
    } finally {
        rmSync(workspace, { recursive: true, force: true });
    }
});

test("durable local beta1 paths reject source temp cache and symlink outputs", () => {
    assert.match(localBuild, /canonical_new_durable_path/u);
    assert.match(localBuild, /work=\$\(canonical_new_durable_path "\$workspace_root" "\$output\.work" work\)/u);
    assert.doesNotMatch(localBuild, /mktemp -d|trap cleanup|rm -r "\$work"/u);
    for (const role of ["agent-catalog", "product", "native-executable", "restore"]) {
        assert.match(localBuild, new RegExp(`for role in [^\\n]*${role}`, "u"));
    }
    assert.match(localBuild, /prepare-beta1-unsigned\.sh/u);
    assert.match(localBuild, /VOBOOST_EMBEDDED_PRODUCT_PUBLIC_KEY_PEM/u);
    assert.doesNotMatch(localBuild, /VOBOOST_RELEASE_(?:CHANNEL|BASE_VERSION|BETA)/u);
    assert.doesNotMatch(localBuild, /NATIVE_MANIFEST|legacy-native-manifest/u);
    assert.match(localBuild, /sign-native-executable/u);
    assert.match(localBuild, /verify-apk-product-root/u);
    assert.match(localBuild, /VOBOOST_EMBEDDED_PRODUCT_PUBLIC_KEY_PEM/u);
    assert.match(localBuild, /verify-embedded-root/u);
    assert.match(localBuild, /verify-file .*agents\.json/u);
    assert.match(localBuild, /verify-restore/u);
    assert.match(localBuild, /verify-product-closure/u);
    assert.match(packageInputs, /verify-product-closure "\$package_closure" "\$roots\/product\.pub"/u);
    assert.doesNotMatch(packageInputs, /verify-manifest "\$closure\/voboost\.json" "\$closure"/u);
    assert.match(localBuild, /offline-package\.ts" build-mac-dmg/u);
    assert.match(localBuild, /scripts\/build-macos-universal-app\.sh/u);
    assert.doesNotMatch(localBuild, /VOBOOST_LOCAL_MACOS_UNIVERSAL_(APP|ADB)/u);
    assert.match(localBuild, /"\$work\/universal-app\/Voboost Installer\.app" "\$work\/closure"/u);
    assert.match(localBuild, /hdiutil verify/u);
    assert.match(localBuild, /local-build-evidence\.json/u);
    assert.match(localBuild, /publicIdentities/u);
    assert.match(localBuild, /privateKeysPersisted:true/u);
    assert.match(localBuild, /validate_local_test_authority/u);
    assert.doesNotMatch(localBuild, /init-local-test-authority\.sh/u);
    assert.match(localBuild, /privateKeysLocation:"explicit-retained-authority"/u);
    assert.match(localBuild, /evidenceAuthority:"not-created-before-vehicle-gate"/u);
    assert.match(localBuild, /runtimeReadiness:"ready-for-local-vehicle-gate"/u);
    assert.match(localBuild, /snapshot-before\.tsv/u);
    assert.match(localBuild, /snapshot-after\.tsv/u);
    assert.match(localBuild, /snapshot-final\.tsv/u);
    assert.match(localBuild, /output-identity\.txt/u);
    assert.match(localBuild, /snapshot-final\.tsv[\s\S]*output-identity\.txt/u);
    assert.match(localBuildPaths, /must remain outside source repository/u);
    assert.match(localBuildPaths, /must remain outside temporary trees/u);
    assert.match(localBuildPaths, /\.cache[\s\S]*Caches/u);
    assert.doesNotMatch(localBuild, /git (commit|push|tag)|gh release|adb /u);

    const directory = mkdtempSync(join(tmpdir(), "voboost-local-build-blocked-"));
    const workspace = resolve(root, "..");
    const sourceOutput = join(root, `local-beta1-output-${process.pid}`);
    const buildOutput = join(workspace, "build", `local-beta1-output-${process.pid}`);
    const cacheOutput = join(workspace, ".cache", `local-beta1-output-${process.pid}`);
    const link = join(directory, `.local-beta1-source-link-${process.pid}`);
    try {
        symlinkSync(root, link);
        // Exercise the same admission function without creating output or keys.
        const durable = join(workspace, `local-beta1-allowed-${process.pid}`, "output");
        const admitted = spawnSync("bash", ["-euc",
            'source "$1"; canonical_new_durable_path "$2" "$3" output',
            "gate", join(root, "release/local-build-paths.sh"), workspace, durable,
        ], { encoding: "utf8" });
        assert.equal(admitted.status, 0, admitted.stderr);
        assert.equal(admitted.stdout.trim(), durable);
        assert.equal(existsSync(durable), false);
        for (const [output, message] of [
            [join(directory, "output"), directory.startsWith(root + "/") ? /outside source repository/u : /outside temporary trees/u],
            [sourceOutput, /outside source repository/u],
            [buildOutput, /outside build\/cache trees/u],
            [cacheOutput, /outside build\/cache trees/u],
            [join(link, "not-yet-created", "output"), /outside source repository/u],
            ["relative-output", /must be an absolute path/u],
        ] as const) {
            const result = spawnSync(join(root, "release/build-local-beta1.sh"), [workspace, join(workspace, "retained-authority"), output], {
                encoding: "utf8",
                // The output gate rejects before any Android toolchain lookup, so no real SDK is reached here.
            env: { ...process.env, ANDROID_SDK_ROOT: "/nonexistent-android-sdk", ANDROID_NDK_HOME: "/nonexistent-android-sdk/ndk" },
            });
            assert.notEqual(result.status, 0);
            assert.match(result.stderr, message);
            assert.equal(existsSync(output), false);
        }
    } finally {
        if (existsSync(link)) unlinkSync(link);
        rmSync(directory, { recursive: true, force: true });
    }
});

test("durable local beta1 authority is private non-overwriting and verifies after reopen", () => {
    const builds = resolve(root, "../local-builds");
    mkdirSync(builds, { recursive: true, mode: 0o700 });
    const directory = mkdtempSync(join(builds, "authority-test-"));
    const authority = join(directory, "authority");
    try {
        execFileSync(join(root, "release/init-local-test-authority.sh"), [authority], { stdio: "pipe" });
        assert.equal(readFileSync(join(authority, "authority-identity.txt"), "utf8"), "schema=1\n");
        assert.equal(statSync(authority).mode & 0o777, 0o700);
        const productKey = readFileSync(join(authority, "product.key"));
        for (const role of ["agent-catalog", "product", "native-executable", "restore"]) {
            assert.equal(readFileSync(join(authority, `${role}.key`)).byteLength, 32);
            assert.equal(statSync(join(authority, `${role}.key`)).mode & 0o777, 0o600);
        }
        assert.equal(statSync(join(authority, "app.jks")).mode & 0o777, 0o600);
        const validate = () => spawnSync("bash", [
            "-euc", 'source "$1"; validate_local_test_authority "$2" "$3"',
            "authority-check", join(root, "release/local-build-paths.sh"), resolve(root, ".."), authority,
        ], { encoding: "utf8" });
        for (const [path, mode, error] of [
            [authority, 0o700, /authority directory must have mode 0700/u],
            [join(authority, "product.key"), 0o600, /private authority file must have mode 0600/u],
            [join(authority, "app.jks"), 0o600, /regular mode-0600 file/u],
        ] as const) {
            chmodSync(path, mode & ~0o200);
            try {
                const rejected = validate();
                assert.notEqual(rejected.status, 0);
                assert.match(rejected.stderr, error);
            } finally {
                chmodSync(path, mode);
            }
        }
        assert.equal(validate().status, 0);
        for (const role of ["release-catalog", "restore", "native-executable"]) {
            const publicRole = role === "release-catalog" ? "product" : role;
            execFileSync("cargo", ["run", "--manifest-path", join(root, "release/Cargo.toml"), "--locked", "--offline", "--", "verify-file", join(authority, `${publicRole}.pub`), join(authority, "fixtures", role), join(authority, "fixtures", `${role}.sig`)], { stdio: "pipe" });
        }
        const second = spawnSync(join(root, "release/init-local-test-authority.sh"), [authority], { encoding: "utf8" });
        assert.notEqual(second.status, 0);
        assert.match(second.stderr, /authority must not exist/u);
        assert.deepEqual(readFileSync(join(authority, "product.key")), productKey);
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
    assert.match(authorityInit, /-validity 365/u);
});

test("beta1 trust roots are source pinned and fail closed until provisioned", () => {
    const value = JSON.parse(trust);
    assert.ok(value.state === "unprovisioned" || value.state === "provisioned");
    assert.equal(value.rotation.mode, "source-reviewed-no-runtime-rotation");
    if (value.state === "unprovisioned") {
        assert.ok(Object.values(value.roots).every((root) => root === null));
    } else {
        for (const root of Object.values(value.roots)) {
            assert.equal(typeof root, "string");
            assert.match(root as string, /^[0-9a-f]{64}$/u);
        }
        const roleRoots = Object.entries(value.roots)
            .filter(([name]) => name !== "androidCertificateSha256")
            .map(([, root]) => root);
        assert.equal(new Set(roleRoots).size, roleRoots.length);
    }
});
