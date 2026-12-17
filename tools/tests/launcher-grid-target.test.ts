import test from "node:test";
import assert from "node:assert/strict";
import { launcherBoundary, moveLauncherPage, dragLauncherFixture, createLauncherGrid } from "../../release/emulator-gate.ts";
import {readFileSync} from "node:fs";
import {launcherItems} from "../../release/emulator-gate.ts";
import {InstallerUi,parseUi,launcherDock,validateRequest} from "../emulator/installer-ui.ts";
const xml=readFileSync(new URL("fixtures/launcher133-187.xml",import.meta.url),"utf8");
const nodes=parseUi(xml);
const grid=nodes.find(n=>n.resource==="com.qinggan.app.launcher:id/all_app_view"&&n.windowRef?.type===1)!;
function ui(){const value=Object.create(InstallerUi.prototype);value.nodes=nodes;value.observed=new WeakSet(nodes);return value;}
test("actual launcher snapshot explicitly binds gesture to app grid, not coordinate-selected pager",()=>{
 const value=ui();const authority=value.gestureAuthority(grid);
 assert.equal(authority.expectedTarget.resource,"com.qinggan.app.launcher:id/all_app_view");
 assert.equal(authority.expectedTarget.packageName,"com.qinggan.app.launcher");
 assert.equal(authority.expectedTarget.windowId,grid.windowRef!.id);
 assert.equal(authority.expectedTarget.bounds,`[${grid.rawBounds![0]},${grid.rawBounds![1]}][${grid.rawBounds![2]},${grid.rawBounds![3]}]`);
});
test("explicit authority rejects foreign clones, consumed captures, disabled and invisible nodes",()=>{
 const value=ui();assert.throws(()=>value.gestureAuthority({...grid}),/stale or foreign/);
 value.observed=new WeakSet();assert.throws(()=>value.gestureAuthority(grid),/stale or foreign/);
 for(const patch of [{enabled:false},{visibleToUser:false}]){const changed={...grid,...patch};const owner=ui();owner.observed=new WeakSet([changed]);assert.throws(()=>owner.gestureAuthority(changed),/stale or foreign/);}
});
for (const native of [true, false]) test(`launcher gestures bind the fresh grid and final fixture node (native=${native})`, async () => {
  const calls: any[] = [];
  const authority = (target: any) => ({target});
  const driver: any = {call: async request => calls.push(request), [native ? "launcherPointerAuthority" : "gestureAuthority"]: authority};
  await moveLauncherPage(driver, native, grid, true);
  await moveLauncherPage(driver, native, grid, false);
  assert.equal(calls[0].target, grid); assert.equal(calls[1].target, grid);
  assert.ok(calls[0].x1 > calls[0].x2 && calls[1].x1 < calls[1].x2);
  assert.ok(calls.every(r => r.action === "gesture" && r.milliseconds === 400));
  const items = launcherItems(nodes, grid);
  items.at(-1)!.label = "Voboost Fixture";
  await dragLauncherFixture(driver, native, 1, items, grid);
  assert.equal(calls[2].action, "drag"); assert.equal(calls[2].target, items.at(-1)!.node);
  assert.ok(calls[2].points.length > 2);
  await assert.rejects(dragLauncherFixture(driver, native, 1, items.slice().reverse(), grid), /last-slot/);
  assert.equal(calls.length,3);
});

