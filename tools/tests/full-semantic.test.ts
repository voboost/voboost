import test from "node:test";
import assert from "node:assert/strict";
import { caseSubcheck, createRecorder, Unavailable } from "../../release/emulator-gate.ts";
import { mkdirSync, mkdtempSync, realpathSync, rmSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { FULL_CASE_ORDER, FULL_REQUIRED, fullSemanticSummary, fullVisualOnly } from "../emulator/full-semantic.ts";
const fixture = () => ({functionalMode:"full27",imageCapture:"deferred",passed:false,sourceAdmission:{status:"passed"},preparation:{status:"passed"},fixtureCleanup:{status:"passed"},activeOperation:null,
  boots:[{status:"unavailable",semanticStatus:"passed",screenshot:null}],
  cases:FULL_CASE_ORDER.map(number=>({number,status:"unavailable",subchecks:[...FULL_REQUIRED[number],"full-case-program-completed"].map(id=>({id,status:"passed",artifacts:["host-fixture-only"]}))}))});
test("exact 27 functional programs accept only semantic scope",()=>{
 const summary=fullSemanticSummary(fixture());assert.equal(summary.semanticFullAcceptance,true);
 assert.equal(summary.passed,false);assert.equal(summary.fullAcceptance,false);assert.equal(summary.visualAcceptance,false);
 assert.equal(summary.publication,"forbidden");assert.equal(summary.requiredCases.length,27);
});
for(const number of FULL_CASE_ORDER) test(`case ${number}: missing/failed/unavailable required proof blocks acceptance`,()=>{
 for(const id of [...FULL_REQUIRED[number],"full-case-program-completed"]){
  for(const mode of ["missing","failed","unavailable","duplicate"]){const e=fixture(),row=e.cases.find(r=>r.number===number)!;const check=row.subchecks.find(c=>c.id===id)!;
   if(mode==="missing")row.subchecks=row.subchecks.filter(c=>c.id!==id);else if(mode==="duplicate")row.subchecks.push({...check});else check.status=mode;
   assert.equal(fullSemanticSummary(e).semanticFullAcceptance,false,`${number}:${id}:${mode}`);
  }
 }
});
test("unknown unavailable checks cannot be relabelled visual",()=>{
 const e=fixture();e.cases[0].subchecks.push({id:"unimplemented-required-check",status:"unavailable",artifacts:[]});
 assert.equal(fullSemanticSummary(e).semanticFullAcceptance,false);
 assert.equal(fullVisualOnly(27,"prepared-root-enforcing-package"),false);
 assert.equal(fullVisualOnly(25,"runtime-state-outage-retry-recovery"),false);
});
test("visual-only pending remains pending, never silently passes",()=>{
 const e=fixture(),row=e.cases.find(r=>r.number===9)!;row.subchecks.push({id:"visual-font-cyrillic",status:"unavailable",artifacts:[]});
 assert.equal(fullSemanticSummary(e).semanticFullAcceptance,true);row.subchecks.at(-1)!.status="passed";assert.equal(fullSemanticSummary(e).semanticFullAcceptance,false);
});
test("missing or mixed scope, boot, source, active writer and incomplete absence deny acceptance",()=>{
 for(const mutate of [
  (e:any)=>e.cases.pop(),(e:any)=>e.cases[0].number=2,(e:any)=>e.functionalMode=undefined,
  (e:any)=>e.regressionScenario="vehicle",(e:any)=>e.imageCapture=undefined,(e:any)=>e.passed=true,
  (e:any)=>e.sourceAdmission.status="unavailable",(e:any)=>e.activeOperation={},(e:any)=>e.preparation.status="unavailable",
  (e:any)=>e.fixtureCleanup.status="failed",(e:any)=>e.boots=[],(e:any)=>e.boots[0].semanticStatus="unavailable",
  (e:any)=>e.boots[0].status="passed",(e:any)=>e.boots[0].screenshot="fake.png",
 ]){const e=fixture();mutate(e);assert.equal(fullSemanticSummary(e).semanticFullAcceptance,false);}
});
test("only full27 defers image-only subchecks and preserves failure categories", async () => {
  for (const full of [false,true]) {
    const statuses: string[] = [];
    let calls = 0;
    const check = caseSubcheck(full, () => 9, (_,status) => statuses.push(status));
    await check("visual-font-cyrillic", async () => { calls++; });
    assert.equal(calls, full ? 0 : 1);
    await check("missing", async () => { throw new Unavailable("missing"); });
    await assert.rejects(check("broken", async () => { throw Error("broken"); }), /broken/);
    assert.deepEqual(statuses, [full ? "unavailable" : "passed", "unavailable", "failed"]);
  }
});

test("deferred recorder permits only the current keyboard crop", async t => {
  mkdirSync("build/unit-fixtures", {recursive:true});
  const output = mkdtempSync(join(realpathSync("build/unit-fixtures"), "crop-"));
  t.after(()=>rmSync(output,{recursive:true}));
  const file = join(output,"request.json");
  const scope = {directory:output,rect:{x:1,y:2,width:3,height:4}};
  const request = {op:"session.screenshot",session:{id:"owned"},artifact_dir:output,screens:["primary"],rect:scope.rect};
  const state:any = {keyboardCaptureScope:scope,caseNumber:8,firstBootCaptureDeadline:null,snapshotReadbackDeadline:null,settingsNavigationDeadline:null};
  const evidence = {actions:[],cases:[]};
  let calls = 0;
  const dispatch = (deferred:boolean, value:any) => {
    writeFileSync(file,JSON.stringify(value));
    const record = createRecorder({deferred,state,evidence,c:{output},nativeConfig:{executable:"voyemu"} as any,
      adapter:async()=>{ calls++; return {exitCode:0,stdout:"",stderr:""}; },persist:()=>{}});
    return record({executable:"voyemu",args:["test","--root",output,"--request",file],timeoutMs:1000});
  };
  await dispatch(true, request);
  for (const change of [{artifact_dir:"elsewhere"},{screens:["secondary"]},{rect:{...scope.rect,width:4}}])
    await assert.rejects(dispatch(true,{...request,...change}), /image dispatch prohibited/);
  state.keyboardCaptureScope = null;
  await assert.rejects(dispatch(true,request), /image dispatch prohibited/);
  await dispatch(false,request);
  assert.equal(calls,2);
});

test("optional Paint diagnostics preserve unavailable without masking failure or unknown checks", () => {
  for (const number of [9, 19]) {
    const ids = number === 9 ? ["actual-cyrillic-font-provenance"] : ["moscow", "yo", "mixed-prefix", "mixed-latin", "mixed-yo"].map(prefix => prefix + "-font-provenance");
    for (const id of ids) for (const status of ["passed", "unavailable", "failed", "not-run"]) {
      const e=fixture(), row=e.cases.find(r=>r.number===number)!; row.subchecks.push({id,status,artifacts:["retained-diagnostic"]});
      assert.equal(fullSemanticSummary(e).semanticFullAcceptance, status === "passed" || status === "unavailable");
      row.subchecks.push({...row.subchecks.at(-1)!}); assert.equal(fullSemanticSummary(e).semanticFullAcceptance, false);
    }
    const e=fixture(), row=e.cases.find(r=>r.number===number)!; row.subchecks.push({id:ids[0]+"-unknown",status:"unavailable",artifacts:[]}); assert.equal(fullSemanticSummary(e).semanticFullAcceptance,false);
  }
});

import { requiredSubchecksPassed } from "../emulator/full-semantic.ts";
test("normal aggregate accepts only exact optional unavailable diagnostics in their parent case", () => {
  const ids = [[9, "actual-cyrillic-font-provenance"], ...["moscow", "yo", "mixed-prefix", "mixed-latin", "mixed-yo"].map(x => [19, x + "-font-provenance"])] as const;
  for (const [number,id] of ids) {
    for (const status of ["passed", "unavailable", "failed", "not-run"]) {
      const row = {number, subchecks:[{id, status}, {id:"mandatory-proof",status:"passed"}]};
      assert.equal(requiredSubchecksPassed(row), status === "passed" || status === "unavailable");
      row.subchecks.push({...row.subchecks[0]}); assert.equal(requiredSubchecksPassed(row),false);
    }
    for (const wrong of [1, number === 9 ? 19 : 9]) assert.equal(requiredSubchecksPassed({number:wrong,subchecks:[{id,status:"unavailable"}]}),false);
    assert.equal(requiredSubchecksPassed({number,subchecks:[{id:id+"-extra",status:"unavailable"}]}),false);
  }
  for (const id of ["actual-cyrillic-input", "moscow-and-yo-codepoints", "mixed-ru-en-codepoints", "visual-font-cyrillic", "visual-navi-input-spacing", "unknown"]) for (const number of [9,19]) assert.equal(requiredSubchecksPassed({number,subchecks:[{id,status:"unavailable"}]}),false);
  for (const row of [null,{}, {number:9,subchecks:[]}, {number:9,subchecks:[null]}, {number:9,subchecks:[{status:"passed"}]}]) assert.equal(requiredSubchecksPassed(row),false);
});
