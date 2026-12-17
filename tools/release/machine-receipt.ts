import { createHash } from "node:crypto";
import { lstatSync, readFileSync, readdirSync, realpathSync } from "node:fs";
import { join, resolve } from "node:path";
import { isDeepStrictEqual } from "node:util";
import { checkProductSubmodules } from "./build-closure.ts";
import { verifyResolved } from "./release-identity.ts";

// The caller supplies the policy. Receipt fields can never select an authority.
export function verifyMachineReceipt(receiptPath: string, definitionPath: string, closure: string,
    sourceMode: "exact-source" | "local-working-tree", keys: Record<string, string>, certificate: string) {
    const receipt = JSON.parse(readFileSync(receiptPath, "utf8"));
    const identity = verifyResolved(definitionPath);
    const source = identity.definition.source!;
    const sha = (bytes: Buffer) => createHash("sha256").update(bytes).digest("hex");
    const snapshot = receipt.sources?.[0];
    if (receipt.toolchain?.buildTools !== "34.0.0" || !receipt.toolchain.androidNdkRevision ||
        !["node", "cargo", "rustc", "jdkKeytool"].every(name => typeof receipt.toolchain[name] === "string" && receipt.toolchain[name].length > 0) ||
        receipt.schemaVersion !== 2 || receipt.kind !== "source-build" || receipt.profile !== "machine" ||
        receipt.sourceMode !== sourceMode || receipt.agentSet !== "release" || receipt.publication !== "forbidden" ||
        receipt.release !== identity.definition.release || receipt.channel !== identity.definition.channel ||
        receipt.definitionSha256 !== identity.sha256 || !isDeepStrictEqual(receipt.source, source) ||
        receipt.androidCertificateSha256 !== certificate || !isDeepStrictEqual(receipt.publicIdentities, keys) ||
        !Array.isArray(receipt.sources) || receipt.sources.length !== 1 || snapshot?.name !== "product" ||
        snapshot.head !== source.commit) throw new Error("foreign or inconsistent machine receipt");
    checkProductSubmodules(snapshot.submodules);
    const artifacts = Object.fromEntries(readdirSync(closure).map(name => {
        const path = join(closure, name);
        if (realpathSync(path) !== resolve(path) || !lstatSync(path).isFile()) throw new Error("unsafe closure member");
        const bytes = readFileSync(path);
        return [name, { size: bytes.length, sha256: sha(bytes) }];
    }));
    if (!artifacts["voboost.json"] || !artifacts["voboost.json.sig"] || !isDeepStrictEqual(artifacts, receipt.artifacts))
        throw new Error("closure inventory differs from the machine receipt");
    return { identity, source, snapshot, receipt };
}