test("production boundary reacquires authority after read-only boot consumes nodes",async()=>{
  const value = ui(), events:string[] = [];
  let serial=0;
  const page=()=>{
    serial++;
    const ns=parseUi(xml.replace('233459',String(serial*100)).replace('233488',String(serial*100+29)));
    const g=ns.find(n=>n.resource===grid.resource&&n.windowRef?.type===1)!;
    value.nodes=ns; value.observed=new WeakSet(ns);
    return { grid:g,nodes:ns,items:launcherItems(ns,g) };
  };
  const before=page();
  const result=await launcherBoundary({before, items:before.items, native:false, deferred:false,
    bootObservation:async()=>{value.observed=new WeakSet(); events.push("boot");return {boot:"same",bootCompleted:true};},
    launcherPage:async()=>{events.push("snapshot");return page();},
    screenshot:async()=>new URL("fixtures/launcher132-first-apps-page.png",import.meta.url),
  });
  assert.equal(result.first,true);
  assert.equal(value.gestureAuthority(result.page.grid).expectedTarget.resource,grid.resource);
  assert.throws(()=>value.gestureAuthority(before.grid));
  assert.deepEqual(events,["boot","snapshot","boot","snapshot"]);
});

test("launcher navigation opens fixed primary without implicit Home resolution",async()=>{
  const calls=[];
  const ui={call:async request=>calls.push(request.action),openLauncherApps:async()=>calls.push("dock")};
  const open=createLauncherGrid({ui,native:null,launcherBeginning:async()=>["stock"]});
  assert.deepEqual(await open(true),["stock"]);
  assert.deepEqual(calls,["open-primary-launcher","dock"]);
});

test("captured Home resolver is rejected without a gesture",async()=>{
 const captured=parseUi(readFileSync(new URL("fixtures/launcher155-home-resolver.xml",import.meta.url),"utf8"));
 assert(captured.some(n=>n.text.includes("Select a Home app")));
 assert.equal(captured.filter(n=>n.text==="module-widget").length,2);
 assert.throws(()=>launcherDock(captured),/unique OEM launcher dock required/);
 const value=Object.create(InstallerUi.prototype); let taps=0;
 value.snapshot=async()=>captured; value.call=async()=>{taps++;};
 await assert.rejects(value.openLauncherApps(),/unique OEM launcher dock required/);
 assert.equal(taps,0);
 validateRequest({action:"open-primary-launcher"});
 for(const field of ["component","display","command","arguments"]) assert.throws(()=>validateRequest({action:"open-primary-launcher",[field]:"foreign"}),/closed UI request fields/);
});

test("order excludes clipped adjacent page labels regardless of visibility and retains full slots",()=>{
 const select=launcherItems;
 const windowRef={id:1,type:1,active:true,inputFocused:true,bounds:[145,0,1920,720]};
 const make=(edgeVisible=true,width=50)=>{
  const base={packageName:"com.qinggan.app.launcher",windowRef,enabled:true,visibleToUser:true};
  const grid={...base,parent:null,bounds:[145,0,1920,720],clickable:false};
  const rows=[grid];
  for(let i=0;i<12;i++){
   const x=195+(i%6)*279,y=i<6?130:369,index=rows.length;
   rows.push({...base,parent:0,clickable:true,bounds:[x,y,x+279,y+189]});
   rows.push({...base,parent:index,resource:"com.qinggan.app.launcher:id/item_name",text:i===0?"Voboost Fixture":"stock-"+i,bounds:[x,y+155,x+279,y+188]});
  }
  const index=rows.length;
  rows.push({...base,parent:0,clickable:true,visibleToUser:edgeVisible,bounds:[1920-width,369,1920,558]});
  rows.push({...base,parent:index,resource:"com.qinggan.app.launcher:id/item_icon",visibleToUser:false,bounds:[1934,369,1920,519]});
  rows.push({...base,parent:index,resource:"com.qinggan.app.launcher:id/item_name",text:"APKPure",visibleToUser:edgeVisible,bounds:[1920-width,524,1920,557]});
  return {rows,grid};
 };
 const before=make(true),after=make(false);
 assert.deepEqual(select(before.rows,before.grid).map(x=>x.label),select(after.rows,after.grid).map(x=>x.label));
 assert.equal(select(before.rows,before.grid).length,12);
 // Equal-width legitimate edge slots must stay; no fixed icon-size heuristic.
 const full=make(true,279);
 assert.equal(select(full.rows,full.grid).at(-1).label,"APKPure");
});
