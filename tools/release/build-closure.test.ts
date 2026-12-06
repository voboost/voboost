import { deepStrictEqual, ok, strictEqual, throws, rejects } from "node:assert";
import { execFileSync } from "node:child_process";
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, symlinkSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import test from "node:test";
import {
  buildClosure,
  agentBuildArguments,
  nativeRegistryArguments,
  resolveNdkLlvmBin,
  qnxJavaBuildArguments,
  qnxLocaleBuildArguments,
  qnxPwModuleInputs,
  qnxRuntimeInputs,
  PRODUCTION_HOST_COMMANDS,
  observeAgentBuild,
  parseBuildClosureConfig,
  planBuild,
  planFromConfig,
  snapshotRepository,
  captureToolVersion,
  requireUnchangedSourceSnapshots,
  requirePedestrianWarningClusterModule,
  pwNativeModuleDirectory,
  PEDESTRIAN_WARNING_CLUSTER_MODULE,
  type RepositorySnapshot,
} from "./build-closure.ts";

const WORKSPACE = join(import.meta.dirname, "..", "..", "..");

test("native registry always selects the release agent set and precedes the native build", () => {
  const config = parseBuildClosureConfig(validConfig());
  const nativeContract = "-PnativeContract=/Users/example/workspace/voboost-inject/contract/native_agent.rs";
  const releaseRegistry = ["--no-daemon", "generateNativeRegistry", "-PvoboostAgentSet=release", nativeContract];
  deepStrictEqual(nativeRegistryArguments(config), releaseRegistry);
  // A forged config that bypasses parseBuildClosureConfig still yields the release set.
  deepStrictEqual(nativeRegistryArguments({ ...config, agentSet: "development" } as unknown as typeof config), releaseRegistry);
  const relocated = { ...config, repositories: { inject: "/different source/inject" } };
  ok(nativeRegistryArguments(relocated).includes("-PnativeContract=/different source/inject/contract/native_agent.rs"));
  ok(agentBuildArguments(relocated, "/cluster", "/llvm/bin").includes("-PnativeContract=/different source/inject/contract/native_agent.rs"));
  const plan = planBuild(config);
  strictEqual(plan.indexOf("generate-native-registry") + 1, plan.indexOf("build-natives"));
});

test("toolchain metadata accepts JDK-style stderr and rejects an empty version", async () => {
  strictEqual(await captureToolVersion(process.execPath, ["-e", "process.stderr.write('jdk 17\\nmore detail\\n')"]), "jdk 17");
  await rejects(captureToolVersion(process.execPath, ["-e", ""]), /version output is empty/);
});

function validConfig(): Record<string, unknown> {
  return {
    workspaceRoot: "/Users/example/workspace",
    output: "/Users/example/workspace/voboost/build/closures/closure-vX",
    authorityDir: "/Users/example/signing-authority",
    androidSdkRoot: "/opt/android-sdk",
    androidNdkHome: "/opt/android-sdk/ndk/27.0.0",
    profile: "machine",
    sourceMode: "local-working-tree",
  };
}

test("config validation accepts the full valid shape", () => {
  const config = parseBuildClosureConfig(validConfig());
  strictEqual(config.profile, "machine");
  strictEqual(config.sourceMode, "local-working-tree");
});

test("config validation rejects unknown fields, bad enums and relative paths", () => {
  throws(() => parseBuildClosureConfig({ ...validConfig(), extra: 1 }), /unknown field/);
  throws(() => parseBuildClosureConfig({ ...validConfig(), profile: "avd" }), /machine or emulator/);
  throws(
    () => parseBuildClosureConfig({ ...validConfig(), sourceMode: "dirty" }),
    /local-working-tree or exact-source/,
  );
  throws(() => parseBuildClosureConfig({ ...validConfig(), output: "relative" }), /absolute/);
  for (const field of ["workspaceRoot", "authorityDir", "androidSdkRoot", "androidNdkHome"]) {
    throws(() => parseBuildClosureConfig({ ...validConfig(), [field]: "" }), /absolute|required/);
  }
});

