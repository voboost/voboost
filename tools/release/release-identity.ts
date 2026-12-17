// Release identity: the single editable current release input is
// release/version.toml. Every build run reads it exactly once, validates the
// full definition contract (shared with the Rust authority in
// release/definition.rs), and writes an immutable resolved snapshot named
// <release>.toml into the run's inputs directory. Compose/restore/evidence and
// every version consumer use those frozen bytes and their SHA-256 — a later
// edit of version.toml cannot change an in-flight run, and previous snapshots
// stay usable.
//
// Semantic authority is shared with Rust: the checks below mirror
// release/definition.rs (schema, channel/prerelease rules, full commits,
// versionCode bounds, positive compatibility, non-empty canonical gates) and
// the resolved snapshot must additionally pass the Rust filename check
// (filename == <release>.toml). The authoring input version.toml is validated
// without the filename rule; nothing downstream may consume it directly.
import { createHash } from "node:crypto";
import { existsSync, realpathSync, lstatSync, readdirSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { basename, dirname, resolve, join } from "node:path";
import { parse as parseToml, stringify } from "smol-toml";

import { components, git, PRODUCT, productHead, productSource, type ProductSource } from "./product-source.ts";

export const MAX_APK_VERSION_CODE = 2_100_000_000n;

export type ReleaseDefinition = {
  schema: number;
  release: string;
  channel: string;
  baseRelease?: string;
  source?: ProductSource;
  repositories?: {
    app: string;
    agents: string;
    inject: string;
    installer: string;
    logo: string;
  };
  android: { versionCode: number };
  compatibility: {
    installerProtocol: number;
    operationProtocol: number;
    appDaemonProtocol: number;
    agentCatalogSchema: number;
    agentEntryAbi: number;
    implantAbi: number;
  };
  gates: { host: string[]; emulator: string[]; device: string[]; vehicle: string[] };
};

export type ResolvedReleaseIdentity = {
  definition: ReleaseDefinition;
  /** Bytes of the immutable resolved snapshot (not of version.toml). */
  bytes: Buffer;
  resolvedPath: string;
  sha256: string;
};

export function failIdentity(message: string): never {
  throw new Error(`release-identity: ${message}`);
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function requireFields(
  container: Record<string, unknown>,
  required: readonly string[],
  where: string,
  optional: readonly string[] = [],
): void {
  for (const field of required) {
    if (!(field in container)) failIdentity(`${where}.${field} is required`);
  }
  for (const key of Object.keys(container)) {
    if (!required.includes(key) && !optional.includes(key))
      failIdentity(`${where}.${key} is an unknown field`);
  }
}

function positiveInt(container: Record<string, unknown>, field: string, where: string): number {
  const value = container[field];
  if (typeof value !== "number" || !Number.isSafeInteger(value) || value <= 0)
    failIdentity(`${where}.${field} must be a positive integer`);
  return value;
}

// Canonical strict SemVer, mirroring Rust's canonical_version: parse strictly,
// then require the canonical spelling to round-trip (no leading zeros, no
// whitespace, prerelease identifiers without leading zeros).
const SEMVER_RE =
  /^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-((?:0|[1-9]\d*|\d*[a-zA-Z-][0-9a-zA-Z-]*)(?:\.(?:0|[1-9]\d*|\d*[a-zA-Z-][0-9a-zA-Z-]*))*))?(?:\+([0-9a-zA-Z-]+(?:\.[0-9a-zA-Z-]+)*))?$/;

function canonicalVersion(value: string, field: string): { pre: string } {
  const match = SEMVER_RE.exec(value);
  if (match === null) failIdentity(`${field} must be strict canonical SemVer`);
  return { pre: match[4] ?? "" };
}

// SemVer precedence (build metadata excluded): core numerically; prerelease
// identifiers pairwise — numeric identifiers numerically and lower than
// alphanumeric ones, alphanumeric lexically ASCII, a longer identifier list
// wins when all shared identifiers are equal; a release WITHOUT a prerelease
// has higher precedence than the same release with one.
function compareSemVer(left: string, right: string): number {
  const stripMetadata = (value: string) => value.split("+")[0];
  const [lCore, lPre] = splitPre(stripMetadata(left));
  const [rCore, rPre] = splitPre(stripMetadata(right));
  const l = lCore.split(".").map(Number);
  const r = rCore.split(".").map(Number);
  for (let i = 0; i < 3; i += 1) {
    if (l[i] !== r[i]) return l[i] < r[i] ? -1 : 1;
  }
  if (lPre === undefined && rPre === undefined) return 0;
  if (lPre === undefined) return 1;
  if (rPre === undefined) return -1;
  const lIdentifiers = lPre.split(".");
  const rIdentifiers = rPre.split(".");
  const shared = Math.min(lIdentifiers.length, rIdentifiers.length);
  for (let i = 0; i < shared; i += 1) {
    const a = lIdentifiers[i];
    const b = rIdentifiers[i];
    const aNumeric = /^\d+$/.test(a);
    const bNumeric = /^\d+$/.test(b);
    if (aNumeric && bNumeric) {
      const aNumber = Number(a);
      const bNumber = Number(b);
      if (aNumber !== bNumber) return aNumber < bNumber ? -1 : 1;
    } else if (aNumeric !== bNumeric) {
      return aNumeric ? -1 : 1;
    } else if (a !== b) {
      return a < b ? -1 : 1;
    }
  }
  if (lIdentifiers.length === rIdentifiers.length) return 0;
  return lIdentifiers.length < rIdentifiers.length ? -1 : 1;
}

function splitPre(value: string): [string, string | undefined] {
  const index = value.indexOf("-");
  return index === -1 ? [value, undefined] : [value.slice(0, index), value.slice(index + 1)];
}

function fullCommit(value: unknown, where: string): string {
  if (typeof value !== "string" || !/^[0-9a-f]{40}$/.test(value))
    failIdentity(`${where} must be a full 40-character lowercase Git commit`);
  return value;
}

export function parseReleaseDefinition(source: string, form: "historical" | "authoring" | "resolved" = "historical"): ReleaseDefinition {
  let raw: unknown;
  try {
    raw = parseToml(source);
  } catch (error) {
    failIdentity(`definition is not valid TOML: ${(error as Error).message}`);
  }
  if (!isPlainObject(raw)) failIdentity("definition must be a TOML table");
  requireFields(
    raw,
    ["schema", "release", "channel", ...(form === "historical" ? ["repositories"] : form === "resolved" ? ["source"] : []), "android", "compatibility", "gates"],
    `definition schema (${form})`,
    ["base_release"],
  );
  if (raw.schema !== (form === "historical" ? 1 : 2)) failIdentity(`unsupported definition schema ${String(raw.schema)}`);

  const release = raw.release;
  const channel = raw.channel;
  if (typeof release !== "string" || typeof channel !== "string")
    failIdentity("release and channel must be strings");
  const version = canonicalVersion(release, "release");
  if (channel === "stable") {
    if (version.pre !== "") failIdentity("stable release must not have a prerelease");
  } else if (channel === "beta") {
    if (version.pre === "" || !version.pre.startsWith("beta"))
      failIdentity("beta release must use a beta prerelease");
  } else {
    failIdentity(`unsupported channel ${JSON.stringify(channel)}`);
  }

  if ("base_release" in raw) {
    const base = raw.base_release;
    if (typeof base !== "string") failIdentity("base_release must be a string");
    canonicalVersion(base, "base_release");
    if (compareSemVer(base, release) >= 0)
      failIdentity("base_release must be older than release");
  }

  if (form === "historical") {
    if (!isPlainObject(raw.repositories)) failIdentity("repositories must be a table");
    const names = [...components, "logo"];
    requireFields(raw.repositories, names, "repositories");
    for (const name of names) fullCommit(raw.repositories[name], `repositories.${name}`);
  } else if (form === "resolved") {
    const source = raw.source;
    if (!isPlainObject(source)) failIdentity("source must be a table");
    requireFields(source, ["commit", "tree", "authoringSha256", "inventoryVersion", "components", "keys"], "source");
    fullCommit(source.commit, "source.commit");
    fullCommit(source.tree, "source.tree");
    if (source.inventoryVersion !== 1 || !isPlainObject(source.components) || !isPlainObject(source.keys)) failIdentity("invalid source inventory");
    requireFields(source.components, components, "source.components");
    requireFields(source.keys, [...components, "product"], "source.keys");
    for (const hash of [source.authoringSha256, ...Object.values(source.keys)])
      if (typeof hash !== "string" || !/^[a-f0-9]{64}$/.test(hash)) failIdentity("invalid source digest");
    for (const name of components) {
      const entry = source.components[name];
      if (!isPlainObject(entry)) failIdentity("invalid component");
      requireFields(entry, ["path", "tree"], name);
      if (entry.path !== `src/${name}`) failIdentity("invalid component path");
      fullCommit(entry.tree, name);
    }
  }

  if (!isPlainObject(raw.android)) failIdentity("android must be a table");
  requireFields(raw.android, ["versionCode"], "android");
  const versionCode = positiveInt(raw.android, "versionCode", "android");
  if (BigInt(versionCode) > MAX_APK_VERSION_CODE)
    failIdentity(`android.versionCode must be in 1..=${MAX_APK_VERSION_CODE}`);

  if (!isPlainObject(raw.compatibility)) failIdentity("compatibility must be a table");
  requireFields(
    raw.compatibility,
    ["installerProtocol", "operationProtocol", "appDaemonProtocol", "agentCatalogSchema", "agentEntryAbi", "implantAbi"],
    "compatibility",
  );
  const compatibility = {
    installerProtocol: positiveInt(raw.compatibility, "installerProtocol", "compatibility"),
    operationProtocol: positiveInt(raw.compatibility, "operationProtocol", "compatibility"),
    appDaemonProtocol: positiveInt(raw.compatibility, "appDaemonProtocol", "compatibility"),
    agentCatalogSchema: positiveInt(raw.compatibility, "agentCatalogSchema", "compatibility"),
    agentEntryAbi: positiveInt(raw.compatibility, "agentEntryAbi", "compatibility"),
    implantAbi: positiveInt(raw.compatibility, "implantAbi", "compatibility"),
  };

  if (!isPlainObject(raw.gates)) failIdentity("gates must be a table");
  requireFields(raw.gates, ["host", "emulator", "device", "vehicle"], "gates");
  const gates: ReleaseDefinition["gates"] = {} as ReleaseDefinition["gates"];
  for (const kind of ["host", "emulator", "device", "vehicle"] as const) {
    const list = raw.gates[kind];
    if (!Array.isArray(list) || list.length === 0)
      failIdentity(`gates.${kind} must name at least one required gate`);
    for (const gate of list) {
      if (typeof gate !== "string" || gate.trim() === "" || gate !== gate.trim())
        failIdentity(`gates.${kind} contains an empty or non-canonical name`);
    }
    gates[kind] = list as string[];
  }

  const definition: ReleaseDefinition = {
    schema: raw.schema as number,
    release,
    channel,
    ...(raw.base_release === undefined ? {} : { baseRelease: raw.base_release as string }),
    ...(form === "historical" ? { repositories: raw.repositories as ReleaseDefinition["repositories"] } : {}),
    // smol-toml returns null-prototype tables. Restore plain records only after
    // schema validation so strict comparisons with JSON receipts stay intact.
    ...(form === "resolved" ? { source: structuredClone(raw.source) as ProductSource } : {}),
    android: { versionCode },
    compatibility,
    gates,
  };
  return definition;
}

const digest = (bytes: Buffer) => createHash("sha256").update(bytes).digest("hex");

// Always rebuild from immutable Git objects, never from an uploaded manifest.
export function deriveIdentity(root = PRODUCT, baseCommit?: string) {
  const head = productHead(root);
  const commit = fullCommit(baseCommit ?? head, "product commit");
  if (commit !== head) git(root, "merge-base", "--is-ancestor", commit, head);
  const authoring = Buffer.from(git(root, "cat-file", "blob", commit + ":release/version.toml"));
  const current = join(root, "release/version.toml");
  if (!baseCommit && (!lstatSync(current).isFile() || !readFileSync(current).equals(authoring)))
    failIdentity("authoring input differs from the product commit");
  const text = authoring.toString("utf8");
  const authored = parseReleaseDefinition(text, "authoring");
  const source = productSource(root, commit, digest(authoring), authored.release, authored.android.versionCode);
  const bytes = Buffer.from(text + "\n" + stringify({ source }));
  const definition = parseReleaseDefinition(bytes.toString("utf8"), "resolved");
  return { definition, source, bytes, sha256: digest(bytes) };
}

export function verifyResolved(path: string, root = PRODUCT, baseCommit?: string): ResolvedReleaseIdentity {
  if (realpathSync(path) !== resolve(path) || readdirSync(dirname(path)).filter(file => file.endsWith(".toml")).length !== 1)
    failIdentity("linked or ambiguous resolved snapshot");
  const identity = deriveIdentity(root, baseCommit);
  if (basename(path) !== identity.definition.release + ".toml" || !lstatSync(path).isFile() ||
      !readFileSync(path).equals(identity.bytes)) failIdentity("resolved snapshot differs from Git");
  return { ...identity, resolvedPath: path };
}

export function readReleaseIdentity(currentInput: string, inputsDir: string, root = PRODUCT): ResolvedReleaseIdentity {
  if (resolve(currentInput) !== join(root, "release/version.toml")) failIdentity("authoring input must be release/version.toml");
  const identity = deriveIdentity(root);
  mkdirSync(inputsDir, { recursive: true });
  if (realpathSync(inputsDir) !== resolve(inputsDir)) failIdentity("linked inputs directory");
  const name = identity.definition.release + ".toml";
  const resolvedPath = join(inputsDir, name);
  if (readdirSync(inputsDir).some(file => file.endsWith(".toml") && file !== name)) failIdentity("unexpected second snapshot");
  if (existsSync(resolvedPath)) {
    if (!lstatSync(resolvedPath).isFile() || !readFileSync(resolvedPath).equals(identity.bytes))
      failIdentity("snapshot already exists with different bytes");
  } else writeFileSync(resolvedPath, identity.bytes, { mode: 0o600, flag: "wx" });
  return { ...identity, resolvedPath };
}

if (process.argv[1] && resolve(process.argv[1]) === join(import.meta.dirname, "release-identity.ts")) {
  const [action, path, extra] = process.argv.slice(2);
  if (!action || !path || extra !== undefined) throw new Error("expected release/version.toml <inputs-dir> or --verify <snapshot>");
  const identity = action === "--verify" || action === "--verify-base"
    ? verifyResolved(path, PRODUCT, action === "--verify-base" ? parseReleaseDefinition(readFileSync(path, "utf8"), "resolved").source!.commit : undefined)
    : readReleaseIdentity(action, path);
  const { definition: { release, channel, source }, resolvedPath, sha256 } = identity;
  console.log(JSON.stringify({ release, channel, source, resolvedPath, sha256 }));
}
