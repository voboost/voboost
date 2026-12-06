import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { join, resolve } from "node:path";
import test from "node:test";

const root = resolve(import.meta.dirname, "../..");
const script = join(root, ".github/scripts/beta1-release-artifacts.sh");
const names = ["arm64.dmg", "x86_64.dmg"].map(suffix => `voboost-installer-1.0.0-beta1-${suffix}`)
  .concat(["voboost-installer-1.0.0-beta1.exe", "voboost-installer-1.0.0-beta1.tar.bz2"]);

// The retired Android-only CI admits the set with two inline `find` checks. The
// publication downloads the build artifacts by ID and admits the set with the
// shared `check_installer_set` in both the admission and the publish job.
const gates = [
  { workflow: "beta1-ci.yml", directory: "packages", commands: (_directory: string) => {
    const source = readFileSync(join(root, ".github/workflows/beta1-ci.yml"), "utf8");
    const lines = source.split("\n").filter(line => line.trimStart().startsWith('test "$(find ') && line.includes("packages"));
    assert.equal(lines.length, 2);
    return lines.join("\n");
  } },
  { workflow: "beta1-publication.yml", directory: "packages-now", commands: (directory: string) => {
    const source = readFileSync(join(root, ".github/workflows/beta1-publication.yml"), "utf8");
    const jobs: Array<[string, string]> = [
      ["packages", source.split("\n  admission:\n")[1].split("\n  publish-release:\n")[0]],
      ["packages-now", source.split("\n  publish-release:\n")[1].split("\n  update-channel:\n")[0]],
    ];
    for (const [admitted, job] of jobs) {
      assert.ok(job.includes("source .github/scripts/beta1-release-artifacts.sh"));
      const download = `download_build_artifact "$RUNNER_TEMP/${admitted}" `;
      const gate = `check_installer_set "$RUNNER_TEMP/${admitted}"\n`;
      assert.ok(job.includes(download), `${admitted} must be downloaded by exact ID`);
      assert.equal(job.split(gate).length, 2, `${admitted} must be admitted exactly once`);
      assert.ok(job.indexOf(gate) > job.indexOf(download), `${admitted} must be admitted after its exact download`);
    }
    return `source '${script}'\ncheck_installer_set "$RUNNER_TEMP/${directory}"`;
  } },
];

for (const { workflow, directory, commands } of gates) {
  test(`${workflow} admits exactly both macOS architectures plus Windows and Linux`, () => {
    const body = commands(directory);
    const work = join(root, "..", ".work162", "workflow-tests");
    mkdirSync(work, { recursive: true });
    const scratch = mkdtempSync(join(work, "inventory-"));
    const packages = join(scratch, directory);
    mkdirSync(packages);
    const check = () => spawnSync("bash", ["-euc", body], {
      cwd: scratch, env: { ...process.env, RUNNER_TEMP: scratch }, encoding: "utf8",
    });
    try {
      for (const name of names) writeFileSync(join(packages, name), "package fixture");
      assert.equal(check().status, 0);
      for (const name of names) {
        rmSync(join(packages, name));
        assert.notEqual(check().status, 0, `missing ${name} must be rejected`);
        writeFileSync(join(packages, name), "package fixture");
      }
      writeFileSync(join(packages, "voboost-installer-1.0.0-beta1.dmg"), "legacy fixture");
      assert.notEqual(check().status, 0, "extra unsuffixed DMG must be rejected");
      rmSync(join(packages, names[0]));
      assert.notEqual(check().status, 0, "same-size inventory with unsuffixed DMG must be rejected");
    } finally { rmSync(scratch, { recursive: true, force: true }); }
  });
}


test("legacy macOS jobs execute each thin package on its native architecture", () => {
  const source = readFileSync(join(root, ".github/workflows/beta1-ci.yml"), "utf8");
  const mac = source.split("\n  package-macos:\n")[1].split("\n  package-aggregate:\n")[0];
  assert.ok(mac.includes("{runner: macos-15, architecture: arm64}"));
  assert.ok(mac.includes("{runner: macos-15-intel, architecture: x86_64}"));
  assert.ok(mac.includes('test "$(uname -m)" = "$architecture"'));
  assert.ok(mac.includes('"$dmg" "$architecture"'));
  assert.ok(mac.includes('packaged-cli-contract.ts desktop "$cli_mount/voboost-installer"'));
  assert.ok(mac.includes('hdiutil verify "$dmg"'));
  for (const architecture of ["arm64", "x86_64"])
    assert.ok(source.includes(`name: beta1-package-macos-${architecture}, path: packages`));
  assert.ok(mac.includes('name: "beta1-package-macos-${{ matrix.architecture }}"'));
});

