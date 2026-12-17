import { accessSync, constants, readFileSync, realpathSync, statSync } from "node:fs";
import { spawnSync } from "node:child_process";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

export const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "..");

/** Exit status of a gate whose required input is unavailable; it is never a pass. */
export const BLOCKED = 2;

/** A required input (toolchain, offline cache, built artifact, reviewed profile) is absent. */
export class Blocked extends Error {}

export type Outcome = "PASS" | "FAIL" | "BLOCKED" | "NOT RUN";
export type Layer = { name: string; check: () => void; /** Reports NOT RUN when its input is absent; never decides the exit status. */ optional?: boolean };

/**
 * Independent results of one gate. Every layer is attempted, a layer without its
 * input reports BLOCKED with a non-zero exit, and no layer stands in for another.
 */
export function layers(label: string, members: Layer[]): Outcome {
    if (!members.some((member) => !member.optional)) throw new Blocked("no required checks");
    let worst: Outcome = "PASS";
    for (const { name, check, optional } of members) {
        let outcome: Outcome = "PASS";
        let detail = "";
        try {
            check();
        } catch (error) {
            const message = error instanceof Error ? error.message : String(error);
            outcome = error instanceof Blocked ? "BLOCKED" : "FAIL";
            detail = `: ${message}`;
        }
        if (outcome === "BLOCKED" && optional) outcome = "NOT RUN";
        if ((outcome === "FAIL" || outcome === "BLOCKED") && (worst === "PASS" || outcome === "FAIL"))
            worst = outcome;
        console.log(`${label}: ${name} ${outcome}${detail}`);
    }
    console.log(`${label}: ${worst}`);
    process.exitCode = worst === "PASS" ? 0 : worst === "FAIL" ? 1 : BLOCKED;
    return worst;
}

export function run(command: string, args: string[], options: { cwd?: string; input?: Uint8Array; allowFailure?: boolean } = {}): Buffer {
    const result = spawnSync(command, args, {
        cwd: options.cwd ?? ROOT,
        input: options.input,
        encoding: null,
        maxBuffer: 128 * 1024 * 1024,
    });
    if (result.error) throw result.error;
    if (result.status !== 0 && !options.allowFailure) {
        throw new Error(`${command} ${args.join(" ")} failed (${result.status}): ${result.stderr?.toString().trim()}`);
    }
    return result.stdout ?? Buffer.alloc(0);
}

// A tool can fail before it emits a parseable diagnostic. Only a completed
// invocation can contribute findings (including zero) to a lint result.
export function runAnalysis(command: string, args: string[], source: string): string {
    const result = spawnSync(command, args, { cwd: ROOT, encoding: "utf8", maxBuffer: 64 * 1024 * 1024 });
    if (result.error) throw result.error;
    const output = `${result.stdout}${result.stderr}`;
    if (result.signal !== null || result.status !== 0) {
        throw new Error(`${command}: ${source}: ${result.signal ?? `exit ${result.status}`}\n${output.trim()}`);
    }
    return output;
}

export function runText(command: string, args: string[], options: { cwd?: string; allowFailure?: boolean } = {}): string {
    return run(command, args, options).toString("utf8").trim();
}

export function main(action: () => void, label: string): void {
    try {
        action();
    } catch (error) {
        console.error(`${label}: ${error instanceof Error ? error.message : String(error)}`);
        process.exitCode = 1;
    }
}

export function requireValue(condition: unknown, message: string): asserts condition {
    if (!condition) throw new Error(message);
}

export const TOOLCHAIN = "1.98.0";
export const NDK_REVISION = "29.0.14206865";
// Git tree of the independently reviewed sources, before importing the profiles.
export const REVIEWED_FROM = "c332e39d8a8ce8209e8ce528ba345f90f19071bb";
export const HOSTS = ["x86_64-unknown-linux-gnu", "aarch64-apple-darwin"] as const;
export type Host = typeof HOSTS[number];

export function parseHost(output: string, platform: string, arch: string): Host {
    const lines = output.split(/\r?\n/);
    const hosts = lines.filter(line => /^\s*host\s*:/.test(line));
    const expected = platform === "linux" && arch === "x64" ? HOSTS[0] :
        platform === "darwin" && arch === "arm64" ? HOSTS[1] : undefined;
    if (!expected || hosts.length !== 1 || hosts[0] !== `host: ${expected}`)
        throw new Blocked(`unsupported or ambiguous Cargo host for ${platform}/${arch}`);
    if (lines[0].split(" ", 2).join(" ") !== `cargo ${TOOLCHAIN}` ||
        lines.filter(line => line.startsWith("release:")).join("\n") !== `release: ${TOOLCHAIN}`)
        throw new Blocked(`cargo ${TOOLCHAIN} required`);
    return expected;
}

export function cargoHost(): Host {
    return parseHost(runText("cargo", ["-vV"]), process.platform, process.arch);
}

function hostTag(host: Host) { return host === HOSTS[0] ? "linux-x86_64" : "darwin-x86_64"; }

export function ndkBin(home: string, host: Host): string {
    // The Darwin package retains the x86_64 directory on Apple Silicon.
    return join(home, "toolchains/llvm/prebuilt", hostTag(host), "bin");
}

