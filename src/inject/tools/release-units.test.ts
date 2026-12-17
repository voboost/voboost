import assert from "node:assert/strict";
import { linkSync, mkdirSync, mkdtempSync, readFileSync, renameSync, rmSync, symlinkSync, utimesSync, writeFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { test } from "node:test";

import { Blocked, ROOT } from "./lib.ts";
import { RELEASE, RESTORE, ROLES, sources, targetDirectory } from "./check-elf-imports.ts";
import { beginRole, captureRelease, finishRole, startGeneration, startPass, beginGroup, sealGroup, openRelease, saveCapture, releaseIdentity, validateReceipt } from "./release-units.ts";
import { createFile, inDirectory } from "./release-io.ts";
import type { ReleaseIdentity } from "./release-units.ts";

// The receipt is a local freshness record, never a signature. These cases use
// a temporary target directory; the committed receipt is not touched.
const LOGS = { "voboost-daemon": "daemon compiler log", "voboost-inject": "inject compiler log" };

function withTarget(run: (directory: string, release: string) => void): void {
    const directory = mkdtempSync(resolve(ROOT, ".voboost-receipt-"));
    try {
        const release = resolve(directory, RELEASE);
        mkdirSync(release, { recursive: true });
        for (const role of ROLES) {
            beginRole(directory, role, directory);
            writeFileSync(resolve(release, role), role);
        }
        for (const [name, path] of Object.entries(sources(directory, directory))) {
            if (ROLES.some((role) => role === name)) continue;
            mkdirSync(dirname(path), { recursive: true });
            writeFileSync(path, name === RESTORE ? "voboost-restore" : name);
        }
        run(directory, release);
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
}

test("the receipt binds both roles to the actual directory, revision and file identities", () => {
    withTarget((directory, release) => {
        const identity = releaseIdentity(directory, "rev-1", directory);
        assert.equal(identity.revision, "rev-1");
        assert.deepEqual(identity.files.slice(0, 2).map((file) => file[0]), ROLES.map((role) => resolve(release, role)));
        const row = (name: string) => JSON.stringify({ reason: "compiler-artifact", fresh: false, profile: { test: false }, target: { name, kind: ["bin"] },
            executable: resolve(release, name), filenames: [resolve(release, name)] }) + '\n{"reason":"build-finished","success":true}';
        const logs = { "voboost-daemon": row("voboost-daemon"), "voboost-inject": row("voboost-inject") };
        assert.deepEqual(validateReceipt({ identity, logs }, identity), logs);
        for (const role of ROLES) writeFileSync(resolve(directory, `${role}.jsonl`), logs[role]);
        for (const role of ROLES) finishRole(directory, role, directory);
        for (const invalid of [logs[ROLES[0]].replace('"fresh":false', '"fresh":true'),
            logs[ROLES[0]].replace('"fresh":false,', ''), logs[ROLES[0]].split("\n")[0],
            logs[ROLES[0]].replace('["bin"]', '["bin","custom-build"]'), logs[ROLES[0]].replace('["bin"]', '"bin"'),
            logs[ROLES[0]].replace('"success":true', '"success":false')])
            assert.throws(() => validateReceipt({ identity, logs: { ...logs, [ROLES[0]]: invalid } }, identity), /wrong compiler log/);
        assert.throws(() => captureRelease(directory, "rev-1", directory, directory, fixtureEnvironment()), /ENOENT/);
        for (const first of [logs["voboost-inject"], logs["voboost-daemon"].replaceAll(release, `${release}-old`)])
            assert.throws(() => validateReceipt({ identity, logs: { ...logs, "voboost-daemon": first } }, identity), /wrong compiler log/);
        assert.throws(() => validateReceipt(null, identity), /changed since capture/u);
        assert.throws(() => validateReceipt({ logs: LOGS }, identity), /changed since capture/u);
        // Another build directory is a different capture even with the same files.
        const other = resolve(directory, "elsewhere");
        const moved: ReleaseIdentity = { ...identity, files: identity.files.map(([path, ...rest]) => [path.replace(release, resolve(other, RELEASE)), ...rest]) };
        assert.throws(() => validateReceipt({ identity: moved, logs: LOGS }, identity), /changed since capture/u);
        // A stale revision is refused.
        assert.throws(() => validateReceipt({ identity: { ...identity, revision: "rev-0" }, logs: LOGS }, identity), /changed since capture/u);
        // A rebuilt file invalidates the previous receipt.
        writeFileSync(resolve(release, "voboost-inject"), "rebuilt inject");
        const rebuilt = releaseIdentity(directory, "rev-1", directory);
        assert.notDeepEqual(rebuilt, identity);
        assert.throws(() => validateReceipt({ identity, logs: LOGS }, rebuilt), /changed since capture/u);
        rmSync(resolve(release, "voboost-inject"));
        linkSync(resolve(release, "voboost-daemon"), resolve(release, "voboost-inject"));
        assert.throws(() => releaseIdentity(directory, "rev-1", directory), /shared role file/);
    });
});

test("a missing or empty compiler log of either role is never a pass", () => {
    withTarget((directory) => {
        const identity = releaseIdentity(directory, "rev-1", directory);
        assert.throws(() => validateReceipt({ identity, logs: { "voboost-daemon": "daemon compiler log" } }, identity), /missing voboost-inject compiler log/u);
        assert.throws(() => validateReceipt({ identity, logs: { "voboost-daemon": "daemon compiler log", "voboost-inject": "   " } }, identity), /missing voboost-inject compiler log/u);
        assert.throws(() => validateReceipt({ identity, logs: { "voboost-daemon": "", "voboost-inject": "inject compiler log" } }, identity), /missing voboost-daemon compiler log/u);
        assert.throws(() => validateReceipt({ identity, logs: LOGS }, { ...identity, revision: "" }), /changed since capture/u);
        assert.throws(() => releaseIdentity(directory, "", directory), Blocked);
    });
});

test("a relative and an absolute CARGO_TARGET_DIR name the same directory", () => {
    const previous = process.env.CARGO_TARGET_DIR;
    try {
        process.env.CARGO_TARGET_DIR = "relative-target";
        const relative = targetDirectory();
        process.env.CARGO_TARGET_DIR = resolve(ROOT, "relative-target");
        assert.equal(targetDirectory(), relative);
    } finally {
        if (previous === undefined) delete process.env.CARGO_TARGET_DIR;
        else process.env.CARGO_TARGET_DIR = previous;
    }
});

test("a pre-existing output, a backdated bin and a byte copy of the other role are not fresh builds", () => {
    withTarget((directory, release) => {
        const [daemon, inject] = ROLES;
        assert.throws(() => beginRole(directory, daemon, directory), /stale executable before/);
        utimesSync(resolve(release, inject), 1, 1);
        writeFileSync(resolve(directory, `${inject}.jsonl`), "{}");
        assert.throws(() => finishRole(directory, inject, directory), /stale executable/);
        writeFileSync(resolve(release, inject), daemon);
        assert.throws(() => releaseIdentity(directory, "rev", directory), /identical Android role bytes/);
    });
});

const fixtureEnvironment = () => ({ host: "aarch64-apple-darwin" as const, home: "/fixture", ndk: "29.0.14206865", bin: "/fixture/bin" });
function generation(root: string) {
    const directory = mkdtempSync(resolve(root, "versionless."));
    startGeneration(directory, "rev", root, fixtureEnvironment());
    for (const pass of ["first", "second"]) {
        startPass(directory, pass);
        const target = resolve(directory, pass);
        for (const role of ROLES) {
            beginRole(target, role, target);
            const file = resolve(target, RELEASE, role);
            mkdirSync(dirname(file), { recursive: true });
            writeFileSync(file, role);
            const bin = { reason: "compiler-artifact", fresh: false, profile: { test: false }, target: { name: role, kind: ["bin"] },
                executable: file, filenames: [file] };
            writeFileSync(resolve(target, role + ".jsonl"), [JSON.stringify(bin),
                JSON.stringify({ reason: "build-finished", success: true })].join("\n"));
            finishRole(target, role, target);
        }
    }
    const paths = sources(resolve(directory, "second"), directory, root);
    for (const group of ["implant", "install", "uninstall", "restore", "selinux"]) beginGroup(directory, group, root);
    for (const [name, path] of Object.entries(paths)) {
        if (ROLES.some(role => role === name) || name === "voboost.rc") continue;
        mkdirSync(dirname(path), { recursive: true });
        writeFileSync(path, name === RESTORE ? "voboost-restore" : name);
    }
    for (const group of ["implant", "install", "uninstall", "restore", "selinux"]) sealGroup(directory, group, root);
    return { directory, paths, capture: () => captureRelease(directory, "rev", root, root, fixtureEnvironment()) };
}

test("every producer and both compiler passes stay bound before capture", () => {
    withTarget(root => {
        const prior = generation(root);
        assert.throws(() => beginGroup(prior.directory, "install", root), /pre-existing/);
        const old = generation(root);
        const log = resolve(old.directory, "first", ROLES[1] + ".jsonl");
        utimesSync(log, 1, 1);
        assert.throws(old.capture, /stale compiler log/);
        rmSync(log);
        linkSync(resolve(old.directory, "first", ROLES[0] + ".jsonl"), log);
        assert.throws(old.capture, /shared role file/);
        for (const name of Object.keys(prior.paths)) {
            const next = generation(root);
            next.capture();
            const file = next.paths[name as keyof typeof next.paths];
            writeFileSync(file + ".copy", readFileSync(file));
            renameSync(file + ".copy", file);
            assert.throws(next.capture, /changed after|stale compiler log/);
        }
        for (const pass of ["first", "second"]) {
            const next = generation(root);
            assert.throws(() => startPass(next.directory, pass), /EEXIST/);
            const path = resolve(next.directory, pass, ROLES[0] + ".jsonl");
            writeFileSync(path, readFileSync(resolve(prior.directory, pass, ROLES[0] + ".jsonl")));
            assert.throws(next.capture, /wrong compiler log/);
        }
        const next = generation(root);
        for (const abi of ["arm64-v8a", "armeabi-v7a"] as const) {
            const key = ("libimplant-" + abi + ".so") as keyof typeof next.paths;
            renameSync(prior.paths[key], next.paths[key]);
        }
        renameSync(resolve(prior.directory, "implant.seal"), resolve(next.directory, "implant.seal"));
        assert.throws(next.capture, /stale generation|changed after/);
    });
});

test("separate captures cannot inherit evidence; no write follows a linked name or directory", () => {
    withTarget((directory, release) => {
        const run = generation(directory);
        const evidence = run.capture();
        const one = saveCapture(evidence, directory), two = saveCapture(evidence, directory);
        assert.notEqual(one, two);
        assert.throws(() => openRelease("captured", one, directory, directory, () => "other", fixtureEnvironment), /changed generation/);
        assert.throws(() => openRelease("captured", one, directory, directory, () => "rev",
            () => ({ ...fixtureEnvironment(), home: "/different" })), /changed generation/);
        const active = openRelease("captured", one, directory, directory, () => "rev", fixtureEnvironment);
        assert.throws(() => openRelease("accepted", two, directory, directory, () => "rev", fixtureEnvironment), Blocked);
        const path = (token: string) => resolve(directory, `build/release-${token}/receipt`);
        writeFileSync(path(one), readFileSync(path(two)));
        assert.throws(() => active.recheck(), /changed Android/);
        const victim = resolve(directory, "victim"), link = resolve(directory, "link");
        writeFileSync(victim, "foreign");
        symlinkSync(victim, link);
        assert.throws(() => createFile(link, "overwrite"));
        assert.equal(readFileSync(victim, "utf8"), "foreign");
        const stage = resolve(directory, "stage"), moved = resolve(directory, "moved");
        mkdirSync(stage);
        assert.throws(() => inDirectory(stage, () => {
            renameSync(stage, moved);
            mkdirSync(stage);
            writeFileSync(resolve(stage, "keep"), "other run");
            writeFileSync("keep", "our run", { flag: "wx" });
        }), /directory replaced/);
        assert.equal(readFileSync(resolve(stage, "keep"), "utf8"), "other run");
        assert.equal(readFileSync(resolve(moved, "keep"), "utf8"), "our run");
        symlinkSync(release, `${link}-dir`);
        assert.throws(() => createFile(resolve(`${link}-dir`, "new"), "redirect"), /unsafe directory/);
        writeFileSync(resolve(run.directory, "second", `${ROLES[1]}.jsonl`), evidence.logs[ROLES[1]] + "\n");
        assert.throws(run.capture, /changed after build/);
    });
});
