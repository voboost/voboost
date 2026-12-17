import test from 'node:test';
import {strict as assert} from 'node:assert';
import fs from 'node:fs';
import path from 'node:path';
import {phoneCaptureStage} from './phone-runtime.ts';
import {keyboardStage,screenshotStage} from '../../release/emulator-gate.ts';
for(const [name,directory,prefix,created] of [
  ['phone',phoneCaptureStage,'voboost-phone-',true],
  ['screenshot',screenshotStage,'voboost-capture-',false],
  ['keyboard',keyboardStage,'keyboard-capture-',false],
] as const)test(name+' capture staging obeys the Voyemu new-artifact path contract',()=>{
 const scratch=path.resolve(import.meta.dirname,'../../build/unit-fixtures');fs.mkdirSync(scratch,{recursive:true});
 const root=fs.mkdtempSync(path.join(scratch,'capture-staging-'));
 try{
  const base=path.join(root,'.local/build/tmp');fs.mkdirSync(base,{recursive:true});fs.mkdirSync(path.join(root,'.local/tmp'));
  const first=directory(root),second=directory(root);
  assert.equal(path.dirname(first),base);assert.equal(path.dirname(second),base);assert.notEqual(first,second);
  assert.equal(path.isAbsolute(first),true);assert.equal(path.normalize(first),first);assert.ok(path.basename(first).startsWith(prefix));
  assert.equal(fs.existsSync(first),created);assert.equal(fs.existsSync(second),created);
  if(created){assert.equal(fs.statSync(first).mode&0o777,0o700);assert.equal(fs.existsSync(path.join(first,'contacts')),false);assert.deepEqual(fs.readdirSync(first),[]);}
 }finally{fs.rmSync(root,{recursive:true,force:true});}
});
