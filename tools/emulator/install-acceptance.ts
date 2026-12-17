/** Install acceptance decisions of the emulator gate: what the installer may consume after a reboot. */
export type InstallAcceptance = { schemaVersion: 1; transactionId: string; manifestSha256: string; attemptToken: string };
export type InstallAcceptanceDecision = "status" | "accept" | "reject";
export type InstallAcceptanceRequest = InstallAcceptance & { bootId: string; rebootCount: 1; decision: InstallAcceptanceDecision };
export type InstallAcceptanceAction = ReturnType<typeof installAcceptanceAction>;
export type InstallAcceptanceReply = { body?: unknown };
export type InstallAcceptanceChannel = (request: InstallAcceptanceAction) => Promise<InstallAcceptanceReply>;
export type BootObservation = { boot: string; bootCompleted: boolean; rebootCount: number | null };
export type BootVerdict = { after: string | null; status: string; reason: string };

function exactKeys(value: unknown, keys: string[], label: string): asserts value is Record<string, any> {
  if (
    !value ||
    typeof value !== "object" ||
    Array.isArray(value) ||
    JSON.stringify(Object.keys(value).sort()) !== JSON.stringify([...keys].sort())
  )
    throw new Error(`${label}: unknown or missing fields`);
}
function uuid(s: unknown): s is string {
  return typeof s === "string" && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(s);
}

export function installAcceptanceArmed(text: string, manifestSha256: string): InstallAcceptance | null {
  const lines = text.split(/\r?\n/).filter(line => line.startsWith("install-acceptance-armed "));
  if (!lines.length) return null;
  if (lines.length !== 1) throw new Error("install acceptance armed identity duplicated");
  const row = JSON.parse(lines[0].slice("install-acceptance-armed ".length));
  exactKeys(row, ["schemaVersion", "transactionId", "manifestSha256", "attemptToken"], "install acceptance armed");
  if (row.schemaVersion !== 1 || row.transactionId !== manifestSha256 || row.manifestSha256 !== manifestSha256 || ![row.transactionId, row.manifestSha256, row.attemptToken].every(value => typeof value === "string" && /^[a-f0-9]{64}$/.test(value)))
    throw new Error("install acceptance armed identity differs");
  return row;
}
export function installAcceptanceAction(request: InstallAcceptanceRequest) {
  return { action: "install-acceptance" as const, transactionId: request.transactionId,
    manifestSha256: request.manifestSha256, attemptToken: request.attemptToken,
    bootId: request.bootId, rebootCount: request.rebootCount, decision: request.decision };
}
export function installAcceptanceReceipt(body: unknown, request: InstallAcceptance & { bootId: string; rebootCount: 1; decision: InstallAcceptanceDecision }) {
  if (typeof body !== "string") throw new Error("install acceptance receipt body missing");
  const row = JSON.parse(body);
  exactKeys(row, [...Object.keys(request), "state", "expiresMonotonicMs"], "install acceptance receipt");
  if (Object.entries(request).some(([key, value]) => row[key] !== value) || !["waiting", "accepted", "rejected"].includes(row.state) || typeof row.expiresMonotonicMs !== "string" || !/^[1-9][0-9]*$/.test(row.expiresMonotonicMs) || BigInt(row.expiresMonotonicMs) > 18446744073709551615n)
    throw new Error("install acceptance receipt identity differs");
  return row;
}
export async function rejectFailedInstall(
  armed: InstallAcceptance,
  before: string,
  observe: () => Promise<BootObservation>,
  call: InstallAcceptanceChannel,
): Promise<void> {
  // A failed UI observation never authorizes acceptance. Acquire a separate,
  // current boot identity only to terminate the exact pending transaction.
  const current = await observe();
  if (!uuid(current.boot) || current.boot === before || current.rebootCount !== 1)
    throw new Error("failed install rejection lacks current intermediate boot");
  const status = { ...armed, bootId: current.boot, rebootCount: 1 as const, decision: "status" as const };
  const waiting = installAcceptanceReceipt((await call(installAcceptanceAction(status))).body, status);
  if (waiting.state !== "waiting") throw new Error("failed install rejection is not waiting");
  const request = { ...status, decision: "reject" as const };
  const rejected = installAcceptanceReceipt((await call(installAcceptanceAction(request))).body, request);
  if (rejected.state !== "rejected" || rejected.expiresMonotonicMs !== waiting.expiresMonotonicMs)
    throw new Error("failed install rejection receipt differs");
}

