import { fixedOrder as select } from "../../release/emulator-gate.ts";
import test from 'node:test';
import assert from 'node:assert/strict';
import { preparePanelInventory } from "../../release/emulator-gate.ts";
import { VEHICLE } from "../emulator/functional-observations.ts";
for (const scenario of ['launcher','vehicle','settings-radio','pw']) test('production setup inventory: '+scenario,async()=>{
  const calls:string[]=[], enabled=new Map(),state={};
  const ids=[VEHICLE.pw,VEHICLE.fev,'keyboard-en','keyboard-ru','font-cyrillic','launcher-apps'];
  const catalog=ids.map(id=>({id,title:{zh:id},activation:{type:'checkbox'},disables:id===VEHICLE.pw?[VEHICLE.fev]:[]}));
  const page=(labels:string[])=>labels.flatMap((text,index)=>{
    const node={packageName:'com.qinggan.app.setting',parent:index,enabled:true,bounds:[0,0,120,50]};
    return [{...node,text},{...node,checkable:true,checked:text===VEHICLE.pw}];
  });
  await preparePanelInventory({state,enabled,catalog,regression:scenario==='pw'?'vehicle':scenario,vehiclePart:scenario==='pw'?'pw':undefined,
    open:async()=>calls.push('open'),observedLanguage:async()=>{calls.push('language');return 'zh';},
    top:async()=>{calls.push('top');return page(ids.slice(0,2));},scroll:async()=>calls.push('scroll'),
    ui:{snapshot:async()=>{calls.push('snapshot');return page(ids.slice(2));}}});
  assert.deepEqual(state,{language:'zh',initialLanguage:'zh'});
  assert.deepEqual(calls,['open','language',...(scenario==='launcher'?[]:scenario==='pw'?['top','top']:['top','scroll','snapshot','top'])]);
  assert.deepEqual([...enabled.keys()],scenario==='launcher'?[]:scenario==='pw'?ids.slice(0,2):ids);
});
test('actual dispatcher retains full27 and launcher cases use ordinary UI toggle', async () => {
  assert.deepEqual(select(undefined), [1,2,3,4,5,13,14,12,6,7,8,9,19,10,11,18,24,25,15,16,20,21,22,23,27,17,26]);
  assert.deepEqual(select('launcher'), [12,18]);
  assert.deepEqual(select('settings-radio', undefined, 'postboot'), [22,23]);
  assert.deepEqual(select('vehicle', 'pw'), [14]);
  assert.deepEqual(select('vehicle', 'fev-drawer'), [13]);
  assert.deepEqual(select('vehicle', undefined), [13,14]);
});
