import { mkdirSync, mkdtempSync, readFileSync, realpathSync, rmSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { createHash } from "node:crypto";
import test, { type TestContext } from "node:test";
import assert from "node:assert/strict";
import { recoveryBootAck, normalAbsence } from "../../release/emulator-gate.ts";
import { actionCoverage } from "../emulator/visual-review.ts";
import { actionWriter, absence } from "../emulator/action-fixture.ts";

function fixture(t: TestContext, order = "normal") {
  mkdirSync("build/unit-fixtures", { recursive: true });
  const output = mkdtempSync(join(realpathSync("build/unit-fixtures"), "actions-"));
  t.after(() => rmSync(output, { recursive: true }));
  const boot = "11111111-1111-1111-1111-111111111111";
  const measurements: any[] = [];
  const e: any = {
    functionalMode: "full27", imageCapture: "deferred", actions: [],
    identity: { package: "b".repeat(64) }, runtime: { pid: 41, port: 5554, serial: "emulator-5554" },
    cases: [{ number: 21, actions: [], subchecks: measurements },
      { number: 17, status: "unavailable", actions: [], subchecks: ["settings-uninstall-normal-absence-reboot", "full-case-program-completed"].map(id => ({ id, status: "passed" })) }],
    boots: [{ caseNumber: 17, kind: "settings-uninstall", status: "unavailable", semanticStatus: "passed", screenshot: null, after: absence.bootId }],
  };
  const { action, hierarchy } = actionWriter(output, e, boot);
  const tap = (number: number, locale: string, text: string) => {
    const snapshot = action(number, locale, { action: "snapshot" }, { schemaVersion: 1, serial: e.runtime.serial, body: hierarchy(text, true) });
    action(number, locale, { action: "tap", x: 960, y: 360 });
    return snapshot.artifacts[1].path;
  };
  const copy: any = { languages: {} };
  for (const locale of ["en", "ru", "zh"]) {
    const uninstall = { buttonText: `remove-${locale}`, cancelLabel: `cancel-${locale}`, confirmLabel: `yes-${locale}` };
    copy.languages[locale] = { layoutTopology: { panelTargets: [{ class: "android.widget.Button", value: "uninstall" }] }, uninstall };
    const labels = [uninstall.buttonText, uninstall.cancelLabel];
    if (order === "early cancel" && locale === "zh") labels.reverse();
    measurements.push({ id: `uninstall-action-measurements-cancel-${locale}`, status: "passed",
      artifacts: labels.map(text => tap(21, locale, text)) });
  }
  if (order === "late observer") tap(17, "ru", "remove-ru");
  const observer = action(17, "ru", { action: "observe-settings-uninstall" }, { schemaVersion: 1, serial: e.runtime.serial, bootIdBefore: boot, absence, enforcing: true });
  if (order === "early confirm") tap(17, "ru", "yes-ru");
  if (order !== "late observer") tap(17, "ru", "remove-ru");
  if (order !== "early confirm") tap(17, "ru", "yes-ru");
  return { e, observer, paths: [...measurements.flatMap(row => row.artifacts), ...observer.artifacts.map((a: any) => a.path)],
    coverage: (semantic = true) => actionCoverage(e, copy, normalAbsence, semantic) };
}

test("semantic action coverage retains all locale measurements and final observation without images", t => {
  const f = fixture(t);
  assert.deepEqual(f.coverage(), f.paths);
  assert.equal(f.coverage(false), null);
});
for (const order of ["late observer", "early confirm", "early cancel"]) test(`${order} blocks coverage with intact action membership`, t => {
  const { e, coverage } = fixture(t, order);
  assert.deepEqual(e.actions.map(a => a.id), Array.from({length:17}, (_, index) => index + 1));
  for (const row of e.cases) assert.deepEqual(row.actions, e.actions.filter(a => a.caseNumber === row.number).map(a => a.id));
  assert.equal(coverage(), null);
});
for (const [label, mutate] of [
  ["missing locale", (e: any) => e.actions = e.actions.filter((a: any) => a.context.locale !== "zh")],
  ["wrong coordinates", (e: any) => {
    const request = e.actions[1].artifacts[0];
    writeFileSync(request.path, JSON.stringify({ action: "tap", x: 99, y: 360 }));
    request.sha256 = createHash("sha256").update(readFileSync(request.path)).digest("hex");
  }],
  ["missing final observer", (e: any) => e.actions.splice(12, 1)],
  ["nonmember tap", (e: any) => e.cases[0].actions.splice(1, 1)],
  ["boot unverified", (e: any) => e.boots[0].semanticStatus = "unavailable"],
  ["functional measurement unavailable", (e: any) => e.cases[0].subchecks[0].status = "unavailable"],
  ["final removal unavailable", (e: any) => e.cases[1].subchecks[0].status = "unavailable"],
] as const) test(`${label} blocks semantic action coverage`, t => {
  const f = fixture(t);
  mutate(f.e);
  assert.equal(f.coverage(), null);
});
test("semantic coverage rejects partial admission, foreign authority and altered bytes", t => {
  const { e, coverage, observer } = fixture(t);
  e.regressionScenario = "final-uninstall";
  assert.throws(() => coverage(), /full27/);
  delete e.regressionScenario;
  observer.context.runtime.pid++;
  assert.throws(() => coverage(), /authority/);
  observer.context.runtime.pid--;
  writeFileSync(observer.args[1], "{}");
  assert.throws(() => coverage());
});
const ack = recoveryBootAck;
test("recovery ACK requires same independently verified boot and explicit full27 semantic admission",async()=>{
 const identity={bootId:"boot",priorBootId:"prior",state:"waiting"};
 for(const mode of [undefined,"full27"]){const result=JSON.parse(await ack(identity,{functionalMode:mode,ownership:async()=>{},verify:async()=>({status:"unavailable",semanticStatus:"passed",screenshot:null,after:"boot",verifiedBoot:"boot"}),current:async()=>({boot:"boot",bootCompleted:true})}));assert.equal(result.decision,mode?"accept":"reject");}
 for(const mutate of [(r:any)=>r.semanticStatus="unavailable",(r:any)=>r.screenshot="fake.png",(r:any)=>r.after="other",(r:any)=>r.verifiedBoot="other"]){const row={status:"unavailable",semanticStatus:"passed",screenshot:null,after:"boot",verifiedBoot:"boot"};mutate(row);assert.equal(JSON.parse(await ack(identity,{functionalMode:"full27",ownership:async()=>{},verify:async()=>row,current:async()=>({boot:"boot",bootCompleted:true})})).decision,"reject");}
 assert.equal(JSON.parse(await ack(identity,{functionalMode:"full27",ownership:async()=>{},verify:async()=>({status:"unavailable",semanticStatus:"passed",screenshot:null,after:"boot",verifiedBoot:"boot"}),current:async()=>({boot:"other",bootCompleted:true})})).decision,"reject");
});
