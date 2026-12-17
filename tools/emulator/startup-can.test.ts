import {test} from "node:test";
import assert from "node:assert/strict";
import {startupVehicleCanEvidence} from "./startup-can.ts";
const boot="00000000-0000-0000-0000-000000000001", session="a".repeat(32);
const authority={bootId:boot,sessionId:session,afterBootMs:1000};
function fixture():any {return {schema:2,source:"android:qg.canbus",status:"ready",boot_id:boot,guest_boot_id:boot,session_id:session,source_instance:"service:1",pid:333,revision:"2",clock:{domain:"android.elapsedRealtimeNanos",sampled_ns:"1000000001"},service_started_elapsed_ns:"1",transport:{registration:"registered",binder_alive:true},atomic_guest_state:false,values:{"vehicle_state.IVI_SOC_MODESET":{status:"observed",raw:5},"vehicle_state.HUM_VSP_FUNCTION_SW":{status:"observed",raw:1}}};}
test("independent getter proves both restored values only after backend readback",()=>{
 const r=startupVehicleCanEvidence(fixture(),authority);assert.equal(r.status,"passed");
 if(r.status==="passed") {assert.equal(r.coverage,"sampled-current-getters");assert.equal(r.writeAttribution,"not inferred");}
});
test("wrong boot, session and clock reject stale samples",()=>{
 for(const mutate of [(v:any)=>v.boot_id="other",(v:any)=>v.guest_boot_id="other",(v:any)=>v.session_id="other",(v:any)=>v.clock.sampled_ns="999999999",(v:any)=>v.clock.domain="host.monotonic",(v:any)=>v.service_started_elapsed_ns="2000000000"]) {const s=fixture();mutate(s);assert.throws(()=>startupVehicleCanEvidence(s,authority));}
});
test("stock reset values cannot pass as restored preferences",()=>{
 for(const name of Object.keys(fixture().values)) {const s=fixture();s.values[name].raw=2;assert.throws(()=>startupVehicleCanEvidence(s,authority),/restored state differs/);}
});
test("missing or unavailable getter is not a boolean false success",()=>{
 const s=fixture();delete s.values["vehicle_state.HUM_VSP_FUNCTION_SW"];assert.equal(startupVehicleCanEvidence(s,authority).status,"unavailable");
 assert.equal(startupVehicleCanEvidence({...fixture(),status:"not-ready"},authority).status,"unavailable");
});
test("dead or unregistered binder cannot provide ready evidence",()=>{
 for(const change of [{registration:"failed",binder_alive:true},{registration:"registered",binder_alive:false}]) assert.throws(()=>startupVehicleCanEvidence({...fixture(),transport:change},authority));
});
test("numeric or noncanonical nanoseconds and unsupported source fail closed",()=>{
 for(const mutate of [(s:any)=>s.clock.sampled_ns=1000000001,(s:any)=>s.clock.sampled_ns="01",(s:any)=>s.source="voboost-state",(s:any)=>s.atomic_guest_state=true,(s:any)=>s.revision="9223372036854775808"]) {const s=fixture();mutate(s);assert.throws(()=>startupVehicleCanEvidence(s,authority));}
});
const event=(seq:string,elapsed="10"):any=>({seq,source_instance:"service:1",kind:"state_applied",field:"vehicle_state.IVI_SOC_MODESET",method:"acc_on_reset",previous:1,raw:5,unchanged:false,utc_ms:"1000",elapsed_ns:elapsed});
test("attached journal with strictly increasing unique events stays a passing sample",()=>{
 const s=fixture();s.revision="3";s.history={oldest_seq:"1",latest_seq:"3",dropped_count:"0",next_cursor:{source_instance:"service:1",after_seq:"3"},has_more:false,gap:null};
 s.events=[event("1"),event("2","10"),event("3","20")];
 assert.equal(startupVehicleCanEvidence(s,authority).status,"passed");
});
test("empty attached journal with a valid current getter stays a passing sample",()=>{
 const s=fixture();s.events=[];
 assert.equal(startupVehicleCanEvidence(s,authority).status,"passed");
});
test("equal producer timestamps are one clock, not a false rejection",()=>{
 const s=fixture();s.revision="3";s.events=[event("1","10"),event("2","10"),event("3","10")];
 assert.equal(startupVehicleCanEvidence(s,authority).status,"passed");
});
// Authoritative producer kinds and their exact shapes come from the emitting service:
// CanBusState/CanBusStubService/BaseCanBusComponent (see the startup-can.ts header), not
// from which kinds happened to appear in an early captured receipt.
const kindCases:[string,any][]=[
 ["service_started",{seq:"2",kind:"service_started",utc_ms:"1000",elapsed_ns:"10"}],
 ["registration",{seq:"2",kind:"registration",field:"transport.registration",raw:1,utc_ms:"1000",elapsed_ns:"10"}],
 ["state_requested",{seq:"2",kind:"state_requested",field:"acc",raw:2,previous:0,unchanged:false,utc_ms:"1000",elapsed_ns:"10"}],
 ["state_applied",{seq:"2",kind:"state_applied",field:"vehicle_state.IVI_SOC_MODESET",raw:5,previous:1,unchanged:false,utc_ms:"1000",elapsed_ns:"10"}],
 ["write_received",{seq:"2",kind:"write_received",write_id:"42",field:"vehicle_state.IVI_SOC_MODESET",raw:5,caller_uid:1000,caller_pid:123,initiator_product:"unknown",utc_ms:"1000",elapsed_ns:"10"}],
 ["feedback_dispatch",{seq:"2",kind:"feedback_dispatch",field:"vehicle_state.IVI_SOC_MODESET",raw:5,method:"onVehicleStateChanged",callback:"78c70ce",utc_ms:"1000",elapsed_ns:"10"}],
 ["feedback_sent",{seq:"2",kind:"feedback_sent",field:"acc",raw:2,method:"onAccStateChanged",callback:"78c70ce",write_id:"42",utc_ms:"1000",elapsed_ns:"10"}],
 ["feedback_failed",{seq:"2",kind:"feedback_failed",field:"acc",raw:2,method:"onAccStateChanged",callback:"78c70ce",utc_ms:"1000",elapsed_ns:"10"}],
 ["callback_registration",{seq:"2",kind:"callback_registration",callback:"78c70ce",utc_ms:"1000",elapsed_ns:"10"}],
 ["callback_removal",{seq:"2",kind:"callback_removal",callback:"78c70ce",utc_ms:"1000",elapsed_ns:"10"}],
 ["callback_death",{seq:"2",kind:"callback_death",callback:"78c70ce",utc_ms:"1000",elapsed_ns:"10"}],
];
test("every authoritative producer kind and shape passes without false rejections",()=>{
 for(const [kind,shape] of kindCases) {
  const s=fixture();s.revision="2";s.events=[{...shape,source_instance:"service:1"}];
  assert.equal(startupVehicleCanEvidence(s,authority).status,"passed",kind);
 }
});
test("duplicated or unordered journal events are rejected",()=>{
 for(const events of [[event("1"),event("1")],[event("2"),event("1")]]) {const s=fixture();s.revision="3";s.events=events;assert.throws(()=>startupVehicleCanEvidence(s,authority),/duplicated or unordered/);}
});
test("events past the sampled authority fence are rejected",()=>{
 const s=fixture();s.revision="2";s.events=[event("3")];
 assert.throws(()=>startupVehicleCanEvidence(s,authority),/fence/);
});
test("only authoritative journal event kinds are accepted",()=>{
 for(const kind of ["error","",null,"state_apply","acc_on_reset"]) {
  const s=fixture();s.revision="2";s.events=[{...event("2"),kind}];
  assert.throws(()=>startupVehicleCanEvidence(s,authority),/kind/);
 }
});
test("full signed Java int bus values pass, out-of-range values do not",()=>{
 for(const [raw,previous] of [[-1,-2147483648],[2147483647,0]] as [number,number][]) {
  const s=fixture();s.revision="2";
  s.events=[{...event("2"),raw,previous,unchanged:previous===raw}];
  assert.equal(startupVehicleCanEvidence(s,authority).status,"passed",`raw=${raw}`);
 }
 for(const mutate of [(e:any)=>e.raw=1e100,(e:any)=>e.raw="five",(e:any)=>e.raw=2147483648,(e:any)=>e.raw=1.5,(e:any)=>e.raw=NaN,(e:any)=>{delete e.raw},(e:any)=>e.previous=1e100,(e:any)=>{e.previous=2147483648}] ) {
  const s=fixture();s.revision="2";s.events=[event("2")];mutate(s.events[0]);
  assert.throws(()=>startupVehicleCanEvidence(s,authority));
 }
});
test("Long fields are canonical signed64 decimals without type coercion",()=>{
 const longMax="9223372036854775807";
 const s=fixture();s.revision=longMax;
 s.events=[{...event(longMax),raw:-1,previous:-1,unchanged:true,write_id:longMax,utc_ms:longMax,elapsed_ns:"1000000001"}];
 assert.equal(startupVehicleCanEvidence(s,authority).status,"passed");
 for(const mutate of [(e:any)=>e.seq="0",(e:any)=>e.seq="9223372036854775808",(e:any)=>e.seq="18446744073709551615",(e:any)=>e.utc_ms="9223372036854775808",(e:any)=>{delete e.utc_ms},(e:any)=>e.write_id=42,(e:any)=>e.write_id="42x",(e:any)=>e.write_id="0",(e:any)=>e.write_id="9223372036854775808",(e:any)=>e.elapsed_ns=-1,(e:any)=>e.elapsed_ns="1000000002",(e:any)=>e.unchanged="yes",(e:any)=>e.callback=5,(e:any)=>e.method="",(e:any)=>e.source_instance="foreign",(e:any)=>e.seq="x"]) {
  const t=fixture();t.events=[event("2")];mutate(t.events[0]);
  assert.throws(()=>startupVehicleCanEvidence(t,authority));
 }
});
test("required producer fields of each kind are not optional",()=>{
 const requiredMessage:Record<string,RegExp>={write_id:/write/,field:/field/,raw:/raw/,caller_uid:/caller_uid/,caller_pid:/caller_pid/,initiator_product:/initiator_product/,method:/method/,callback:/callback/};
 for(const missing of ["write_id","field","raw","caller_uid","caller_pid","initiator_product"]) {
  const s=fixture();s.revision="2";
  const e:any={seq:"2",source_instance:"service:1",kind:"write_received",write_id:"42",field:"vehicle_state.IVI_SOC_MODESET",raw:5,caller_uid:1000,caller_pid:123,initiator_product:"unknown",utc_ms:"1000",elapsed_ns:"10"};
  delete e[missing];s.events=[e];
  assert.throws(()=>startupVehicleCanEvidence(s,authority),requiredMessage[missing]);
 }
 for(const missing of ["field","raw","method","callback"]) {
  const s=fixture();s.revision="2";
  const e:any={seq:"2",source_instance:"service:1",kind:"feedback_failed",field:"acc",raw:2,method:"onAccStateChanged",callback:"78c70ce",utc_ms:"1000",elapsed_ns:"10"};
  delete e[missing];s.events=[e];
  assert.throws(()=>startupVehicleCanEvidence(s,authority),requiredMessage[missing]);
 }
});
test("journal events must follow one monotonic clock",()=>{
 const s=fixture();s.revision="3";s.events=[event("1","20"),event("2","10")];
 assert.throws(()=>startupVehicleCanEvidence(s,authority),/monotonic/);
});
test("state_applied may omit previous when the producer journals an unbased application",()=>{
 const s=fixture();s.revision="2";
 s.events=[{seq:"2",source_instance:"service:1",kind:"state_applied",field:"acc",raw:2,utc_ms:"1000",elapsed_ns:"10"}];
 assert.equal(startupVehicleCanEvidence(s,authority).status,"passed");
});
test("malformed journals fail closed",()=>{
 for(const events of [null,"journal",{}]) assert.throws(()=>startupVehicleCanEvidence({...fixture(),events},authority));
});
