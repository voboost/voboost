// Build-only CI inputs. Production trust and publication admission stay separate.
import { createHash, createPrivateKey, createPublicKey } from "node:crypto";
import { realpathSync, appendFileSync, chmodSync, copyFileSync, mkdirSync, readFileSync, rmSync, unlinkSync, writeFileSync } from "node:fs";
import { join, resolve, dirname, sep } from "node:path";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import { PRODUCT, productHead } from "./product-source.ts";
import { deriveIdentity } from "./release-identity.ts";
import { isDeepStrictEqual } from "node:util";
import { verifyMachineReceipt } from "./machine-receipt.ts";

export const ROLES = ["agent-catalog", "product", "native-executable", "restore"] as const;
export function sourceOutputs(env: NodeJS.ProcessEnv, root = PRODUCT) {
    const commit = productHead(root, true);
    if (env.GITHUB_SHA !== commit || env.GITHUB_WORKFLOW_SHA !== commit || env.GITHUB_REF !== "refs/heads/main" ||
        env.GITHUB_REPOSITORY !== "voboost/voboost" || env.GITHUB_EVENT_NAME !== "workflow_dispatch" ||
        !/^[1-9][0-9]*$/.test(env.GITHUB_RUN_ID ?? "") || env.GITHUB_RUN_ATTEMPT !== "1")
        throw new Error("not the first protected product run at the checked-out revision");
    const { definition, source, sha256 } = deriveIdentity(root);
    if (definition.release !== "1.0.0-beta1" || source.commit !== commit || productHead(root, true) !== commit)
        throw new Error("unexpected product revision or release");
    return { product: commit, tree: source.tree, definition_sha256: sha256 };
}
// Independent handoff check for verify-final and packaging. No signing inputs
// or initialized compiler dependencies are needed on the consuming runner.
export function verifyReceipt(receiptPath: string, definitionPath: string, closure: string): void {
    const expected = validatePublicRoots(JSON.parse(readFileSync(join(PRODUCT, "release/beta1-build-public-roots.json"), "utf8")));
    const sha = (bytes: Buffer) => createHash("sha256").update(bytes).digest("hex");
    const keys = Object.fromEntries(ROLES.map(role => [role, sha(Buffer.from(expected.roots[role], "hex"))]));
    const { snapshot, source } = verifyMachineReceipt(receiptPath, definitionPath, closure, "exact-source", keys, expected.androidCertificateSha256);
    const trees = Object.fromEntries(Object.entries(source.components).map(([name, row]) => [name, row.tree]));
    if (snapshot.tree !== source.tree || snapshot.clean !== true || snapshot.statusDigest !== sha(Buffer.alloc(0)) ||
        !isDeepStrictEqual(snapshot.workingComponents, trees) || productHead(PRODUCT, true) !== source.commit)
        throw new Error("foreign or inconsistent machine receipt");
}

