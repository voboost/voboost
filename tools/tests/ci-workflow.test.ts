import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { copyFileSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";

const workflow = readFileSync(".github/workflows/verify.yml", "utf8");
const packageJson = JSON.parse(readFileSync("tools/package.json", "utf8"));

function literal(value: string): RegExp {
    return new RegExp(value.replaceAll(/[\\^$.*+?()[\]{}|]/g, "\\$&"), "u");
}

test("ordinary CI verifies the product and its independently owned components", () => {
    for (const required of [
        "cargo +1.98.0 fmt --manifest-path release/Cargo.toml -- --check",
        "cargo +1.98.0 clippy --manifest-path release/Cargo.toml --locked --all-targets -- -D warnings",
        "cargo +1.98.0 test --manifest-path release/Cargo.toml --locked",
        "verify::tests::pinned_android_tools_extract_identity_from_exact_signed_apk",
        "npm --prefix tools run check",
    ]) {
        assert.match(workflow, literal(required));
    }
    for (const forbidden of [
        ":app:",
        ":agents:",
        ":stubs:",
        "dev:apk",
        "channel-apk",
        "upload-artifact",
        "dev-vithar",
    ]) {
        assert.doesNotMatch(workflow, literal(forbidden));
    }
});

test("inject CI provisions both locked graphs before the offline ELF audit", () => {
    const inject = workflow.split("\n  inject:\n")[1].split("\n  installer:\n")[0];
    const provision = inject.indexOf("run: make init");
    const build = inject.indexOf("run: npm run dev:android");
    const fetch = inject.indexOf("cargo fetch --locked --target aarch64-linux-android --target x86_64-unknown-linux-gnu");
    assert.ok(provision >= 0 && provision < fetch && fetch < build);
});

test("installer CI fetches locked Rust inputs before offline frontend tests on a cold cache", () => {
    const installer = workflow.split("\n  installer:\n")[1].split("\n  app:\n")[0];
    const fetch = installer.indexOf("cargo fetch --locked --manifest-path src-tauri/Cargo.toml");
    const tests = installer.indexOf("npm test -- --run");
    assert.ok(fetch >= 0 && fetch < tests, "offline Cargo metadata must not depend on a cache hit");
});

test("ordinary CI executes the complete product tool suite", t => {
    const root = mkdtempSync(join(tmpdir(), "product checks "));
    t.after(() => rmSync(root, { recursive: true, force: true }));
    const tools = join(root, "tools");
    mkdirSync(join(tools, "nested", "other"), { recursive: true });
    mkdirSync(join(tools, "node_modules", "foreign"), { recursive: true });
    writeFileSync(join(tools, "node_modules", "foreign", "foreign.test.ts"), 'throw new Error("dependency test")');
    for (const name of ["package.json", "test-tools.ts"]) copyFileSync(join("tools", name), join(tools, name));
    writeFileSync(join(tools, "check-target-docs.ts"), 'console.log("docs checked")');
    for (const name of ["first", "nested/other/second"]) {
        writeFileSync(join(tools, name + ".test.ts"), `import test from "node:test"; test("case ${name}", () => {});`);
    }
    const env = { ...process.env };
    delete env.NODE_TEST_CONTEXT;
    const run = (...args: string[]) => spawnSync("npm", ["--prefix", "tools", "run", "check", "--", ...args],
        { cwd: root, encoding: "utf8", env });
    const full = run();
    assert.equal(full.status, 0, full.stderr);
    assert.match(full.stdout, /docs checked[\s\S]*case first[\s\S]*case nested\/other\/second/);
    for (const pattern of ["missing", "case"]) {
        const rejected = run(`--test-name-pattern=${pattern}`);
        assert.notEqual(rejected.status, 0);
        assert.match(rejected.stderr, /Node test selection differs/);
    }
    assert.match(workflow, /^\s*run: npm --prefix tools run check\s*$/mu);
    assert.doesNotMatch(
        packageJson.scripts.check,
        /(?:^|\s)(?:app|agents|reflect|ui|ui-res|stubs|docs)(?:\/|\s)/u,
    );
    assert.doesNotMatch(workflow, /node --test tools\/tests\/(?!\*\.test\.ts)[^\s]+\.test\.ts/u);
});

test("shared resource parser uses the verified in-product contract without checkout aliases", () => {
    const manifest = readFileSync("release/Cargo.toml", "utf8");
    assert.match(manifest, literal('voboost-contract-core = { path = "../src/inject/common/contracts" }'));
    assert.doesNotMatch(workflow, /\.ci-(?:inject|installer|app)-contract|ln -s|pull_request_target|contents: write|voboost\/voboost-(?:app|agents|installer|inject|logo|codestyle)\b/u);
    assert.match(workflow, /contents: read/u);
    assert.match(workflow, /persist-credentials: false/u);
    assert.match(workflow, /src\/inject\/daemon\/Cargo.toml/u);
    const registry = workflow.indexOf("generateNativeRegistry");
    const build = workflow.indexOf("npm run dev:android");
    assert.ok(registry > 0 && build > registry, "release registry must precede Android build");
    for (const guard of ["-PvoboostAgentSet=release", "VOBOOST_NATIVE_REGISTRY", "GITHUB_ENV"]) assert.ok(workflow.slice(registry,build).includes(guard));
});
