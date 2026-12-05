import assert from "node:assert/strict";
import test from "node:test";
import { residentStatusShape } from "../emulator/functional-observations.ts";

// The operator pause command publishes an explicit admission. A sound daemon reports
// state "paused" exactly while that field says "paused"; a retained older document may omit it.
function resident(): any {
  return {schemaVersion:1, releaseIdentity:"1.0.0-beta1", manifestSha256:"a".repeat(64), generationId:"b".repeat(64),
    catalogSha256:"c".repeat(64), startupMode:"interface", state:"ready", killed:false, panic:false, injections:[], executors:[]};
}

test("resident status accepts the explicit injection admission only with an agreeing daemon state", () => {
  const retained = resident();
  residentStatusShape(retained);
  const open = resident(); open.injectionAdmission = "open";
  residentStatusShape(open);
  const paused = resident(); paused.state = "paused"; paused.injectionAdmission = "paused";
  residentStatusShape(paused);
  // A real fault keeps its own state whichever admission is published.
  const fault = resident(); fault.state = "degraded"; fault.injectionAdmission = "paused";
  residentStatusShape(fault);
  for (const [state, admission] of [["ready", "paused"], ["paused", "open"], ["paused", undefined], ["ready", "held"], ["paused", true]] as const) {
    const changed = resident();
    changed.state = state;
    if (admission !== undefined) changed.injectionAdmission = admission;
    else delete changed.injectionAdmission;
    assert.throws(() => residentStatusShape(changed), /resident status typed shape differs/u, `${state}/${String(admission)}`);
  }
});
