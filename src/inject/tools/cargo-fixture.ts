import { resolve } from "node:path";
import { ROOT } from "./lib.ts";
import { ROLES } from "./android-artifacts.ts";
import { REGISTRY, parseTree } from "./test-no-network-client.ts";
import type { CargoDependency, CargoMetadata, CargoPackage, CargoResolveNode, DepKind, LockPackage } from "./test-no-network-client.ts";

// A synthetic copy of the real daemon manifest and resolve. It exercises the
// detectors; only the CLI reads the live offline Cargo graph.
export const WORKSPACE = ROOT;
const path = (directory: string) => resolve(WORKSPACE, directory);
const declaration = (name: string, req: string, kind: DepKind["kind"], features: string[] = [], extra: Partial<CargoDependency> = {}): CargoDependency => ({
    name, req, kind, features, source: name.startsWith("voboost-") ? null : REGISTRY,
    rename: null, optional: false, uses_default_features: !["ed25519-dalek", "sha2"].includes(name), target: null, ...extra,
});
const DAEMON_DEPENDENCIES: CargoDependency[] = [
    declaration("serde", "^1", null, ["derive"]), declaration("serde_json", "^1", null),
    declaration("nix", "^0.27", null, ["process", "signal", "fs", "user", "ptrace"]),
    declaration("ed25519-dalek", "=3.0.0", null, ["alloc", "zeroize"]),
    declaration("sha2", "=0.11.3", null), declaration("log", "^0.4", null), declaration("env_logger", "^0.11", null),
    declaration("anyhow", "^1", null), declaration("hex", "^0.4", null), declaration("libc", "^0.2", null),
    declaration("semver", "^1", null),
    declaration("voboost-contract", "*", null, [], { path: path("contract") }),
    declaration("voboost-shared", "*", null, [], { path: path("shared") }),
    declaration("voboost-qconn", "=1.0.0", null, [], { path: path("common/qconn") }),
    declaration("anyhow", "^1", "build"),
    declaration("tempfile", "^3", "dev"),
    declaration("ed25519-dalek", "=3.0.0", "dev", ["alloc", "zeroize", "pkcs8", "pem"]),
];
const FIRST_PARTY: Record<string, [version: string, directory: string]> = {
    "voboost-daemon": ["1.0.0", "daemon"], "voboost-contract": ["1.0.0", "contract"], "voboost-shared": ["1.0.0", "shared"],
    "voboost-qconn": ["1.0.0", "common/qconn"], "voboost-contract-core": ["1.0.0", "common/contracts"],
};
export const REGISTRY_PACKAGES: Record<string, string> = {
    anyhow: "1.0.104", serde: "1.0.230", serde_json: "1.0.157", nix: "0.27.1", "ed25519-dalek": "3.0.0", sha2: "0.11.3",
    log: "0.4.28", env_logger: "0.11.8", hex: "0.4.3", libc: "0.2.177", semver: "1.0.28", tempfile: "3.27.0",
    serde_derive: "1.0.230", "curve25519-dalek": "5.1.0", bitflags: "2.13.1", "cfg-if": "1.0.3",
    "proc-macro2": "1.0.103", quote: "1.0.42", syn: "3.0.3", pkcs8: "0.11.0", "pem-rfc7468": "1.0.0", der: "0.8.3",
    reqwest: "0.12.24", "voboost-install": "1.0.0",
};
const GRAPH: Record<string, Array<[name: string, kind: DepKind["kind"]]>> = {
    "voboost-daemon": [["serde", null], ["serde_json", null], ["nix", null], ["ed25519-dalek", null], ["ed25519-dalek", "dev"], ["sha2", null], ["log", null], ["env_logger", null], ["anyhow", null], ["anyhow", "build"], ["hex", null], ["libc", null], ["semver", null], ["voboost-contract", null], ["voboost-shared", null], ["voboost-qconn", null], ["tempfile", "dev"]],
    "voboost-shared": [["anyhow", null], ["ed25519-dalek", null], ["hex", null], ["libc", null], ["serde", null], ["serde_json", null], ["sha2", null], ["voboost-contract", null]],
    "voboost-contract": [["voboost-contract-core", null], ["anyhow", null], ["ed25519-dalek", null], ["hex", null], ["libc", null], ["semver", null], ["serde", null], ["serde_json", null], ["sha2", null]],
    "voboost-qconn": [["serde", null], ["serde_json", null], ["voboost-contract-core", null]],
    "voboost-contract-core": [["serde", null], ["serde_json", null], ["sha2", null], ["ed25519-dalek", null], ["semver", null], ["hex", null]],
    serde: [["serde_derive", null]], serde_derive: [["proc-macro2", null], ["quote", null], ["syn", null]],
    "ed25519-dalek": [["curve25519-dalek", null], ["sha2", null]], nix: [["bitflags", null], ["cfg-if", null], ["libc", null]],
    tempfile: [["cfg-if", "dev"]], pkcs8: [["der", null]], der: [["pem-rfc7468", null]],
};

