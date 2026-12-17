import test from "node:test";
import assert from "node:assert/strict";
import {mkdirSync,mkdtempSync,rmSync,writeFileSync} from "node:fs";
import {join} from "node:path";
import {createHash} from "node:crypto";
import {selectStartupMode} from "../../release/emulator-gate.ts";
const boot="11111111-1111-1111-1111-111111111111",hash=createHash('sha256').update('manifest').digest('hex');
function makeBody(){const r={schemaVersion:1,releaseIdentity:"beta1",manifestSha256:hash,generationId:hash,catalogSha256:hash,startupMode:"interface",state:"ready",killed:false,panic:false,injections:[{id:"settings",process:"settings",state:"active",lifecycleGeneration:"3"}]};return `\nresident-status:\n/data/voboost/status.json\n${JSON.stringify(r)}\ncurrent-process-identities:\nschemaVersion=1\nbootId=${boot}\nenforcing=Enforcing\nprocess=voboost-inject pid=23 starttime=345 argv0=/data/voboost/voboost-inject\nprocess=com.qinggan.app.setting pid=42 starttime=456 argv0=com.qinggan.app.setting\nbootIdAfter=${boot}\nenforcingAfter=Enforcing\nbootCompletedAfter=1\ncurrent-process-identities-end=complete\n`;}
test("actual selectStartup accepts saved none without applying none in current boot",async t=>{
  const parent=join(process.cwd(),"build/unit-fixtures");mkdirSync(parent,{recursive:true});
  const closure=mkdtempSync(join(parent,"startup-"));t.after(()=>rmSync(closure,{recursive:true}));
  writeFileSync(join(closure,"voboost.json"),"manifest");
  let selected=false,readbacks=0;
  const state={language:"en",startup:"interface",serial:"emulator-5566"};
  const pkg="com.qinggan.app.setting";
  await selectStartupMode({state,c:{closure},manifest:{releaseIdentity:"beta1"},copy:{languages:{en:{startup:[{value:"none",label:"None"}]}}},
    inspect:async()=>({boot,body:makeBody()}),top:async()=>{},ui:{snapshot:async()=>[
      {packageName:pkg,checkable:true,text:"None",checked:selected,enabled:true,bounds:[0,0,100,100]},
      {packageName:pkg,text:"Voboost",checked:true}],tap:async()=>{selected=true;}},
    cli:async args=>{assert.deepEqual(args,["--status"]);readbacks++;return {exitCode:0,stderr:"",stdout:JSON.stringify({deviceSerial:state.serial,installedVersion:"beta1",contentRelation:"same",daemonStatus:"running",activeGeneration:hash,startupMode:"none"})};},
  },"none");
  assert.equal(selected,true);assert.equal(readbacks,1);assert.equal(state.startup,"none");
});
