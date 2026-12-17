import assert from "node:assert/strict";
import type * as Acceptance from "../emulator/install-acceptance.ts";

export type Module = typeof Acceptance;
export type Action = Acceptance.InstallAcceptanceAction;
export type Inputs = { beforeBoot: string; nextBoot: string; armed: Acceptance.InstallAcceptance };
export type Outcome = "PASS" | "FAIL" | "BLOCKED";
export type Scenario = { name: string; requires?: readonly string[]; run(m: Module, inputs: Inputs): Promise<void> | void };
export type RunReceipt = {
  identity: string;
  selected: string[];
  executed: string[];
  notRun: string[];
  failed: { name: string; error: string }[];
  outcome: Outcome;
  code: 0 | 1 | 2;
};

export const before = "00000000-0000-0000-0000-000000000001";
export const boot = "00000000-0000-0000-0000-000000000002";
export const sha = "1".repeat(64);
export const armed: Acceptance.InstallAcceptance = { schemaVersion: 1, transactionId: sha, manifestSha256: sha, attemptToken: "3".repeat(64) };
export const defaultInputs = (): Inputs => ({ beforeBoot: before, nextBoot: boot, armed: { ...armed } });

/** Records every decision the gate would hand to the installer and answers from `replyFor`. */
export function channel(replyFor: (request: Action, index: number) => Acceptance.InstallAcceptanceReply | Promise<Acceptance.InstallAcceptanceReply>) {
  const sent: Action[] = [];
  const call = async (request: Action) => { sent.push(request); return replyFor(request, sent.length - 1); };
  return { sent, call, decisions: () => sent.map(request => request.decision) };
}
// A v1 native receipt carries the full request identity including schemaVersion, never the CLI action field.
export const row = (request: Action, state: string, expiresMonotonicMs = "900100", overrides: Record<string, unknown> = {}) => ({ body: JSON.stringify({ schemaVersion: 1, ...request, action: undefined, state, expiresMonotonicMs, ...overrides }) });
const fresh: Acceptance.BootObservation = { boot, bootCompleted: true, rebootCount: 1 };
const failedRow = { after: null, status: "failed", reason: "original boot observation failed" };
const message = (error: unknown) => (error instanceof Error ? error.message : String(error));
async function capture(run: () => Promise<unknown>): Promise<Error> {
  try { await run(); }
  catch (error) { return error instanceof Error ? error : new Error(String(error)); }
  return assert.fail("expected a rejection") as never;
}
function captureSync(run: () => void): Error {
  try { run(); }
  catch (error) { return error instanceof Error ? error : new Error(String(error)); }
  return assert.fail("expected a throw") as never;
}
// The verified branch of the first reboot: a passed boot row over a recorded channel.
function verifiedSettle(m: Module, i: Inputs, c: ReturnType<typeof channel>, options: { stopped?: () => boolean; live?: () => void } = {}) {
  let consumed = 0;
  const run = m.settleFirstInstallAcceptance({ acceptance: i.armed, before: i.beforeBoot, row: { after: i.nextBoot, status: "passed", reason: "" }, observe: async () => fresh, call: c.call, live: options.live ?? (() => {}), stopped: options.stopped ?? (() => false), passed: () => false, consumed: () => { consumed++; } });
  return { run, consumed: () => consumed };
}

