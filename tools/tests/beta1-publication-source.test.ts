import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { createHash, generateKeyPairSync, sign } from "node:crypto";
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { join, resolve } from "node:path";
import test, { type TestContext } from "node:test";

const root = resolve(import.meta.dirname, "../..");
const workflow = (name: string) => readFileSync(resolve(root, `.github/workflows/beta1-${name}.yml`), "utf8");

// A fresh successful main dispatch of beta1-build is the only publication source.
// The exact bundle reopened by the final verifier feeds all three packagers; the
// final closure and four installers are exported from that run without rebuilds.
// Wrong source, cross-run artifacts, and test profiles fail closed. A failed build
// must be dispatched again, not partially rerun. Signed clean-vehicle evidence and
// provisioned publication roots are still required before any release mutation.
// A signed channel only confirms publication if it names the admitted manifest bytes.
test("the active build exports the verified closure and installer inputs for publication", () => {
    const build = workflow("build");
    const publication = workflow("publication");
    const ingestion = workflow("evidence-ingest");
    const verify = build.split("\n  verify-final:\n")[1]?.split("\n  package:\n")[0];
    const matrix = build.split("\n  package:\n")[1]?.split("\n  package-aggregate:\n")[0];
    const aggregate = build.split("\n  package-aggregate:\n")[1];
    assert.ok(verify && matrix && aggregate, "missing active-build verification or packaging handoff jobs");
    assert.match(verify, /artifact-ids:.*needs\.closure\.outputs\.bundle_id/u);
    assert.ok(verify.indexOf("verify_final_closure") < verify.indexOf("name: beta1-final-signed-closure"));
    assert.match(matrix, /artifact-ids:.*needs\.verify-final\.outputs\.bundle_id/u);
    assert.match(matrix, /ci-package\.ts/u);
    assert.match(aggregate, /needs: \[verify-final, package\]/u);
    assert.match(aggregate, /name: beta1-installer-packages/u);
    assert.match(publication, /check_build_run/u);
    assert.doesNotMatch(publication, /\.github\/workflows\/beta1-ci\.yml/u);
    assert.match(ingestion, /check_build_run/u);
    for (const consumer of [verify, publication, ingestion]) {
        assert.match(consumer, /uses: \.\/\.github\/actions\/checkout-release-contract/u);
    }
});

function scratch(t: TestContext): string {
    mkdirSync(join(root, "build"), { recursive: true });
    const directory = mkdtempSync(join(root, "build/publication-source-test-"));
    t.after(() => rmSync(directory, { recursive: true }));
    return directory;
}

function gate(body: string, ...args: string[]) {
    return spawnSync("bash", ["-euo", "pipefail", "-c", `source .github/scripts/beta1-release-artifacts.sh\n${body}`, "gate", ...args], {
        cwd: root,
        encoding: "utf8",
        timeout: 60_000,
    });
}

// Both channel documents are genuinely signed by the same test-only authority.
// A second manifest of the same release and size must still be rejected.
test("the signed beta1 channel must identify the admitted manifest bytes", (t) => {
    const directory = scratch(t);
    const { privateKey, publicKey } = generateKeyPairSync("ed25519");
    const publicFile = join(directory, "product.pub");
    writeFileSync(publicFile, publicKey.export({ format: "der", type: "spki" }).subarray(-32));
    const manifest = readFileSync(join(root, "release/fixtures/voboost/valid/minimal.json"), "utf8");
    const other = manifest.replace('"versionCode":1000001', '"versionCode":1000002');
    assert.notEqual(other, manifest);
    assert.equal(Buffer.byteLength(other), Buffer.byteLength(manifest));
    const run = (body: string, ...args: string[]) => gate(`
release_cli() { cargo run --manifest-path release/Cargo.toml --locked --offline -- "$@"; }
${body}
`, ...args);
    const signedChannel = (label: string, data: string) => {
        const manifestFile = join(directory, `${label}.manifest.json`);
        const channelFile = join(directory, `${label}.channel.json`);
        writeFileSync(manifestFile, data);
        writeFileSync(`${manifestFile}.sig`, sign(null, Buffer.from(data), privateKey));
        const result = run(`
release_cli verify-file "$1" "$2" "$2.sig"
release_cli write-channel "$2" beta https://releases.voboost.ru/1.0.0-beta1/voboost.json "$3"
`, publicFile, manifestFile, channelFile);
        assert.equal(result.status, 0, result.stderr);
        writeFileSync(`${channelFile}.sig`, sign(null, readFileSync(channelFile), privateKey));
        return channelFile;
    };
    const admittedChannel = signedChannel("admitted", manifest);
    const otherChannel = signedChannel("other", other);
    const wrongSizeChannel = join(directory, "wrong-size.channel.json");
    const changedSize = readFileSync(admittedChannel, "utf8").replace(/"manifestSize":\d+/u, `"manifestSize":${Buffer.byteLength(manifest) + 1}`);
    writeFileSync(wrongSizeChannel, changedSize);
    writeFileSync(`${wrongSizeChannel}.sig`, sign(null, Buffer.from(changedSize), privateKey));
    const admittedHash = createHash("sha256").update(manifest).digest("hex");
    const check = (file: string) => run(`
release_cli verify-file "$1" "$2" "$2.sig"
release_cli verify-channel "$2"
check_channel_manifest "$2" "$3" "$4"
`, publicFile, file, admittedHash, `${Buffer.byteLength(manifest)}`);
    const accepted = check(admittedChannel);
    assert.equal(accepted.status, 0, accepted.stderr);
    for (const channel of [otherChannel, wrongSizeChannel]) {
        const rejected = check(channel);
        assert.equal(rejected.status, 1, rejected.stderr);
        assert.match(rejected.stdout, /beta 1\.0\.0-beta1: channel document verified/u);
        assert.match(rejected.stderr, /Channel does not identify the admitted beta1 manifest/u);
    }
});