test("build config checks audited QNX interfaces without private OEM inputs", () => {
  const source = readFileSync(join(root, ".github/workflows/beta1-build.yml"), "utf8");
  const validation = source.indexOf("Validate audited QNX link interfaces before signing authority is materialized");
  assert.ok(validation > 0 && validation < source.indexOf("Admit and materialize CI-only beta signing authority"));
  const gate = source.slice(validation, source.indexOf("      - name:", validation + 1));
  assert.ok(gate.includes("(cd voboost-agents && ./gradlew verifyQnxLinkInterfaces --no-daemon --console=plain)"));
  assert.doesNotMatch(gate, /--offline\b/u);
  assert.doesNotMatch(gate, /python(?:3)?\b|test_link_interfaces\.py/u);
  assert.doesNotMatch(source, /qnx_libraries|QNX_LIBRARIES_JSON/u);
  assert.ok(source.includes("const config = parseBuildClosureConfig({"));
  assert.ok(source.includes("agentSet: 'release'"));
  assert.doesNotMatch(source, /qnx_libraries_artifact|qnx-libraries\.zip/u);
});

test("agent preparation runs the resident budget test against the generated release catalog", () => {
  const source = readFileSync(join(root, ".github/workflows/beta1-ci.yml"), "utf8");
  const stage = source.split("\n  prepare-agents:\n")[1].split("\n  prepare-native:\n")[0];
  assert.ok(stage.includes("budget_test=status::tests::current_beta1_inventory_fits_resident_budget"));
  assert.ok(stage.includes('VOBOOST_ENDPOINT197_CATALOG_PATH="$PWD/build/agents-bundle/agents.json"'));
  assert.ok(stage.includes('--bin voboost-inject "$budget_test" -- --exact | tee "$budget_log"'));
  assert.ok(stage.includes('grep -Fx "test $budget_test ... ok" "$budget_log"'));
});

test("agent preparation builds the pedestrian warning cluster module before the release catalog", () => {
  const source = readFileSync(join(root, ".github/workflows/beta1-ci.yml"), "utf8");
  const stage = source.split("\n  prepare-agents:\n")[1].split("\n  prepare-native:\n")[0];
  const module = "libagent-vehicle-drive-pedestrian-warning.so";
  // The same Java-only QNX builder the product closure uses; the budget above
  // reviews 86 targets including the agent's light target.
  const build = stage.indexOf("./gradlew runQnxPwModuleBuild --no-daemon --console=plain ");
  assert.ok(build > 0);
  const command = stage.slice(build).split("\n")[0];
  assert.ok(command.includes("'-PqnxPwModuleArguments=") || command.includes("-PqnxPwModuleArguments="));
  assert.ok(command.includes("'[\"--agents\",$agents,\"--inject\",$inject,\"--sdk\",$sdk,\"--ndk\",$ndk,\"--output\",$output]'"));
  assert.ok(command.includes('--arg inject "$GITHUB_WORKSPACE/inject" --arg sdk "$GITHUB_WORKSPACE/inject/cluster/sdk"'), "the module is built against the checked-out inject checkout and SDK");
  assert.ok(command.includes('--arg output "$pw_module"'));
  const release = stage.indexOf("./gradlew check buildRelease --no-daemon");
  assert.ok(release > build, "the module is built before the release catalog");
  assert.ok(stage.slice(release).split("\n")[0].includes('-PpwNativeModuleDirectory="$pw_module"'));
  const staged = stage.indexOf(`test -f "$pw_module/${module}"`);
  assert.ok(staged > build && staged < release, "the compiled module is required before buildRelease");
  assert.equal(stage.split('"$pw_module"').length, 3, "one module directory is declared and passed once");
});
