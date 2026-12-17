import { fixtureNdk } from "./fixture-ndk.ts";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdirSync, mkdtempSync, readFileSync, realpathSync, renameSync, rmSync, symlinkSync, unlinkSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { ROOT, HOSTS, ndkBin, NDK_REVISION } from "./lib.ts";

type Call = { tool: string; args: string[]; env: Record<string, string>; cwd: string };
const build = join(ROOT, "build");
mkdirSync(build, { recursive: true });
const cwd = realpathSync(mkdtempSync(join(build, "make-contract-")));
const bin = join(cwd, "bin");
const ndk = join(cwd, "ndk");
const log = join(cwd, "calls");
const roles = ["NATIVE_EXECUTABLE", "RELEASE_CATALOG", "RESTORE", "AGENT_CATALOG"];

// Execute the component Makefile with no inherited credentials, user tools or real builds.
// The role inputs are empty existence markers; no crypto tool is in PATH.
function run(target: string, inputs: string[] = [], failure = "", success = true,
    homes: NodeJS.ProcessEnv = { NDK_HOME: ndk }, args: string[] = []): Call[] {
    writeFileSync(log, "");
    const result = spawnSync("/usr/bin/make", ["-f", join(ROOT, "Makefile"), "MAKE=submake", target, ...args,
        ...inputs.map(role => `${role}_PUBLIC_KEY_PEM=${cwd}/${role}.pem`)], {
        cwd, encoding: "utf8", env: { PATH: bin, HOME: cwd, TMPDIR: cwd, ...homes, LOG: log, FAIL: failure },
    });
    assert.ifError(result.error);
    assert.notEqual(result.status, null);
    assert.equal(result.status === 0, success, `${target}: ${result.stderr}`);
    return readFileSync(log, "utf8").split("\n").filter(Boolean).map(line => JSON.parse(line));
}