test("plan is a fixed ordered sequence shared by CLI and CI dry-runs", () => {
  deepStrictEqual(planBuild(parseBuildClosureConfig(validConfig())), [
    "freeze-identity",
    "validate-authority",
    "validate-toolchain",
    "snapshot-sources-before",
    "generate-native-registry",
    "build-natives",
    "build-qnx-natives",
    "build-qnx-agents",
    "export-native-inventory",
    "build-app-apk",
    "sign-app-apk",
    "build-agents",
    "sign-agents",
    "stage-natives",
    "sign-natives",
    "inspect-apk",
    "compose-and-sign-product",
    "verify-closure",
    "verify-profile-markers",
    "snapshot-sources-after",
    "evidence-inventory",
    "snapshot-sources-final",
    "publish-bundle",
  ]);
});

test("QNX library configuration is exact and path-bound", () => {
  const libraries = { libc: "/qnx/libc.so.4", socket: "/qnx/libsocket.so.3", ssl: "/qnx/libssl.so", crypto: "/qnx/libcrypto.so" };
  const config = parseBuildClosureConfig({ ...validConfig(), qnxLibraries: libraries });
  deepStrictEqual(config.qnxLibraries, libraries);
  for (const input of [null, [], {}, { ...libraries, extra: "/qnx/extra" }, { ...libraries, libc: "relative" }, { ...libraries, socket: 3 }])
    throws(() => parseBuildClosureConfig({ ...validConfig(), qnxLibraries: input }), /qnxLibraries/);
  const plan = planBuild(config);
  ok(plan.indexOf("build-qnx-natives") < plan.indexOf("export-native-inventory"));
  ok(plan.indexOf("build-qnx-agents") < plan.indexOf("build-agents"));
});

test("emulator profile is rejected up front, not faked from a retained closure", async () => {
  await (async () => {
    try {
      await buildClosure({ ...validConfig(), profile: "emulator" });
      throw new Error("unreachable");
    } catch (error) {
      ok((error as Error).message.includes("emulator profile cannot be built"));
    }
  })();
});

test("repository snapshot records HEAD, tree and status identity", async () => {
  // A real isolated Git repository prevents concurrent host fixtures or edits
  // in the active checkout from changing the measured source identity.
  const work = join(WORKSPACE, ".work162", "build-closure-snapshot-tests");
  mkdirSync(work, { recursive: true });
  const scratch = mkdtempSync(join(work, "identity-"));
  try {
    const git = (...args: string[]) => execFileSync("git", ["-C", scratch, ...args]);
    git("init", "-q");
    git("config", "user.email", "fixture@example.invalid");
    git("config", "user.name", "Snapshot fixture");
    writeFileSync(join(scratch, "input.txt"), "committed source\n");
    git("add", "input.txt"); git("commit", "-qm", "fixture");
    writeFileSync(join(scratch, "input.txt"), "changed source\n");
    const first: RepositorySnapshot = await snapshotRepository("product", scratch);
    const second = await snapshotRepository("product", scratch);
    strictEqual(first.head, second.head);
    strictEqual(first.tree, second.tree);
    strictEqual(first.statusDigest, second.statusDigest);
    ok(/^[0-9a-f]{40}$/.test(first.head));
    ok(/^[0-9a-f]{40}$/.test(first.tree));
    ok(/^[0-9a-f]{64}$/.test(first.statusDigest));
    ok(first.tree !== git("rev-parse", "HEAD^{tree}").toString().trim());
  } finally { rmSync(scratch, { recursive: true, force: true }); }
});

