import assert from "node:assert/strict";
import test from "node:test";
import { readFileSync, mkdirSync, mkdtempSync, writeFileSync, rmSync } from "node:fs";
import { createHash } from "node:crypto";
import { join } from "node:path";
import { authorityReaders } from "../../release/emulator-gate.ts";
const root = new URL("../../src/inject/", import.meta.url).pathname;
const endpoint = JSON.parse(readFileSync(join(root,"daemon/tests/fixtures/current-endpoint146.json"),"utf8")).accepted;
const digest = bytes => createHash("sha256").update(bytes).digest("hex");
const files = {"/fixture/agents.json":Buffer.from("catalog"),"/fixture/voboost.json":Buffer.from("manifest")};
const catalog = [{id:"vehicle-drive-forced-ev",targets:[{process:"com.qinggan.systemservice"}]}];
function observation(legacy: boolean) {
  const revision = endpoint.desiredDocumentGeneration;
  const status = {releaseIdentity:"beta1",manifestSha256:digest(files["/fixture/voboost.json"]),generationId:endpoint.generationId,catalogSha256:digest(files["/fixture/agents.json"]),injections:[{id:"settings",process:"com.qinggan.app.setting",state:"active",documentGeneration:revision,currentEndpoint:endpoint},{id:"vehicle-drive-forced-ev",process:"com.qinggan.systemservice",state:"active",documentGeneration:revision,currentEndpoint:endpoint}],schemaVersion:1};
  if (legacy) for (const row of status.injections) delete row.currentEndpoint;
  let json = JSON.stringify(status);
  if (legacy) json=json.replaceAll(`"documentGeneration":"${revision}"`,`"documentGeneration":${revision}`);
  const record = {schemaVersion:1,sequence:2,timestamp:"2026-10-13T00:00:00Z",level:"info",component:"runtime",source:{kind:"daemon"},message:"desired-snapshot-queued",fields:{process:"com.qinggan.systemservice",targetPid:endpoint.targetPid,targetStarttime:endpoint.targetStarttime,endpointEpoch:endpoint.endpointEpoch,generationId:endpoint.generationId,catalogSha256:status.catalogSha256,documentGeneration:revision,snapshotSha256:"c".repeat(64),frames:"D",sourceLanguage:"ru"}};
  return {boot:endpoint.acceptedStatus.receipt.bootId,body:`\noem-target-processes:\nPID NAME\n${endpoint.targetPid} com.qinggan.systemservice\n3311 com.qinggan.app.setting\nandroid-art-fatal-context:\nresident-status:\n/data/voboost/status.json\n${json}\n`,logData:{records:[record]}};
}
for (const legacy of [false,true]) test(`actual layout and vehicle readers preserve ${legacy?"legacy numeric":"producer quoted"} revision exactly`,t=>{
  mkdirSync("build/unit-fixtures", { recursive: true });
  const closure = mkdtempSync("build/unit-fixtures/authority-");
  t.after(() => rmSync(closure, {recursive:true}));
  writeFileSync(join(closure,"agents.json"), files["/fixture/agents.json"]);
  writeFileSync(join(closure,"voboost.json"), files["/fixture/voboost.json"]);
  const { layoutAuthority:layout, vehicleAuthority:vehicle } = authorityReaders({closure},{releaseIdentity:"beta1"},catalog);
  const observed=observation(legacy),baseline={boot:observed.boot,logData:{records:[]}};
  assert.equal(layout(baseline,observed).targetPid,"3311");
  assert.throws(()=>vehicle(baseline,{...observed,body:observed.body.replace(`${endpoint.targetPid} com.qinggan`,"666 com.qinggan")},"fev"), /endpoint, lifetime/);
  assert.equal(layout(baseline,observed).documentGeneration,endpoint.desiredDocumentGeneration);
  assert.equal(vehicle(baseline,observed,"fev").documentGeneration,endpoint.desiredDocumentGeneration);
  assert.throws(()=>vehicle(baseline,{...observed,logData:{records:[]}},"fev"),/endpoint, lifetime or desired revision missing/);
});
