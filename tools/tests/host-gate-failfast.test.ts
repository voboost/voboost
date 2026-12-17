import { readFileSync, writeFileSync, mkdirSync, mkdtempSync, existsSync, realpathSync, rmSync } from "node:fs";
import { join, dirname, resolve } from "node:path";
import { createHash } from "node:crypto";
import test, { type TestContext } from "node:test";
import assert from "node:assert/strict";
import { fixture, fixtureProduct, owningHostReply } from "./emulator-gate-fixture.ts";
import { runGate, runRegression, runFullSemanticGate, packageInventory, readDisablePolicy } from "../../release/emulator-gate.ts";
import { CLASSES } from "../emulator/agent-disable.ts";
const hash = (bytes: Buffer | string) => createHash("sha256").update(bytes).digest("hex");

for (const failure of ["skipped", "cache", "malformed copy", "none"]) {
  test(`host admission before runtime: ${failure}`, async () => {
    const c = fixture(), calls: string[] = [];
    const result = await runGate(c, async inv => {
      calls.push(inv.host ?? (inv.voyemu ? inv.args[4] : inv.args[0]));
      if (inv.args[0] === "--verify-package") return {exitCode:0,stdout:"1.0.0-beta1: exact offline closure verified",stderr:""};
      if (!inv.host) return {exitCode:1,stdout:"",stderr:"stop at runtime boundary"};
      const reply = owningHostReply(c, inv)!;
      const build = join(fixtureProduct(c), "src/agents/build");
      if (failure === "skipped") {
        const xml = join(build,"test-results/test",`TEST-${AGENT_TESTS[0]}.xml`);
        writeFileSync(xml,readFileSync(xml,"utf8").replace('skipped="0"','skipped="1"'));
      }
      if (failure === "cache") reply.stdout = reply.stdout.replace(":test", ":test FROM-CACHE");
      if (failure === "malformed copy") writeFileSync(join(build,"evidence/settings-copy.json"), "{}");
      return reply;
    });
    assert.deepEqual(calls, ["--verify-package","agents",...(failure === "none" ? ["status"] : [])]);
    assert.equal(result.passed,false);
    assert.ok(result.cases.every(row => row.status === "not-run"));
  });
}

test("invalid subsets and every destructive permit mismatch reject before dispatch", async () => {
  const c = fixture();
  const receiptFile = join(dirname(c.closure),"session.json");
  writeFileSync(receiptFile,"{}",{mode:0o600});
  const owned = {...c,nativeSession:{receiptFile,executable:join(c.voyemuRoot,"voyemu")}};
  const permit = {schemaVersion:1,operation:"full27-install-uninstall",packageSha256:packageInventory(c),
    dmgSha256:hash(readFileSync(c.dmg)),sessionReceiptSha256:hash(readFileSync(receiptFile)),
    sourceReceiptSha256:hash(readFileSync(join(dirname(c.closure),"receipt.json")))} as const;
  let calls = 0;
  const adapter = async () => { calls++; throw Error("unexpected dispatch"); };
  await assert.rejects(runFullSemanticGate(c, adapter, permit), /destructive admission/);
  for (const change of [{extra:true},{operation:"install"},...Object.keys(permit).filter(k=>k.endsWith("Sha256")).map(k=>({[k]:"0".repeat(64)}))])
    await assert.rejects(runFullSemanticGate(owned,adapter,{...permit,...change} as any), /full27/);
  for (const options of [{vehiclePart:"pw"},{imageCapture:"deferred",settingsPart:"postboot"},{filter:[14]}])
    await assert.rejects(runRegression(c,adapter,"vehicle",options as any));
  assert.equal(calls,0);
});

import { assertLocalHostCatalog, junit } from "../emulator/host-gates.ts";
test("local host catalog uses real local authority without source-build receipt",()=>{
 const value={schemaVersion:2,authority:"persistent-local-test-only",publication:"forbidden",artifactSet:{artifacts:[{component:"agents",file:"agents.json",sha256:"a".repeat(64)}]}};
 assert.doesNotThrow(()=>assertLocalHostCatalog(value,"a".repeat(64)));
 assert.throws(()=>assertLocalHostCatalog({...value,kind:"source-build",authority:undefined},"a".repeat(64)));
 assert.throws(()=>assertLocalHostCatalog(value,"b".repeat(64)));
});
test("local authority never masks failed JUnit",()=>{
 assert.throws(()=>junit("<testsuite name=\"example\" tests=\"1\" failures=\"1\" errors=\"0\" skipped=\"0\"><testcase name=\"bad\"><failure/></testcase></testsuite>","example"));
});

