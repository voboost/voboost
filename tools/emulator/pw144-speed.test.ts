import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync,rmSync } from 'node:fs';
import { settingsTop,readSettingsLanguage,createSettingsScroll } from '../../release/emulator-gate.ts';
const packageName='com.qinggan.app.setting';
test('top returns its current observation without another capture',async()=>{
  let snapshots=0;
  const nodes=[{packageName,text:'Interface',checkable:true,checked:true,bounds:[0,0,100,100]}];
  const result=await settingsTop({copy:{languages:{en:{startup:[{label:'Interface'}]}}},
    ui:{snapshot:async()=>{snapshots++;return nodes;}},settingsForeground:async()=>{}},false);
  assert.equal(result,nodes);assert.equal(snapshots,1);
});
test('observedLanguage consumes system render evidence without another capture',async()=>{
  const state={language:'ru'};
  const diagnostics=[{agent:'ui-qinggan',event:'ui.render',outcome:'complete',fields:{effectiveLanguage:'en',defaultLocale:'en-US',resourceLocale:'en',elapsed_ms:1}}];
  assert.equal(await readSettingsLanguage({state,top:async()=>[],observations:async()=>({logData:{diagnostics}})}),'en');
  assert.equal(state.language,'en');
});
test('scroll uses supplied current nodes and explicit gesture authority',async()=>{
  const box={packageName,enabled:true,scrollable:true,parent:1,bounds:[0,0,100,500]};
  const nodes=[box,{resource:packageName+':id/main_contentView'}];let calls=0;
  const scroll=createSettingsScroll({gestureAuthority:n=>{assert.equal(n,box);return {expectedWindow:{fresh:true}};},
    call:async r=>{calls++;assert.equal(r.action,'swipe');assert.equal(r.expectedWindow.fresh,true);}} as any,async()=>{});
  await scroll('down',nodes as any);assert.equal(calls,1);
});

test('current snapshot authority is invalidated by any UI call and another snapshot',async t=>{
 const {InstallerUi}=await import('./installer-ui.ts');const {serializedWindows}=await import('./window-fixture.ts');const {mkdtempSync,mkdirSync}=await import('node:fs');const {join}=await import('node:path');
 const scratch=join(process.cwd(),'build/unit-fixtures');mkdirSync(scratch,{recursive:true});const out=mkdtempSync(join(scratch,'freshness-'));t.after(()=>rmSync(out,{recursive:true}));let calls=0;
 const ui=new InstallerUi("/package/voboost-installer",'emulator-5562',join(out,'ui'),async inv=>{calls++;const req=JSON.parse(readFileSync(inv.args[1],'utf8'));return{exitCode:0,stderr:'',stdout:JSON.stringify({schemaVersion:1,serial:'emulator-5562',body:req.action==='snapshot'?serializedWindows:'host-only'})};},async()=>{});
 const old=await ui.snapshot();const target=old.find(n=>n.enabled&&n.visibleToUser&&n.windowRef?.active&&n.windowRef.inputFocused)!;assert.ok(target);assert.ok(ui.gestureAuthority(target).expectedWindow);
 await ui.call({action:'resident-status'});assert.throws(()=>ui.gestureAuthority(target),/stale or foreign/);
 const fresh=await ui.snapshot();assert.throws(()=>ui.gestureAuthority(target),/stale or foreign/);assert.ok(ui.gestureAuthority(fresh.find(n=>n.enabled&&n.visibleToUser&&n.windowRef?.active&&n.windowRef.inputFocused)!).expectedWindow);assert.equal(calls,3);
});
