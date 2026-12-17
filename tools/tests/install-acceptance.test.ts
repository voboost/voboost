import test from "node:test";
import assert from "node:assert/strict";
import * as acceptance from "../emulator/install-acceptance.ts";
import { armed, before, boot, scenarios, settleRun, runIdentity, runScenarios } from "./install-acceptance-scenarios.ts";

const inputs = () => ({ beforeBoot: before, nextBoot: boot, armed: { ...armed } });

for (const scenario of scenarios) test(scenario.name, async () => { await scenario.run(acceptance, inputs()); });

test("self-check: a scenario filter that selects nothing yields BLOCKED with code 2, never PASS", async () => {
  const receipt = await runScenarios(acceptance, scenarios, { filter: () => false });
  assert.deepEqual([receipt.selected.length, receipt.executed.length, receipt.notRun.length, receipt.failed.length], [0, 0, 0, 0]);
  assert.equal(settleRun(receipt, runIdentity(acceptance, scenarios)), "BLOCKED");
  assert.equal(receipt.code, 2);
});
test("self-check: a run receipt of another decision module or scenario set is BLOCKED", async () => {
  const receipt = await runScenarios(acceptance, scenarios);
  assert.equal(receipt.outcome, "PASS");
  const foreign = { ...acceptance, installAcceptanceReceipt: () => ({ state: "accepted" }) };
  assert.equal(settleRun(receipt, runIdentity(foreign, scenarios)), "BLOCKED");
  assert.equal(settleRun(receipt, runIdentity(acceptance, scenarios.slice(1))), "BLOCKED");
  assert.equal(settleRun(receipt, runIdentity(acceptance, scenarios)), "PASS");
});
test("self-check: a missing required input leaves its scenarios NOT_RUN and the run BLOCKED with code 2", async () => {
  const receipt = await runScenarios(acceptance, scenarios, { inputs: { armed: undefined } });
  assert.ok(receipt.notRun.length > 0);
  assert.equal(receipt.failed.length, 0);
  assert.ok(receipt.executed.length < scenarios.length);
  assert.equal(settleRun(receipt, runIdentity(acceptance, scenarios)), "BLOCKED");
  assert.equal(receipt.code, 2);
});

const processKinds = new Set(["ChildProcessWrap", "ProcessWrap", "TCPWrap", "PipeWrap", "SocketWrap"]);
function seeded(seed: number) {
  let state = seed >>> 0;
  return () => { state = (state + 0x6d2b79f5) >>> 0; let t = state; t = Math.imul(t ^ (t >>> 15), t | 1); t ^= t + Math.imul(t ^ (t >>> 7), t | 61); return ((t ^ (t >>> 14)) >>> 0) / 4294967296; };
}
test("twenty seeded permutations of scenario order give the expected traces with no skip, extra failure or leftover process handle", async () => {
  const handles = () => process.getActiveResourcesInfo().filter(kind => processKinds.has(kind)).sort();
  const baseline = handles();
  for (let seed = 1; seed <= 20; seed++) {
    const random = seeded(seed);
    const receipt = await runScenarios(acceptance, scenarios, { order: names => {
      const own = [...names];
      for (let i = own.length - 1; i > 0; i--) { const j = Math.floor(random() * (i + 1)); [own[i], own[j]] = [own[j], own[i]]; }
      return own;
    } });
    assert.deepEqual([receipt.outcome, receipt.code, receipt.executed.length, receipt.notRun.length, receipt.failed.length], ["PASS", 0, scenarios.length, 0, 0], `seed=${seed}`);
    assert.deepEqual(handles(), baseline, `seed=${seed}`);
  }
});