test("submodule content changes are visible even with an unchanged gitlink", async () => {
  const work = join(WORKSPACE, ".work162", "build-closure-snapshot-tests");
  mkdirSync(work, { recursive: true });
  const scratch = mkdtempSync(join(work, "submodule-"));
  try {
    // A local submodule repository shared between parent and clone.
    const dep = join(scratch, "dep.git");
    execFileSync("git", ["-C", scratch, "init", "-q", "--bare", "dep.git"]);
    const seed = join(scratch, "seed");
    execFileSync("git", ["-C", scratch, "init", "-q", "seed"]);
    execFileSync("git", ["-C", seed, "config", "user.email", "t@example"]);
    execFileSync("git", ["-C", seed, "config", "user.name", "t"]);
    const nestedSeed = join(scratch, "nested-seed");
    execFileSync("git", ["-C", scratch, "init", "-q", "nested-seed"]);
    execFileSync("git", ["-C", nestedSeed, "config", "user.email", "t@example"]);
    execFileSync("git", ["-C", nestedSeed, "config", "user.name", "t"]);
    writeFileSync(join(nestedSeed, "nested.c"), "nested original\n");
    execFileSync("git", ["-C", nestedSeed, "add", "-A"]);
    execFileSync("git", ["-C", nestedSeed, "commit", "-qm", "nested"]);
    execFileSync("git", ["-C", seed, "-c", "protocol.file.allow=always", "submodule", "add", "-q", nestedSeed, "nested"]);
    writeFileSync(join(seed, "input.c"), "int dep(void);\n");
    execFileSync("git", ["-C", seed, "add", "-A"]);
    execFileSync("git", ["-C", seed, "commit", "-qm", "dep"]);
    execFileSync("git", ["-C", seed, "push", "-q", dep, "HEAD:refs/heads/main"]);

    const parent = join(scratch, "parent");
    execFileSync("git", ["-C", scratch, "init", "-q", "parent"]);
    execFileSync("git", ["-C", parent, "config", "user.email", "t@example"]);
    execFileSync("git", ["-C", parent, "config", "user.name", "t"]);
    writeFileSync(join(parent, ".gitmodules"), `[submodule "dep"]\n\tpath = dep\n\turl = ${dep}\n`);
    execFileSync("git", ["-C", parent, "-c", "protocol.file.allow=always", "submodule", "add", "-q", "--name", "dep", "--branch", "main", dep, "dep"]);
    execFileSync("git", ["-C", parent, "commit", "-qm", "parent"]);

    const unpopulated = await snapshotRepository("parent", parent);
    strictEqual(unpopulated.submodules[0].nested[0].initialized, false);
    writeFileSync(join(parent, "dep", "nested", "unexpected"), "unknown\n");
    await rejects(snapshotRepository("parent", parent), /nonempty workdir/u);
    rmSync(join(parent, "dep", "nested", "unexpected"));
    execFileSync("git", ["-C", parent, "-c", "protocol.file.allow=always", "submodule", "update", "--init", "--recursive", "-q"]);
    const before = await snapshotRepository("parent", parent);
    strictEqual(before.submodules[0].nested[0].initialized, true);
    throws(() => requireUnchangedSourceSnapshots([unpopulated], [before]), /source drift/u);
    strictEqual(before.clean, true, "fresh clone with pristine submodule is clean");

    // Change content INSIDE the submodule: the gitlink stays identical, but
    // the actual build input changed — the snapshot must see it.
    writeFileSync(join(parent, "dep", "input.c"), "int dep(void){return 42;}\n");
    const after = await snapshotRepository("parent", parent);
    strictEqual(after.head, before.head, "gitlink/HEAD unchanged");
    ok(!after.clean, "dirty submodule content breaks pristine/exact-source");
    ok(
      after.submodules[0].contentDigest !== before.submodules[0].contentDigest,
      "submodule content digest changes",
    );
    writeFileSync(join(parent, "dep", "input.c"), "int dep(void){return 43;}\n");
    const dirtyAgain = await snapshotRepository("parent", parent);
    strictEqual(dirtyAgain.head, after.head);
    strictEqual(dirtyAgain.tree, after.tree);
    strictEqual(dirtyAgain.statusDigest, after.statusDigest);
    throws(() => requireUnchangedSourceSnapshots([after], [dirtyAgain]), /source drift/u);
    requireUnchangedSourceSnapshots([dirtyAgain], [dirtyAgain]);
    writeFileSync(join(parent, "dep", "new-input.c"), "untracked one\n");
    const untracked = await snapshotRepository("parent", parent);
    writeFileSync(join(parent, "dep", "new-input.c"), "untracked two\n");
    const untrackedChanged = await snapshotRepository("parent", parent);
    strictEqual(untracked.statusDigest, untrackedChanged.statusDigest);
    throws(() => requireUnchangedSourceSnapshots([untracked], [untrackedChanged]), /source drift/u);
    writeFileSync(join(parent, "dep", "nested", "new.c"), "one\n");
    const nestedOne = await snapshotRepository("parent", parent);
    writeFileSync(join(parent, "dep", "nested", "new.c"), "two\n");
    const nestedTwo = await snapshotRepository("parent", parent);
    strictEqual(nestedOne.statusDigest, nestedTwo.statusDigest);
    throws(() => requireUnchangedSourceSnapshots([nestedOne], [nestedTwo]), /source drift/u);
    const nestedPath = join(parent, "dep", "nested");
    execFileSync("git", ["-C", nestedPath, "config", "user.email", "t@example"]);
    execFileSync("git", ["-C", nestedPath, "config", "user.name", "t"]);
    execFileSync("git", ["-C", nestedPath, "add", "new.c"]);
    execFileSync("git", ["-C", nestedPath, "commit", "-qm", "change nested head"]);
    const nestedHeadChanged = await snapshotRepository("parent", parent);
    throws(() => requireUnchangedSourceSnapshots([nestedTwo], [nestedHeadChanged]), /source drift/u);

  } finally {
    rmSync(scratch, { recursive: true, force: true });
  }
});

