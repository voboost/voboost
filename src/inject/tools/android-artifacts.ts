import { lstatSync, readdirSync, realpathSync } from "node:fs";
import { basename, dirname, resolve } from "node:path";
import { Blocked, ROOT } from "./lib.ts";

export const RELEASE = "aarch64-linux-android/release";
export const ROLES = ["voboost-daemon", "voboost-inject"] as const;
export type Role = (typeof ROLES)[number];

export function exactKind(kinds: unknown, kind: string): boolean {
    return Array.isArray(kinds) && kinds.length === 1 && kinds[0] === kind;
}

/**
 * The actual Cargo target directory. A relative CARGO_TARGET_DIR is normalised
 * against ROOT so the export, hardening and receipt recipes always inspect the
 * same directory instead of assuming the default `target`.
 */
export function targetDirectory(): string {
    const configured = process.env.CARGO_TARGET_DIR;
    return configured ? resolve(ROOT, configured) : resolve(ROOT, "target");
}

/** Inspect the same files as the export and hardening recipes. */
export function artifactDirectory(target: string = targetDirectory()): string {
    return resolve(ROOT, target, RELEASE);
}

/** Exactly the two final role binaries; never a verifier, a test binary or a link. */
export function artifact(role: Role, target: string = targetDirectory()): string {
    const file = resolve(artifactDirectory(target), role);
    let stat;
    try { stat = lstatSync(file); }
    catch { throw new Blocked(`missing artifact (run make build-android first): ${RELEASE}/${role}`); }
    if (!stat.isFile() || stat.isSymbolicLink() || stat.size === 0)
        throw new Blocked(`artifact is not a regular non-empty file: ${RELEASE}/${role}`);
    return file;
}

export const NAMES = [...ROLES, "voboost-install", "voboost-restore", "voboost-uninstall", "voboost-selinux",
    "voboost.rc", "libimplant-arm64-v8a.so", "libimplant-armeabi-v7a.so"] as const;
export type OutputName = typeof NAMES[number];
export const RESTORE = "cargo-restore";
export type InputName = OutputName | typeof RESTORE;

export function sources(target: string, root: string, checkout = root): Record<InputName, string> {
    const cargo = (name: string) => resolve(artifactDirectory(target), name);
    return {
        "voboost-daemon": cargo(ROLES[0]), "voboost-inject": cargo(ROLES[1]),
        "voboost-install": cargo("voboost-install"), "voboost-uninstall": cargo("voboost-uninstall"),
        "voboost-restore": resolve(root, "build/restore/arm64-v8a/voboost-restore"),
        "voboost-selinux": resolve(root, "build/selinux/arm64-v8a/voboost-selinux"),
        "voboost.rc": resolve(checkout, "config/voboost.rc"),
        "libimplant-arm64-v8a.so": resolve(root, "implant/libs/arm64-v8a/libimplant.so"),
        "libimplant-armeabi-v7a.so": resolve(root, "implant/libs/armeabi-v7a/libimplant.so"),
        [RESTORE]: cargo("voboost-restore"),
    };
}

// Permit only Cargo's own second name, never an arbitrary hard link or
// an additional name on a staged copy. Keep the peer in the snapshot too.
export function inventory(target: string, root: string, checkout = root): string[][] {
    const paths = sources(target, root, checkout);
    const files = distinctFiles([...NAMES.map((name) => paths[name]), paths[RESTORE]]);
    for (const row of files) {
        const [path, dev, ino] = row;
        const stat = lstatSync(path, { bigint: true });
        if (stat.nlink === 1n) continue;
        if (stat.nlink !== 2n || dirname(path) !== artifactDirectory(target)) throw new Error(`unsafe links: ${path}`);
        const deps = resolve(dirname(path), "deps");
        const pattern = new RegExp(`^${basename(path).replaceAll("-", "_")}-[0-9a-f]{16}$`);
        const peer = readdirSync(deps).find((name) => {
            if (!pattern.test(name)) return false;
            const linked = lstatSync(resolve(deps, name), { bigint: true });
            return linked.isFile() && linked.nlink === 2n && String(linked.dev) === dev && String(linked.ino) === ino;
        });
        if (!peer || realpathSync(deps) !== resolve(realpathSync(dirname(path)), "deps")) throw new Error(`unsafe Cargo link: ${path}`);
        row.push(peer);
    }
    return files;
}

// Cargo can hard-link a binary to its deps output, but never to the other role.
export function distinctFiles(paths: string[]): string[][] {
    const seen = new Set<string>();
    return paths.map((path) => {
        const stat = lstatSync(path, { bigint: true });
        if (!stat.isFile() || !stat.size) throw new Blocked(`missing regular non-empty file: ${path}`);
        const key = `${stat.dev}:${stat.ino}`;
        if (seen.has(key)) throw new Error(`shared role file: ${path}`);
        seen.add(key);
        return [path, stat.dev, stat.ino, stat.size, stat.ctimeNs, stat.mtimeNs].map(String);
    });
}

export function roleFiles(target = targetDirectory()): string[][] {
    return distinctFiles(ROLES.map((role) => artifact(role, target)));
}
