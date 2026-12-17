import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { SELINUX_LABEL_CONTRACT } from "./selinux-label-contract.ts";
import { parsePolicy } from "./gen-policy-rules.ts";

const root = resolve(import.meta.dirname, "..");
const contexts = readFileSync(resolve(root, "selinux/file_contexts"), "utf8");
const labels = contexts.split("\n").map(line => line.split("#")[0].trim()).filter(Boolean).map(line => {
  const [pattern, label, ...extra] = line.split(/\s+/);
  assert(label && extra.length === 0);
  return { match: new RegExp(`^(?:${pattern})$`), label };
});
for (const entry of SELINUX_LABEL_CONTRACT.entries) {
  const path = entry.path.replace("<tx>", "a".repeat(64));
  assert.equal(contextFor(path), entry.context, path);
}
assert.equal(contextFor("/data/data/ru.voboost/state/key.json"), undefined);
for (const path of ["/data/voboost/voboost-restore"]) {
  const entry = SELINUX_LABEL_CONTRACT.entries.find((candidate) => candidate.path === path);
  assert.equal(entry?.context, "u:object_r:system_file:s0");
}
for (const [path, context] of [
  ["/data/voboost/voboost-daemon", "u:object_r:voboost_exec:s0"],
  ["/data/voboost/voboost-inject", "u:object_r:voboost_exec:s0"],
  ["/data/voboost/voboost-install", "u:object_r:voboost_install_exec:s0"],
  ["/data/voboost/operation.json", "u:object_r:voboost_operation_file:s0"],
  ["/data/voboost/logs/install-progress.jsonl", "u:object_r:voboost_operation_file:s0"],
  ["/data/voboost/install", "u:object_r:voboost_install_root_dir:s0"],
  ["/data/voboost/install/state.json", "u:object_r:voboost_installed_state_file:s0"],
  ["/data/voboost/recovery", "u:object_r:voboost_recovery_file:s0"],
  ["/data/voboost/state", "u:object_r:voboost_agent_state_file:s0"],
] as const) {
  assert.equal(SELINUX_LABEL_CONTRACT.entries.find((entry) => entry.path === path)?.context, context);
}
assert.equal(
  SELINUX_LABEL_CONTRACT.entries.find((entry) => entry.path.endsWith("voboost-selinux"))?.context,
  "u:object_r:voboost_selinux_exec:s0",
);
console.log("SELinux label contract generation/order tests passed");

function contextFor(path: string): string | undefined {
  return labels.find(entry => entry.match.test(path))?.label;
}
for (const [path, context] of [
  ["/data/voboost/run/restore-reply.json", "u:object_r:voboost_recovery_file:s0"],
  ["/data/voboost/run/desktop-uninstall-result.json", "u:object_r:voboost_uninstall_result_file:s0"],
] as const) {
  assert.equal(contextFor(path), context);
  for (const neighbor of [path + ".tmp", path + "/child", path.replace(".json", "Xjson")]) {
    assert.equal(contextFor(neighbor), SELINUX_LABEL_CONTRACT.root);
  }
}
assert.equal(contextFor("/data/voboost/run/unknown.json"), SELINUX_LABEL_CONTRACT.root);
assert.equal(contextFor("/data/voboost/run/icu"), "u:object_r:voboost_icu_file:s0");
assert.equal(contextFor("/data/voboost/run/icu/icudt60l.dat"), "u:object_r:voboost_icu_file:s0");
assert.equal(contextFor("/data/voboost/run/icu-unowned"), SELINUX_LABEL_CONTRACT.root);
assert.equal(contextFor("/data/voboost/install/.state.json.tmp"), "u:object_r:voboost_installed_state_file:s0");
for (const suffix of ["/stateXjson", "/nested/state.json", "/state.json.extra"]) {
  assert.equal(contextFor("/data/voboost/install" + suffix), "u:object_r:voboost_install_staging_file:s0");
}


for (const path of [
  "/data/voboost/run/restore-prepare",
  "/data/voboost/run/restore-prepare/restore-journal.json",
  "/data/voboost/run/restore-prepare/.restore-journal.json.tmp",
]) assert.equal(contextFor(path), "u:object_r:voboost_recovery_file:s0");
for (const suffix of ["/unknown", "/restore-journalXjson", "/nested/restore-journal.json", "-other"]) {
  assert.equal(contextFor("/data/voboost/run/restore-prepare" + suffix), SELINUX_LABEL_CONTRACT.root);
}