function executable(bin: string, name: string): string {
    const file = join(bin, name);
    // LLVM aliases (e.g. llvm-readelf -> llvm-readobj) must stay in this bin.
    if (realpathSync.native(bin) !== bin || dirname(realpathSync.native(file)) !== bin || !statSync(file).isFile())
        throw new Blocked(`foreign NDK tool: ${file}`);
    accessSync(file, constants.X_OK);
    return file;
}

function member(home: string, name: string, kind: "dir" | "file" | "program"): string {
    const path = join(home, name);
    const stat = statSync(path);
    if (realpathSync.native(path) !== path || !(kind === "dir" ? stat.isDirectory() : stat.isFile()))
        throw new Blocked("foreign NDK input: " + path);
    if (kind === "program") accessSync(path, constants.X_OK);
    return path;
}

export function releaseEnvironment(configured?: string) {
    const homes = [process.env.NDK_HOME, process.env.ANDROID_NDK_HOME, configured]
        .filter(value => value !== undefined);
    // Never normalize before stat: link/.. is not necessarily the lexical parent.
    const safe = (path: string) => /^\/[a-zA-Z0-9_./+-]+$/.test(path) && !path.split("/").includes("..");
    const physical = homes.map(value => {
        if (!safe(value) || !statSync(value).isDirectory()) throw new Blocked("unsafe absolute NDK path");
        return realpathSync.native(value);
    });
    const home = physical[0];
    if (!home || !safe(home)) throw new Blocked("NDK_HOME or ANDROID_NDK_HOME must name a safe absolute NDK directory");
    if (physical.some(value => value !== home)) throw new Blocked("conflicting NDK_HOME and ANDROID_NDK_HOME or config");
    const fields = readFileSync(member(home, "source.properties", "file"), "utf8").split(/\r?\n/)
        .filter(line => /^\s*Pkg\.Revision\b/.test(line));
    if (fields.length !== 1 || /^\s*Pkg\.Revision\s*=\s*(\S+)\s*$/.exec(fields[0])?.[1] !== NDK_REVISION)
        throw new Blocked(`exactly one Pkg.Revision = ${NDK_REVISION} required`);
    const host = cargoHost();
    const bin = ndkBin(home, host);
    for (const name of ["ndk-build", "build/ndk-build", "prebuilt/" + hostTag(host) + "/bin/make"])
        member(home, name, "program");
    for (const name of ["build/core/build-local.mk", "build/cmake/android.toolchain.cmake", "meta/abis.json", "meta/platforms.json", "meta/system_libs.json"])
        member(home, name, "file");
    member(dirname(bin), "sysroot", "dir");
    for (const name of ["clang", "clang++", "aarch64-linux-android28-clang", "clang-scan-deps", "ld.lld", "llvm-ar",
        "llvm-ranlib", "llvm-nm", "llvm-strip", "llvm-objcopy", "llvm-readelf", "llvm-objdump"])
        executable(bin, name);
    return { host, home, ndk: NDK_REVISION, bin };
}

export function ndkTool(name: string): string {
    return executable(releaseEnvironment().bin, name);
}

// Make assignments propagate through both env and MAKEFLAGS. Do not let a
// recursive make, cc-rs, cargo-ndk or CMake rediscover a caller's compiler.
function nativeCommand(command: string, args: string[]) {
    const { home, host } = releaseEnvironment();
    const env: NodeJS.ProcessEnv = { NDK_HOME: home, ANDROID_NDK_HOME: home };
    const keep = ["HOME", "PATH", "TMPDIR", "LANG", "LC_ALL", "SOURCE_DATE_EPOCH", "PYTHONDONTWRITEBYTECODE"];
    if (command === "ndk-build") {
        command = join(home, "ndk-build");
        env.GNUMAKE = join(home, "prebuilt", hostTag(host), "bin/make");
    } else {
        keep.push("CMAKE_GENERATOR", "CMAKE_BUILD_PARALLEL_LEVEL", "CARGO_HOME", "CARGO_TARGET_DIR", "CARGO_NET_OFFLINE", "CARGO_BUILD_JOBS", "RUSTUP_HOME", "RUSTUP_TOOLCHAIN",
            "NATIVE_REGISTRY", "VOBOOST_NATIVE_REGISTRY", "VOBOOST_GENERATION_ROOT", "VOBOOST_RELEASE_CAPTURE", "VOBOOST_BUILD_TARGET");
        for (const role of ["AGENT_CATALOG", "RELEASE_CATALOG", "NATIVE_EXECUTABLE", "RESTORE"])
            keep.push(role + "_PUBLIC_KEY_PEM", "VOBOOST_" + role + "_PUBLIC_KEY_PEM");
        if (command === "make") command = "/usr/bin/make";
        else if (command === "cargo" || command === "tools/test-daemon-versionless-reproducible.sh") keep.push("RUSTFLAGS");
        else if (command !== "cmake") throw new Error("unknown native command");
    }
    for (const key of keep) if (process.env[key] !== undefined) env[key] = process.env[key];
    const result = spawnSync(command, args, { env, stdio: "inherit" });
    if (result.error) throw result.error;
    process.exitCode = result.status ?? 1;
}

if (import.meta.main) main(() => {
    const [, , option, command, ...args] = process.argv;
    if (option === "--run") nativeCommand(command, args);
    else {
        const { home, bin } = releaseEnvironment();
        console.log(option === "--bin" ? bin : home);
    }
}, "check-ndk");