test("repository snapshot detects working-tree drift", async () => {
  const work = join(WORKSPACE, ".work162", "build-closure-snapshot-tests");
  mkdirSync(work, { recursive: true });
  const scratch = mkdtempSync(join(work, "drift-"));
  try {
    execFileSync("git", ["-C", scratch, "init", "-q"]);
    execFileSync("git", ["-C", scratch, "config", "user.email", "t@example"]);
    execFileSync("git", ["-C", scratch, "config", "user.name", "t"]);
    execFileSync("git", ["-C", scratch, "commit", "--allow-empty", "-m", "init", "-q"]);
    const before = await snapshotRepository("scratch", scratch);
    writeFileSync(join(scratch, "untracked.txt"), "x\n");
    const after = await snapshotRepository("scratch", scratch);
    ok(before.statusDigest !== after.statusDigest, "untracked input changes the tree identity");
    ok(before.tree !== after.tree, "scratch index tree captures untracked sources");
  } finally {
    rmSync(scratch, { recursive: true, force: true });
  }
});

test("the committed release snapshot equals the current authoring input", () => {
  // CI admission compares release/version.toml with the committed snapshot;
  // this keeps the local contract in the product suite too. When the current
  // release changes, the new <release>.toml snapshot must be committed and
  // the CI comparison updated to it.
  const current = readFileSync(join(WORKSPACE, "voboost", "release/version.toml"));
  const snapshot = readFileSync(join(WORKSPACE, "voboost", "release/1.0.0-beta1.toml"));
  ok(current.equals(snapshot), "release/version.toml must equal the committed 1.0.0-beta1.toml snapshot");
});

test("dry-run plan consumer agrees with the executed plan and freezes identity", async () => {
  // planFromConfig touches the real product tree (version.toml + inputs dir),
  // so it runs against the actual workspace, not the fictional config paths.
  const config = {
    ...validConfig(),
    workspaceRoot: WORKSPACE,
    output: join(WORKSPACE, "voboost", "build", "dry-run-test", "closure"),
    authorityDir: join(WORKSPACE, "signing-authority"),
  };
  const plan = JSON.parse(await planFromConfig(config));
  deepStrictEqual(plan.plan, planBuild(parseBuildClosureConfig(config)));
  strictEqual(plan.release, "1.0.0-beta1");
  strictEqual(plan.definitionSha256.length, 64);
  deepStrictEqual(JSON.parse(await planFromConfig(config)), plan, "dry-run invocations do not share frozen inputs");
});