export function fixture(): { metadata: CargoMetadata; lock: LockPackage[] } {
    const packages: CargoPackage[] = Object.entries(FIRST_PARTY).map(([name, [version, directory]]) => ({
        name, version, id: `path+file://${path(directory)}#${name}@${version}`, source: null,
        targets: name === "voboost-daemon" ? ROLES.map((role) => ({ name: role, kind: ["bin"] })) : [{ name: name.replaceAll("-", "_"), kind: ["lib"] }],
        manifest_path: `${path(directory)}/Cargo.toml`, dependencies: name === "voboost-daemon" ? structuredClone(DAEMON_DEPENDENCIES) : [],
    }));
    for (const [name, version] of Object.entries(REGISTRY_PACKAGES))
        packages.push({ name, version, id: `${REGISTRY}#${name}@${version}`, source: REGISTRY, manifest_path: `/registry/${name}/Cargo.toml`,
            targets: [{ name: name.replaceAll("-", "_"), kind: [name === "serde_derive" ? "proc-macro" : "lib"] }], dependencies: [] });
    packages.find(pkg => pkg.name === "anyhow")!.targets.push({ name: "build-script-build", kind: ["custom-build"] });
    const nodes: CargoResolveNode[] = packages.map((item) => ({
        id: item.id, features: [],
        deps: (GRAPH[item.name] ?? []).map(([name, kind]) => ({
            name, pkg: packages.find((candidate) => candidate.name === name)!.id, dep_kinds: [{ kind, target: null }],
        })),
    }));
    // Workspace-only branches can bring in older locked versions even though
    // neither selected tree traverses them. Put them first to expose name-only lookups.
    for (const [name, version] of [["bitflags", "1.3.2"], ["syn", "2.0.119"]]) {
        const id = `${REGISTRY}#${name}@${version}`;
        packages.splice(1, 0, { ...packages.find((item) => item.name === name)!, version, id });
        nodes.push({ id, features: [], deps: [] });
        const log = nodes[0].deps.find((edge) => edge.name === "log")!.pkg;
        nodes.find((node) => node.id === log)!.deps.push({ name, pkg: id, dep_kinds: [{ kind: null, target: null }] });
    }
    return {
        metadata: { workspace_root: WORKSPACE, packages, resolve: { root: null, nodes } },
        lock: packages.map((item) => ({ name: item.name, version: item.version, source: item.source })),
    };
}

// `cargo tree --prefix depth --format '{p}|{f}'` for the production closure.
export function tree(dev = false) {
    return parseTree(treeText(dev));
}

export function treeText(dev = false) {
    const rows = ["0voboost-daemon v1.0.0 (/d)|default", "1anyhow v1.0.104|default,std",
        `1ed25519-dalek v3.0.0|alloc,signature,zeroize${dev ? ",pem,pkcs8" : ""}`,
        "1nix v0.27.1|fs,process,ptrace,signal,user", `2bitflags v2.13.1|${dev ? "std" : ""}`,
        "1serde v1.0.230|derive", "2serde_derive v1.0.230 (proc-macro)|default", "3syn v3.0.3|derive",
        "1voboost-contract v1.0.0 (/contract)|", "2voboost-contract-core v1.0.0 (/core)|",
        "1voboost-shared v1.0.0 (/shared)|", "1voboost-qconn v1.0.0 (/qconn)|"];
    rows.push("1anyhow v1.0.104|default,std");
    if (dev) rows.push("1ed25519-dalek v3.0.0|alloc,signature,zeroize,pem,pkcs8", "1tempfile v3.27.0|default");
    return rows.join("\n");
}

export function hostRecords(metadata: CargoMetadata, target: string): string[] {
    const records = [];
    for (const [name, version, features] of [["anyhow", "1.0.104", ["default", "std"]],
        ["serde_derive", "1.0.230", ["default"]], ["syn", "3.0.3", ["derive"]]] as const) {
        const pkg = metadata.packages.find(p => p.name === name && p.version === version)!;
        for (const unit of pkg.targets) records.push(JSON.stringify({ reason: "compiler-artifact", package_id: pkg.id,
            features, target: unit, fresh: false, profile: { test: false }, executable: null,
            filenames: [resolve(target, "release/deps", unit.name)] }));
        if (name === "anyhow") for (const side of ["", "aarch64-linux-android"]) records.push(JSON.stringify({
            reason: "build-script-executed", package_id: pkg.id, out_dir: resolve(target, side, "release/build/anyhow/out") }));
    }
    return records;
}
