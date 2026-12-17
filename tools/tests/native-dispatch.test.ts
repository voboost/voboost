import test from "node:test";
import assert from "node:assert/strict";
import { mkdirSync, writeFileSync, readFileSync, chmodSync, rmSync, symlinkSync, realpathSync } from "node:fs";
import { resolve, join } from "node:path";
import { randomUUID } from "node:crypto";
import { NativeSession, invocation, nativeDispatch, nativeReadTransportTimeout } from "../emulator/native-session.ts";
import { createRecorder, spawnAdapter, voyemuInvocation } from "../../release/emulator-gate.ts";

async function fixture(mutate?: (inv: any, root: string) => void, deadline?: "boot" | "snapshot" | "both") {
  const root = join(realpathSync("."), "build/unit-fixtures", "native-dispatch-" + randomUUID());
  const executable = join(root, ".local/native-cpp/bin/voyemu");
  mkdirSync(join(root, ".local/native-cpp/bin"), { recursive: true, mode: 0o700 });
  try {
  const script = `#!${process.execPath}\nimport fs from 'node:fs';const q=JSON.parse(fs.readFileSync(process.argv[6],'utf8'));console.log(JSON.stringify({schema:2,request_id:q.request_id,operation_id:'c'.repeat(32),ok:true,elapsed_ms:1,result:{ok:true,session_id:q.session.id,android_pid:123,stopped:false,deliveries:{android:{pid:123,serial:'emulator-5554',quickboot:{mode:'restored'}}}}}));\n`;
  writeFileSync(executable, script, { mode: 0o700 });
  const config = { executable, root, profile: "free-09", session: { id: "a".repeat(32), ownership_id: "b".repeat(32) } };
  const adapter = async (inv: any) => {
    mutate?.(inv, root);
    return spawnAdapter(inv);
  };
  let run = adapter;
  if (deadline) {
    const output = join(root, "evidence"); mkdirSync(output);
    const evidence = { actions: [], cases: [{ number: 12, actions: [] }], activeOperation: null };
    run = createRecorder({ adapter, evidence, nativeConfig: config, c: { output }, deferred: false,
      state: { caseNumber: 12, serial: "emulator-5554", settingsNavigationDeadline: null, keyboardCaptureScope: null,
        bootBudgetPhase: "capture", firstBootCaptureDeadline: deadline === "snapshot" ? null : performance.now() + 10000,
        snapshotReadbackDeadline: deadline === "boot" ? null : performance.now() + 9000 },
      persist: () => assert.ok(!JSON.stringify(evidence).includes(config.session.ownership_id)) });
  }
  const client = new NativeSession(config, join(root, "requests"), run, () => ({ width: 1920, height: 720 }));
  return await client.status(); } finally { rmSync(root, { recursive: true, force: true }); }
}

test("actual NativeSession.status dispatches installed fixture through production spawnAdapter", async () => {
  assert.equal((await fixture()).serial, "emulator-5554");
});

test("runtime native operation allowlist rejects commands outside owned read contract", () => {
  assert.throws(() => invocation({ executable: "/root/.local/native-cpp/bin/voyemu", root: "/root", profile: "free-09", session: { id: "a".repeat(32), ownership_id: "b".repeat(32) } }, "control.stop" as any, "/root/private/request.json"), /outside session contract/);
});

for (const deadline of ["boot", "snapshot", "both"] as const) test(`actual production record preserves native dispatch with ${deadline} deadline`, async () => {
  assert.equal((await fixture(undefined, deadline)).serial, "emulator-5554");
});

for (const [name, mutate] of Object.entries({
  "wrong executable": (i: any) => { i.executable = process.execPath + "-foreign"; },
  "Node executable escape": (i: any) => { i.executable = process.execPath; },
  "timeout extension": (i: any) => { i.timeoutMs = 15001; },
  "invalid timeout": (i: any) => { i.timeoutMs = Number.NaN; },
  "wrong root": (i: any) => { i.args[2] += "-foreign"; },
  "wrong request": (i: any) => { i.args[4] += "-foreign"; },
  "extra argument": (i: any) => { i.args.push("--extra"); },
  "changed operation": (i: any) => { const q = JSON.parse(readFileSync(i.args[4], "utf8")); q.op = "control.stop"; writeFileSync(i.args[4], JSON.stringify(q)); },
  "changed profile": (i: any) => { const q = JSON.parse(readFileSync(i.args[4], "utf8")); q.profile = "foreign"; writeFileSync(i.args[4], JSON.stringify(q)); },
  "changed session": (i: any) => { const q = JSON.parse(readFileSync(i.args[4], "utf8")); q.session.id = "f".repeat(32); writeFileSync(i.args[4], JSON.stringify(q)); },
  "public request": (i: any) => { chmodSync(i.args[4], 0o644); },
  "public directory": (i: any, root: string) => { chmodSync(join(root, "requests"), 0o755); },
  "oversized request": (i: any) => { writeFileSync(i.args[4], " ".repeat(65537)); },
  "symlink request": (i: any, root: string) => { const body = readFileSync(i.args[4]); rmSync(i.args[4]); const other = join(root, "other"); writeFileSync(other, body, { mode: 0o600 }); symlinkSync(other, i.args[4]); },
  "changed executable": (_i: any, root: string) => { writeFileSync(join(root, ".local/native-cpp/bin/voyemu"), "changed"); },
})) test(`production dispatcher rejects ${name} before spawn`, async () => {
  await assert.rejects(() => fixture(mutate), /only packaged installer or official Voyemu allowed/);
});