// A source build claims all producer checkouts before running any tool.
// Reusing any checkout with a different output must fail without leaving
// partial reservations. A stale marker fences off detached producer children
// until the operator verifies that they are gone and removes the marker.
test("different closure outputs cannot use the same producer checkout simultaneously", async () => {
  const root = join(WORKSPACE, ".work162");
  mkdirSync(root, { recursive: true });
  const workspaceRoot = mkdtempSync(join(root, "closure-owner-"));
  const repository = (name: string) => {
    const directory = join(workspaceRoot, name);
    execFileSync("git", ["init", "--quiet", directory]);
    return directory;
  };
  try {
    const app = repository("voboost-app");
    const agents = repository("voboost-agents");
    const inject = repository("voboost-inject");
    const injectAlias = join(workspaceRoot, "other-inject");
    symlinkSync(inject, injectAlias);
    const authorityDir = join(workspaceRoot, "missing-authority");
    mkdirSync(join(workspaceRoot, "voboost"));
    const output = join(workspaceRoot, "voboost", "build");
    const config = { ...validConfig(), workspaceRoot, authorityDir, output: join(output, "first") };
    const second = { ...config, output: join(output, "second"), repositories: {
      app: repository("other-app"), agents: repository("other-agents"), inject: injectAlias,
    } };
    const marker = (directory: string) => join(directory, ".git", "voboost-closure-build.owner");
    const occupied = marker(inject);
    const owner = "999999999:interrupted-build\n";
    writeFileSync(occupied, owner);

    await rejects(buildClosure(config), /producer checkout is reserved/);
    await rejects(buildClosure(second), /producer checkout is reserved/);
    await rejects(buildClosure({
      ...second,
      repositories: { ...second.repositories, inject: repository("different-inject") },
    }), /release CLI Cargo dependency.*selected Inject checkout/);
    strictEqual(readFileSync(occupied, "utf8"), owner);
    for (const directory of [app, agents, second.repositories.app, second.repositories.agents]) {
      ok(!existsSync(marker(directory)), `partial reservation released in ${directory}`);
    }

    rmSync(occupied);
    const missingAuthority = { code: "ENOENT", path: authorityDir };
    await rejects(buildClosure(second), missingAuthority);
    await rejects(buildClosure(second), missingAuthority);
  } finally {
    rmSync(workspaceRoot, { recursive: true, force: true });
  }
});

test("agent set defaults to release and rejects development in every source mode", () => {
  strictEqual(parseBuildClosureConfig(validConfig()).agentSet, "release");
  for (const sourceMode of ["local-working-tree", "exact-source"]) {
    strictEqual(parseBuildClosureConfig({ ...validConfig(), agentSet: "release", sourceMode }).agentSet, "release");
    throws(() => parseBuildClosureConfig({ ...validConfig(), agentSet: "development", sourceMode }), /agentSet must be release/);
  }
  for (const agentSet of [null, true, "candidate", 1])
    throws(() => parseBuildClosureConfig({ ...validConfig(), agentSet }), /agentSet must be release/);
});

