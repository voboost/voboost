import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { parsePolicy } from "./gen-policy-rules.ts";
import "./test-init-services.ts";

const rules = parsePolicy(readFileSync(new URL("../selinux/voboost.te", import.meta.url), "utf8"));
function permissions(target: string, kind: string, source = "voboost"): Set<string> {
    const result = new Set<string>();
    for (const [actor, object, cls, perms] of rules.allows) {
        if (actor === source && object === target && cls === kind) {
            for (const permission of perms) result.add(permission);
        }
    }
    return result;
}
for (const label of ["default_prop", "system_prop"]) {
    assert.ok(permissions(label, "file").has("map"), `${label} property read requires mmap`);
}
assert.deepEqual([...permissions("dalvik_prop", "file")].sort(), ["getattr", "map", "open", "read"]);
assert.deepEqual([...permissions("voboost_tmpfs", "file")].sort(), ["getattr", "map", "read", "write"]);
assert.ok(rules.transitions.some(([s,t,c,n,f]) => s === "voboost" && t === "tmpfs" && c === "file" && n === "voboost_tmpfs" && f === null));
assert.equal(permissions("tmpfs", "file").size, 0, "ART cannot read or write generic tmpfs files");
assert.deepEqual([...permissions("qg_data_file", "dir")].sort(), ["getattr", "search"]);
assert.equal(permissions("qg_data_file", "file").size, 0, "OEM volumes share this label");
// Variant B: the account file alone gets a genfs label of its own.
assert.deepEqual(rules.genfscons.filter(([fs]) => fs === "private"), [["private", "/configs/token/accountInfo", "voboost_account_info_file"]]);
assert.deepEqual([...permissions("voboost_account_info_file", "file")].sort(), ["getattr", "open", "read"], "the dedicated account file is read-only for the daemon");
assert.equal(permissions("voboost_account_info_file", "dir").size + permissions("voboost_account_info_file", "lnk_file").size, 0, "the account file grants no directory or link class");
// Stock regular-file rights carry over for exactly the stock sources (f0506h 6.0.3 policy v30).
const stockWriters = ["crash_dump", "mediaserver", "platform_app", "qg_service", "shell", "system_app"];
const fullFile = ["append", "create", "getattr", "ioctl", "lock", "map", "open", "read", "rename", "setattr", "unlink", "write"];
const accountSources = new Set(rules.allows.filter(([,t,c]) => t === "voboost_account_info_file" && c === "file").map(([s]) => s));
assert.deepEqual([...accountSources].sort(), ["crash_dump", "init", "mediaextractor", "mediaserver", "platform_app", "qg_service", "shell", "su", "system_app", "vendor_init", "voboost"].sort(), "nobody beyond the stock sources and the daemon reaches the account file");
for (const source of stockWriters) assert.deepEqual([...permissions("voboost_account_info_file", "file", source)].sort(), fullFile, `${source} keeps its stock writer rights`);
assert.deepEqual([...permissions("voboost_account_info_file", "file", "su")].sort(), [...fullFile, "relabelto"].sort(), "su keeps its stock writer and relabel rights");
assert.deepEqual([...permissions("voboost_account_info_file", "file", "mediaextractor")].sort(), ["getattr", "ioctl", "lock", "map", "open", "read"], "mediaextractor keeps its stock read-only rights");
for (const source of ["init", "vendor_init"]) assert.deepEqual([...permissions("voboost_account_info_file", "file", source)].sort(), ["create", "getattr", "open", "read", "relabelfrom", "relabelto", "setattr", "unlink", "write"], `${source} keeps its generic file_type rights`);
assert.deepEqual([...permissions("system_app_data_file", "dir")].sort(), ["getattr", "search"]);
assert.equal(permissions("system_app_data_file", "file").size, 0, "OEM package traversal grants no file access");
assert.deepEqual([...permissions("can_early_token_dir", "dir")].sort(), ["getattr", "search"]);
assert.deepEqual([...permissions("can_early_data_file", "file")].sort(), ["getattr", "lock", "map", "open", "read"]);
assert.deepEqual([...permissions("fwmarkd_socket", "sock_file")], ["write"]);
assert.deepEqual([...permissions("netd", "unix_stream_socket")], ["connectto"]);
assert.deepEqual([...permissions("voboost", "fd", "netd")], ["use"]);
assert.deepEqual([...permissions("voboost_cluster_socket", "tcp_socket", "netd")].sort(), ["getopt", "read", "setopt", "write"]);
assert.ok(permissions("voboost_cluster_socket", "tcp_socket").has("getattr"));
assert.equal(permissions("voboost", "tcp_socket", "netd").size, 0);
assert.equal(permissions("init", "tcp_socket", "netd").size, 0);
assert.ok(rules.transitions.some(([s,t,c,n,f]) => s === "voboost" && t === "voboost" && c === "tcp_socket" && n === "voboost_cluster_socket" && f === null));
assert.equal(permissions("netd", "fd").size, 0, "routing marks do not require access to netd descriptors");
assert.equal(permissions("dnsproxyd_socket", "sock_file").size, 0);
const can = permissions("self", "netlink_crypto_socket");
for (const permission of ["create", "bind", "read"]) assert.ok(can.has(permission), `OEM protocol 21 receiver requires ${permission}`);
for (const permission of ["write", "nlmsg_write"]) assert.ok(!can.has(permission), `passive CAN must not gain ${permission}`);
assert.ok(permissions("block_device", "dir").has("search"), "hardware coding probe must traverse /dev/block");
for (const permission of ["write", "ioctl"]) assert.ok(!permissions("block_device", "blk_file").has(permission), `coding probe must not gain block ${permission}`);

assert.deepEqual([...permissions("vdh_device", "blk_file")].sort(), ["getattr", "open", "read"], "exact OEM NV probe is read-only");
for (const target of ["block_device", "system_block_device", "boot_block_device", "modem_block_device", "persist_block_device", "misc_block_device", "gpt_block_device"]) {
    for (const permission of ["open", "read", "write", "ioctl"]) {
        assert.ok(!permissions(target, "blk_file").has(permission), `NV probe must not gain ${target}:${permission}`);
    }
}

assert.deepEqual([...permissions("voboost", "process", "voboost_restore")], ["getattr"]);
console.log("PASS native input policy and init inventory contract (host)");