export const scenarios: Scenario[] = [
  {
    name: "failed boot proof with a fresh completed intermediate boot sends status then reject and never accept",
    run: async m => {
      const c = channel(request => row(request, request.decision === "status" ? "waiting" : "rejected"));
      await m.rejectFailedInstall(armed, before, async () => fresh, c.call);
      assert.deepEqual(c.decisions(), ["status", "reject"]);
      assert.equal(c.sent[0].bootId, boot);
    },
  },
  {
    name: "failed boot proof with the previous, malformed or later-phase boot sends no decision and rejects",
    run: async m => {
      for (const current of [{ ...fresh, boot: before }, { ...fresh, boot: "bad" }, { ...fresh, rebootCount: 2 }, { ...fresh, rebootCount: null }]) {
        const c = channel(() => ({ body: "" }));
        await assert.rejects(m.rejectFailedInstall(armed, before, async () => current, c.call), /lacks current intermediate boot/);
        assert.deepEqual(c.decisions(), [], `boot=${current.boot} rebootCount=${current.rebootCount}`);
      }
    },
  },
  {
    name: "failed boot proof with an unreadable fresh boot sends no decision and rejects",
    run: async m => {
      const c = channel(() => ({ body: "" }));
      await assert.rejects(m.rejectFailedInstall(armed, before, async () => { throw new Error("transport unknown"); }, c.call), /transport unknown/);
      assert.deepEqual(c.decisions(), []);
    },
  },
  {
    name: "failed boot proof with a pending receipt bound to the previous boot stops after status",
    run: async m => {
      const c = channel(request => row(request, "waiting", "900100", { bootId: before }));
      await assert.rejects(m.rejectFailedInstall(armed, before, async () => fresh, c.call), /identity differs/);
      assert.deepEqual(c.decisions(), ["status"]);
    },
  },
  {
    name: "failed boot proof with a pending receipt issued for another attempt stops after status",
    run: async m => {
      const c = channel(request => row(request, "waiting", "900100", { attemptToken: "4".repeat(64) }));
      await assert.rejects(m.rejectFailedInstall(armed, before, async () => fresh, c.call), /identity differs/);
      assert.deepEqual(c.decisions(), ["status"]);
    },
  },
  {
    name: "failed boot proof with an incomplete but exact current boot sends status then reject",
    run: async m => {
      const c = channel(request => row(request, request.decision === "status" ? "waiting" : "rejected"));
      await m.rejectFailedInstall(armed, before, async () => ({ ...fresh, bootCompleted: false }), c.call);
      assert.deepEqual(c.decisions(), ["status", "reject"]);
    },
  },
  {
    name: "failed boot proof with a reject receipt of another expiry or state refuses to report a settled child",
    run: async m => {
      for (const reply of [request => row(request, "waiting"), request => row(request, "rejected", "900101")]) {
        const c = channel(request => (request.decision === "status" ? row(request, "waiting") : reply(request)));
        await assert.rejects(m.rejectFailedInstall(armed, before, async () => fresh, c.call), /rejection receipt differs/);
        assert.deepEqual(c.decisions(), ["status", "reject"]);
      }
    },
  },
  {
    name: "receipt expiry must be a positive canonical u64 and is returned unchanged",
    run: m => {
      const request = { ...armed, bootId: before, rebootCount: 1 as const, decision: "status" as const };
      for (const expiry of ["0", "-1", "01", "1e3", "18446744073709551616", ""]) {
        assert.throws(() => m.installAcceptanceReceipt(JSON.stringify({ ...request, state: "waiting", expiresMonotonicMs: expiry }), request), /identity differs/, `expiry=${expiry}`);
      }
      for (const expiry of ["1", "900100", "18446744073709551615"]) {
        assert.equal(m.installAcceptanceReceipt(JSON.stringify({ ...request, state: "waiting", expiresMonotonicMs: expiry }), request).expiresMonotonicMs, expiry);
      }
      assert.throws(() => m.installAcceptanceReceipt(JSON.stringify({ ...request, expiresMonotonicMs: 900100, state: "waiting" }), request), /identity differs/);
    },
  },
  {
    name: "receipt with a foreign identity field, an extra field or a missing body is refused while every protocol state parses",
    run: m => {
      const request = { ...armed, bootId: boot, rebootCount: 1 as const, decision: "accept" as const };
      const accepted = { ...request, state: "accepted", expiresMonotonicMs: "123456" };
      for (const key of Object.keys(request)) {
        assert.throws(() => m.installAcceptanceReceipt(JSON.stringify({ ...accepted, [key]: "foreign" }), request), /identity differs/, key);
      }
      assert.throws(() => m.installAcceptanceReceipt(JSON.stringify({ ...accepted, extra: true }), request), /fields/);
      assert.throws(() => m.installAcceptanceReceipt(undefined, request), /body missing/);
      for (const state of ["waiting", "accepted", "rejected"]) assert.equal(m.installAcceptanceReceipt(JSON.stringify({ ...accepted, state }), request).state, state);
    },
  },
  {
    name: "armed identity is read only from complete lines; duplicates and schema drift are refused",
    run: m => {
      const line = `install-acceptance-armed ${JSON.stringify(armed)}\n`;
      assert.throws(() => m.installAcceptanceArmed(line.slice(0, line.length - 20), sha));
      assert.deepEqual(m.installAcceptanceArmed(line.slice(0, line.length - 1), sha), armed);
      assert.deepEqual(m.installAcceptanceArmed(`ordinary progress\n${line}`, sha), armed);
      assert.throws(() => m.installAcceptanceArmed(line.repeat(2), sha), /duplicated/);
      assert.throws(() => m.installAcceptanceArmed(line.replace('"schemaVersion":1', '"schemaVersion":2'), sha), /identity differs/);
      assert.throws(() => m.installAcceptanceArmed(line, "2".repeat(64)), /identity differs/);
      assert.throws(() => m.installAcceptanceArmed(line.replace(',"attemptToken"', ',"extra":1,"attemptToken"'), sha), /fields/);
    },
  },
  {
    name: "CLI acceptance action carries attempt, transaction, manifest, boot and decision for all three commands without the native schema field",
    run: m => {
      const native = { ...armed, bootId: boot, rebootCount: 1 as const, decision: "accept" as const };
      for (const decision of ["status", "accept", "reject"] as const) {
        const action = m.installAcceptanceAction({ ...native, decision });
        assert.deepEqual(Object.keys(action).sort(), ["action", "attemptToken", "bootId", "decision", "manifestSha256", "rebootCount", "transactionId"]);
        assert.deepEqual(action, { action: "install-acceptance", transactionId: armed.transactionId, manifestSha256: armed.manifestSha256, attemptToken: armed.attemptToken, bootId: boot, rebootCount: 1, decision });
      }
    },
  },
  {
    name: "coordinator with a failed boot proof sends status then reject and reports the boot row reason",
    requires: ["armed", "beforeBoot", "nextBoot"],
    run: async (m, i) => {
      const c = channel(request => row(request, request.decision === "status" ? "waiting" : "rejected"));
      let consumed = 0;
      await assert.rejects(m.settleFirstInstallAcceptance({ acceptance: i.armed, before: i.beforeBoot, row: failedRow, observe: async () => ({ ...fresh, boot: i.nextBoot }), call: c.call, live: () => {}, stopped: () => false, passed: () => false, consumed: () => { consumed++; } }), /install acceptance rejected after failed boot observation: original boot observation failed/);
      assert.deepEqual(c.decisions(), ["status", "reject"]);
      assert.equal(consumed, 0);
    },
  },
  {
    name: "coordinator with the previous or an unreadable boot sends no decision and keeps the cause under negative acceptance unavailable",
    requires: ["armed", "beforeBoot"],
    run: async (m, i) => {
      for (const mode of ["previous", "unreadable"]) {
        const c = channel(() => ({ body: "" }));
        const observe = async () => { if (mode === "unreadable") throw new Error("transport unknown"); return { ...fresh, boot: i.beforeBoot }; };
        const error = await capture(() => m.settleFirstInstallAcceptance({ acceptance: i.armed, before: i.beforeBoot, row: failedRow, observe, call: c.call, live: () => {}, stopped: () => false, passed: () => false, consumed: () => {} }));
        assert.match(error.message, /negative acceptance unavailable/);
        assert.deepEqual(c.decisions(), [], mode);
        assert.match(message(error.cause), mode === "unreadable" ? /transport unknown/ : /lacks current intermediate boot/);
      }
    },
  },
  {
    name: "coordinator with an observed but unverified boot sends exactly one reject and does not parse its reply",
    requires: ["armed"],
    run: async (m, i) => {
      for (const reply of [() => ({ body: "not a receipt" }), () => { throw new Error("reply lost"); }]) {
        const c = channel(reply);
        await assert.rejects(m.settleFirstInstallAcceptance({ acceptance: i.armed, before: i.beforeBoot, row: { after: i.nextBoot, status: "failed", reason: "UI capture failed" }, observe: async () => { throw new Error("must not observe again"); }, call: c.call, live: () => {}, stopped: () => false, passed: () => false, consumed: () => { assert.fail("unverified boot consumed"); } }), /install acceptance rejected: UI capture failed/);
        assert.deepEqual(c.decisions(), ["reject"]);
        assert.equal(c.sent[0].bootId, i.nextBoot);
      }
    },
  },
  {
    name: "coordinator with a verified boot sends status then accept once and reports consumption with the same expiry",
    requires: ["armed", "nextBoot"],
    run: async (m, i) => {
      const c = channel(request => row(request, request.decision === "status" ? "waiting" : "accepted"));
      const consumed: { bootId: string; transactionId: string }[] = [];
      await m.settleFirstInstallAcceptance({ acceptance: i.armed, before: i.beforeBoot, row: { after: i.nextBoot, status: "passed", reason: "" }, observe: async () => fresh, call: c.call, live: () => {}, stopped: () => false, passed: () => false, consumed: event => { consumed.push(event); } });
      assert.deepEqual(c.decisions(), ["status", "accept"]);
      assert.deepEqual(consumed, [{ bootId: i.nextBoot, transactionId: i.armed.transactionId }]);
    },
  },
  {
    name: "coordinator accepts an unverified row only when the injected verdict passes it",
    requires: ["armed", "nextBoot"],
    run: async (m, i) => {
      const c = channel(request => row(request, request.decision === "status" ? "waiting" : "accepted"));
      await m.settleFirstInstallAcceptance({ acceptance: i.armed, before: i.beforeBoot, row: { after: i.nextBoot, status: "failed", reason: "semantic only" }, observe: async () => fresh, call: c.call, live: () => {}, stopped: () => false, passed: () => true, consumed: () => {} });
      assert.deepEqual(c.decisions(), ["status", "accept"]);
    },
  },
  {
    name: "coordinator after the monitor stopped sends nothing past a failed status check, not even a re-read",
    requires: ["armed", "nextBoot"],
    run: async (m, i) => {
      const c = channel(request => row(request, "waiting", "900100", { bootId: before }));
      const s = verifiedSettle(m, i, c, { stopped: () => true });
      await assert.rejects(s.run, /identity differs/);
      assert.deepEqual(c.decisions(), ["status"]);
      assert.equal(s.consumed(), 0);
    },
  },
  {
    name: "coordinator with a lost status reply re-reads status once, then stops without any decision when the re-read is lost too",
    requires: ["armed", "nextBoot"],
    run: async (m, i) => {
      const c = channel(() => { throw new Error("transport lost"); });
      const s = verifiedSettle(m, i, c);
      const error = await capture(() => s.run);
      assert.match(error.message, /status unconfirmed; no decision sent: transport lost; re-read: transport lost/);
      assert.match(message(error.cause), /transport lost/);
      assert.deepEqual(c.decisions(), ["status", "status"]);
      assert.equal(s.consumed(), 0);
    },
  },
  {
    name: "coordinator with a lost status reply accepts once after its own waiting receipt confirms the same attempt on re-read",
    requires: ["armed", "nextBoot"],
    run: async (m, i) => {
      const c = channel((request, index) => { if (index === 0) throw new Error("transport lost"); return row(request, request.decision === "status" ? "waiting" : "accepted"); });
      const s = verifiedSettle(m, i, c);
      await s.run;
      assert.deepEqual(c.decisions(), ["status", "status", "accept"]);
      assert.equal(s.consumed(), 1);
    },
  },
  {
    name: "coordinator with a lost status reply sends nothing when the re-read shows the attempt already settled",
    requires: ["armed", "nextBoot"],
    run: async (m, i) => {
      for (const state of ["accepted", "rejected"]) {
        const c = channel((request, index) => { if (index === 0) throw new Error("transport lost"); return row(request, state); });
        const s = verifiedSettle(m, i, c);
        await assert.rejects(s.run, new RegExp(`already ${state}; no decision sent`));
        assert.deepEqual(c.decisions(), ["status", "status"], state);
        assert.equal(s.consumed(), 0);
      }
    },
  },
  {
    name: "coordinator with a status receipt of a foreign boot, attempt or transaction sends no decision",
    requires: ["armed", "nextBoot"],
    run: async (m, i) => {
      for (const foreign of [{ bootId: i.beforeBoot }, { attemptToken: "4".repeat(64) }, { transactionId: "5".repeat(64) }]) {
        const c = channel(request => row(request, "waiting", "900100", foreign));
        const s = verifiedSettle(m, i, c);
        await assert.rejects(s.run, /identity differs/);
        assert.deepEqual(c.decisions(), ["status", "status"], JSON.stringify(foreign));
        assert.equal(s.consumed(), 0, JSON.stringify(foreign));
      }
    },
  },
  {
    name: "coordinator with a status receipt that is already accepted or rejected sends no decision and never consumes again",
    requires: ["armed", "nextBoot"],
    run: async (m, i) => {
      for (const state of ["accepted", "rejected"]) {
        const c = channel(request => row(request, request.decision === "status" ? state : "accepted"));
        const s = verifiedSettle(m, i, c);
        await assert.rejects(s.run, /not waiting after verification/);
        assert.deepEqual(c.decisions(), ["status"], state);
        assert.equal(s.consumed(), 0, state);
      }
    },
  },
  {
    name: "coordinator with a lost accept reply re-reads status once and reports no consumption while the attempt is still waiting",
    requires: ["armed", "nextBoot"],
    run: async (m, i) => {
      const c = channel(request => { if (request.decision === "accept") throw new Error("transport lost after accept"); return row(request, "waiting"); });
      const s = verifiedSettle(m, i, c);
      const error = await capture(() => s.run);
      assert.match(error.message, /outcome unknown after accept; no decision sent: transport lost after accept/);
      assert.match(message(error.cause), /transport lost after accept/);
      assert.deepEqual(c.decisions(), ["status", "accept", "status"]);
      assert.equal(s.consumed(), 0);
    },
  },
  {
    name: "coordinator with a lost accept reply counts success only after status confirms the same attempt accepted with the same expiry",
    requires: ["armed", "nextBoot"],
    run: async (m, i) => {
      const c = channel((request, index) => { if (request.decision === "accept") throw new Error("transport lost after accept"); return row(request, index === 0 ? "waiting" : "accepted"); });
      const s = verifiedSettle(m, i, c);
      await s.run;
      assert.deepEqual(c.decisions(), ["status", "accept", "status"]);
      assert.equal(s.consumed(), 1);
    },
  },
  {
    name: "coordinator with a lost accept reply reports no consumption when the re-read accepted receipt carries another expiry",
    requires: ["armed", "nextBoot"],
    run: async (m, i) => {
      const c = channel((request, index) => { if (request.decision === "accept") throw new Error("transport lost after accept"); return row(request, index === 0 ? "waiting" : "accepted", index === 0 ? "900100" : "900101"); });
      const s = verifiedSettle(m, i, c);
      await assert.rejects(s.run, /outcome unknown after accept; no decision sent/);
      assert.deepEqual(c.decisions(), ["status", "accept", "status"]);
      assert.equal(s.consumed(), 0);
    },
  },
  {
    name: "coordinator with an accept receipt of another expiry or still waiting reports no consumption and sends nothing more",
    requires: ["armed", "nextBoot"],
    run: async (m, i) => {
      for (const reply of [request => row(request, "accepted", "900101"), request => row(request, "waiting")]) {
        const c = channel(request => (request.decision === "status" ? row(request, "waiting") : reply(request)));
        const s = verifiedSettle(m, i, c);
        await assert.rejects(s.run, /consumption differs; no decision sent/);
        assert.deepEqual(c.decisions(), ["status", "accept"]);
        assert.equal(s.consumed(), 0);
      }
    },
  },
  {
    name: "coordinator whose monitor stops between status and accept sends no accept",
    requires: ["armed", "nextBoot"],
    run: async (m, i) => {
      let stopped = false, lives = 0;
      const c = channel(request => row(request, request.decision === "status" ? "waiting" : "accepted"));
      const live = () => { lives++; stopped = true; throw new Error("installer monitor stopped after terminal CLI failure"); };
      await assert.rejects(verifiedSettle(m, i, c, { live, stopped: () => stopped }).run, /monitor stopped/);
      assert.equal(lives, 1);
      assert.deepEqual(c.decisions(), ["status"]);
    },
  },
  {
    name: "child settlement with a failed monitor and a failed child keeps both causes and parses the result once",
    run: m => {
      let parsed = 0;
      const monitor = new Error("original boot observation failed");
      const error = captureSync(() => m.settleInstallChild(monitor, () => { parsed++; throw new Error("generic child failure"); }));
      assert.match(error.message, /original boot observation failed; installer child: Error: generic child failure/);
      assert.equal(error.cause, monitor);
      assert.equal(parsed, 1);
    },
  },
  {
    name: "child settlement with a failed monitor and a healthy child rethrows the monitor failure and parses the result once",
    run: m => {
      let parsed = 0;
      const monitor = new Error("original boot observation failed");
      assert.throws(() => m.settleInstallChild(monitor, () => { parsed++; }), error => error === monitor);
      assert.equal(parsed, 1);
    },
  },
  {
    name: "child settlement with a healthy monitor parses the result once and reports nothing",
    run: m => {
      let parsed = 0;
      m.settleInstallChild(null, () => { parsed++; });
      assert.equal(parsed, 1);
    },
  },
];

