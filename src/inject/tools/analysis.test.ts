import assert from "node:assert/strict";
import test from "node:test";
import { runAnalysis } from "./lib.ts";

const analyze = (script: string) => runAnalysis(process.execPath, ["-e", script], "sample.cpp");

test("a completed analysis returns diagnostics from both channels", () => {
    assert.equal(analyze('console.log("first"); console.error("second")'), "first\nsecond\n");
});

test("an empty diagnostic stream cannot hide a failed or interrupted analysis", () => {
    assert.throws(() => analyze("process.exit(2)"), /sample\.cpp: exit 2/);
    assert.throws(() => analyze('process.kill(process.pid, "SIGTERM")'), /sample\.cpp: SIGTERM/);
});