test("agent producer always builds the release set and ships the pedestrian warning cluster module despite ambient Gradle defaults", () => {
  const nativeContract = "-PnativeContract=/Users/example/workspace/voboost-inject/contract/native_agent.rs";
  const release = ["buildRelease", "--no-daemon", "-PvoboostAgentSet=release", "-PclusterNativeDirectory=/cluster", "-PvoboostI18nLlvmBin=/llvm/bin", nativeContract,
    "-PpwNativeModuleDirectory=/pw-inert"];
  const forbidden = ["bundleAgents", "-Pi18nNativeModuleDirectory", "development"];
  const parsed = parseBuildClosureConfig(validConfig());
  deepStrictEqual(agentBuildArguments(parsed, "/cluster", "/configured ndk/llvm/bin"),
    ["buildRelease", "--no-daemon", "-PvoboostAgentSet=release", "-PclusterNativeDirectory=/cluster", "-PvoboostI18nLlvmBin=/configured ndk/llvm/bin", nativeContract,
      "-PpwNativeModuleDirectory=/pw-inert"]);
  // Forged configs that bypass parseBuildClosureConfig can neither restore the retired development branch nor drop the module.
  const forge = (override: Record<string, unknown>) => ({ ...parsed, ...override }) as unknown as typeof parsed;
  for (const forged of [forge({}), forge({ agentSet: "development" }), forge({ agentSet: "development", sourceMode: "exact-source" })]) {
    const arguments_ = agentBuildArguments(forged, "/cluster", "/llvm/bin");
    deepStrictEqual(arguments_, release);
    for (const value of forbidden) ok(!arguments_.some((argument) => argument.includes(value)), `${value} is never passed to Gradle`);
    ok(arguments_.includes("-PpwNativeModuleDirectory=/pw-inert"), "the pedestrian warning cluster module directory is always passed");
  }
});

test("the pedestrian warning cluster module directory is the built module output for every agents checkout", () => {
  for (const agents of ["/Users/example/workspace/voboost-agents", "/other agents", "/work/source"]) {
    const qnxAgents = join(agents, "build/cluster/product");
    const built = qnxPwModuleInputs(agents, "/Users/example/workspace/voboost-inject", "/opt/android-sdk/ndk/27.0.0");
    const output = built[built.indexOf("--output") + 1];
    strictEqual(pwNativeModuleDirectory(qnxAgents), output);
    const arguments_ = agentBuildArguments(parseBuildClosureConfig({ ...validConfig(), repositories: { agents } }), qnxAgents, "/llvm/bin");
    ok(arguments_.includes(`-PpwNativeModuleDirectory=${output}`), "the catalog stages the module the closure built");
  }
  strictEqual(pwNativeModuleDirectory("/cluster"), "/pw-inert");
});

test("the release catalog must carry exactly one pedestrian warning light target bound to the module", () => {
  const row = (process: string, platform: string, file = "agent-vehicle-drive-pedestrian-warning.dex") => ({ process, platform, file });
  const android = [row("com.qinggan.app.vehiclesetting", "android"), row("com.qinggan.app.launcher", "android"), row("com.qinggan.canbus.service", "android")];
  const light = row("light", "qnx", PEDESTRIAN_WARNING_CLUSTER_MODULE);
  const catalog = (targets: unknown[], extra: unknown[] = []) => Buffer.from(JSON.stringify({ schemaVersion: 2, agents: [
    { id: "font-cyrillic", targets: [row("gauge", "qnx", "libagent-font-cyrillic.so")] },
    { id: "vehicle-drive-pedestrian-warning", targets }, ...extra,
  ] }));
  strictEqual(requirePedestrianWarningClusterModule(catalog([...android, light])), PEDESTRIAN_WARNING_CLUSTER_MODULE);
  strictEqual(requirePedestrianWarningClusterModule(catalog([light, ...android])), PEDESTRIAN_WARNING_CLUSTER_MODULE);
  // The 2026-12-06 release-only catalog: Android targets only is an incomplete package, not a release.
  throws(() => requirePedestrianWarningClusterModule(catalog(android)), /must ship exactly one QNX light target/);
  throws(() => requirePedestrianWarningClusterModule(catalog([...android, row("point", "qnx", PEDESTRIAN_WARNING_CLUSTER_MODULE)])), /must ship exactly one QNX light target/);
  throws(() => requirePedestrianWarningClusterModule(catalog([...android, row("light", "qnx", "libagent-i18n-ru.so")])), /must ship exactly one QNX light target/);
  throws(() => requirePedestrianWarningClusterModule(catalog([...android, light, light])), /must ship exactly one QNX light target/);
  throws(() => requirePedestrianWarningClusterModule(catalog([...android, row("light", "android", PEDESTRIAN_WARNING_CLUSTER_MODULE)])), /must ship exactly one QNX light target/);
  // Other QNX modules never count for the pedestrian warning agent.
  const others = [{ id: "cluster-theme-minimalist", targets: [row("point", "qnx", "libagent-cluster-theme-minimalist.so")] }];
  throws(() => requirePedestrianWarningClusterModule(catalog(android, others)), /must ship exactly one QNX light target/);
  throws(() => requirePedestrianWarningClusterModule(Buffer.from(JSON.stringify({ schemaVersion: 2, agents: [
    { id: "font-cyrillic", targets: [row("gauge", "qnx", "libagent-font-cyrillic.so")] }] }))), /is missing from the agent catalog/);
  throws(() => requirePedestrianWarningClusterModule(Buffer.from("{}")), /no agents array/);
  throws(() => requirePedestrianWarningClusterModule(Buffer.from(JSON.stringify({ agents: [{ id: "vehicle-drive-pedestrian-warning" }] }))), /is missing from the agent catalog/);
  throws(() => requirePedestrianWarningClusterModule(Buffer.from("not json")), SyntaxError);
});