const commit = "a".repeat(40);
const repository = "voboost/voboost";
const digest = `sha256:${"b".repeat(64)}`;

test("publication rejects a successful wrong workflow, commit or rerun", (t) => {
    const metadata = join(scratch(t), "run.json");
    const run = {
        id: 42, status: "completed", conclusion: "success", event: "workflow_dispatch", head_branch: "main",
        head_repository: { full_name: repository }, head_sha: commit, run_attempt: 1,
        path: ".github/workflows/beta1-build.yml",
    };
    const check = (change: Record<string, unknown> = {}) => {
        writeFileSync(metadata, JSON.stringify({ ...run, ...change }));
        return gate('check_build_run "$@"', metadata, "42", commit, repository);
    };
    const accepted = check();
    assert.equal(accepted.status, 0, accepted.stderr);
    for (const change of [
        { path: ".github/workflows/beta1-ci.yml" }, { path: ".github/workflows/verify.yml" },
        { head_sha: "c".repeat(40) }, { head_branch: "test" }, { run_attempt: 2 }, { conclusion: "failure" },
    ]) {
        const rejected = check(change);
        assert.equal(rejected.status, 1, JSON.stringify(change));
        assert.match(rejected.stderr, /successful fresh beta1-build\.yml dispatch/u);
    }
});

test("closure and installers must come from one run even with matching artifact names and digests", (t) => {
    const directory = scratch(t);
    const closure = join(directory, "closure.json");
    const packages = join(directory, "packages.json");
    writeFileSync(closure, JSON.stringify({ id: 123, name: "beta1-final-signed-closure", expired: false, digest, workflow_run: { id: 42 } }));
    const metadata = { id: 456, name: "beta1-installer-packages", expired: false, digest, workflow_run: { id: 42 } };
    const check = (change: Record<string, unknown> = {}) => {
        writeFileSync(packages, JSON.stringify({ ...metadata, ...change }));
        return gate(`
check_build_artifact "$1" 123 42 beta1-final-signed-closure "$3"
check_build_artifact "$2" 456 42 beta1-installer-packages "$3"
`, closure, packages, digest);
    };
    const accepted = check();
    assert.equal(accepted.status, 0, accepted.stderr);
    for (const change of [{ workflow_run: { id: 43 } }, { name: "beta1-build-macos" }, { digest: digest.slice(7) }, { expired: true }]) {
        const rejected = check(change);
        assert.equal(rejected.status, 1, JSON.stringify(change));
        assert.match(rejected.stderr, /Artifact 456 is not the exact beta1-installer-packages from build run 42/u);
    }
});

test("a machine receipt does not admit test profile bytes", (t) => {
    const directory = scratch(t);
    const receipt = join(directory, "receipt.json");
    const definition = "b".repeat(64);
    const certificate = "c".repeat(64);
    const shape = {
        schemaVersion: 1, kind: "source-build", profile: "machine", sourceMode: "exact-source", agentSet: "release",
        release: "1.0.0-beta1", sources: [{ name: "product", head: commit, clean: true }],
        definitionSha256: definition, androidCertificateSha256: certificate,
    };
    writeFileSync(receipt, JSON.stringify({ ...shape, profile: "emulator" }));
    const rejectedReceipt = gate('check_build_receipt "$@"', receipt, commit, definition, certificate);
    assert.equal(rejectedReceipt.status, 1, rejectedReceipt.stderr);
    assert.match(rejectedReceipt.stderr, /machine\/release build receipt/u);
    writeFileSync(receipt, JSON.stringify(shape));
    writeFileSync(join(directory, "voboost.json"), JSON.stringify({ releaseIdentity: "1.0.0-beta1" }));
    for (const program of ["daemon", "inject", "install", "restore", "uninstall"]) {
        writeFileSync(join(directory, `voboost-${program}`), "\x7fELF\0release bytes\0");
    }
    const check = () => gate(`
check_build_receipt "$1" "$2" "$3" "$4"
# Isolate the profile boundary: stub the already-verified signature, but run the real byte check.
release_cli() {
    if test "$1" = verify-product-closure; then return 0; fi
    cargo run --manifest-path release/Cargo.toml --locked --offline -- "$@"
}
verify_release_closure "$5" "$5/product.pub"
`, receipt, commit, definition, certificate, directory);
    const accepted = check();
    assert.equal(accepted.status, 0, accepted.stderr);
    writeFileSync(join(directory, "voboost-inject"), "\x7fELF\0VOBOOST_E2E_INJECTION_OUTAGE_V1\0");
    const rejected = check();
    assert.equal(rejected.status, 1, rejected.stderr);
    assert.match(rejected.stderr, /test injection-outage capability is forbidden in release bytes/u);
    writeFileSync(join(directory, "voboost-inject"), "\x7fELF\0release bytes\0");
    writeFileSync(join(directory, "voboost-daemon"), "\x7fELF\0VOBOOST_EMULATOR_DAEMON_SELINUX_SKIP_V1\0");
    const rejectedEmulator = check();
    assert.equal(rejectedEmulator.status, 1, rejectedEmulator.stderr);
    assert.match(rejectedEmulator.stderr, /machine closure contains emulator marker/u);
});
