import { createHash } from "node:crypto";
import { readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { windowModel } from "./window-fixture.ts";

const hash = (value: Buffer | string) => createHash("sha256").update(value).digest("hex");
const encoded = (value: unknown) => Buffer.from(JSON.stringify(value) + "\n");
export const absence = { transactionId: "a".repeat(64), bootId: "22222222-2222-2222-2222-222222222222", checks: ["root", "app-data", "init-file", "package", "app-op", "mounts", "processes", "init-services", "policy"] };

export function actionWriter(output: string, evidence: any, boot: string) {
  const action = (number: number, locale: string, request: any, body?: any) => {
    const id = evidence.actions.length + 1, requestPath = join(output, `${id}-request.json`), stdout = join(output, `${id}-stdout.txt`);
    writeFileSync(requestPath, encoded(request)); writeFileSync(stdout, Buffer.concat([Buffer.from("[INFO] Host protocol fixture\n"), encoded(body ?? { schemaVersion: 1, serial: evidence.runtime.serial, body: "" })]));
    const row: any = { id, caseNumber: number, args: ["--emulator-check", requestPath], exitCode: 0, timedOut: false, signal: null, overflow: false, context: { kit: evidence.identity.package, runtime: { pid: 41, port: 5554 }, serial: evidence.runtime.serial, bootId: boot, locale }, artifacts: [{ kind: "request", path: requestPath, sha256: hash(readFileSync(requestPath)) }, { kind: "stdout", path: stdout, sha256: hash(readFileSync(stdout)) }] };
    evidence.actions.push(row); evidence.cases.find((row: any) => row.number === number).actions.push(id); return row;
  };
  const hierarchy = (text: string, settings = false) => {
    const value = windowModel().replace('text=""', `text="${text}"`);
    return settings ? value.replaceAll("com.pateonavi.naviapp", "com.qinggan.app.setting") : value;
  };
  return { action, hierarchy };
}