test("declared NDK must contain exactly one LLVM prebuilt", () => {
  const work = join(WORKSPACE, ".work162", "build-closure-ndk-tests");
  mkdirSync(work, { recursive: true });
  const scratch = mkdtempSync(join(work, "ndk-"));
  try {
    throws(() => resolveNdkLlvmBin(scratch), /Exactly one LLVM/);
    const first = join(scratch, "toolchains/llvm/prebuilt/host one/bin");
    mkdirSync(first, { recursive: true });
    writeFileSync(join(first, "clang++"), "fixture");
    strictEqual(resolveNdkLlvmBin(scratch), first);
    const second = join(scratch, "toolchains/llvm/prebuilt/host-two/bin");
    mkdirSync(second, { recursive: true });
    writeFileSync(join(second, "clang++"), "fixture");
    throws(() => resolveNdkLlvmBin(scratch), /Exactly one LLVM/);
  } finally { rmSync(scratch, { recursive: true, force: true }); }
});

test("dry-run identifies the release set, retains requested config and rejects development", async () => {
  const config = { ...validConfig(), workspaceRoot: WORKSPACE };
  const plan = JSON.parse(await planFromConfig(config));
  strictEqual(plan.agentSet, "release");
  strictEqual(plan.requestedConfig.agentSet, "release");
  strictEqual(plan.sourceMode, "local-working-tree");
  await rejects(planFromConfig({ ...config, agentSet: "development" }), /agentSet must be release/);
  await rejects(planFromConfig({ ...config, qnxLocaleInputsManifest: "/Users/example/workspace/locale-inputs.json" }), /qnxLocaleInputsManifest is retired/);
});


