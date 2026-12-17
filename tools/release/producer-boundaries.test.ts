import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { createHash } from "node:crypto";
import { copyFileSync, existsSync, mkdirSync, readFileSync, readdirSync, renameSync, symlinkSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { test, type TestContext } from "node:test";
import { fixtureNdk } from "../../src/inject/tools/fixture-ndk.ts";
import { HOSTS, NDK_REVISION } from "../../src/inject/tools/lib.ts";
import { reviewedNativeLinks, type Link } from "./native-submodules.ts";
import { checkLocalDestination } from "./paths.ts";
import { productFixture } from "./product-fixture.ts";
import { PRODUCT } from "./product-source.ts";

// Use a separate Git owner, so interrupted/tampered markers cannot affect
// the checkout running this suite. No signing input is generated or loaded.
function fixture(t: TestContext) {
  const { root, commit, current, inputs } = productFixture(t);
  const parent = dirname(root);
  const dependencies = join(PRODUCT, "tools/node_modules");
  if (existsSync(dependencies)) symlinkSync(dependencies, join(parent, "node_modules"));
  mkdirSync(join(root, "tools/release"), { recursive: true });
  mkdirSync(join(root, "src/inject/tools"));
  const copy = (file: string) => copyFileSync(join(PRODUCT, file), join(root, file));
  for (const name of readdirSync(import.meta.dirname)) {
    if (name.endsWith(".ts") && !name.endsWith(".test.ts")) copy("tools/release/" + name);
  }
  for (const file of ["Makefile", "release/build-local-installer.sh", "release/local-build-paths.sh",
      "release/local-installer-steps.sh", "release/beta1-build-public-roots.json", "src/inject/tools/lib.ts", "src/app/build.gradle.kts"]) copy(file);
  commit(".gitignore", "/build/\n");
  const marker = join(root, ".git/voboost-closure-build.owner");
  const module = (name: string) => join(root, "tools/release", name + ".ts");
  const invoke = (command: string, args: string[], env: NodeJS.ProcessEnv = {}) => {
    const result = spawnSync(command, args, { cwd: root, encoding: "utf8", timeout: 30000,
      env: { PATH: process.env.PATH, HOME: parent, TMPDIR: process.env.TMPDIR, ...env } });
    assert.ifError(result.error);
    assert.notEqual(result.status, null);
    return result;
  };
  return { root, parent, marker, module, invoke, current, inputs };
}

test("a replaced checkout marker survives; local and standalone producers fence one another", async t => {
  const { root, parent, marker, module, invoke } = fixture(t);
  const { withCheckoutReservation } = await import(module("checkout-reservation"));
  const config = join(parent, "config.json");
  writeFileSync(config, JSON.stringify({ workspaceRoot: parent, authorityDir: join(parent, "authority"),
    output: join(root, "build/other"), profile: "machine", sourceMode: "local-working-tree", androidSdkRoot: "/sdk", androidNdkHome: "/ndk" }));
  const attempt = () => invoke(process.execPath, [module("build-closure"), config]);
  await assert.rejects(withCheckoutReservation(async () => {
    const original = readFileSync(marker);
    assert.match(attempt().stderr, /producer checkout is reserved/);
    if (process.platform === "darwin") {
      const local = invoke("make", ["build", "WORKSPACE=" + parent, "AUTHORITY=" + parent + "/authority", "OUTPUT=" + parent + "/local"]);
      assert.match(local.stderr, /producer checkout is reserved/);
    }
    assert.deepEqual(readFileSync(marker), original);
    throw new Error("ordinary failure");
  }), /ordinary failure/);
  assert(!existsSync(marker));
  await assert.rejects(withCheckoutReservation(async () => {
    const bytes = readFileSync(marker);
    renameSync(marker, marker + ".old");
    writeFileSync(marker, bytes);
  }), /ownership/);
  assert.match(attempt().stderr, /producer checkout is reserved/);
});

test("a signalled producer requires operator recovery", async t => {
  const { marker, module } = fixture(t);
  const { withCheckoutReservation } = await import(module("checkout-reservation"));
  const { runProcess } = await import(module("process"));
  await assert.rejects(withCheckoutReservation(() => runProcess("/bin/sh", ["-c", "kill -TERM $$"])), /termination uncertain/);
  assert(existsSync(marker));
});

test("actual closure CLI rejects unsafe paths and conflicting homes, then reaches the first producer", t => {
  const { root, parent, marker, module, invoke } = fixture(t);
  const authorityDir = join(parent, "authority"), androidSdkRoot = join(parent, "sdk"), androidNdkHome = join(parent, "ndk");
  const output = join(root, "build/local.bundle"), config = join(parent, "input.json");
  const host = process.platform === "darwin" ? HOSTS[1] : HOSTS[0];
  fixtureNdk(androidNdkHome, host);
  writeFileSync(join(androidNdkHome, "source.properties"), "Pkg.Revision = " + NDK_REVISION);
  mkdirSync(authorityDir, { mode: 0o700 });
  for (const role of ["agent-catalog", "native-executable", "restore", "product"]) {
    for (const suffix of ["pub", "key", "pem"]) writeFileSync(join(authorityDir, `${role}.${suffix}`), "", { mode: 0o600 });
  }
  writeFileSync(join(authorityDir, "app.jks"), "", { mode: 0o600 });
  const tools = join(androidSdkRoot, "build-tools/34.0.0");
  mkdirSync(tools, { recursive: true });
  mkdirSync(join(androidSdkRoot, "platform-tools"));
  writeFileSync(join(tools, "source.properties"), "Pkg.Revision = 34.0.0");
  for (const name of ["apksigner", "aapt2"]) writeFileSync(join(tools, name), "#!/bin/sh\nexit 99\n", { mode: 0o755 });
  writeFileSync(join(parent, "cargo"), `#!/bin/sh
case "$1" in
  -vV) printf 'cargo 1.98.0\\nrelease: 1.98.0\\nhost: ${host}\\n' ;;
  --version) echo 'cargo 1.98.0' ;;
  run) test -f .git/voboost-closure-build.owner && echo "first producer reached" >&2; exit 31 ;;
  *) exit 32 ;;
esac\n`, { mode: 0o755 });
  writeFileSync(join(parent, "rustc"), "#!/bin/sh\necho rustc\n", { mode: 0o755 });
  const alias = join(parent, "alias");
  symlinkSync(androidNdkHome, alias);
  const attempt = (dest: string, home = alias) => {
    writeFileSync(config, JSON.stringify({ workspaceRoot: parent, authorityDir, androidSdkRoot, androidNdkHome,
      output: dest, profile: "machine", sourceMode: "local-working-tree" }));
    const result = invoke(process.execPath, [module("build-closure"), config], { NDK_HOME: home, PATH: parent + ":" + process.env.PATH });
    assert.notEqual(result.status, 0);
    assert(!existsSync(marker), result.stderr);
    return result.stderr;
  };
  assert.match(attempt(join(parent, "external")), /must stay under/);
  assert.match(attempt(output + "/../other"), /dot segments/);
  assert.match(attempt(join(root, "build/target/other")), /checkout or cache/);
  mkdirSync(join(root, "build/embedded/.git"), { recursive: true });
  assert.match(attempt(join(root, "build/embedded/other")), /checkout or cache/);
  symlinkSync(join(root, "absent"), join(root, "build/dangling.staging"));
  assert.match(attempt(join(root, "build/dangling")), /staging/);
  assert.match(attempt(output, parent), /conflicting/);
  assert.match(attempt(output, alias + "/.."), /unsafe absolute/);
  assert.match(attempt(output), /first producer reached/);
  assert.match(attempt(output), /staging/);
  for (const input of [authorityDir, androidSdkRoot, androidNdkHome]) {
    assert.throws(() => checkLocalDestination(join(input, "output"), [input]), /overlaps/);
  }
  assert.throws(() => checkLocalDestination(join(alias, "output"), []), /unsafe/);
});

test("CI and local receipts require different snapshots, roots, certificates and matching bytes", async t => {
  const { root, module, current, inputs, parent } = fixture(t);
  const { readReleaseIdentity } = await import(module("release-identity"));
  const { verifyReceipt, ROLES } = await import(module("ci-build"));
  const { definition, resolvedPath, sha256 } = readReleaseIdentity(current, inputs);
  const { source, release, channel } = definition;
  const closure = join(inputs, "closure"), path = join(inputs, "receipt.json");
  mkdirSync(closure);
  const sha = (data: Buffer | string) => createHash("sha256").update(data).digest("hex");
  const expected = JSON.parse(readFileSync(join(root, "release/beta1-build-public-roots.json"), "utf8"));
  const artifacts = Object.fromEntries(["voboost.json", "voboost.json.sig"].map(name => {
    writeFileSync(join(closure, name), name);
    return [name, { size: name.length, sha256: sha(name) }];
  }));
  function inventory(links: Link[], parent = ""): unknown[] {
    return links.map(link => ({ path: parent + link.path, gitlinkMode: "160000", head: link.oid, gitlinkCommit: link.oid,
      initialized: !link.skip, clean: true, nested: inventory(link.children ?? [], parent + link.path + "/") }));
  }
  const snapshot = { name: "product", tree: source.tree, head: source.commit, clean: true, statusDigest: sha(""),
    workingComponents: Object.fromEntries(Object.entries(source.components).map(([name, row]) => [name, (row as {tree:string}).tree])),
    submodules: inventory(reviewedNativeLinks) };
  const receipt = { schemaVersion: 2, kind: "source-build", profile: "machine", agentSet: "release", publication: "forbidden",
    sourceMode: "exact-source", source, release, channel, definitionSha256: sha256, artifacts, sources: [snapshot],
    publicIdentities: Object.fromEntries(ROLES.map((role: string) => [role, sha(Buffer.from(expected.roots[role], "hex"))])),
    androidCertificateSha256: expected.androidCertificateSha256,
    toolchain: { buildTools: "34.0.0", androidNdkRevision: NDK_REVISION, cargo: "cargo", rustc: "rustc", node: "node", jdkKeytool: "jdk" } };
  const verify = (patch = {}) => {
    writeFileSync(path, JSON.stringify({ ...receipt, ...patch }));
    verifyReceipt(path, resolvedPath, closure);
  };
  verify();
  for (const patch of [{ sourceMode: "local-working-tree" }, { artifacts: {} }, { publicIdentities: {} },
      { androidCertificateSha256: "0".repeat(64) }, { sources: [{ ...snapshot, clean: false }] }]) assert.throws(() => verify(patch));

  const { checkLocalBundleAgainst } = await import(module("local-installer"));
  const { COMPLETE_MARKER } = await import(module("closure-steps"));
  const config = { workspaceRoot: parent, output: inputs, authorityDir: join(parent, "public"), androidSdkRoot: "/sdk",
    androidNdkHome: "/ndk", sourceMode: "local-working-tree", profile: "machine", agentSet: "release" };
  mkdirSync(config.authorityDir);
  const keys = Object.fromEntries(ROLES.map((role: string, index: number) => {
    const bytes = Buffer.alloc(32, index + 1);
    writeFileSync(join(config.authorityDir, role + ".pub"), bytes);
    return [role, sha(bytes)];
  }));
  const dirty = { ...snapshot, clean: false, statusDigest: sha("modified"), tree: "e".repeat(40) };
  const local = { ...receipt, requestedConfig: config, sources: [dirty], publicIdentities: keys,
    androidCertificateSha256: sha("certificate"), sourceMode: config.sourceMode, closureInventorySha256: sha("{}"),
    toolchain: { ...receipt.toolchain, androidNdkHome: config.androidNdkHome } };
  writeFileSync(join(inputs, "closure-inventory.json"), "{}");
  writeFileSync(join(inputs, COMPLETE_MARKER), new Date().toISOString() + "\n");
  const check = (patch = {}) => {
    writeFileSync(path, JSON.stringify({ ...local, ...patch }));
    checkLocalBundleAgainst(config, resolvedPath, [dirty], sha("certificate"));
  };
  check();
  assert.throws(() => verifyReceipt(path, resolvedPath, closure));
  for (const patch of [receipt, { sourceMode: "exact-source" }, { publication: "allowed" }, { sources: [snapshot] },
      { publicIdentities: {} }, { androidCertificateSha256: sha("other") }]) assert.throws(() => check(patch));
  writeFileSync(join(closure, "voboost.json"), "foreign");
  assert.throws(() => check(), /inventory/);
  writeFileSync(join(inputs, COMPLETE_MARKER), "invalid");
  assert.throws(() => check(), /Invalid time|marker/);
});
