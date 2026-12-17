import assert from "node:assert/strict";
import test from "node:test";
import { writeFileSync, rmSync } from "node:fs";
import { dirname, join } from "node:path";
import { runGate, type Invocation } from "../../release/emulator-gate.ts";
import { fixtureProduct, fixture, owningHostReply } from "./emulator-gate-fixture.ts";

test("editing a specification after closure construction rejects the full cycle before device operations", async () => {
  const c = fixture(), root = join(fixtureProduct(c),"src/agents");
  writeFileSync(join(root, "spec.md"), "updated contract after construction\n");
  const calls: Invocation[] = [];
  const result = await runGate(c, async invocation => {
    calls.push(invocation);
    assert.equal(invocation.args[0], "--verify-package");
    return { exitCode: 0, stdout: "1.0.0-beta1: exact offline closure verified\n", stderr: "" };
  });
  assert.equal(result.passed, false);
  assert.match(result.preparation.reason, /owning host source snapshot differs/);
  assert.equal(calls.length, 1);
  assert.ok(!calls.some(call => ["--install", "--uninstall", "--emulator-check"].includes(call.args[0])));
});

for (const failure of ["missing-receipt", "nonzero", "timeout", "source-change"] as const) test(`public dispatcher fails closed on owning host ${failure} before device admission`, async () => {
  const c = fixture(), calls: Invocation[] = [];
  if (failure === "missing-receipt") rmSync(join(dirname(c.closure), "receipt.json"));
  const result = await runGate(c, async invocation => {
    calls.push(invocation);
    if (invocation.args[0] === "--verify-package") return { exitCode: 0, stdout: "1.0.0-beta1: exact offline closure verified\n", stderr: "" };
    assert.equal(invocation.host, "agents", "no device action before successful owning host prerequisites");
    const completed = owningHostReply(c, invocation)!;
    if (failure === "source-change") writeFileSync(join(fixtureProduct(c), "src/agents/src/main/java/Policy.java"), "changed during owning tests\n");
    return { ...completed, exitCode: failure === "nonzero" ? 1 : 0, timedOut: failure === "timeout" };
  });
  assert.equal(result.passed, false);
  assert.match(result.preparation.reason, failure === "missing-receipt" ? /source-build receipt/ : failure === "source-change" ? /source changed during tests/ : /host gates did not complete/);
  assert.ok(result.cases.every((row: any) => row.status === "not-run"));
  assert.equal(calls.length, failure === "missing-receipt" ? 1 : 2);
});