test("native-looking arbitrary executable receives no admission", async () => {
  await assert.rejects(() => spawnAdapter({ executable: "/untrusted/.local/native-cpp/bin/voyemu", args: ["test", "--root", "/untrusted", "--request", "/private/request.json"], timeoutMs: 100, voyemu: true }), /only packaged installer or official Voyemu allowed/);
});

test("recorded session.ui reads stay budget-clipped, ownership-free and uniquely identified", async () => {
  const root = join(realpathSync("."), "build/unit-fixtures", "native-dispatch-recorder-" + randomUUID());
  const executable = join(root, ".local/native-cpp/bin/voyemu");
  mkdirSync(join(root, ".local/native-cpp/bin"), { recursive: true, mode: 0o700 });
  const output = join(root, "evidence");
  try {
    mkdirSync(output);
    writeFileSync(executable, "fixture executable", { mode: 0o700 });
    const config = { executable, root, profile: "free-09", session: { id: "a".repeat(32), ownership_id: "b".repeat(32) } };
    const evidence = { actions: [], cases: [{ number: 12, actions: [] }], activeOperation: null };
    let now = 1000;
    const dispatched: any[] = [];
    const adapter = async (inv: any) => {
      assert.equal(nativeDispatch(inv), true);
      assert.equal(nativeReadTransportTimeout({...inv}, 123), 123);
      const request = JSON.parse(readFileSync(inv.args[4], "utf8"));
      assert.deepEqual(request.session, config.session);
      assert.equal(request.timeout_ms, 3796);
      dispatched.push(inv);
      return { exitCode: 0, stderr: "", stdout: JSON.stringify({ schema: 2, request_id: request.request_id, operation_id: "c".repeat(32), ok: true, elapsed_ms: 1, result: { format: "voyemu.session.ui.v1", profile: config.profile, session_id: config.session.id, status: "ready", complete: true, atomic_ui_state: false, cluster: null, multimedia: [{ screen: "primary", status: "ok", complete: true, source: "android.ui", nodes: [], windows: [] }, null] } }) };
    };
    const run = createRecorder({ adapter, evidence, nativeConfig: config, c: { output }, deferred: false, now: () => now,
      state: { caseNumber: 12, serial: "emulator-5554", settingsNavigationDeadline: null, keyboardCaptureScope: null, bootBudgetPhase: "capture", firstBootCaptureDeadline: 4500, snapshotReadbackDeadline: 4000 },
      persist: () => assert.ok(!JSON.stringify(evidence).includes(config.session.ownership_id)) });
    const client = new NativeSession(config, join(root, "requests"), run, () => ({ width: 1920, height: 720 }));
    await client.primaryMultimediaUi(3796);
    now = 3999;
    await client.primaryMultimediaUi(3796);
    now = 4000;
    await assert.rejects(client.primaryMultimediaUi(3796), /snapshot readback budget exhausted/);
    // Unique monotonic action ids of the real record, never reused after cleanup of the dispatch.
    assert.deepEqual(evidence.actions.map((row: any) => row.id), [1, 2]);
    assert.deepEqual(evidence.cases[0].actions, [1, 2]);
    for (const row of evidence.actions) {
      assert.equal(row.nativeOperation, "session.ui");
      assert.equal(row.exitCode, 0);
      assert.ok(row.artifacts.some((artifact: any) => artifact.kind === "request"));
      assert.ok(row.artifacts.some((artifact: any) => artifact.kind === "stdout"));
      // The retained public request is redacted to the bare session identity.
      const retained = JSON.parse(readFileSync(row.nativeRequest, "utf8"));
      assert.deepEqual(retained.session, {id: config.session.id});
      for (const artifact of row.artifacts) assert.ok(!readFileSync(artifact.path,"utf8").includes(config.session.ownership_id));
      assert.ok(!JSON.stringify(retained).includes(config.session.ownership_id));
    }
    assert.equal(dispatched.length, 2);
    const ids = dispatched.map(inv => JSON.parse(readFileSync(inv.args[4], "utf8")).request_id);
    assert.notEqual(ids[0], ids[1]);
    assert.deepEqual(dispatched.map(inv => inv.timeoutMs), [8000, 5001]);
    for (const inv of dispatched) {
      assert.equal(nativeDispatch(inv), false);
      assert.equal(nativeReadTransportTimeout(inv, 123), 123);
    }
    assert.equal(evidence.activeOperation, null);
  } finally { rmSync(root, { recursive: true, force: true }); }
});

test("official legacy Node status and verify argv remain dispatchable", async () => {
  const root = join(realpathSync("."), "legacy-dispatch-" + randomUUID());
  mkdirSync(join(root, "src"), { recursive: true });
  writeFileSync(join(root, "src/cli.ts"), "console.log('legacy-official-fixture');\n");
  try {
    for (const command of ["status", "verify"] as const) {
      const result = await spawnAdapter(voyemuInvocation({ voyemuRoot: root, voyemuProfile: "free-09" } as any, command));
      assert.equal(result.exitCode, 0);
      assert.equal(result.stdout, "legacy-official-fixture\n");
    }
  } finally { rmSync(root, { recursive: true }); }
});
