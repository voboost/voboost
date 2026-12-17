#!/usr/bin/env node
import assert from "node:assert/strict";
import { execFileSync, spawnSync } from "node:child_process";
import { lstatSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, rmdirSync, symlinkSync, unlinkSync } from "node:fs";
import { join } from "node:path";
import { main, ndkTool, ROOT } from "./lib.ts";
import { NAMES } from "./android-artifacts.ts";
import { openRelease } from "./release-units.ts";
import { checkUnsigned } from "./prepare-beta1-unsigned.ts";
import { createFile, inDirectory } from "./release-io.ts";

main(() => {
    const release = openRelease("accepted");
    const readelf = ndkTool("llvm-readelf"), objcopy = ndkTool("llvm-objcopy");
    assert.ok(readelf && objcopy, "NDK llvm-readelf and llvm-objcopy required");
    const build = join(ROOT, "build");
    const parent = join(build, inDirectory(build, () => mkdtempSync("unsigned-test-")));
    inDirectory(parent, () => {
        const foreign = join(parent, "foreign");
        mkdirSync(foreign);
        createFile(join(foreign, "keep"), "foreign");
        const linked = join(parent, "linked");
        symlinkSync(foreign, linked);
        for (const extension of ["sh", "ts"]) {
            const adapter = join(ROOT, `tools/prepare-beta1-unsigned.${extension}`);
            assert.doesNotMatch(readFileSync(adapter, "utf8"), /\.\.\/voboost\/|openssl|SIGNING_KEY/);
            const run = (output: string, env = process.env) => {
                const result = spawnSync(extension === "ts" ? process.execPath : "/bin/bash",
                    [adapter, output], { cwd: parent, env, encoding: "utf8" });
                if (result.error) throw result.error;
                assert.notEqual(result.status, null, `adapter terminated by ${result.signal}`);
                return result;
            };
            const output = join(parent, extension);
            if (extension === "ts") mkdirSync(output);
            const result = run(output);
            assert.equal(result.status, 0, result.stderr);
            release.verifyExport(output);
            assert.deepEqual(readdirSync(output).sort(), [...NAMES].sort());
            for (const name of NAMES) {
                const file = join(output, name), stat = lstatSync(file);
                assert.equal(stat.nlink, 1);
                assert.equal(stat.mode & 0o777, name === "voboost.rc" || name.endsWith(".so") ? 0o644 : 0o755);
                assert.deepEqual(readFileSync(file), release.bytes[name]);
            }
            for (const unsafe of [foreign, linked, join(linked, "out")]) assert.notEqual(run(unsafe).status, 0);
            assert.deepEqual(readdirSync(foreign), ["keep"]);
            assert.equal(readFileSync(join(foreign, "keep"), "utf8"), "foreign");
            const absent = join(parent, "refused");
            for (const changed of [{ VOBOOST_RELEASE_CAPTURE: "" }, { CARGO_TARGET_DIR: join(parent, "missing") }])
                assert.notEqual(run(absent, { ...process.env, ...changed }).status, 0);
            assert.equal(lstatSync(absent, { throwIfNoEntry: false }), undefined);
            inDirectory(output, () => {
                for (const name of NAMES) {
                    const mode = lstatSync(name).mode & 0o777;
                    unlinkSync(name);
                    createFile(name, "substituted", mode);
                    assert.throws(() => release.verifyExport(output), /exported bytes differ/);
                    unlinkSync(name);
                    createFile(name, release.bytes[name], mode);
                }
                unlinkSync("voboost.rc");
                symlinkSync(join(ROOT, "config/voboost.rc"), "voboost.rc");
                assert.throws(() => release.verifyExport(output), /regular non-empty file/);
                for (const name of NAMES) unlinkSync(name);
            });
            rmdirSync(extension);
        }
        // Exercise the actual byte policy without mutating or cloning the accepted target.
        const daemon = release.bytes["voboost-daemon"];
        const verify = (input: Buffer) => checkUnsigned(readelf, "voboost-daemon", input);
        assert.throws(() => checkUnsigned(readelf, "libimplant-armeabi-v7a.so", release.bytes["libimplant-arm64-v8a.so"]), /wrong ABI/);
        assert.throws(() => verify(Buffer.concat([daemon, Buffer.from("/Users/build/private/source")])), /host path/);
        assert.throws(() => verify(Buffer.concat([daemon, Buffer.from("VOBOOST\0"), Buffer.alloc(72)])), /already role-signed/);
        assert.throws(() => verify(Buffer.concat([daemon, Buffer.from("VOBOOST_EMULATOR_DAEMON_SELINUX_SKIP_V1\0")])), /emulator profile/);
        const payload = join(parent, "debug-section"), debug = join(parent, "debug-elf");
        createFile(payload, "debug");
        createFile(debug, daemon);
        execFileSync(objcopy, ["--add-section", `.debug_fixture=${payload}`, debug]);
        assert.throws(() => verify(readFileSync(debug)), /debug sections/);
        release.recheck();
        // Never recursively delete a path which may have been replaced during a probe.
        for (const file of ["debug-section", "debug-elf", "linked"]) unlinkSync(file);
        inDirectory(foreign, () => unlinkSync("keep"));
        rmdirSync("foreign");
    });
    rmdirSync(parent);
    console.log("prepare-beta1-unsigned: both adapters match the accepted inventory; hostile gates OK");
}, "prepare-beta1-unsigned");
