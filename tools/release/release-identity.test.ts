import { deepStrictEqual, notStrictEqual, ok, strictEqual, throws } from "node:assert";
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";
import { parseReleaseDefinition, readReleaseIdentity, verifyResolved } from "./release-identity.ts";

import { productFixture } from "./product-fixture.ts";
import { deriveIdentity } from "./release-identity.ts";

const VALID_BETA1 = `schema = 1
release = "1.0.0-beta1"
channel = "beta"

[repositories]
app = "1111111111111111111111111111111111111111"
agents = "2222222222222222222222222222222222222222"
inject = "3333333333333333333333333333333333333333"
installer = "4444444444444444444444444444444444444444"
logo = "6666666666666666666666666666666666666666"

[android]
versionCode = 1000006

[compatibility]
installerProtocol = 1
operationProtocol = 1
appDaemonProtocol = 1
agentCatalogSchema = 1
agentEntryAbi = 1
implantAbi = 1

[gates]
host = ["component-checks"]
emulator = ["android-9-arm64"]
device = ["android-9-root"]
vehicle = ["free-09-6.0.3"]
`;

function validBeta(version: string, channel = "beta"): string {
  return VALID_BETA1.replace('release = "1.0.0-beta1"', `release = "${version}"`).replace(
    'channel = "beta"',
    `channel = "${channel}"`,
  );
}

function tempRoot(): string {
  return mkdtempSync(join(tmpdir(), "voboost-release-identity-"));
}

test("one committed authoring v2 resolves deterministically; history and mixed inputs cannot be built", t => {
  const { root, git, current, inputs } = productFixture(t);
  const identity = readReleaseIdentity(current, inputs, root);
  deepStrictEqual(readReleaseIdentity(current, inputs, root).bytes, identity.bytes);
  const source = identity.definition.source!;
  deepStrictEqual(source, JSON.parse(JSON.stringify(source)), "source must match its JSON receipt strictly");
  strictEqual(source.commit, git("rev-parse", "HEAD"));
  strictEqual(source.tree, git("rev-parse", "HEAD^{tree}"));
  strictEqual(source.components.app.tree, git("rev-parse", "HEAD:src/app"));
  strictEqual(identity.definition.repositories, undefined);
  strictEqual(verifyResolved(identity.resolvedPath, root).sha256, identity.sha256);
  throws(() => parseReleaseDefinition(VALID_BETA1, "authoring"));
  throws(() => parseReleaseDefinition(VALID_BETA1, "resolved"));
  throws(() => parseReleaseDefinition(identity.bytes.toString(), "authoring"));
  throws(() => parseReleaseDefinition(readFileSync(current,"utf8"), "resolved"));
  for (const item of [source.commit, source.tree, source.keys.inject, source.components.app.tree, source.authoringSha256, "src/app"]) {
    writeFileSync(identity.resolvedPath, identity.bytes.toString().replace(item, "0".repeat(item.length)));
    throws(() => verifyResolved(identity.resolvedPath, root), /differs/);
  }
  throws(() => readReleaseIdentity(current, inputs, root), /different bytes/);
  writeFileSync(join(inputs,"other.toml"), identity.bytes);
  throws(() => readReleaseIdentity(current, inputs, root), /second snapshot/);
  throws(() => verifyResolved(identity.resolvedPath, root), /ambiguous/);
  writeFileSync(current, VALID_BETA1);
  throws(() => deriveIdentity(root), /differs/);
});

test("authoring input must be named version.toml; anything else is rejected", () => {
  const root = tempRoot();
  try {
    const misnamed = join(root, "1.0.0-beta1.toml");
    writeFileSync(misnamed, VALID_BETA1);
    throws(() => readReleaseIdentity(misnamed, join(root, "inputs")), /version\.toml/);
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
});

test("producer inventory tracks modes and transitive inputs, not unrelated documentation or HEAD", t => {
  const { root, commit, git } = productFixture(t);
  const initial = deriveIdentity(root);
  commit("src/app/README.md", "documentation only");
  const docs = deriveIdentity(root);
  notStrictEqual(initial.sha256, docs.sha256);
  deepStrictEqual(initial.source.keys, docs.source.keys);
  commit("src/agents/src/main/registry.rs", "changed generator");
  const registry = deriveIdentity(root);
  for (const producer of ["agents", "inject"] as const) notStrictEqual(docs.source.keys[producer], registry.source.keys[producer]);
  strictEqual(docs.source.keys.app, registry.source.keys.app);
  commit("src/installer/branding/voboost-logo.svg", "changed artwork");
  const branding = deriveIdentity(root);
  notStrictEqual(registry.source.keys.installer, branding.source.keys.installer);
  strictEqual(registry.source.keys.app, branding.source.keys.app);
  commit("config/config-checkstyle.xml", "rule");
  const config = deriveIdentity(root);
  notStrictEqual(branding.source.keys.app, config.source.keys.app);
  git("update-index", "--chmod=+x", "src/app/input");
  git("commit", "-qm", "mode only");
  const mode = deriveIdentity(root);
  notStrictEqual(config.source.keys.app, mode.source.keys.app);
  strictEqual(config.source.keys.inject, mode.source.keys.inject);
  git("update-index", "--add", "--cacheinfo", "160000," + initial.source.commit + ",src/inject/third_party/example");
  git("commit", "-qm", "gitlink only");
  const link = deriveIdentity(root);
  notStrictEqual(mode.source.keys.inject, link.source.keys.inject);
  strictEqual(mode.source.keys.app, link.source.keys.app);
});

test("missing required fields, extra fields and invalid values are rejected", () => {
  throws(() => parseReleaseDefinition(VALID_BETA1.replace('[android]\nversionCode = 1000006\n', "")), /android/);
  throws(() => parseReleaseDefinition(`${VALID_BETA1}\nextra = "field"\n`), /unknown field/);
  throws(
    () => parseReleaseDefinition(VALID_BETA1.replace(`installer = "${"4".repeat(40)}"`, 'installer = "deadbeef"')),
    /40-character/,
  );
  throws(() => parseReleaseDefinition(validBeta("1.0.0-beta1", "stable")), /must not have a prerelease/);
  throws(() => parseReleaseDefinition(validBeta("1.0.0")), /beta prerelease/);
  // Numeric prerelease identifiers with leading zeros are non-canonical on
  // both the TS and the Rust side; alphanumeric ones like beta01 are legal.
  throws(() => parseReleaseDefinition(validBeta("1.0.0-01")), /SemVer/);
  throws(() => parseReleaseDefinition(validBeta("1.0.0-beta1").replace("versionCode = 1000006", "versionCode = 0")), /positive/);
  throws(() => parseReleaseDefinition(VALID_BETA1.replace('host = ["component-checks"]', "host = []")), /at least one/);
  throws(() => parseReleaseDefinition("not toml ["), /TOML/);
  throws(() => parseReleaseDefinition(VALID_BETA1.replace("schema = 1", "schema = 2")), /schema/);
  throws(
    () =>
      parseReleaseDefinition(
        VALID_BETA1.replace('release = "1.0.0-beta1"', 'release = "1.0.0-beta1"\nbase_release = "1.0.0-beta1"'),
      ),
    /base_release must be older/,
  );
});

test("source identity rejects retired license pin", () => {
  const definition = parseReleaseDefinition(VALID_BETA1);
  strictEqual(Object.keys(definition.repositories!).length, 5);
  throws(() => parseReleaseDefinition(VALID_BETA1.replace("[repositories]", '[repositories]\nlicense = "5555555555555555555555555555555555555555"')), /unknown/);
});
