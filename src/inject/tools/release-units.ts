import { execFileSync } from "node:child_process";
import { createHash, randomUUID } from "node:crypto";
import { lstatSync, mkdirSync, mkdtempSync, readdirSync, readFileSync, renameSync } from "node:fs";
import { basename, dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { Blocked, ROOT, releaseEnvironment } from "./lib.ts";
import { artifactDirectory, distinctFiles, exactKind, inventory, NAMES, RESTORE, ROLES, sources, targetDirectory } from "./android-artifacts.ts";
import type { InputName, Role } from "./android-artifacts.ts";
import { createFile, inDirectory, singleFile } from "./release-io.ts";

const digest = (data: Buffer | string) => createHash("blake2b512").update(data).digest("hex");
const same = (a: unknown, b: unknown) => JSON.stringify(a) === JSON.stringify(b);
const head = () => execFileSync("git", ["rev-parse", "--verify", "HEAD"], { cwd: ROOT, encoding: "utf8" }).trim();

/** Local build continuity, not a signature or a compatibility test. */
export type ReleaseIdentity = { revision: string; files: string[][]; contents: string[] };
type Logs = Record<Role, string>;
export type ReleaseEvidence = { environment: ReturnType<typeof releaseEnvironment>; identity: ReleaseIdentity; logs: Logs; firstLogs: Logs; generation: string; seals: unknown[] };

function snapshot(target: string, revision: string, root: string, checkout = root) {
    if (!revision) throw new Blocked("missing checkout revision");
    const files = inventory(target, root, checkout);
    const names: InputName[] = [...NAMES, RESTORE];
    const bytes = {} as Record<InputName, Buffer>;
    for (const [i, name] of names.entries()) bytes[name] = readFileSync(files[i][0]);
    if (!same(files, inventory(target, root, checkout))) throw new Error("files changed during read");
    if (bytes[ROLES[0]].equals(bytes[ROLES[1]])) throw new Error("identical Android role bytes");
    if (!bytes[RESTORE].equals(bytes["voboost-restore"])) throw new Error("restore differs from selected Cargo output");
    return { bytes, identity: { revision, files, contents: names.map((name) => digest(bytes[name])) } };
}

export function releaseIdentity(target: string, revision: string, root = ROOT): ReleaseIdentity {
    return snapshot(target, revision, root).identity;
}

function validateLog(role: Role, file: string, log: string): void {
    const rows = log.split("\n").filter(Boolean).map((line) => JSON.parse(line));
    const artifacts = rows.filter((row) => row.reason === "compiler-artifact");
    if (artifacts.some((row) => !["bin", "lib", "custom-build", "proc-macro"].some((kind) => exactKind(row.target.kind, kind))))
        throw new Error(`${role}: wrong compiler log kind`);
    const binaries = artifacts.filter((row) => exactKind(row.target.kind, "bin"));
    const bin = binaries[0];
    if (binaries.length !== 1 || bin.target.name !== role || bin.executable !== file || !same(bin.filenames, [file]) ||
        bin.fresh !== false || bin.profile?.test !== false || rows.filter((row) => row.reason === "build-finished").length !== 1 ||
        rows.at(-1)?.reason !== "build-finished" || rows.at(-1).success !== true) throw new Error(`${role}: wrong compiler log`);
}

export function validateReceipt(evidence: unknown, expected: ReleaseIdentity): Record<Role, string> {
    const value = evidence as ReleaseEvidence | null;
    if (!value || !same(expected, value.identity))
        throw new Error("revision, target directory or final Android files changed since capture");
    for (const role of ROLES) if (!value.logs?.[role]?.trim()) throw new Blocked(`missing ${role} compiler log`);
    if (Object.keys(value.logs).length !== ROLES.length) throw new Error("unexpected compiler logs");
    for (const [i, role] of ROLES.entries()) validateLog(role, expected.files[i][0], value.logs[role]);
    return value.logs;
}

// Both passes start empty. Never delete a stale output to simulate freshness.
export function beginRole(directory: string, role: Role, target = targetDirectory()): void {
    const file = resolve(artifactDirectory(target), role);
    if (lstatSync(file, { throwIfNoEntry: false })) throw new Error(`${role}: stale executable before build`);
    createFile(resolve(directory, `${role}.start`), file);
}

function readRole(directory: string, role: Role, target: string) {
    const file = resolve(artifactDirectory(target), role), log = resolve(directory, `${role}.jsonl`);
    const start = resolve(directory, `${role}.start`);
    const before = distinctFiles([start, file, log]);
    if (singleFile(start).toString() !== file || BigInt(before[1][5]) < BigInt(before[0][5]))
        throw new Error(`${role}: stale executable or wrong target`);
    if (BigInt(before[2][5]) < BigInt(before[1][5])) throw new Error(`${role}: stale compiler log`);
    const bytes = readFileSync(file), text = singleFile(log).toString();
    validateLog(role, file, text);
    if (!same(before, distinctFiles([start, file, log]))) throw new Error(`${role}: files changed during capture`);
    return { seal: { before, binary: digest(bytes), log: digest(text) }, text };
}

// Seal each invocation before Cargo can run again, including the first role.
export function finishRole(directory: string, role: Role, target = targetDirectory()): void {
    const { seal } = readRole(directory, role, target);
    createFile(resolve(directory, `${role}.seal`), JSON.stringify(seal));
}

const groups: Record<string, InputName[]> = {
    config: ["voboost.rc"], implant: ["libimplant-arm64-v8a.so", "libimplant-armeabi-v7a.so"],
    install: ["voboost-install"], uninstall: ["voboost-uninstall"], restore: [RESTORE, "voboost-restore"],
    selinux: ["voboost-selinux"],
};

// Files are born under an exclusive generation, never discovered by scanning
// shared build outputs. The sole source input (rc) is pinned before any build.
function groupPaths(directory: string, group: string, root: string) {
    if (!Object.hasOwn(groups, group)) throw new Error("unknown release group");
    const paths = sources(resolve(directory, "second"), directory, root);
    return groups[group].map(name => paths[name]);
}
export function beginGroup(directory: string, group: string, root = ROOT) {
    const paths = groupPaths(directory, group, root);
    for (const path of paths)
        if (lstatSync(path, { throwIfNoEntry: false })) throw new Error("pre-existing generation output: " + path);
    createFile(resolve(directory, group + ".start"), JSON.stringify(paths));
}
function groupSeal(directory: string, group: string, root: string) {
    const paths = groupPaths(directory, group, root);
    const files = distinctFiles(paths);
    const contents = paths.map(path => digest(readFileSync(path)));
    if (!same(files, distinctFiles(paths))) throw new Error("changed release output");
    const start = resolve(directory, group === "config" ? "generation" : group + ".start");
    const marker = distinctFiles([start])[0];
    if (group !== "config" && (singleFile(start).toString() !== JSON.stringify(paths) ||
        files.some(row => BigInt(row[5]) < BigInt(marker[5])))) throw new Error("stale generation output");
    return { generation: digest(singleFile(resolve(directory, "generation"))), marker, files, contents };
}
export function sealGroup(directory: string, group: string, root = ROOT) {
    createFile(resolve(directory, group + ".seal"), JSON.stringify(groupSeal(directory, group, root)));
}
export function startGeneration(directory: string, revision: string, root = ROOT, environment = releaseEnvironment()) {
    if (readdirSync(directory).length) throw new Error("nonempty release generation");
    createFile(resolve(directory, "generation"), JSON.stringify({ directory, revision, environment, id: directoryId(directory) }));
    sealGroup(directory, "config", root);
}
export function startPass(directory: string, pass: string) {
    if (pass !== "first" && pass !== "second") throw new Error("unknown build pass");
    inDirectory(directory, () => mkdirSync(pass, 0o700));
    const target = resolve(directory, pass);
    createFile(resolve(directory, pass + ".start"), directoryId(target));
}

function checkGeneration(directory: string, revision: string, target: string, environment: ReturnType<typeof releaseEnvironment>) {
    const start = singleFile(resolve(directory, "generation"));
    if (dirname(directory) !== target || !/^versionless\.[a-zA-Z0-9]+$/.test(basename(directory)) ||
        !same(JSON.parse(start.toString()), { directory, revision, environment, id: directoryId(directory) }))
        throw new Error("changed generation, environment, revision or target");
}

function capture(directory: string, revision: string, target: string, root: string, environment = releaseEnvironment()) {
    checkGeneration(directory, revision, target, environment);
    const second = resolve(directory, "second"), first = resolve(directory, "first");
    const { identity, bytes } = snapshot(second, revision, directory, root);
    const seals: unknown[] = [];
    for (const group of Object.keys(groups)) {
        const seal = groupSeal(directory, group, root);
        if (!same(seal, JSON.parse(singleFile(resolve(directory, group + ".seal")).toString())))
            throw new Error(group + ": changed after build");
        seals.push(seal);
    }
    const paths = identity.files.map(([file]) => file);
    for (const pass of [first, second]) for (const role of ROLES) {
        if (pass === first) paths.push(resolve(artifactDirectory(pass), role));
        paths.push(resolve(pass, role + ".jsonl"));
    }
    const before = distinctFiles(paths);
    const readPass = (pass: string) => {
        const logs = {} as Logs;
        if (directoryId(pass) !== singleFile(pass + ".start").toString()) throw new Error("changed build directory");
        for (const [i, role] of ROLES.entries()) {
            const { seal, text } = readRole(pass, role, pass);
            if (!same(seal, JSON.parse(singleFile(resolve(pass, role + ".seal")).toString())) ||
                seal.binary !== identity.contents[i] || (pass === second && !same(seal.before[1], identity.files[i].slice(0, 6))))
                throw new Error(role + ": executable or log changed after build or passes differ");
            seals.push(seal);
            logs[role] = text;
        }
        return logs;
    };
    const firstLogs = readPass(first), logs = readPass(second);
    if (!same(before, distinctFiles(paths)) || !same(identity.files, inventory(second, directory, root))) throw new Error("files changed during capture");
    validateReceipt({ identity, logs }, identity);
    return { bytes, evidence: { environment, identity, logs, firstLogs, generation: directory, seals } };
}
export function captureRelease(directory: string, revision: string, target = targetDirectory(), root = ROOT, environment = releaseEnvironment()): ReleaseEvidence {
    return capture(directory, revision, target, root, environment).evidence;
}

const stages = ["captured", "hardened", "audited", "reviewed", "accepted"] as const;
export type Stage = (typeof stages)[number];
const build = (root: string) => resolve(root, "build");
const stamp = (index: number, stage: Stage, token: string) => `${index}:${stage}:${token}`;

function capturePath(root: string, token?: string): string {
    if (!token || !/^[a-f0-9]{128}$/.test(token)) throw new Blocked("explicit Android capture required");
    return resolve(build(root), `release-${token}`);
}

export function saveCapture(evidence: ReleaseEvidence, root = ROOT): string {
    // Even a second capture of exactly the same inputs starts unreviewed.
    const raw = JSON.stringify({ nonce: randomUUID(), ...evidence });
    const token = digest(raw), directory = capturePath(root, token);
    inDirectory(build(root), () => mkdirSync(`release-${token}`, 0o700));
    createFile(resolve(directory, "receipt"), raw);
    createFile(resolve(directory, "0"), stamp(0, "captured", token));
    return token;
}

// Append-only, exclusive transitions. Starting a repeat check revokes all
// later results BEFORE opening inputs/tools. A competing finisher cannot
// overwrite a newer attempt, even if it observed the same prerequisite.
function journal(root: string, token: string, required: Stage) {
    const directory = capturePath(root, token);
    const entries = readdirSync(directory).filter((name) => name !== "receipt");
    const index = entries.length - 1;
    if (index < 0 || entries.some((name) => !/^(0|[1-9]\d*)$/.test(name) || Number(name) > index))
        throw new Error("invalid release journal");
    let stage: Stage = "captured";
    for (let i = 0; i <= index; i++) {
        const entry = singleFile(resolve(directory, String(i))).toString();
        const step = stages.find((name) => stamp(i, name, token) === entry);
        if (!step || (i === 0 && step !== "captured") || stages.indexOf(step) > stages.indexOf(stage) + 1)
            throw new Error("invalid Android build evidence chain");
        stage = step;
    }
    if (stages.indexOf(stage) < stages.indexOf(required)) throw new Blocked(`missing ${required} Android build evidence`);
    return { index, stage, directory, append(next: Stage) {
        createFile(resolve(directory, String(index + 1)), stamp(index + 1, next, token));
    } };
}

export function beginAudit(stage: Exclude<Stage, "accepted">, token = process.env.VOBOOST_RELEASE_CAPTURE ?? "",
    root = ROOT, target = targetDirectory(), revision = head) {
    const previous = journal(root, token, stage);
    previous.append(stage);
    const release = openRelease(stage, token, root, target, revision);
    if (release.index !== previous.index + 1) throw new Error("concurrent release audit");
    return release;
}

export function openRelease(stage: Stage, token = process.env.VOBOOST_RELEASE_CAPTURE ?? "",
    root = ROOT, target = targetDirectory(), revision = head, environment = releaseEnvironment) {
    const state = journal(root, token, stage);
    const load = () => {
        const raw = singleFile(resolve(state.directory, "receipt"));
        if (digest(raw) !== token) throw new Error("changed Android build evidence");
        const { nonce, ...saved } = JSON.parse(raw.toString());
        if (!nonce || typeof saved.generation !== "string") throw new Error("missing generation evidence");
        const { bytes, evidence } = capture(saved.generation, revision(), target, root, environment());
        if (!same(saved, evidence)) throw new Error("changed Android build evidence");
        if (journal(root, token, stage).index !== state.index) throw new Error("audit changed during verification");
        return { bytes, environment: evidence.environment, logs: evidence.logs, firstLogs: evidence.firstLogs, generation: evidence.generation };
    };
    const current = load();
    const recheck = () => { load(); };
    return { ...current, token, index: state.index, recheck, complete(next: Stage) {
        recheck();
        if (stage !== state.stage || next !== stages[stages.indexOf(stage) + 1]) throw new Error(`invalid release transition ${stage} to ${next}`);
        state.append(next);
    }, verifyExport(directory: string) {
        if (stage !== "accepted") throw new Error("unaccepted Android export");
        const inventoryMatches = () => same(readdirSync(directory).sort(), [...NAMES].sort());
        if (!inventoryMatches()) throw new Error("exported inventory differs");
        const paths = NAMES.map((name) => resolve(directory, name));
        const before = distinctFiles(paths);
        for (const [i, name] of NAMES.entries()) {
            if (!singleFile(paths[i]).equals(current.bytes[name])) throw new Error(`${name}: exported bytes differ from accepted build`);
            const mode = name === "voboost.rc" || name.endsWith(".so") ? 0o644 : 0o755;
            if ((lstatSync(paths[i]).mode & 0o7777) !== mode) throw new Error(`${name}: wrong export mode`);
        }
        recheck();
        if (!inventoryMatches() || !same(before, distinctFiles(paths))) throw new Error("export changed during verification");
    } };
}

// Existing product callers spawn make and the exporter as siblings, with no
// shared mutable environment. Hand off once per caller process lifetime, never
// by selecting the newest receipt. An ambiguous caller must pass a token.
function processField(pid: string, field: string): string {
    if (!/^[1-9]\d*$/.test(pid)) throw new Error("invalid release caller");
    const value = execFileSync("ps", ["-p", pid, "-o", `${field}=`], { encoding: "utf8", env: { ...process.env, LC_ALL: "C" } }).trim();
    if (!value) throw new Error("missing release caller");
    return value;
}
function prefix(pid: string) {
    return `handoff-${pid}-${digest(processField(pid, "lstart")).slice(0, 32)}-`;
}
export function exportCapture(caller = String(process.ppid)): string {
    if (process.env.VOBOOST_RELEASE_CAPTURE !== undefined) return process.env.VOBOOST_RELEASE_CAPTURE;
    const key = prefix(caller);
    const matches = readdirSync(build(ROOT)).filter((name) => name.startsWith(key));
    if (matches.length !== 1) throw new Blocked("missing or ambiguous caller capture");
    const token = matches[0].slice(key.length);
    if (singleFile(resolve(build(ROOT), matches[0])).toString() !== token) throw new Error("changed capture handoff");
    return token;
}

function directoryId(path: string): string {
    const stat = lstatSync(path, { bigint: true });
    if (!stat.isDirectory()) throw new Error(`unsafe directory: ${path}`);
    return `${stat.dev}:${stat.ino}`;
}

function stageRestore() {
    const root = resolve(process.env.VOBOOST_GENERATION_ROOT || ROOT);
    const paths = sources(targetDirectory(), root);
    const output = paths["voboost-restore"];
    const ensure = (path: string) => {
        if (path === root) return;
        ensure(dirname(path));
        inDirectory(dirname(path), () => {
            if (!lstatSync(basename(path), { throwIfNoEntry: false })) mkdirSync(basename(path));
        });
    };
    ensure(dirname(output));
    inDirectory(dirname(output), () => {
        const name = basename(output);
        const before = lstatSync(name, { throwIfNoEntry: false });
        if (before && (!before.isFile() || before.nlink !== 1)) throw new Error("unsafe staged restore");
        const temporary = `${name}.${randomUUID()}`;
        createFile(temporary, readFileSync(paths[RESTORE]), 0o755);
        renameSync(temporary, name);
    });
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
    const [, , command, directory, argument] = process.argv;
    if (command === "--target") console.log(targetDirectory());
    else if (command === "--accepted") console.log(openRelease("accepted", exportCapture()).token);
    else if (command === "--export") {
        if (!argument || (process.env.VOBOOST_RELEASE_CAPTURE !== undefined && argument !== process.env.VOBOOST_RELEASE_CAPTURE))
            throw new Error("expected capture required for export");
        openRelease("accepted", argument).verifyExport(directory);
    } else if (command === "--stage-restore") stageRestore();
    else if (command === "--temporary") {
        const target = targetDirectory();
        mkdirSync(target, { recursive: true });
        const generation = inDirectory(target, () => resolve(target, mkdtempSync("versionless.")));
        startGeneration(generation, head());
        console.log(generation);
    } else if (command === "--pass") {
        const environment = releaseEnvironment();
        checkGeneration(directory, head(), targetDirectory(), environment);
        startPass(directory, argument);
        console.log(environment.bin);
    } else if (command === "--seal") sealGroup(directory, argument);
    else if (command === "--empty") beginGroup(directory, argument);
    else if (command === "--record") createFile(directory, readFileSync(0));
    else if (command === "--handoff") {
        const { token } = openRelease("accepted");
        const key = prefix(processField(directory, "ppid"));
        createFile(resolve(build(ROOT), key + token), token);
    } else if (command === "--begin" || command === "--finish") {
        if (!ROLES.includes(argument as Role)) throw new Error("unknown build role");
        (command === "--begin" ? beginRole : finishRole)(directory, argument as Role);
    } else if (command === "--capture") {
        const evidence = captureRelease(directory, argument);
        if (head() !== argument) throw new Error("revision changed during reproducibility build");
        console.log(saveCapture(evidence));
    } else throw new Error("unknown release evidence command");
}
