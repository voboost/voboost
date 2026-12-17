import test from "node:test";
import assert from "node:assert/strict";
import { oemLanguageCase, chooseLanguage } from "../../release/emulator-gate.ts";
import plan from "../../release/beta1-functional-plan.json" with { type: "json" };
import { FULL_REQUIRED, fullFunctionalCase } from "../emulator/full-semantic.ts";

async function opposite(initial: string) {
  const selected: string[] = [];
  const state = {initialLanguage:null};
  const io = {state, observedLanguage:async()=>initial, setLanguage:async(language:string)=>selected.push(language),
    panel:async(...args)=>assert.deepEqual(args,[true,false]), proof:()=>{}, deferred:false};
  await oemLanguageCase(6,io);
  await oemLanguageCase(7,io);
  return { original:state.initialLanguage, selected };
}
test("baseline case6 changes EN to OEM Chinese and preserves its original language", async () => {
  assert.deepEqual(await opposite("en"), { original: "en", selected: ["zh","en"] });
});
test("baseline case6 changes Chinese to OEM English without replacing original with Russian", async () => {
  assert.deepEqual(await opposite("zh"), { original: "zh", selected: ["en","zh"] });
});
test("contributed Russian is not silently converted into an EN/ZH baseline", async () => {
  await assert.rejects(opposite("ru"), /EN\/ZH baseline/);
});
test("plan preserves all 27 identities and separates system picker from contributed RU", () => {
  assert.equal(plan.cases.length, 27);
  assert.deepEqual(plan.cases.map(row => row.number), Array.from({ length: 27 }, (_, i) => i + 1));
  for (const [number, observation] of [[6,"language-opposite-selected"],[7,"language-original-restored"],[22,"i18n-system-picker-multi-owner"]] as const) {
    const subchecks = [...FULL_REQUIRED[number],"full-case-program-completed"].map(id=>({id,status:"passed"}));
    const row = {number,status:"unavailable",subchecks};
    assert.equal(fullFunctionalCase(row),true);
    assert.equal(fullFunctionalCase({...row,subchecks:subchecks.filter(check=>check.id!==observation)}),false);
  }
  assert.ok(plan.cases.every(row => row.required));
  assert.ok(!plan.cases.some(row => /gui|intel/i.test(row.id)));
});
test("obsolete Voboost language radio timing cannot satisfy current i18n admission", () => {
  assert.ok(!FULL_REQUIRED[22].includes("language-native-draw-transition-timing"));
  assert.ok(FULL_REQUIRED[22].includes("i18n-system-picker-multi-owner"));
  const original = { number: 22, status: "unavailable", subchecks: [...FULL_REQUIRED[22].filter(id => id !== "i18n-system-picker-multi-owner"), "language-native-draw-transition-timing", "full-case-program-completed"].map(id => ({ id, status: "passed" })) };
  const retained = JSON.stringify(original);
  assert.equal(fullFunctionalCase(original), false);
  assert.equal(JSON.stringify(original), retained, "historical results are read-only");
  for (const status of ["not-run", "unavailable", "failed"]) {
    assert.equal(fullFunctionalCase({ ...original, subchecks: [...original.subchecks, { id: "i18n-system-picker-multi-owner", status }] }), false);
  }
});
async function russianInput(admitted:boolean,mode:'normal'|'outside'|'unchecked'|'duplicate'|'process'|'resource'='normal') {
  let page='menu',selected='en';const taps:string[]=[];
  const menu={packageName:'com.qinggan.app.setting',resource:'com.qinggan.app.setting:id/menu_radio_display',enabled:true,bounds:[0,0,150,80],clickable:true,parent:null};
  const tree=()=>[
    {packageName:'com.qinggan.app.setting',resource:'com.qinggan.app.setting:id/display_language_radio_group',parent:null},
    {packageName:'com.qinggan.app.setting',resource:'com.qinggan.app.setting:id/display_language_radio_english',parent:0,checkable:true,checked:selected==='en',text:'English'},
    {packageName:'com.qinggan.app.setting',resource:'',parent:mode==='outside'?null:0,checkable:true,checked:mode==='unchecked'?false:selected==='ru',text:'Русский'},
    ...(mode==='duplicate'?[{packageName:'com.qinggan.app.setting',resource:'',parent:0,checkable:true,checked:false,text:'Русский'}]:[]),
  ];
  const state={language:'en',admittedI18n:admitted?{}:null};
  await chooseLanguage({copy:{},state,observations:async()=>({}),
    ui:{call:async()=>{},snapshot:async()=>page==='menu'?[menu]:tree(),tap:async(n:any)=>{taps.push(n.text??'menu');if(n===menu)page='picker';else selected='ru';}},
    scroll:async()=>{},open:async()=>{},top:async()=>{},fresh:()=>[{agent:'ui-qinggan',event:'ui.render',outcome:'complete',
      fields:{elapsed_ms:1,effectiveLanguage:'ru',defaultLocale:mode==='process'?'en-US':'ru-RU',resourceLocale:mode==='resource'?'en':'ru'}}]},'ru');
  assert.equal(state.language,'ru');return taps;
}
test('actual RU input is guarded before any pointer operation without full raw admission',async()=>assert.rejects(russianInput(false),/admitted agent-i18n-ru runtime/));
test('admitted RU input selects exact observed OEM child and requires fresh checked readback',async()=>assert.deepEqual(await russianInput(true),['menu','Русский']));
test('admission does not permit a Russian label outside OEM group or duplicate child',async()=>{await assert.rejects(russianInput(true,'outside'),/not exposed/);await assert.rejects(russianInput(true,'duplicate'),/ambiguous/);});
test('successful tap without actual checked RU state remains unavailable',async()=>assert.rejects(russianInput(true,'unchecked'),/fresh checked readback/));
test('picker alone cannot replace matching process and resource locales',async()=>{
  for(const mode of ['process','resource'] as const) await assert.rejects(russianInput(true,mode),/fresh matching process/);
});
