import test from "node:test";
import assert from "node:assert/strict";
import { mkdirSync, mkdtempSync, realpathSync, rmSync } from "node:fs";
import { join } from "node:path";
import { installerFailure } from "../tests/installer-diagnostic-fixture.ts";
import { createProbe, createUiAdapter, languageDialogLoop } from "../../release/emulator-gate.ts";

const boot = "11111111-1111-1111-1111-111111111111";
function fixture(t, { receiptSerial = "emulator-5562", rejectOwnership = false, pending = false } = {}) {
  mkdirSync("build/unit-fixtures", { recursive: true });
  const output = mkdtempSync(join(realpathSync("build/unit-fixtures"), "probe-"));
  t.after(() => rmSync(output, { recursive: true }));
  let ownershipCalls = 0, records = 0;
  const own = async () => { ownershipCalls++; if (rejectOwnership) throw Error("runtime lease identity changed"); };
  const probe = createProbe({ ownership: own, c: { output, package: "/package" }, evidence: { actions: [] },
    state: { serial: "emulator-5562", installerActive: pending } as any,
    record: async () => {
      records++;
      if (pending) return { ...installerFailure("boot-observation failure reason=guard-root remote_exit=73 stdout_bytes=0 stderr_bytes=36\nEmulator acceptance failed: boot observation guard rejected: root\n"), actionId: records };
      return { exitCode: 0, stderr: "", actionId: records, stdout: JSON.stringify({ schemaVersion: 1, serial: receiptSerial,
        body: `bootCompleted=1\nbootId=${boot}\nenforcing=Enforcing\noperation:\n` }) };
    },
  });
  return { probe, own, counts: () => ({ ownershipCalls, records }) };
}
test("standalone probe retains fresh runtime ownership",async t=>{const f=fixture(t);assert.equal(await f.probe(),boot);assert.deepEqual(f.counts(),{ownershipCalls:1,records:1});});
test("same-action ownership avoids only the duplicated status",async t=>{const f=fixture(t);await f.own();assert.equal(await f.probe(true),boot);assert.deepEqual(f.counts(),{ownershipCalls:1,records:1});});
test("runtime mismatch rejects before any device probe",async t=>{const f=fixture(t,{rejectOwnership:true});await assert.rejects(f.probe(),/lease identity/);assert.equal(f.counts().records,0);});
test("receipt identity guard remains enforced",async t=>{const f=fixture(t,{receiptSerial:"foreign"});await assert.rejects(f.probe(true),/probe identity/);});
test("pending root retains new ownership validation before rejection",async t=>{const f=fixture(t,{pending:true});await f.own();await assert.rejects(f.probe(true),/not ready/);assert.deepEqual(f.counts(),{ownershipCalls:2,records:1});});
test("same-action adapter executes one owned boot probe and rejects active mutation",async()=>{
  let calls=0,records=0;const evidence={activeOperation:null,actions:[]};
  const run = createUiAdapter({ evidence, frozen: { package: "kit" }, native: null,
    state: { firstBootCaptureDeadline: null, snapshotBoot: boot, currentBoot: null } as any,
    ownership: async () => {}, monitorLive: () => {}, readRequest: () => JSON.stringify({ action: "tap" }),
    probe: async owned => { assert.equal(owned, true); calls++; return boot; },
    record: async () => { records++; evidence.actions.push({id:records,artifacts:[]}); return {exitCode:0,actionId:records,stdout:"",stderr:""}; },
  });
 const action={args:["--emulator-check","request"],timeoutMs:240000};
 assert.equal((await run(action)).exitCode,0);assert.equal(calls,1);assert.equal(records,1);
 evidence.activeOperation={};await assert.rejects(run(action),/active transaction lease retained/);assert.equal(calls,1);assert.equal(records,1);
});

function loopFixture({missingCaption=false,statusVersion="1.0.0-beta1"}={}) {
 const events=[],endpoints=[];let language=`ru`;
 const captions={buttonText:"remove",description:"description",confirmLabel:"confirm",cancelLabel:"cancel"};
 const scope={evidence:{actions:[]},copy:{languages:Object.fromEntries(["en","ru","zh"].map(l=>[l,{uninstall:captions}]))},state:{get language(){return language}},panel:async full=>events.push(["panel",language,full]),tapText:async text=>events.push(["tap",language,text]),ui:{snapshot:async()=>["description","confirm",...(missingCaption?[]:["cancel"])].map(text=>({packageName:"com.qinggan.app.setting",text}))},screenshot:async name=>events.push(["screenshot",name]),cli:async()=>({exitCode:0,stderr:"",stdout:JSON.stringify({installedVersion:statusVersion})}),manifest:{releaseIdentity:"1.0.0-beta1"},observations:async()=>({language}),setLanguage:async l=>{language=l;events.push(["set",l])},subcheck:async(id,f)=>f(),localeEndpoints:endpoints};
  return { run: () => languageDialogLoop(scope), events, endpoints };
}
test("all five switches retain full pre-dialog and post-cancel panels",async()=>{const f=loopFixture();await f.run();assert.deepEqual(f.events.filter(x=>x[0]==="set").map(x=>x[1]),["en","zh","ru","zh","en"]);assert.equal(f.events.filter(x=>x[0]==="panel").length,10);assert.ok(f.events.filter(x=>x[0]==="panel").every(x=>x[2]===true));assert.equal(f.events.filter(x=>x[0]==="tap"&&x[2]==="cancel").length,5);assert.equal(f.endpoints.length,5);});
test("missing dialog caption still fails before endpoint and cancellation",async()=>{const f=loopFixture({missingCaption:true});await assert.rejects(f.run(),/caption missing/);assert.equal(f.endpoints.length,0);assert.equal(f.events.filter(x=>x[0]==="tap"&&x[2]==="cancel").length,0);});
test("changed installed version after cancel still fails",async()=>{const f=loopFixture({statusVersion:"foreign"});await assert.rejects(f.run(),/changed installed version/);assert.equal(f.endpoints.length,0);});
