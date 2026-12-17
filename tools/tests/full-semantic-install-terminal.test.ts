import { mkdirSync, mkdtempSync, readFileSync, realpathSync, rmSync, statSync } from "node:fs";
import test from "node:test";
import assert from "node:assert/strict";
import { finishInstall, runCase, Unavailable } from "../../release/emulator-gate.ts";
import { createHash } from "node:crypto";
import { join } from "node:path";
import { fullFunctionalCase } from "../emulator/full-semantic.ts";

async function run({fullSemantic, boot, installedStatus, cliFailure, rebootCount = 1}: any) {
  mkdirSync("build/unit-fixtures", { recursive:true });
  const output = mkdtempSync(join(realpathSync("build/unit-fixtures"), "terminal-"));
  try {
    const row: any = {number:1,status:"not-run",subchecks:[],reason:""};
    const evidence = {boots:[]};
    let statusReads = 0;
    const body = () => finishInstall({ fullSemantic, bootCheck:async()=>boot, evidence,
      state:{caseNumber:1,serial:"emulator-5566",startup:"interface"} as any, before:"prior", seen:new Set([1]),
      bootObservation:async()=>({boot:"current",bootCompleted:true,rebootCount,actionId:1,finishedMonotonicNs:"1"}),
      manifest:{releaseIdentity:"1.0.0-beta1"}, ownership:async()=>{}, c:{closure:output},
      cli:async args=>{
        statusReads++; assert.deepEqual(args,["--status"]);
        if(cliFailure) throw cliFailure;
        return {exitCode:0,stderr:"",stdout:JSON.stringify(installedStatus)};
      },
    });
    const decision = await runCase(row, { fullSemantic, deferred:true }, body,
      (id,status,reason,artifacts=[])=>row.subchecks.push({id,status,reason,artifacts}), output);
    assert.equal(decision, row.status === "failed" ? "stop" : "continue");
    if (row.status === "failed" || cliFailure) {
      const [file] = row.subchecks.at(-1).artifacts;
      const bytes = readFileSync(file);
      const digest = createHash("sha256").update(bytes).digest("hex");
      assert.equal(file, join(output, `case-1-stack-${digest}.json`));
      assert.equal(statSync(file).mode & 0o777, 0o600);
      const stack = JSON.parse(bytes.toString());
      assert.deepEqual(Object.keys(stack), ["caseNumber", "frames"]);
      assert.equal(stack.caseNumber, 1);
      assert.ok(Array.isArray(stack.frames));
      assert.ok(!bytes.toString().includes(output));
    }
    return { row, evidence, statusReads, semanticPassed: fullFunctionalCase(row) };
  } finally { rmSync(output, {recursive:true}); }
}
const healthy = {deviceSerial:"emulator-5566",installedVersion:"1.0.0-beta1",contentRelation:"same",health:"healthy"};
const deferredBoot = {status:"unavailable",semanticStatus:"passed",screenshot:null,reason:"Readiness, Enforcing, boot identity and fresh UI hierarchy passed; image capture deferred"};
test("full27 installed case reaches completed bookkeeping with verified deferred images", async () => {
  const result = await run({fullSemantic:true,boot:deferredBoot,installedStatus:healthy});
  assert.equal(result.statusReads,1);
  assert.equal(result.row.status,"unavailable");
  assert.equal(result.semanticPassed,true);
  assert.deepEqual(result.row.subchecks.map((c:any)=>[c.id,c.status]), [["full-case-program-completed","passed"]]);
});
for(const [name, boot] of [
  ["genuine failed boot", {...deferredBoot,status:"failed"}],
  ["unavailable semantic observation", {...deferredBoot,semanticStatus:"unavailable"}],
  ["missing semantic observation", {status:"unavailable",screenshot:null,reason:"not observed"}],
  ["unexpected image claim", {...deferredBoot,screenshot:"unexpected.png"}],
]) test(name+" never completes the installed case", async()=>{
  const result=await run({fullSemantic:true,boot,installedStatus:healthy});
  assert.equal(result.statusReads,0);
  assert.equal(result.row.status,"failed");
  assert.equal(result.semanticPassed,false);
  assert.ok(!result.row.subchecks.some((c:any)=>c.id==="full-case-program-completed"));
});
test("deferred images are not accepted outside explicit full27",async()=>{
  const result=await run({fullSemantic:false,boot:deferredBoot,installedStatus:healthy});
  assert.equal(result.row.status,"failed"); assert.equal(result.statusReads,0);
});
for(const [name,context] of [
  ["wrong installed identity", {installedStatus:{...healthy,contentRelation:"different"}}],
  ["unavailable installed status", {cliFailure:new Unavailable("status unavailable")}],
  ["failed installed status", {cliFailure:new Error("status failed")}],
])test(name+" cannot acquire completion merely from a semantic boot",async()=>{
  const result=await run({fullSemantic:true,boot:deferredBoot,installedStatus:healthy,...context});
  assert.equal(result.semanticPassed,false);
  assert.ok(!result.row.subchecks.some((c:any)=>c.id==="full-case-program-completed"));
  assert.equal(result.row.status,name.startsWith("unavailable")?"unavailable":"failed");
});
test("ordinary visual-passed boot retains existing non-full27 case behavior",async()=>{
  const result=await run({fullSemantic:false,boot:{status:"passed"},installedStatus:healthy});
  assert.equal(result.row.status,"passed");assert.equal(result.statusReads,1);
});

test("missing intermediate reboot is independently retained as unavailable", async () => {
  const { evidence } = await run({fullSemantic:true,boot:deferredBoot,installedStatus:healthy,rebootCount:2});
  assert.deepEqual(evidence.boots.map(b=>[b.kind,b.status]), [["installer-2","unavailable"]]);
});