export function decodeSecret(value: string | undefined, name: string, size?: number): Buffer {
    if (!value || !/^(?:[A-Za-z0-9+/]{4})*(?:[A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?$/u.test(value)) throw new Error(`missing or invalid base64 secret: ${name}`);
    const bytes = Buffer.from(value, "base64");
    if (bytes.length === 0 || (size !== undefined && bytes.length !== size)) throw new Error(`invalid secret size: ${name}`);
    return bytes;
}
export type PublicRoots = { schemaVersion: 1; roots: Record<(typeof ROLES)[number], string>; androidCertificateSha256: string };
export function validatePublicRoots(raw: unknown): PublicRoots {
    if (typeof raw !== "object" || raw === null || Array.isArray(raw)) throw new Error("invalid CI public roots document");
    const value = raw as PublicRoots;
    if (value.schemaVersion !== 1 || !value.roots || typeof value.roots !== "object" || Array.isArray(value.roots) || Object.keys(value.roots).sort().join(",") !== [...ROLES].sort().join(",")) throw new Error("invalid CI public roots schema");
    for (const hash of [...ROLES.map((role) => value.roots[role]), value.androidCertificateSha256]) {
        if (typeof hash !== "string" || !/^[0-9a-f]{64}$/u.test(hash)) throw new Error("invalid CI public root or certificate fingerprint");
    }
    return value;
}
export function materializeAuthority(directory: string, environment: NodeJS.ProcessEnv, expectedInput: unknown): void {
    // Validate everything before creating any private material. Raw 32-byte
    // Ed25519 seeds match the owning release CLI; CI imports its dedicated authority.
    const expected = validatePublicRoots(expectedInput);
    const keys = ROLES.map((role) => decodeSecret(environment[`KEY_${role.replaceAll("-", "_").toUpperCase()}`], role, 32));
    const keystore = decodeSecret(environment.APP_KEYSTORE, "app.jks");
    if (new Set(keys.map((key) => key.toString("hex"))).size !== ROLES.length) throw new Error("role authorities must differ");
    const publicKeys = keys.map((key) => createPublicKey(createPrivateKey({ key: Buffer.concat([Buffer.from("302e020100300506032b657004220420", "hex"), key]), format: "der", type: "pkcs8" })));
    for (const [index, role] of ROLES.entries()) {
        const actual = (publicKeys[index].export({ format: "der", type: "spki" }) as Buffer).subarray(-32).toString("hex");
        if (actual !== expected.roots[role]) throw new Error(`CI public root mismatch: ${role}`);
    }
    // keytool requires a regular keystore file. Until its certificate is
    // admitted, only that file is staged; failed admission removes our directory.
    mkdirSync(directory, { mode: 0o700 });
    try {
        chmodSync(directory, 0o700);
        const jks = join(directory, "app.jks");
        writeFileSync(jks, keystore, { mode: 0o600, flag: "wx" });
        const certificate = spawnSync("/usr/bin/keytool", ["-exportcert", "-keystore", jks, "-storepass", "changeit", "-alias", "voboost"]);
        if (certificate.status !== 0 || certificate.stdout.length === 0) throw new Error("cannot read CI Android signing certificate");
        if (createHash("sha256").update(certificate.stdout).digest("hex") !== expected.androidCertificateSha256) throw new Error("CI Android signing certificate mismatch");
        for (const [index, role] of ROLES.entries()) {
            const publicKey = publicKeys[index];
            writeFileSync(join(directory, `${role}.key`), keys[index], { mode: 0o600, flag: "wx" });
            writeFileSync(join(directory, `${role}.pub`), (publicKey.export({ format: "der", type: "spki" }) as Buffer).subarray(-32), { flag: "wx" });
            writeFileSync(join(directory, `${role}.pem`), publicKey.export({ format: "pem", type: "spki" }), { flag: "wx" });
        }
    } catch (error) {
        rmSync(directory, { recursive: true });
        throw error;
    }
}
export function exportPublicInputs(product: string, authority: string, output: string): void {
    mkdirSync(output);
    for (const [role, fixtureRole] of [["product", "release-catalog"], ["restore", "restore"], ["native-executable", "native-executable"]]) {
        copyFileSync(join(authority, `${role}.pem`), join(output, `${role}.pem`));
        const fixture = join(output, `${role}.fixture`);
        writeFileSync(fixture, `voboost-role-trust-fixture-v1:${fixtureRole}\n`);
        const result = spawnSync("cargo", ["run", "--manifest-path", join(product, "release/Cargo.toml"), "--locked", "--", "sign-file", join(authority, `${role}.key`), fixture, `${fixture}.sig`], { stdio: "inherit" });
        if (result.status !== 0) throw new Error(`role fixture signing failed: ${role}`);
        unlinkSync(fixture);
    }
}
if (process.argv[1] !== undefined && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
    const [command, first, second, third] = process.argv.slice(2);
    if (command === "sources" && first === undefined) {
        for (const [name, sha] of Object.entries(sourceOutputs(process.env))) appendFileSync(process.env.GITHUB_OUTPUT!, `${name}=${sha}\n`);
    } else if (command === "verify-receipt" && third && process.argv.length === 6) {
        verifyReceipt(first, second, third);
    } else if (command === "authority" || command === "public-inputs") {
        sourceOutputs(process.env);
        const authority = resolve(command === "authority" ? first : second);
        if (authority === PRODUCT || authority.startsWith(PRODUCT + sep) || realpathSync(dirname(authority)) !== dirname(authority))
            throw new Error("CI authority must be outside product");
        if (command === "authority") materializeAuthority(authority, process.env, JSON.parse(readFileSync(join(PRODUCT, "release/beta1-build-public-roots.json"), "utf8")));
        else {
            if (resolve(first) !== PRODUCT || realpathSync(authority) !== authority) throw new Error("foreign product or authority");
            exportPublicInputs(PRODUCT, authority, third);
        }
    } else throw new Error("usage: ci-build.ts sources | verify-receipt <receipt> <resolved-definition> <closure> | authority <new-dir> | public-inputs <product> <authority> <new-dir>");
}
