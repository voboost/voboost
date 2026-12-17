import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { execFileSync, spawnSync } from 'node:child_process';
import { validateCache } from '../scripts/local-cargo-cache.mjs';

const scratch = path.resolve(import.meta.dirname, '../build/tests');
fs.mkdirSync(scratch, { recursive: true });
const base = fs.mkdtempSync(path.join(scratch, 'cargo-cache-'));
process.on('exit', () => fs.rmSync(base, { recursive: true, force: true }));
const put = (p, text) => { fs.mkdirSync(path.dirname(p), {recursive:true}); fs.writeFileSync(p,text,{mode:0o755}); };
test('reject unsafe and overlapping caches', () => {
 const cache = path.join(base,'cache'); fs.mkdirSync(cache,{mode:0o700});
 assert.equal(validateCache(cache,[path.join(base,'repo')]),cache);
 for (const bad of ['relative', cache+'/../cache', base, cache+'/missing']) assert.throws(()=>validateCache(bad,[cache+'/repo']));
 fs.chmodSync(cache,0o777); assert.throws(()=>validateCache(cache,[])); fs.chmodSync(cache,0o700);
 const parent=path.join(base,'unsafe-parent'); fs.mkdirSync(parent,{mode:0o770}); fs.chmodSync(parent,0o770); fs.mkdirSync(parent+'/leaf',{mode:0o700}); assert.throws(()=>validateCache(parent+'/leaf',[]));
 const link=path.join(base,'link'); fs.symlinkSync(cache,link); assert.throws(()=>validateCache(link,[])); assert.throws(()=>validateCache(cache,[link+'/output/Voboost Installer.app']));
});
test('two architectures rebuild resources each run; cache survives success and failure', () => {
 const repo=path.join(base,'repo'), bin=path.join(base,'bin'), cache=path.join(base,'target'), log=path.join(base,'calls');
 fs.mkdirSync(cache,{mode:0o700});
 put(path.join(repo,'scripts/build-macos-universal-app.sh'),fs.readFileSync(new URL('../scripts/build-macos-universal-app.sh',import.meta.url),'utf8'));
 put(path.join(repo,'scripts/local-cargo-cache.mjs'),fs.readFileSync(new URL('../scripts/local-cargo-cache.mjs',import.meta.url),'utf8'));
 put(path.join(repo,'scripts/bundle-macos-icon.sh'),fs.readFileSync(new URL('../scripts/bundle-macos-icon.sh',import.meta.url),'utf8'));
 put(path.join(repo,'src-tauri/icons/icon.icns'),fs.readFileSync(new URL('../src-tauri/icons/icon.icns',import.meta.url)));
 // The guard double records a mutable input; source-build-guard tests the real snapshot format.
 const input=path.join(repo,'input'); put(input,'before');
 put(path.join(repo,'src/build/source-inputs.ts'),`import fs from 'node:fs';
const [command, repository, snapshot] = process.argv.slice(2);
if (!repository || !snapshot) throw new Error('Missing source guard fixture arguments');
if (command === 'snapshot-installer') fs.writeFileSync(snapshot, fs.readFileSync(process.env.INPUT, 'utf8'), { flag: 'wx' });
else if (command === 'check-installer') {
 if (fs.readFileSync(snapshot, 'utf8') !== fs.readFileSync(process.env.INPUT, 'utf8')) throw new Error('Source guard fixture snapshot differs');
} else throw new Error('Unexpected source guard fixture command');
`);
 for (const name of ['package.json','src-tauri/tauri.conf.json','src-tauri/Cargo.toml']) {
  fs.copyFileSync(path.resolve(import.meta.dirname,'..',name),path.join(repo,name));
 }
 put(path.join(repo,'node_modules/.bin/vite'),'#!/bin/sh\nif test "$CHANGE" = vite; then echo vite > "$INPUT"; fi\n');
 put(path.join(bin,'uname'),'#!/bin/sh\necho Darwin\n');
 put(path.join(bin,'rustup'),'#!/bin/sh\nprintf "%s\\n" aarch64-apple-darwin x86_64-apple-darwin\n');
 put(path.join(bin,'node'),`#!/bin/sh\ncase "$1" in */run-build-resources.ts) mkdir -p "$VOBOOST_STAGED_RESOURCES_DIRECTORY"; printf 'voboost-adb-resources-v1\\nplatform\\tdarwin\\n' > "$VOBOOST_STAGED_RESOURCES_DIRECTORY/adb-resources-v1.txt"; exit 0;; esac\nexec '${process.execPath}' "$@"\n`);
 put(path.join(bin,'cargo'),'#!/bin/sh\ntest "$1 $2 $3 $4" = "+1.98.0 build --release --locked" || exit 8\ntest "$RELEASE_CATALOG_PUBLIC_KEY:$RESTORE_PUBLIC_KEY:$NATIVE_EXECUTABLE_PUBLIC_KEY" = "$INPUT.catalog:$INPUT.restore:$INPUT.native" || exit 8\nwhile test "$#" -gt 0 && test "$1" != --target; do shift; done\ntarget=$2\nprintf "%s %s %s\\n" "$target" "$CARGO_TARGET_DIR" "$VOBOOST_STAGED_RESOURCES_DIRECTORY" >> "$CALL_LOG"\nif test "${SIGNAL_CARGO-}" = yes; then kill -TERM "$PPID"; exit 0; fi\ntest "${FAIL_CARGO-}" != yes || exit 9\nmkdir -p "$CARGO_TARGET_DIR/$target/release"\nprintf \'#!/bin/sh\\nif [ "$1" = --adb-backend ]; then echo direct; fi\\nexit 0\\n\' > "$CARGO_TARGET_DIR/$target/release/voboost-installer"\nchmod +x "$CARGO_TARGET_DIR/$target/release/voboost-installer"\n');
 put(path.join(bin,'lipo'),`#!/bin/sh
if test "$1" = -create; then
 test -x "$2" && test -x "$3" && test "$4" = -output || exit 10
 printf '%s\\n' '#!/bin/sh' 'test "$1" = --verify-embedded-role-roots || exit 11' \
 'test "$2:$3:$4" = "$INPUT.product-proof:$INPUT.restore-proof:$INPUT.native-proof" || exit 12' \
 'echo verified >> "$ROLE_LOG"' 'if test "$CHANGE" = roles; then echo roles > "$INPUT"; fi' > "$5"
 exit
fi
case "$2" in *aarch64*) echo arm64;; *x86_64*) echo x86_64;; *) echo "arm64 x86_64";; esac
`);
 put(path.join(bin,'plutil'),'#!/bin/sh\nif test "$1" = -create; then : > "$3"; elif test "$1" = -insert; then echo "$2=$4" >> "$5"; fi\n');
 const observation=path.join(base,'observation'); fs.mkdirSync(observation);
 const env={...process.env,INPUT:input,ROLE_LOG:input+'.log',CHANGE:'',VOBOOST_PRODUCT_VERSION:'1.0.0-beta1',PATH:bin+':'+process.env.PATH,CALL_LOG:log,VOBOOST_OBSERVATION_DIRECTORY:observation,VOBOOST_LOCAL_CARGO_TARGET_DIR:cache};
 const roles={PRODUCT_MANIFEST_PUBLIC_KEY_PEM:'catalog',RESTORE_PUBLIC_KEY_PEM:'restore',NATIVE_EXECUTABLE_PUBLIC_KEY_PEM:'native',PRODUCT_MANIFEST_ROLE_FIXTURE_SIGNATURE:'product-proof',RESTORE_ROLE_FIXTURE_SIGNATURE:'restore-proof',NATIVE_EXECUTABLE_ROLE_FIXTURE_SIGNATURE:'native-proof'};
 for(const [key,name] of Object.entries(roles)) { const file=input+'.'+name; put(file,name); env['VOBOOST_'+key]=file; }
 for(let i=0;i<2;i++) {
 const output=path.join(base,'out'+i,'Voboost Installer.app'); execFileSync('/bin/sh',[path.join(repo,'scripts/build-macos-universal-app.sh'),output],{env});
 assert.deepEqual(fs.readFileSync(path.join(output,'Contents/Resources/icon.icns')),fs.readFileSync(new URL('../src-tauri/icons/icon.icns',import.meta.url)));
 const plist=fs.readFileSync(path.join(output,'Contents/Info.plist'),'utf8').split('\n');
 assert.ok(plist.includes('CFBundleIconFile=icon.icns'));
 assert.ok(plist.includes('VoboostReleaseIdentity=1.0.0-beta1'));
 assert.ok(plist.includes('CFBundleShortVersionString=1.0.0'));
 assert.equal(fs.readFileSync(env.ROLE_LOG,'utf8'), 'verified\n'.repeat(i+1));
 assert.ok(fs.existsSync(output)); assert.ok(!fs.existsSync(output+'.build')); assert.ok(!fs.existsSync(output+'.partial')); assert.ok(!fs.existsSync(cache+'/.universal-app-build-lock'));
 }
 const calls=fs.readFileSync(log,'utf8').trim().split('\n'); assert.equal(calls.length,4); assert.match(calls[0],/aarch64.*arm64\/resources-staged/); assert.match(calls[1],/x86_64.*x86_64\/resources-staged/); assert.notEqual(calls[0],calls[2]);
 const failed=path.join(base,'fail','Voboost Installer.app'); assert.notEqual(spawnSync('/bin/sh',[path.join(repo,'scripts/build-macos-universal-app.sh'),failed],{env:{...env,FAIL_CARGO:'yes'}}).status,0);
 assert.ok(fs.existsSync(cache+'/aarch64-apple-darwin/release/voboost-installer')); assert.ok(!fs.existsSync(failed+'.build')); assert.ok(!fs.existsSync(failed+'.partial')); assert.ok(!fs.existsSync(cache+'/.universal-app-build-lock'));
 const interrupted=path.join(base,'interrupted','Voboost Installer.app'); const beforeSignal=fs.readFileSync(log,'utf8').trim().split('\n').length; assert.equal(spawnSync('/bin/sh',[path.join(repo,'scripts/build-macos-universal-app.sh'),interrupted],{env:{...env,SIGNAL_CARGO:'yes'}}).status,143); assert.equal(fs.readFileSync(log,'utf8').trim().split('\n').length,beforeSignal+1); assert.ok(!fs.existsSync(interrupted)); assert.ok(!fs.existsSync(interrupted+'.build')); assert.ok(!fs.existsSync(interrupted+'.partial')); assert.ok(!fs.existsSync(cache+'/.universal-app-build-lock'));
 const fresh=path.join(base,'fresh','Voboost Installer.app'); const freshEnv={...env}; delete freshEnv.VOBOOST_LOCAL_CARGO_TARGET_DIR; execFileSync('/bin/sh',[path.join(repo,'scripts/build-macos-universal-app.sh'),fresh],{env:freshEnv}); assert.ok(!fs.existsSync(fresh+'.build')); assert.match(fs.readFileSync(log,'utf8').trim().split('\n').at(-1),/fresh\/Voboost Installer.app.build\/target/);
 for (const [name,override,status] of [
  ['vite',{CHANGE:'vite'},1], ['roles',{CHANGE:'roles'},1],
  ['identity',{VOBOOST_PRODUCT_VERSION:'2.0.0'},2],
  ['missing',{VOBOOST_RESTORE_PUBLIC_KEY_PEM:''},2],
  ['wrong',{VOBOOST_RESTORE_ROLE_FIXTURE_SIGNATURE:env.VOBOOST_PRODUCT_MANIFEST_ROLE_FIXTURE_SIGNATURE},12],
 ]) {
  put(input,'before');
  const output=path.join(base,name,'Voboost Installer.app');
  const result=spawnSync('/bin/sh',[path.join(repo,'scripts/build-macos-universal-app.sh'),output],{env:{...env,...override},encoding:'utf8'});
  assert.equal(result.status,status,result.stderr);
  if (override.CHANGE) {
   assert.equal(fs.readFileSync(input,'utf8').trim(),name);
   assert.match(result.stderr,/Source guard fixture snapshot differs/);
  }
  for(const suffix of ['', '.partial', '.build']) assert.ok(!fs.existsSync(output+suffix));
 }
 fs.mkdirSync(cache+'/.universal-app-build-lock'); assert.notEqual(spawnSync('/bin/sh',[path.join(repo,'scripts/build-macos-universal-app.sh'),failed],{env}).status,0); assert.ok(fs.existsSync(cache+'/.universal-app-build-lock'));
});
