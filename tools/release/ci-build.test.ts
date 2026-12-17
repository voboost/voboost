import { createHash, createPrivateKey, createPublicKey } from "node:crypto";
import { spawnSync } from "node:child_process";
import assert from "node:assert/strict";
import { existsSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, rmSync, statSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";
import { decodeSecret, materializeAuthority, ROLES, sourceOutputs, validatePublicRoots } from "./ci-build.ts";

import { productFixture } from "./product-fixture.ts";

test("sources admit only one clean product commit and the first matching dispatch", t => {
    const { root, git } = productFixture(t);
    const commit = git("rev-parse", "HEAD");
    const env = { GITHUB_SHA: commit, GITHUB_WORKFLOW_SHA: commit, GITHUB_REF: "refs/heads/main", GITHUB_RUN_ID: "15",
        GITHUB_RUN_ATTEMPT: "1", GITHUB_EVENT_NAME: "workflow_dispatch", GITHUB_REPOSITORY: "voboost/voboost" };
    const outputs = sourceOutputs(env, root);
    assert.deepEqual(Object.keys(outputs), ["product", "tree", "definition_sha256"]);
    assert.equal(outputs.product, commit);
    assert.equal(outputs.tree, git("rev-parse", "HEAD^{tree}"));
    for (const key of Object.keys(env)) assert.throws(() => sourceOutputs({ ...env, [key]: "foreign" }, root));
    writeFileSync(join(root, "src/app/dirty"), "untracked");
    assert.throws(() => sourceOutputs(env, root), /dirty/);
});
test("private authority import refuses malformed, empty or wrong-size secrets", () => {
    for (const value of [undefined, "", "garbage!", "YQ=="]) assert.throws(() => decodeSecret(value, "seed", 32));
    assert.equal(decodeSecret(Buffer.alloc(32, 7).toString("base64"), "seed", 32).length, 32);
});
test("authority import protects keys and derives only matching public roots", () => {
    mkdirSync("build", { recursive: true });
    const root = mkdtempSync("build/ci-authority-test-");
    try {
        const jks = join(root, "fixture.jks");
        const generated = spawnSync("/usr/bin/keytool", ["-genkeypair", "-alias", "voboost", "-keyalg", "EC", "-groupname", "secp256r1", "-keystore", jks, "-storepass", "changeit", "-keypass", "changeit", "-dname", "CN=CI test fixture", "-validity", "1"]);
        assert.equal(generated.status, 0, "test Android keystore generation failed");
        const exported = spawnSync("/usr/bin/keytool", ["-exportcert", "-keystore", jks, "-storepass", "changeit", "-alias", "voboost"]);
        assert.equal(exported.status, 0);
        const environment: NodeJS.ProcessEnv = { APP_KEYSTORE: readFileSync(jks).toString("base64") };
        for (const [index, role] of ROLES.entries()) environment[`KEY_${role.replaceAll("-", "_").toUpperCase()}`] = Buffer.alloc(32, index + 1).toString("base64");
        const expected = { schemaVersion: 1 as const, roots: {} as Record<(typeof ROLES)[number], string>, androidCertificateSha256: createHash("sha256").update(exported.stdout).digest("hex") };
        for (const [index, role] of ROLES.entries()) expected.roots[role] = (createPublicKey(createPrivateKey({ key: Buffer.concat([Buffer.from("302e020100300506032b657004220420", "hex"), Buffer.alloc(32, index + 1)]), format: "der", type: "pkcs8" })).export({ format: "der", type: "spki" }) as Buffer).subarray(-32).toString("hex");
        assert.deepEqual(validatePublicRoots(expected), expected);
        assert.throws(() => validatePublicRoots({ ...expected, schemaVersion: 2 }));
        const swapped = structuredClone(expected);
        [swapped.roots.product, swapped.roots.restore] = [swapped.roots.restore, swapped.roots.product];
        assert.throws(() => materializeAuthority(join(root, "swapped"), environment, swapped), /public root mismatch/u);
        assert.equal(existsSync(join(root, "swapped")), false);
        assert.throws(() => materializeAuthority(join(root, "wrong-certificate"), environment, { ...expected, androidCertificateSha256: "0".repeat(64) }), /certificate mismatch/u);
        assert.equal(existsSync(join(root, "wrong-certificate")), false);
        const authority = join(root, "authority");
        materializeAuthority(authority, environment, expected);
        assert.equal(statSync(authority).mode & 0o777, 0o700);
        assert.equal(readdirSync(authority).length, 13);
        for (const role of ROLES) {
            assert.equal(statSync(join(authority, `${role}.key`)).mode & 0o777, 0o600);
            assert.equal(readFileSync(join(authority, `${role}.pub`)).length, 32);
            assert.match(readFileSync(join(authority, `${role}.pem`), "utf8"), /BEGIN PUBLIC KEY/u);
        }
        assert.equal(statSync(join(authority, "app.jks")).mode & 0o777, 0o600);
        assert.throws(() => materializeAuthority(authority, environment, expected));
        delete environment.APP_KEYSTORE;
        assert.throws(() => materializeAuthority(join(root, "incomplete"), environment, expected));
        assert.equal(existsSync(join(root, "incomplete")), false);
    } finally { rmSync(root, { recursive: true }); }
});
test("local macOS output keeps source archives in internal build inputs", () => {
    mkdirSync("build/unit-fixtures", { recursive: true });
    const root = mkdtempSync("build/unit-fixtures/local-source-companion-test-");
    try {
        const work = join(root, "work");
        const output = join(root, "output");
        const sourceFiles = ["corresponding-source.tar.gz", "corresponding-source.json", "BUILD-MODIFIED.md"];
        mkdirSync(join(work, "closure"), { recursive: true });
        mkdirSync(join(work, "corresponding-source"));
        writeFileSync(join(work, "closure", "voboost.json"), "manifest fixture");
        const dmg = join(work, "voboost-installer-1.0.0-beta1.dmg");
        writeFileSync(dmg, "immutable DMG fixture");
        for (const file of sourceFiles) writeFileSync(join(work, "corresponding-source", file), `exact ${file} bytes`);
        const copy = (destination: string, image: string) => spawnSync("/bin/bash", [
            "-euo", "pipefail", "-c", 'source release/local-build-paths.sh; exportLocalPayload "$@"',
            "export", work, destination, image,
        ], { encoding: "utf8", env: { PATH: "/usr/bin:/bin" } });
        const result = copy(output, dmg);
        assert.equal(result.status, 0, result.stderr);
        assert.equal(copy(output, dmg).status, 1);
        assert.equal(copy(join(root, "incomplete"), join(work, "missing")).status, 1);
        assert.deepEqual(readdirSync(join(output, "closure")), ["voboost.json"]);
        assert.equal(readFileSync(join(output, "closure", "voboost.json"), "utf8"), "manifest fixture");
        assert.deepEqual(readdirSync(output).sort(), ["closure", "voboost-installer-1.0.0-beta1.dmg"]);
        for (const file of sourceFiles) {
            assert.equal(existsSync(join(output, file)), false);
            assert.equal(readFileSync(join(work, "corresponding-source", file), "utf8"), `exact ${file} bytes`);
        }
        assert.equal(readFileSync(join(output, "voboost-installer-1.0.0-beta1.dmg"), "utf8"), "immutable DMG fixture");
    } finally { rmSync(root, { recursive: true, force: true }); }
});