// Enforcing product reapply hashes and backs up every root-flat helper.
// The daemon must read helpers without gaining authority to execute them.
const policy = parsePolicy(readFileSync(resolve(root, "selinux/voboost.te"), "utf8"));
function grants(source: string, target: string, kind: string) {
  return new Set(policy.allows.filter(([s,t,c]) => s === source && t === target && c === kind).flatMap(row => row[3]));
}
for (const target of ["voboost_install_exec", "voboost_uninstall_exec", "voboost_selinux_exec", "vendor_configs_file", "vendor_file", "sepolicy_file"]) {
  const permissions = grants("voboost", target, "file");
  for (const permission of ["read", "open", "getattr"])
    assert(permissions.has(permission), `reapply must verify ${target}: ${permission}`);
  for (const permission of ["execute", "execute_no_trans", "entrypoint", "write"])
    assert(!permissions.has(permission), `reapply must not grant ${target}: ${permission}`);
}

// Only the exact owned A9/A11 final and staged basenames receive the public resource label.
const resourceEntries = SELINUX_LABEL_CONTRACT.entries.filter(entry => entry.symbol.startsWith("RESOURCE_OVERLAY"));
assert.equal(resourceEntries.length, 4);
for (const [path, expected] of [
  ["/vendor/overlay/voboost-setting-ru.apk", true],
  ["/vendor/overlay/.voboost-setting-ru.apk.staged", true],
  ["/vendor/overlay/voboost-setting-ru-a11.apk", true],
  ["/vendor/overlay/.voboost-setting-ru-a11.apk.staged", true],
  ["/vendor/overlay/voboost-setting-ru-a11Xapk", false],
  ["/vendor/overlay/voboost-setting-ru-a11.apk.other", false],
  ["/vendor/overlay/.voboost-setting-ru-a11.apk.staged.other", false],
  ["/vendor/overlay/voboost-setting-ru-a12.apk", false],
  ["/vendor/overlay/stock.apk", false],
  ["/vendor/overlay/voboost-setting-ruXapk", false],
  ["/vendor/overlay/voboost-setting-ru.apk.other", false],
  ["/vendor/overlay/.voboost-setting-ru.apk.staged.other", false],
] as const) {
  assert.equal(contextFor(path) === "u:object_r:voboost_resource_overlay_file:s0", expected, path);
}
for (const entry of resourceEntries) assert.equal(entry.context, "u:object_r:voboost_resource_overlay_file:s0");
console.log("Normal RRO exact label/transition contract passed");

// The file creator must acquire the same label for every bounded RU/EN staged basename.
const staged = new Set(readFileSync(resolve(root, "test/fixtures/staged-overlays.txt"), "utf8").trim().split("\n"));
assert.equal(staged.size, 20);
const transitions = new Set(policy.transitions.filter(([s,t,c]) =>
  s === "voboost_install" && t === "vendor_overlay_file" && c === "file").map(([, , , type, name]) => {
    assert.equal(type, "voboost_resource_overlay_file");
    assert(name);
    return name;
  }));
assert.deepEqual(transitions, staged);
for (const foreign of [".voboost-setting-en.apk.staged", ".voboost-systemui-en-a11.apk.staged", ".voboost-setting-en-a12.apk.staged", ".voboost-setting-en.apk.staged.other", ".stock.apk.staged", "voboost-setting-en.apk"])
  assert(!transitions.has(foreign), foreign);
console.log("All 20 RU/EN staged labels require exact named transitions; foreign names excluded");

// Installed-state publication must not grant write access to transaction directories.
const restoreDirectoryPermissions = (type: string) => grants("voboost_restore", type, "dir");
const installedStateParent = restoreDirectoryPermissions("voboost_install_root_dir");
const transactionParent = restoreDirectoryPermissions("voboost_install_staging_file");
for (const permission of ["write", "add_name", "remove_name"]) {
  assert(installedStateParent.has(permission));
  assert(!transactionParent.has(permission));
}

assert(policy.attributes.get("voboost")?.includes("mlstrustedsubject"));
assert(grants("voboost", "voboost_data_file", "dir").has("lock"));
for (const type of ["voboost_agent_state_file", "voboost_generation_file"]) {
  assert(policy.types.includes(type));
  assert(grants("voboost", type, "file").has("read"));
  for (const source of ["appdomain", "untrusted_app", "platform_app", "domain"]) {
    assert(!policy.allows.some(([s,t]) => s === source && t === type));
  }
}
assert(!policy.types.includes("voboost_bootstrap_file"));
assert(!policy.allows.some(([,t]) => t === "media_rw_data_file"));
const finds = policy.allows.filter(([s,,c]) => s === "voboost" && c === "service_manager");
assert.deepEqual(new Set(finds.map(([,t]) => t)), new Set(["activity_service", "jobscheduler_service", "user_service", "overlay_service", "package_service"]));
for (const [,target,,permissions] of finds) {
  assert.deepEqual(new Set(permissions), new Set(["find"]));
  assert.equal(grants("su", target, "service_manager").size, 0);
}
assert.equal(grants("voboost", "domain", "process").size, 0);
assert.deepEqual(grants("voboost_uninstall", "domain", "lnk_file"), new Set(["read"]));
assert(!grants("voboost_uninstall", "domain", "process").has("ptrace"));
assert.equal(grants("su", "domain", "lnk_file").size, 0);