test("agent evidence binds actual catalog bytes and records statuses for the release build", () => {
  const config = parseBuildClosureConfig(validConfig());
  const catalog = Buffer.from(JSON.stringify({ agents: [
    { id: "phone", status: "unstable" }, { id: "outing", status: "unstable" }, { id: "executor" },
  ] }));
  const evidence = observeAgentBuild(config, "/cluster", "/llvm/bin", catalog);
  deepStrictEqual(evidence.observedAgents, [
    { id: "phone", status: "unstable" }, { id: "outing", status: "unstable" }, { id: "executor" },
  ]);
  strictEqual(evidence.catalogSha256.length, 64);
  ok(evidence.catalogSha256 !== observeAgentBuild(config, "/cluster", "/llvm/bin", Buffer.concat([catalog, Buffer.from("\n")])).catalogSha256);
  deepStrictEqual(evidence.arguments, agentBuildArguments(config, "/cluster", "/llvm/bin"));
  strictEqual(evidence.arguments[0], "buildRelease");
});

 test("QNX Java invocations preserve each path without shell splitting", () => {
  const inputs = ["--output", "/project with spaces/build", "--ndk", "/toolchain/[29]", "--inject", "/source/quoted\"path"];
  for (const [kind, task, property] of [["product", "runQnxProductBuild", "qnxProductArguments"], ["runtime", "runQnxRuntimeBuild", "qnxRuntimeArguments"], ["module", "runQnxNativeModuleBuild", "qnxModuleArguments"], ["pw-module", "runQnxPwModuleBuild", "qnxPwModuleArguments"]] as const) {
    const args = qnxJavaBuildArguments(kind, inputs, "/declared ndk/llvm/bin");
    deepStrictEqual(args.slice(0, 3), [task, "--no-daemon", "--console=plain"]);
    const prefix = "-P" + property + "=";
    ok(args[3].startsWith(prefix));
    deepStrictEqual(JSON.parse(args[3].slice(prefix.length)), inputs);
    strictEqual(args[4], "-PvoboostI18nLlvmBin=/declared ndk/llvm/bin");
    strictEqual(args.length, 5);
  }
});

test("QNX locale Gradle receives the configured LLVM and manifest as distinct arguments", () => {
  deepStrictEqual(qnxLocaleBuildArguments("/source path/locale.json", "/declared ndk/llvm/bin"),
    ["buildI18nQnxResources", "--no-daemon", "--console=plain", "-PvoboostQnxLocaleInputs=/source path/locale.json", "-PvoboostI18nLlvmBin=/declared ndk/llvm/bin"]);
});

test("production source closure needs no Python executable", () => {
  deepStrictEqual(PRODUCTION_HOST_COMMANDS, ["cargo", "keytool", "make", "node"]);
  ok(PRODUCTION_HOST_COMMANDS.every((name) => !name.startsWith("python")));
});

test("localization resource manifest is rejected: the build is release-only", () => {
  for (const agentSet of [undefined, "release"])
    for (const manifest of ["/Users/example/workspace/locale-inputs.json", "relative.json", null])
      throws(() => parseBuildClosureConfig({ ...validConfig(), agentSet, qnxLocaleInputsManifest: manifest }), /qnxLocaleInputsManifest is retired/);
  ok(!("qnxLocaleInputsManifest" in parseBuildClosureConfig({ ...validConfig(), agentSet: "release" })));
});

test("runtime source SDK follows explicit overridden inject repository, independently of agents", () => {
  const args=qnxRuntimeInputs("/different agents/source", "/overridden inject/source", "/sdk/ndk29", "/different agents/source/build/native");
  deepStrictEqual(args,["--agents","/different agents/source","--sdk","/overridden inject/source/build/cluster/product/sdk-v3",
    "--source-sdk","/overridden inject/source/cluster/sdk","--ndk","/sdk/ndk29","--output","/different agents/source/build/native"]);
  const json=qnxJavaBuildArguments("runtime",args, "/llvm/bin")[3].split("=").slice(1).join("=");
  deepStrictEqual(JSON.parse(json),args);
});

test("PW source closure declares same-owner module from explicit repositories", () => {
  deepStrictEqual(qnxPwModuleInputs("/other agents", "/other inject", "/actual ndk"), [
    "--agents", "/other agents", "--inject", "/other inject", "--sdk", "/other inject/build/cluster/product/sdk-v3",
    "--ndk", "/actual ndk", "--output", "/other agents/build/cluster/pw-inert",
  ]);
});

test("config rejects retired license repository override and accepts active overrides", () => {
  for (const name of ["product", "app", "agents", "inject", "installer", "logo", "codestyle"]) {
    const config = parseBuildClosureConfig({ ...validConfig(), repositories: { [name]: "/work/source" } });
    strictEqual(config.repositories?.[name], "/work/source");
  }
  throws(() => parseBuildClosureConfig({ ...validConfig(), repositories: { license: "/work/retired" } }), /unknown repository/);
});
