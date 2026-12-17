import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import test from "node:test";
import { complete } from "../checked-libtest.ts";

test("Node filters require distinct passing cases, not successful file records", t => {
    const root = mkdtempSync(join(tmpdir(), "node selection "));
    t.after(() => rmSync(root, { recursive: true, force: true }));
    const file = join(root, "one.test.mjs");
    writeFileSync(file, `import test from "node:test";
        test("red", () => {}); test("red+blue", () => {});
        test.skip("skipped", () => {}); test.todo("pending");`);
    const env = { ...process.env };
    delete env.NODE_TEST_CONTEXT;
    const run = (...filters: string[]) => spawnSync(process.execPath, ["tools/test-tools.ts", file,
        ...filters.map(value => `--test-name-pattern=${value}`)], { env, encoding: "utf8" });
    for (const filters of [[], ["^red$"], ["^red$", "red\\+blue"]]) {
        const result = run(...filters);
        assert.equal(result.status, 0, result.stderr);
    }
    for (const filters of [["absent"], ["one.test.mjs"], ["red"], ["skipped"], ["pending"], ["blue", "blue"], ["blue", "missing"]]) {
        const result = run(...filters);
        assert.notEqual(result.status, 0, filters.join(", "));
        assert.match(result.stderr, /Node test selection differs/);
    }
});

test("libtest requires the requested IDs, successful rows and one consistent terminal summary", () => {
    const output = "test a ... ok\ntest b ... ok\ntest result: ok. 2 passed; 0 failed; 0 ignored; 0 measured; 42 filtered out;";
    assert.ok(complete(output, ["a", "b"]));
    for (const ids of [[], ["a", "a"], ["b"], ["a", "c"]]) assert.equal(complete(output, ids), false);
    for (const invalid of ["", output.replace("test b ... ok\n", ""), output.replace("b ... ok", "b ... ignored"),
        output.replace("test b", "test a"), output.replace("2 passed", "0 passed"), `${output}\n${output}`]) {
        assert.equal(complete(invalid, ["a", "b"]), false);
    }
});