/** Binds a run to the exact decisions and scenario names it exercised; no digest is involved. */
export function runIdentity(m: Readonly<Record<string, unknown>>, list: Scenario[]): string {
  return Object.keys(m).sort().map(key => String(m[key])).join("\n") + "\n" + list.map(s => s.name).join("\n");
}

export async function runScenarios(m: Module, list: Scenario[], options: { inputs?: Partial<Inputs>; filter?: (name: string) => boolean; order?: (names: string[]) => string[] } = {}): Promise<RunReceipt> {
  const filter = options.filter ?? (() => true);
  const names = (options.order ?? ((own: string[]) => own))(list.filter(s => filter(s.name)).map(s => s.name));
  const selected = names.map(name => list.find(s => s.name === name)!);
  const receipt: RunReceipt = { identity: runIdentity(m, list), selected: names, executed: [], notRun: [], failed: [], outcome: "BLOCKED", code: 2 };
  const inputs = { ...defaultInputs(), ...options.inputs };
  for (const scenario of selected) {
    if ((scenario.requires ?? []).some(key => inputs[key as keyof Inputs] === undefined)) { receipt.notRun.push(scenario.name); continue; }
    try {
      await scenario.run(m, inputs);
      receipt.executed.push(scenario.name);
    } catch (error) {
      receipt.failed.push({ name: scenario.name, error: error instanceof Error ? `${error.message}` : String(error) });
    }
  }
  receipt.outcome = !selected.length || receipt.notRun.length ? "BLOCKED" : receipt.failed.length ? "FAIL" : "PASS";
  receipt.code = receipt.outcome === "PASS" ? 0 : receipt.outcome === "FAIL" ? 1 : 2;
  return receipt;
}

/** A receipt belongs to one exact decision module and scenario set; anything else is BLOCKED. */
export function settleRun(receipt: RunReceipt, expectedIdentity: string): Outcome {
  return receipt.identity !== expectedIdentity ? "BLOCKED" : receipt.outcome;
}
