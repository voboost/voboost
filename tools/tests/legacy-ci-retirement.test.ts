import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { join, resolve } from "node:path";
import test, { type TestContext } from "node:test";

const root = resolve(import.meta.dirname, "../..");

function scratch(t: TestContext): string {
    mkdirSync(join(root, "build/unit-fixtures"), { recursive: true });
    const directory = mkdtempSync(join(root, "build/unit-fixtures/publication-source-test-"));
    t.after(() => rmSync(directory, { recursive: true }));
    return directory;
}

const commit = "a".repeat(40);
const repository = "voboost/voboost";

// Local publication admission only. The retired dispatch itself requires GitHub.
test("publication rejects a successful wrong workflow, commit or rerun", (t) => {
    const metadata = join(scratch(t), "run.json");
    const run = {
        id: 42, status: "completed", conclusion: "success", event: "workflow_dispatch", head_branch: "main",
        head_repository: { full_name: repository }, head_sha: commit, run_attempt: 1,
        path: ".github/workflows/beta1-build.yml",
    };
    const check = (change: Record<string, unknown> = {}) => {
        writeFileSync(metadata, JSON.stringify({ ...run, ...change }));
        return spawnSync("/bin/bash", ["-euo", "pipefail", "-c",
            'source .github/scripts/beta1-release-artifacts.sh; check_build_run "$@"',
            "gate", metadata, "42", commit, repository,
        ], { cwd: root, encoding: "utf8", env: { PATH: process.env.PATH } });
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