const failure = (message: string, cause: unknown) => new Error(message, { cause });
const described = (error: unknown) => (error instanceof Error ? error.message : String(error));

export async function settleFirstInstallAcceptance(input: {
  acceptance: InstallAcceptance;
  before: string;
  row: BootVerdict;
  observe: () => Promise<BootObservation>;
  call: InstallAcceptanceChannel;
  live: () => void;
  stopped: () => boolean;
  passed: (row: BootVerdict) => boolean;
  consumed: (event: { bootId: string; transactionId: string }) => void;
}): Promise<void> {
  const { acceptance, before, row } = input;
  if (!row.after) {
    try { await rejectFailedInstall(acceptance, before, input.observe, request => input.call(request)); }
    catch (error) { throw failure("install observation failed; negative acceptance unavailable; writer remains bounded by native deadline", error); }
    throw new Error(`install acceptance rejected after failed boot observation: ${row.reason}`);
  }
  const verified = row.status === "passed" || input.passed(row);
  const request = { ...acceptance, bootId: row.after, rebootCount: 1 as const, decision: verified ? "accept" as const : "reject" as const };
  if (!verified) {
    try { await input.call(installAcceptanceAction(request)); } catch {}
    throw new Error(`install acceptance rejected: ${row.reason}`);
  }
  // Only this attempt's own receipt authorizes a decision. Under a lost, foreign or
  // settled state nothing is decided; one read-only status may confirm the same attempt.
  const statusRequest = { ...request, decision: "status" as const };
  const readStatus = () => input.call(installAcceptanceAction(statusRequest));
  const ownReceipt = (reply: InstallAcceptanceReply) => installAcceptanceReceipt(reply.body, statusRequest);
  let waiting: ReturnType<typeof installAcceptanceReceipt>;
  try { waiting = ownReceipt(await readStatus()); }
  catch (error) {
    if (input.stopped()) throw failure(`install acceptance status unconfirmed; no decision sent: ${described(error)}`, error);
    let confirmed: ReturnType<typeof installAcceptanceReceipt>;
    try { confirmed = ownReceipt(await readStatus()); }
    catch (second) { throw failure(`install acceptance status unconfirmed; no decision sent: ${described(error)}; re-read: ${described(second)}`, error); }
    if (confirmed.state !== "waiting") throw failure(`install acceptance already ${confirmed.state}; no decision sent: ${described(error)}`, error);
    waiting = confirmed;
  }
  if (waiting.state !== "waiting") throw new Error("install acceptance was not waiting after verification; no decision sent");
  input.live();
  let accepted: ReturnType<typeof installAcceptanceReceipt>;
  try { accepted = installAcceptanceReceipt((await input.call(installAcceptanceAction(request))).body, request); }
  catch (error) {
    if (input.stopped()) throw failure(`install acceptance outcome unknown after accept; no decision sent: ${described(error)}`, error);
    let confirmed: ReturnType<typeof installAcceptanceReceipt>;
    try { confirmed = ownReceipt(await readStatus()); }
    catch (second) { throw failure(`install acceptance outcome unknown after accept; no decision sent: ${described(error)}; re-read: ${described(second)}`, error); }
    if (confirmed.state !== "accepted" || confirmed.expiresMonotonicMs !== waiting.expiresMonotonicMs)
      throw failure(`install acceptance outcome unknown after accept; no decision sent: ${described(error)}; re-read state ${confirmed.state}`, error);
    accepted = confirmed;
  }
  if (accepted.state !== "accepted" || accepted.expiresMonotonicMs !== waiting.expiresMonotonicMs) throw new Error("install acceptance consumption differs; no decision sent");
  input.consumed({ bootId: row.after, transactionId: acceptance.transactionId });
}

/** The child result is parsed once; a failed monitor and a failed child are both retained. */
export function settleInstallChild(monitorFailure: Error | null, parseResult: () => void): void {
  if (monitorFailure) {
    try { parseResult(); }
    catch (error) { throw new Error(`${monitorFailure}; installer child: ${error}`, { cause: monitorFailure }); }
    throw monitorFailure;
  }
  parseResult();
}