try {
    for (const path of ["bin", "daemon", "injector", "uninstall", "restore", "install", "implant",
        "ndk/toolchains/llvm/prebuilt", "ndk/build/cmake"]) mkdirSync(join(cwd, path), { recursive: true });
    for (const name of [...roles.map(role => `${role}.pem`), "ndk/build/cmake/android.toolchain.cmake"]) writeFileSync(join(cwd, name), "");
    for (const name of ["mkdir", "sed", "head", "cat", "mktemp", "rm", "uname", "find"]) {
        const command = spawnSync("/bin/sh", ["-c", `command -v ${name}`], { encoding: "utf8", env: { PATH: "/usr/bin:/bin" } });
        assert.equal(command.status, 0);
        symlinkSync(command.stdout.trim(), join(bin, name));
    }
    const host = process.platform === "darwin" ? HOSTS[1] : HOSTS[0];
    const record = join(cwd, "record.cjs");
    writeFileSync(record, `
        const fs = require('node:fs');
        const [tool, ...args] = process.argv.slice(2);
        const env = process.env;
        if (tool === 'cargo' && args[0] === '-vV') {
            console.log('cargo 1.98.0\\nrelease: 1.98.0\\nhost: ${host}');
            process.exit(0);
        }
        fs.appendFileSync(${JSON.stringify(log)}, JSON.stringify({tool, args, env, cwd: process.cwd()}) + '\\n');
        if (env.FAIL === tool || args.includes(env.FAIL) && env.FAIL) process.exit(17);
        if (tool === 'rustc') console.log('/fixture/toolchain');
        if (tool === 'cmake' && args.includes('-B')) fs.mkdirSync(args[args.indexOf('-B')+1], {recursive:true});
    `);
    for (const tool of ["rustc", "cargo", "cargo-ndk", "cargo-llvm-cov", "submake", "node", "npm", "ndk-build",
        "ninja", "cmake", "cp", "uncrustify"]) {
        const preflight = tool === "node" ? `if [ "$1" = tools/lib.ts ] || [ "$1" = ../tools/lib.ts ]; then shift; exec "${process.execPath}" "${ROOT}/tools/lib.ts" "$@"; fi\n` : "";
        writeFileSync(join(bin, tool), `#!/bin/sh\n${preflight}exec "${process.execPath}" "${record}" ${tool} "$@"\n`, { mode: 0o755 });
    }
    const revision = "Pkg.Revision = " + NDK_REVISION + "\n";
    const properties = join(ndk, "source.properties");
    writeFileSync(properties, revision);
    for (const key of [HOSTS.find(h => h !== host)!, host]) {
        const make = fixtureNdk(ndk, key);
        writeFileSync(join(ndk, "ndk-build"), '#!/bin/sh\nexec "$GNUMAKE" "$@"\n');
        writeFileSync(make, readFileSync(join(bin, "ndk-build")));
        run("check-ndk", [], "", key === host);
    }
    for (const wrong of ["", "Pkg.Revision = 29.0.1", revision + revision, revision.trim() + "-beta"]) {
        writeFileSync(properties, wrong);
        run("check-ndk", [], "", false);
    }
    writeFileSync(properties, revision);
    const alias = join(cwd, "alias");
    symlinkSync(ndk, alias);
    for (const homes of [{}, { NDK_HOME: "", ANDROID_NDK_HOME: ndk }, { NDK_HOME: ndk, ANDROID_NDK_HOME: cwd }])
        run("check-ndk", [], "", false, homes);
    run("check-ndk", [], "", false, { NDK_HOME: ndk }, ["ANDROID_NDK_HOME=/wrong"]);
    run("check-ndk", [], "", false, { ANDROID_NDK_HOME: ndk }, ["NDK_HOME="]);
    for (const homes of [{ ANDROID_NDK_HOME: ndk }, { NDK_HOME: ndk, ANDROID_NDK_HOME: alias }]) {
        const calls = run("build-daemon", roles, "", true, homes, ["NDK_CLANG=/wrong"]);
        const cargo = calls.find(c => c.tool === "cargo")!;
        assert.equal(cargo.env.NDK_HOME, ndk);
        assert.equal(cargo.env.ANDROID_NDK_HOME, ndk);
    }
    symlinkSync(bin, join(ndk, "redirect"));
    for (const raw of [ndk + "/redirect/..", ndk + "/missing/..", ndk + " ", ""]) {
        for (const target of ["check-ndk", "build-injector", "build-android"]) {
            const denied = run(target, [], "", false, { NDK_HOME: raw, ANDROID_NDK_HOME: ndk });
            assert(!denied.some(c => c.tool === "ndk-build"));
        }
    }
    const llvm = ndkBin(ndk, host);
    const make = join(ndk, "prebuilt", llvm.split("/").at(-2)!, "bin/make");
    for (const file of [join(ndk, "ndk-build"), join(ndk, "build/ndk-build"), make, join(llvm, "clang"),
        join(llvm, "../sysroot"), join(ndk, "build/cmake/android.toolchain.cmake"), join(ndk, "meta/abis.json"), properties]) {
        renameSync(file, file + ".original");
        symlinkSync(file.endsWith("sysroot") ? bin : join(bin, "ndk-build"), file);
        const denied = run("build-injector", [], "", false);
        assert(!denied.some(c => c.tool === "ndk-build"));
        unlinkSync(file);
        renameSync(file + ".original", file);
    }
    const overrides = ["TARGET_CC", "TARGET_CXX", "TARGET_AR", "LLVM_TOOLCHAIN_PREFIX", "GNUMAKE", "CC", "CXX", "AR"];
    for (const target of ["build-injector", "build-implant", "build-daemon", "build-third-party"]) {
        const calls = run(target, roles, "", true, { ANDROID_NDK_HOME: alias, TARGET_CC: "/wrong", GNUMAKE: "/wrong" },
            overrides.map(k => k + "=/wrong"));
        const children = calls.filter(c => ["ndk-build", "cargo", "cmake"].includes(c.tool));
        assert(children.length);
        for (const { tool, env, args } of children) {
            assert.equal(env.ANDROID_NDK_HOME, ndk);
            assert.equal(env.NDK_HOME, ndk);
            for (const key of [...overrides, "MAKEFLAGS", "MAKE", "MAKEOVERRIDES"]) assert.notEqual(env[key], "/wrong");
            assert(!env.MAKEFLAGS);
            if (tool === "ndk-build") assert(args.includes("APP_ABI=arm64-v8a armeabi-v7a"));
            if (tool === "cmake" && args.includes("-B")) assert(args.includes("-DCMAKE_TOOLCHAIN_FILE=" + ndk + "/build/cmake/android.toolchain.cmake"));
        }
    }
    const tooling = run("test-tooling").filter(c => c.tool === "npm");
    assert.deepEqual(tooling.map(c => c.args), [["run", "check:tooling"]]);
    const init = run("init", [], "submake", false).filter(c => c.tool !== "rustc");
    assert.deepEqual(init.map(c => c.args), [["../../tools/release/native-submodules.ts", "--init"],
        ["--no-print-directory", "test-third-party-source-contract"]]);
    const suite = run("test");
    assert.deepEqual(suite.filter(c => c.tool === "cargo").map(c => c.args), [["test", "--workspace"]]);
    const gates = suite.filter(c => c.tool === "submake").map(c => c.args.at(-1));
    for (const gate of ["test-armv7-dobby-prebuilt", "test-selinux", "test-selinux-real-policy"]) assert(gates.includes(gate));
    assert(!gates.includes("test-restore"));
    assert(!run("test", [], "test-selinux", false).some(c => c.args.includes("test-selinux-real-policy")));
    const coverage = run("coverage-rust");
    const names = ["contract", "daemon", "inject", "install", "restore", "uninstall"];
    const reports = names.map(name => `build/rust-coverage-${name}.json`);
    const exports = coverage.filter(c => c.args.includes("--output-path"));
    assert.deepEqual(exports.map(c => c.args.at(-1)), reports);
    for (const [index, { args }] of exports.entries()) {
        const name = names[index];
        const pkg = name === "inject" ? "daemon" : name;
        const target = name === "contract" ? ["--lib"] : ["--bin", `voboost-${name}`];
        assert.deepEqual(args.slice(args.indexOf("llvm-cov") + 1),
            ["-p", `voboost-${pkg}`, ...target, "--branch", "--json", "--output-path", reports[index]]);
    }
    assert.deepEqual(coverage.at(-1)?.args, ["tools/check-rust-coverage.ts", ...reports]);
    for (const name of ["daemon", "inject", "install", "restore", "uninstall"]) {
        const target = `build-${name}`;
        const required = name === "uninstall" ? roles.slice(0, 3) : roles;
        const calls = run(target, required);
        const builds = calls.filter(c => c.tool === "cargo" && c.args[0] === "ndk");
        assert.equal(builds.length, 1);
        const { args, env } = builds[0];
        assert.deepEqual(args, ["ndk", "-t", "arm64-v8a", "-P", "28", "build", "--release",
            ...(["daemon", "inject"].includes(name) ? ["--bin", `voboost-${name}`] : [])]);
        assert.equal(env.ANDROID_NDK_HOME, ndk);
        assert.equal(env.NDK_HOME, ndk);
        assert.equal(env.PYTHONDONTWRITEBYTECODE, "1");
        assert.deepEqual(Object.keys(env).filter(k => k.startsWith("VOBOOST_") && k.includes("KEY")).sort(),
            required.map(role => `VOBOOST_${role}_PUBLIC_KEY_PEM`).sort());
        for (const role of required) {
            assert.equal(env[`VOBOOST_${role}_PUBLIC_KEY_PEM`], join(cwd, `${role}.pem`));
            const denied = run(target, required.filter(x => x !== role), "", false);
            assert(!denied.some(c => c.tool === "cargo"));
        }
        for (const path of [`${cwd}=/src/voboost-inject`, `${cwd}/.cargo=/rust/cargo`, "/fixture/toolchain=/rust/toolchain"]) {
            assert(env.RUSTFLAGS.split(" ").includes(`--remap-path-prefix=${path}`));
        }
        if (name === "inject") {
            const native = calls.find(c => c.tool === "ndk-build")!;
            for (const key of ["APP_CFLAGS", "APP_CPPFLAGS"]) {
                const flags = native.args.find(x => x.startsWith(key + "="))!;
                for (const kind of ["file", "debug", "macro"]) assert(flags.includes(`-f${kind}-prefix-map=${cwd}=/src/voboost-inject`));
            }
        }
    }
    const denied = run("build-third-party", [], "tools/test-third-party-source-contract.ts", false);
    assert(denied.some(c => c.args.includes("tools/test-third-party-source-contract.ts")));
    assert(!denied.some(c => c.tool === "cmake"));
    const native = run("build-third-party");
    assert(native.some(c => c.args[0] === "tools/prepare-native-third-party-source.ts" && c.args[1] === "--apply"));
    const targets = native.filter(c => c.tool === "cmake" && c.args[0] === "--build").map(c => [c.args[1], c.args[3]]);
    assert.deepEqual(targets.sort(), [
        ["build/third_party/arm64-v8a/dobby", "dobby_static"],
        ["build/third_party/arm64-v8a/lsplant", "lsplant_static"],
        ["build/third_party/armeabi-v7a/lsplant", "lsplant_static"],
    ]);
} finally {
    rmSync(cwd, { recursive: true, force: true });
}
