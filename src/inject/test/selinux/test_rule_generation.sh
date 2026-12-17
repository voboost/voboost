#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."

node --input-type=module <<'JS'
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { generate, parsePolicy } from "./tools/gen-policy-rules.ts";
const source = readFileSync("selinux/voboost.te", "utf8");
const generated = generate(source);
assert.equal(generated, readFileSync("selinux/rules.gen.h", "utf8"), "stale rules");
assert.equal(generated, generate(source), "non-deterministic policy generation");
const exact = parsePolicy("type voboost; allowxperm voboost can_device:chr_file ioctl { 0x0001 };");
assert.deepEqual(exact.ioctls, [["voboost", "can_device", "chr_file", [1]]]);
for (const expression of ["*", "0x0001-0x0002", "0x10000", "0x0001 0x0002-0x0003", "1"]) {
  assert.throws(() => generate(`type voboost; allowxperm voboost can_device:chr_file ioctl { ${expression} };`), /unsupported/);
}
assert.throws(() => generate("type voboost; allowxperm voboost can_device:chr_file nlmsg { 0x0001 };"), /unsupported/);
// genfscon: one firmware path labelled with a declared local type, nothing else.
const genfs = parsePolicy("type voboost_account_info_file; genfscon private /configs/token/accountInfo u:object_r:voboost_account_info_file:s0;");
assert.deepEqual(genfs.genfscons, [["private", "/configs/token/accountInfo", "voboost_account_info_file"]]);
assert.deepEqual(parsePolicy("type voboost;").genfscons, []);
for (const statement of [
  "genfscon private /configs/token/accountInfo u:object_r:voboost_missing:s0;",
  "type voboost_x; genfscon private /configs/token/accountInfo u:object_r:qg_data_file:s0;",
  "type voboost_x; genfscon private /configs/token/accountInfo u:object_r:voboost_x:s0:c0;",
  "type voboost_x; genfscon private configs/token u:object_r:voboost_x:s0;",
  "type voboost_x; genfscon private /configs/token/accountInfo voboost_x;",
]) assert.throws(() => generate(statement), /genfscon|unsupported/, statement);

const { allows } = parsePolicy(source);
function grants(actor, target, kind) {
  return new Set(allows.filter(([s,t,c]) => s === actor && t === target && c === kind).flatMap(row => row[3]));
}
for (const [domain, label] of [
  ["voboost_install", "exported3_system_prop"],
  ["voboost_uninstall", "exported3_system_prop"],
  ["voboost_install", "exported_default_prop"],
  ["voboost", "exported_default_prop"],
]) {
  assert.deepEqual(grants(domain, label, "file"), new Set(["read", "open", "getattr", "map"]));
}
assert.deepEqual(grants("voboost_restore", "sepolicy_file", "file"), new Set(["read", "open", "getattr"]));
assert(!allows.some(([s,t]) => s === "su" && t === "sepolicy_file"));
assert(grants("voboost", "self", "unix_stream_socket").has("connectto"));
for (const [target, kind, permission] of [
    ["voboost", "unix_stream_socket", "connectto"],
    ["voboost_data_file", "sock_file", "write"],
]) {
    assert.deepEqual(grants("su", target, kind), new Set([permission]));
    assert(!grants("appdomain", target, kind).has(permission));
}
JS

echo "policy rule generation: deterministic and current"

node tools/test-native-input-policy.ts