import { AGENT_HOST_ARGS, AGENT_TESTS, assertFreshHostExecutions } from "../emulator/host-gates.ts";
test("host gates rerun both report producers without forcing dependency rebuilds", () => {
  assert.deepEqual(AGENT_HOST_ARGS, ["--offline", "--no-daemon", "--console=plain", ":generateSettingsCopyEvidence", "--rerun", ":test", "--rerun", ...AGENT_TESTS.flatMap(name => ["--tests", name])]);
  assert(!AGENT_HOST_ARGS.includes("--rerun-tasks"));
});
test("fresh host execution excludes cached skipped missing or duplicate reports", () => {
 const fresh="> Task :generateSettingsCopyEvidence\n> Task :test\n";
 assert.doesNotThrow(()=>assertFreshHostExecutions(fresh));
 for (const state of ["UP-TO-DATE","FROM-CACHE","SKIPPED","NO-SOURCE","FAILED"]) {
  for(const task of [":test",":generateSettingsCopyEvidence"]) assert.throws(()=>assertFreshHostExecutions(fresh.replace(`> Task ${task}\n`,`> Task ${task} ${state}\n`)));
 }
 assert.throws(()=>assertFreshHostExecutions("> Task :test\n"));
 assert.throws(()=>assertFreshHostExecutions(fresh+"> Task :test\n"));
 assert.throws(()=>assertFreshHostExecutions("> Task :generateSettingsCopyEvidence\n> Task :testClasses\n"));
});

function policyFixture(t: TestContext, options: Record<string, boolean> = {}) {
  mkdirSync("build/unit-fixtures", {recursive:true});
  const output = mkdtempSync(join(realpathSync("build/unit-fixtures"), "policy-"));
  t.after(() => rmSync(output, {recursive:true}));
  const closure = join(output, "closure"); mkdirSync(closure);
  const catalog = Object.entries(CLASSES).map(([id,entryClass]) => ({ id, activation:{type:"checkbox"}, targets:[{entryClass}] }));
  const catalogPath = join(closure,"agents.json"), catalogBytes = JSON.stringify({agents:catalog});
  writeFileSync(catalogPath, catalogBytes);
  const sha256 = options.wrongCatalog ? "0".repeat(64) : hash(catalogBytes);
  const snapshot = { name:"product", head:"original" };
  const receipt: any = options.local ? {schemaVersion:2,authority:"persistent-local-test-only",publication:"forbidden",
    artifactSet:{artifacts:[{component:"agents",file:"agents.json",sha256}]}} :
    {schemaVersion:2,kind:"source-build",artifacts:{"agents.json":{sha256}},sources:[options.ciMismatch ? {...snapshot,head:"wrong"} : snapshot]};
  if (options.upgrade) { receipt.kind="source-build"; delete receipt.authority; receipt.publication="allowed"; }
  const path = join(output,options.local ? "local-build-evidence.json" : "receipt.json");
  if (!options.missing) writeFileSync(path,JSON.stringify(receipt));
  let admissions = 0, snapshots = 0;
  const result = readDisablePolicy(resolve(import.meta.dirname,"../.."), {closure,output,...(options.local ? {localArtifact:{verificationDelta:[]}} : {})}, catalog, {
    fullSourceAdmission: async () => {
      admissions++;
      if (admissions === 2) {
        if (options.drift) throw Error("full inventory drift");
        if (options.receiptDrift) writeFileSync(path,JSON.stringify({...receipt,changed:true}));
        if (options.catalogDrift) writeFileSync(catalogPath,"changed");
      }
    },
    snapshot: async () => (++snapshots === 2 && options.sourceDrift ? {...snapshot,head:"changed"} : snapshot) as any,
  });
  const file = join(output,"agent-disable-owning-policy.json");
  return {result, get admissions(){return admissions;}, get writes(){return existsSync(file) ? [JSON.parse(readFileSync(file,"utf8"))] : [];}};
}
test('disable policy local admission uses real evidence and both full inventories without CI receipt',async t=>{
 const fixture=policyFixture(t,{local:true});await fixture.result;
 assert.equal(fixture.admissions,2);assert.deepEqual(Object.values(fixture.writes[0].modes),["restart","restart","restart","restart","in-place","in-place"]);
 assert.equal(fixture.writes[0].sourceAuthority,'local-artifact');
 assert.equal(fixture.writes[0].publication,undefined);
});
for(const option of ['missing','wrongCatalog','drift','sourceDrift','receiptDrift','catalogDrift','upgrade'] as const) test(`disable policy local rejects ${option}`,async t=>{
 const fixture=policyFixture(t,{local:true,[option]:true});await assert.rejects(fixture.result);assert.equal(fixture.writes.length,0);
});
test('disable policy CI still requires exact source-build catalog and source snapshot',async t=>{
 const good=policyFixture(t);await good.result;assert.equal(good.admissions,0);assert.equal(good.writes[0].sourceAuthority,'source-build');
 const bad=policyFixture(t,{ciMismatch:true});await assert.rejects(bad.result,/sources differ/);assert.equal(bad.writes.length,0);
 const wrong=policyFixture(t,{wrongCatalog:true});await assert.rejects(wrong.result,/source-build catalog/);assert.equal(wrong.writes.length,0);
});
