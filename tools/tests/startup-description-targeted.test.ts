import test from "node:test";
import assert from "node:assert/strict";
import { checkStartupDescription, startupProfiles } from "../../release/emulator-gate.ts";
import type { UiNode, WindowRef } from "../emulator/installer-ui.ts";
import type { Language, SettingsCopy } from "../emulator/settings-copy.ts";
const locales: Language[] = ["en", "ru", "zh"], modes = ["interface", "hidden", "none"] as const;
const copy = { languages: Object.fromEntries(locales.map(l => [l, {
 startupTitle: `Startup ${l}`,
 startup: modes.map(value => ({value,label:`Mode ${value} in ${l}`,description:`Description ${value} in ${l}`})),
}])) } as unknown as SettingsCopy;
const windowRef = { type:1,inputFocused:true,active:true,rootPackage:"com.qinggan.app.setting",rootStatus:"available" } as WindowRef;
function snapshot(l: Language, mode: typeof modes[number]): UiNode[] {
 const node = (text: string,checkable=false,checked=false) => ({text,checkable,checked,packageName:"com.qinggan.app.setting",visibleToUser:true,windowRef,enabled:true,bounds:[200,100,500,150]} as UiNode);
 const c=copy.languages[l];
 return [node("Voboost",true,true),node(c.startupTitle),...c.startup.map(r=>node(r.label,true,r.value===mode)),node(c.startup.find(r=>r.value===mode)!.description)];
}
test("case23 targeted production branch covers nine source-copy selections and fails mismatched copy without full-panel traversal", async()=>{
 const check = async (nodes: UiNode[], l: Language, mode: typeof modes[number]) => {
   const evidence: any = { actions: [] };
   await checkStartupDescription({ copy, evidence,
     subcheck: async (id, run) => {
       assert.equal(id, `startup-${mode}-description-${l}`);
       assert.deepEqual(await run(), ["capture"]);
     },
     top: async openFirst => { assert.equal(openFirst, false); reads++; return nodes; },
     screenshot: async name => {
       assert.equal(name, `${l}-${mode}-startup-description`);
       captures++; evidence.actions.push({ artifacts: [{path:"capture"}] });
     },
   }, l, mode);
 };
 let l: Language="en",mode: typeof modes[number]="interface",reads=0,captures=0,recoveries=0;
 await startupProfiles(async value=>{l=value;},async value=>{mode=value;},async (expectedMode,expectedLocale)=>{
   assert.equal(mode,expectedMode);assert.equal(l,expectedLocale);
   await check(snapshot(l,mode),l,mode);
 },async()=>{recoveries++;mode="interface";});
 assert.deepEqual([reads,captures,recoveries],[9,9,3]);
 for(const mutate of [
   (nodes: UiNode[])=>{nodes.at(-1)!.text="stale description";},
   (nodes: UiNode[])=>{nodes.find(n=>n.text==="Startup ru")!.text="Startup en";},
   (nodes: UiNode[])=>{nodes.find(n=>n.text==="Mode hidden in ru")!.checked=false;nodes.find(n=>n.text==="Mode interface in ru")!.checked=true;},
 ]) {
   const nodes=snapshot("ru","hidden");mutate(nodes);
    await assert.rejects(()=>check(nodes,"ru","hidden"));
 }
 assert.equal(captures,9);
});
