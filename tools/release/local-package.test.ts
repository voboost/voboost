import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { createHash } from "node:crypto";
import { copyFileSync, existsSync, mkdirSync, mkdtempSync, readdirSync, readFileSync, realpathSync, rmSync, symlinkSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import test from "node:test";

// Exercise the real last stage with closed command dispatch. No signing,
// network, SDK, DMG mount or real authority is available to the fixture.
for (const failVerify of [false, true]) test(`local installer is never published: ${failVerify ? "verification failure" : "completed kit"}`, t => {
    const root = realpathSync(mkdtempSync(join(tmpdir(), "local kit ")));
    t.after(() => rmSync(root, { recursive: true, force: true }));
    const bin = join(root, "bin"), output = join(root, "out"), trace = join(root, "trace");
    for (const directory of ["release", "src/installer/scripts", "bin", "out.work/inputs", "out.work/package", "bundle/closure", "roots"]) {
        mkdirSync(join(root, directory), { recursive: true });
    }
    const file = (path: string, bytes = "{}\n") => writeFileSync(join(root, path), bytes);
    const script = (path: string, body: string) => writeFileSync(join(root, path), `#!/bin/bash\nset -eu\n${body}\n`, { mode: 0o700 });
    copyFileSync("release/local-installer-steps.sh", join(root, "release/local-installer-steps.sh"));
    for (const name of ["dirname", "mkdir", "cp", "cmp", "diff", "sed", "jq", "mv", "shasum", "cut", "xxd"]) {
        const command = spawnSync("/bin/sh", ["-c", `command -v ${name}`], { encoding: "utf8" });
        assert.equal(command.status, 0, name);
        symlinkSync(command.stdout.trim(), join(bin, name));
    }
    script("bin/stat", '[[ "$1 $2" == "-f %z" ]]; /usr/bin/wc -c < "$3"');
    for (const name of ["git", "gh", "curl", "scp", "rsync", "ssh", "npm", "codesign"]) {
        script(`bin/${name}`, `echo ${name} >> "$TRACE"; exit 99`);
    }
    script("bin/cargo", 'echo "$7" >> "$TRACE"');
    script("bin/hdiutil", 'echo "hdiutil $1" >> "$TRACE"; [[ $1 == verify && -s $2 && $FAIL == false ]]');
    script("src/installer/scripts/build-macos-universal-app.sh", 'echo app >> "$TRACE"');
    script("release/local-beta1-ci.sh", 'echo snapshot >> "$TRACE"; cp out.work/snapshot-before.tsv "$2"');
    script("bin/node", `echo "$2" >> "$TRACE"
case "$1:$2" in
    */beta1-evidence.ts:inventory) exec "$NODE" "$INVENTORY" "$2" "$3" "$4" "$5" ;;
    */offline-package.ts:build-mac-dmg) printf fixture > "$9" ;;
    */local-source-admission.ts:capture) cp out.work/sources-before.json "$4" ;;
    *) exit 99 ;;
esac`);
    const version = "1.0.0-beta1", dmg = `voboost-installer-${version}.dmg`;
    file("out.work/installer-version.json", JSON.stringify({ productVersion: version }));
    file(`out.work/inputs/${version}.toml`);
    for (const path of ["out.work/source.json", "out.work/sources-before.json", "bundle/receipt.json", "bundle/closure-inventory.json"]) file(path);
    file("out.work/snapshot-before.tsv", "repository\tproduct\tclean\thead\ttree\tstatus\n");
    for (const name of ["voboost-cluster-daemon", "voboost-cluster-startup.sh", "libvoboost-cluster-inject.so", "libvoboost-runtime-cluster.so",
        "libagent-font-cyrillic.so", "voboost-app.apk", "voboost.json.sig"]) file(`bundle/closure/${name}`);
    file("bundle/closure/voboost.json", '{"artifacts":[]}');
    const roots = ["agent-catalog.pub", "product.pub", "native-executable.pub", "restore.pub", "product.pem"];
    for (const name of [...roots, "not-for-export.key"]) file(`roots/${name}`, name);
    const result = spawnSync("/bin/bash", ["--noprofile", "--norc", "-c", 'source release/local-installer-steps.sh; package_local_installer', "fixture",
        root, join(root, "roots"), output, join(root, "bundle")], {
        cwd: root, encoding: "utf8", env: { HOME: root, PATH: bin, TRACE: trace, FAIL: String(failVerify), NODE: process.execPath,
            INVENTORY: join(import.meta.dirname, "../beta1-evidence.ts") },
    });
    assert.ok(existsSync(trace), result.stderr);
    const dispatch = ["inventory", "inventory", "verify-product-closure", "verify-apk-product-root", "app", "build-mac-dmg", "hdiutil verify"];
    if (!failVerify) dispatch.push("snapshot", "capture", "inventory", "snapshot", "capture");
    assert.deepEqual(readFileSync(trace, "utf8").trim().split("\n"), dispatch, result.stderr);
    if (failVerify) {
        assert.notEqual(result.status, 0);
        assert.equal(existsSync(output), false);
        return;
    }
    assert.equal(result.status, 0, result.stderr);
    const bytes = (name: string) => readFileSync(join(output, name));
    const digest = (name: string) => createHash("sha256").update(bytes(name)).digest("hex");
    const evidence = JSON.parse(bytes("local-build-evidence.json").toString());
    assert.equal(evidence.publication, "forbidden");
    assert.equal(evidence.authority, "persistent-local-test-only");
    assert.equal(evidence.sourceMode, "local-working-tree");
    assert.deepEqual(evidence.package, { file: dmg, size: bytes(dmg).length, sha256: digest(dmg), reopened: true });
    assert.deepEqual(evidence.artifactSet.artifacts.filter((row: any) => row.component === "installer"),
        [{ component: "installer", file: dmg, size: bytes(dmg).length, sha256: digest(dmg) }]);
    assert.equal(bytes("output-identity.txt").toString(), `schema=2\nevidenceSha256=${digest("local-build-evidence.json")}\n`);
    assert.deepEqual(readdirSync(join(output, "public-roots")).sort(), roots.sort());
});
