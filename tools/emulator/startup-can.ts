/** Independent current getter sample. This proves neither continuous state nor write attribution. */
export function startupVehicleCanEvidence(sample:any, authority:{bootId:string;sessionId:string;afterBootMs:number}) {
  const fail=(reason:string):never=>{throw new Error(`startup CAN ${reason}`);};
  // Decimal strings follow the host observation parser and the Java producer: canonical
  // digits without leading zeros, parsed as unsigned and bounded by signed int64
  // (Long.MAX_VALUE), so values above 2^63-1 never pass as the producer's Long fields.
  const signed64=9223372036854775807n;
  const decimal=(v:any):bigint=>{
    if(typeof v!=="string" || !/^(0|[1-9][0-9]*)$/.test(v) || BigInt(v)>signed64) fail("invalid clock or revision");
    return BigInt(v);
  };
  // Producer counters start at their first increment: journal seq and write id are both
  // ++sequence on a zero initial, so zero is not a value the producer can ever emit.
  const positive=(v:any):bigint=>{
    const parsed=decimal(v);
    if(parsed<1n) fail("invalid clock or revision");
    return parsed;
  };
  if(!Number.isSafeInteger(authority.afterBootMs) || authority.afterBootMs<0) fail("invalid readback anchor");
  if(sample?.schema!==2 || sample.source!=="android:qg.canbus") fail("source differs");
  if(sample.status!=="ready") return {status:"unavailable" as const,reason:"independent CAN source not ready"};
  if(sample.boot_id!==authority.bootId || sample.guest_boot_id!==authority.bootId || sample.session_id!==authority.sessionId) fail("boot or session differs");
  if(typeof sample.source_instance!=="string" || !sample.source_instance || sample.source_instance.length>1024
      || !Number.isInteger(sample.pid) || sample.pid<2 || sample.pid>2147483647
      || sample.clock?.domain!=="android.elapsedRealtimeNanos" || sample.transport?.registration!=="registered"
      || sample.transport.binder_alive!==true || sample.atomic_guest_state!==false) fail("source authority differs");
  const observed=decimal(sample.clock.sampled_ns), started=decimal(sample.service_started_elapsed_ns);
  decimal(sample.revision);
  if(started>observed || observed<BigInt(authority.afterBootMs)*1000000n) fail("sample precedes confirmed application");
  // A current-getter sample never needs replay coverage, but an attached event journal
  // must not carry erroneous or duplicated events past the sampled authority fence.
  // As in drawerOffJournal, history contains the cursor, not the events themselves.
  // The kinds and per-kind required fields below are the emitting service itself
  // (CanObservationJournal/CanBusState/BaseCanBusComponent/CanBusStubService) and the
  // host parser (runtime/can_observation.cpp), not the frequency in a captured sample:
  // every kind the producer can write is authoritative, and bus values are full signed
  // Java int (raw() in the host accepts the whole int32 range, -1 marks unavailable
  // values), while Long fields stay canonical decimal strings within signed int64.
  if(sample.events!==undefined) {
    if(!Array.isArray(sample.events)) fail("event journal differs");
    const revision=decimal(sample.revision);
    // Bus values are arbitrary Java int (Integer raw/previous in the producer).
    const int32=(v:any)=>Number.isSafeInteger(v)&&v>=-2147483648&&v<=2147483647;
    // Required fields of each authoritative kind, exactly as the producer writes them;
    // optional fields are checked whenever they are attached.
    const shape:Record<string,{require:string[]}> = {
      service_started:         {require:[]},
      registration:            {require:["field","raw"]},
      state_requested:         {require:["field","raw","previous","unchanged"]},
      state_applied:           {require:["field","raw"]},
      write_received:          {require:["write_id","field","raw","caller_uid","caller_pid","initiator_product"]},
      feedback_dispatch:       {require:["field","raw","method","callback"]},
      feedback_sent:           {require:["field","raw","method","callback"]},
      feedback_failed:         {require:["field","raw","method","callback"]},
      callback_registration:   {require:["callback"]},
      callback_removal:        {require:["callback"]},
      callback_death:          {require:["callback"]},
    };
    let previous:bigint|null=null, previousElapsed:bigint|null=null;
    for(const event of sample.events) {
      const seq=positive(event?.seq);
      if(event.source_instance!==sample.source_instance) fail("event source differs");
      if(seq>revision) fail("event sequence past the sampled authority fence");
      if(previous!==null && seq<=previous) fail("duplicated or unordered event sequence");
      if(typeof event.kind!=="string" || !Object.prototype.hasOwnProperty.call(shape,event.kind)) fail("event kind differs");
      const {require}=shape[event.kind];
      for(const name of require) if(event[name]===undefined || event[name]===null) fail(`event ${name} differs`);
      if(event.field!==undefined && (typeof event.field!=="string" || !event.field)) fail("event field differs");
      if(event.raw!==undefined && !int32(event.raw)) fail("event raw differs");
      if(event.previous!==undefined && !int32(event.previous)) fail("event previous differs");
      // The producer journals previous and unchanged only together, and unchanged is
      // exactly previous.equals(raw) in the emitting service.
      if((event.previous===undefined)!==(event.unchanged===undefined)) fail("event change flag differs");
      if(event.unchanged!==undefined && typeof event.unchanged!=="boolean") fail("event change flag differs");
      if(event.previous!==undefined && event.raw!==undefined && event.unchanged!==(event.previous===event.raw)) fail("event change flag differs");
      if(event.write_id!==undefined && (typeof event.write_id!=="string" || positive(event.write_id)<1n)) fail("event write differs");
      if(event.caller_uid!==undefined && !int32(event.caller_uid)) fail("event caller differs");
      if(event.caller_pid!==undefined && !int32(event.caller_pid)) fail("event caller differs");
      if(event.initiator_product!==undefined && (typeof event.initiator_product!=="string" || !event.initiator_product)) fail("event caller differs");
      if(event.method!==undefined && (typeof event.method!=="string" || !event.method)) fail("event method differs");
      if(event.callback!==undefined && (typeof event.callback!=="string" || !event.callback)) fail("event callback differs");
      decimal(event.utc_ms);
      const elapsed=decimal(event.elapsed_ns);
      if(elapsed<started || elapsed>observed) fail("event clock differs");
      if(previousElapsed!==null && elapsed<previousElapsed) fail("event clock not monotonic");
      previous=seq; previousElapsed=elapsed;
    }
  }
  const expected={"vehicle_state.IVI_SOC_MODESET":5,"vehicle_state.HUM_VSP_FUNCTION_SW":1};
  for(const [name,raw] of Object.entries(expected)) {
    const value=sample.values?.[name];
    if(value?.status!=="observed" || !Number.isInteger(value.raw)) return {status:"unavailable" as const,reason:`independent getter unavailable: ${name}`};
    if(value.raw!==raw) fail(`restored state differs: ${name}`);
  }
  return {status:"passed" as const,coverage:"sampled-current-getters",bootId:authority.bootId,
    sourceInstance:sample.source_instance,pid:sample.pid,revision:sample.revision,
    observedAtBootNs:sample.clock.sampled_ns,afterConfirmedApplicationBootMs:authority.afterBootMs,
    forcedEv:true,pedestrianWarning:false,writeAttribution:"not inferred"};
}
