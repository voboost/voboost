import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { parsePolicy } from "./gen-policy-rules.ts";

// Interpret the subset of Android init used by this payload. Reject unmodelled effects.
const services = new Map<string, Map<string, string[]>>();
const actions: { when: string[]; commands: string[] }[] = [];
let service: Map<string, string[]> | undefined;
const payload = new URL("../config/voboost.rc", import.meta.url);
for (const line of readFileSync(payload, "utf8").split("\n")) {
    const body = line.split("#")[0].trim();
    if (!body) continue;
    const [op, ...args] = body.split(/\s+/);
    if (op === "service") {
        const [name, ...argv] = args;
        assert(!services.has(name), name);
        service = new Map([["argv", argv]]);
        services.set(name, service);
    } else if (op === "on") {
        service = undefined;
        assert(args.length % 2 === 1 && args.every((x, i) => !(i % 2) || x === "&&"));
        actions.push({ when: args.filter((_, i) => !(i % 2)), commands: [] });
    } else if (service) {
        assert(!service.has(op), op);
        service.set(op, args);
    } else {
        assert((op === "start" || op === "stop") && args.length === 1, body);
        actions.at(-1)!.commands.push(`${op} ${args[0]}`);
    }
}
const { allows, types } = parsePolicy(readFileSync(new URL("../selinux/voboost.te", import.meta.url), "utf8"));
assert(!allows.some(([s,t,c,p]) => s === "init" && t === "voboost_data_file" && c === "file" && p.includes("relabelto")));
const uninstall = "DAC_READ_SEARCH DAC_OVERRIDE KILL SYS_ADMIN SYS_BOOT SYS_PTRACE";
const runtime = "SYS_PTRACE DAC_READ_SEARCH DAC_OVERRIDE KILL CHOWN FSETID";
const restore = "DAC_READ_SEARCH DAC_OVERRIDE SYS_ADMIN";
const expected = [
    ["install", "install", "install", "CHOWN DAC_READ_SEARCH DAC_OVERRIDE SYS_ADMIN"],
    ["relabel", "selinux --relabel", "relabel", "DAC_OVERRIDE DAC_READ_SEARCH FOWNER"],
    ["restore", "restore --init-dispatch", "restore", restore],
    ["system-update", "restore --product-system-update", "restore", restore],
    ["uninstall", "uninstall", "uninstall", uninstall],
    ["uninstall-watchdog", "uninstall --watch-uninstall", "uninstall", uninstall],
    ["uninstall-successor", "uninstall --complete-uninstall", "uninstall", uninstall],
    ["resource-uninstall-resume", "uninstall --resume-resource-uninstall", "uninstall", uninstall],
    ["daemon", "daemon", "", `${runtime} NET_ADMIN`],
    ["inject", "inject", "", runtime],
    ["reboot", "inject --reboot", "reboot", ""],
];
assert.equal(services.size, expected.length);
for (const [name, command, role, caps] of expected) {
    const domain = role ? `voboost_${role}` : "voboost";
    const actual = services.get(`voboost-${name}`)!;
    const options = new Map<string, string[]>([
        ["argv", `/data/voboost/voboost-${command}`.split(" ")],
        ["disabled", []], ["user", ["root"]], ["seclabel", [`u:r:${domain}:s0`]],
        ["class", [name === "relabel" ? "core" : "late_start"]],
        ["group", role === "" ? ["root", "readproc", "inet"] : name === "system-update" ? ["root", "readproc"] : ["root"]],
    ]);
    if (!role) options.set("writepid", [`/data/voboost/run/${name}.pid`]);
    else if (name.startsWith("uninstall-")) options.set("shutdown", ["critical"]);
    else options.set("oneshot", []);
    if (caps) {
        options.set("capabilities", caps.split(" ").sort());
        actual.get("capabilities")?.sort();
        assert(types.includes(domain));
        const grants = allows.filter(([s,t,c]) => s === domain && t === "self" && c === "capability");
        const expectedCaps = role ? caps : `${runtime} NET_ADMIN`;
        assert.deepEqual(new Set(grants.flatMap(row => row[3])), new Set(expectedCaps.toLowerCase().split(" ")), domain);
    }
    assert.deepEqual(actual, options, name);
}
const ready = "property:voboost.relabel.ready=1";
const boot = "property:sys.boot_completed=1";
const daemon = "property:init.svc.voboost-daemon=";
const triggers = ["post-fs-data", ready, boot, ...["running", "restarting", "stopped"].map(x => daemon + x)];
for (const { when } of actions) assert(when.every(x => triggers.includes(x)));
function emit(event: string, ...state: string[]) {
    return actions.filter(({ when }) => when.includes(event) && when.every(x => x === event || state.includes(x)))
        .flatMap(action => action.commands);
}
assert.deepEqual(emit("post-fs-data"), ["start voboost-relabel"]);
const start = ["start voboost-install", "start voboost-daemon"];
const resume = "start voboost-resource-uninstall-resume";
assert.deepEqual(emit(boot), [resume]); // relabel failed or still pending
assert.deepEqual(emit(ready), start);
assert.deepEqual(emit(boot, ready).sort(), [resume, "start voboost-restore"].sort());
assert.deepEqual(emit(ready, boot), [...start, "start voboost-restore"]);
assert.deepEqual(emit(daemon + "running"), ["start voboost-inject"]);
for (const state of ["restarting", "stopped"]) assert.deepEqual(emit(daemon + state), ["stop voboost-inject"]);
assert.equal(actions.reduce((count, action) => count + action.commands.length, 0), 8);
