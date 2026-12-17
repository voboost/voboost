import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import { createAgentSeek } from "../../release/emulator-gate.ts";
import {agentScrollDirection} from '../../release/emulator-gate.ts';
import {parseUi,agentControl,uniqueNode} from '../emulator/installer-ui.ts';
const direction=agentScrollDirection;
const pkg='com.qinggan.app.setting';
const xml=(n:number)=>readFileSync(new URL('./fixtures/launcher158-checkbox/'+n+'.xml',import.meta.url),'utf8');
const nodes=(n:number)=>parseUi(xml(n));
const viewport=(rows:ReturnType<typeof parseUi>)=>uniqueNode(rows,n=>n.packageName===pkg&&n.scrollable&&n.resource==='');
test('actual clipped row reverses navigation without weakening 40px admission',()=>{
 assert.equal(agentControl(nodes(1254),pkg,'Приложения лаунчера'),null);
 assert.equal(agentControl(nodes(1267),pkg,'Приложения лаунчера'),null);
 const before=nodes(1254),clipped=nodes(1267);
 assert.equal(direction(before,pkg,'Приложения лаунчера',viewport(before)),'down');
 assert.equal(direction(clipped,pkg,'Приложения лаунчера',viewport(clipped)),'up');
 // Fully offscreen invalid bounds are excluded by parseUi; no direction is inferred from absent text.
 assert.equal(agentControl(nodes(1407),pkg,'Приложения лаунчера')!.checked,true);
});
test('actual production seek recovers overshoot with bounded 25 percent swipes',async()=>{
 const calls:any[]=[];let current=nodes(1254);
 const ui={snapshot:async()=>current};
 const result=await createAgentSeek(ui,async()=>{},async(d:string,_n:any,f:number)=>{calls.push([d,f]);current=nodes(d==='down'?1267:1407);})("Приложения лаунчера",current);
 assert.deepEqual(calls,[['down',0.25],['up',0.25]]);
 assert.equal(agentControl(result,pkg,'Приложения лаунчера')!.checked,true);
 // The former fixed downward loop remains clipped/offscreen on these actual captures.
 assert.equal(agentControl(nodes(1280),pkg,'Приложения лаунчера'),null);
});
test('unchanged end position terminates instead of twelve repeated gestures',async()=>{
 let calls=0;const current=nodes(1280);
 await assert.rejects(createAgentSeek({snapshot:async()=>current},async()=>{},async()=>{calls++;})("Приложения лаунчера",current),/bounded target-aware/);
 assert.equal(calls,2);
});
test('wrong focus and ambiguous labels never yield an admitted control',()=>{
 const wrong=parseUi(xml(1407).replaceAll('input-focused="true"','input-focused="false"'));
 assert.equal(agentControl(wrong,pkg,'Приложения лаунчера'),null);
 const original=nodes(1407);const label=original.find(n=>n.text==='Приложения лаунчера')!;
 assert.throws(()=>direction([...original,{...label}],pkg,'Приложения лаунчера',viewport(original)),/ambiguous/);
});

test('persisted clipped and skipped-row sequence cannot yield a disabled stock proof',async()=>{
  const observed=[nodes(1254),nodes(1267),nodes(1280)];
  let page=0;
  const seek=createAgentSeek({snapshot:async()=>observed[Math.min(page,2)]},async()=>{},async()=>{page++;});
  await assert.rejects(seek('Приложения лаунчера'),/bounded target-aware/);
  assert.ok(page<12);
});
