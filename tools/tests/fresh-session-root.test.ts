import test from "node:test";
import assert from "node:assert/strict";
import { createUiAdapter } from "../../release/emulator-gate.ts";
function fixture({initial=true,action="open-settings",active=false,writer=false,fault=false,boot=null,ownFailure=false,cliFailure=false}={}) {
 const events=[];const evidence={activeOperation:active?{}:null,actions:[]};
 const run = createUiAdapter({ evidence, native: null, frozen: { package: "kit" }, monitorLive: () => {},
   state: { nativeBootReadDeadline: null, initialSettingsNavigation: initial, currentBoot: boot, snapshotBoot: null,
     firstBootCaptureDeadline: null, snapshotReadbackDeadline: null, installerActive: writer, installerRebootCapture: false,
     installerMonitorStopped: false, faultLive: fault ? () => {} : null, runtime: {}, serial: "emulator-5554", language: "en" } as any,
   readRequest: () => JSON.stringify({ action }),
   ownership: async () => { events.push("ownership"); if (ownFailure) throw Error("lease changed"); },
   probe: async () => { events.push("probe"); throw Error("guard-root exit73"); },
   record: async () => { events.push("cli"); if (cliFailure) throw Error("CLI failed"); evidence.actions.push({id:1}); return {exitCode:0,actionId:1,stdout:"",stderr:""}; },
 });
 return{events,run:()=>run({args:["--emulator-check","request"],timeoutMs:240000})};
}
test("initial purposeful Settings navigation reaches closed CLI exactly once",async()=>{const f=fixture();await f.run();assert.deepEqual(f.events,["ownership","cli"]);});
for(const opts of [{active:true},{writer:true},{fault:true},{boot:"boot-a"},{action:"key"},{action:"snapshot"}]) test("initial phase refuses "+JSON.stringify(opts),async()=>{const f=fixture(opts);await assert.rejects(f.run(),/requires no host writer|active transaction/);assert.deepEqual(f.events,[]);});
test("ownership failure refuses CLI",async()=>{const f=fixture({ownFailure:true});await assert.rejects(f.run(),/lease changed/);assert.deepEqual(f.events,["ownership"]);});
test("CLI failure remains terminal without root retries",async()=>{const f=fixture({cliFailure:true});await assert.rejects(f.run(),/CLI failed/);assert.deepEqual(f.events,["ownership","cli"]);});
test("normal post-preparation navigation retains mandatory boot probe",async()=>{const f=fixture({initial:false});await assert.rejects(f.run(),/guard-root/);assert.deepEqual(f.events,["probe"]);});
