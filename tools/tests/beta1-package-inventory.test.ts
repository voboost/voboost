import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { join, resolve } from "node:path";
import test from "node:test";

const root = resolve(import.meta.dirname, "../..");
const script = join(root, ".github/scripts/beta1-release-artifacts.sh");
const names = [
    "voboost-installer-1.0.0-beta1-arm64.dmg",
    "voboost-installer-1.0.0-beta1-x86_64.dmg",
    "voboost-installer-1.0.0-beta1.exe",
    "voboost-installer-1.0.0-beta1.tar.bz2",
];

function inventory() {
    const work = join(root, "build", "workflow-tests");
    mkdirSync(work, { recursive: true });
    const scratch = mkdtempSync(join(work, "inventory-"));
    const packages = join(scratch, "packages");
    mkdirSync(packages);
    const check = () => spawnSync("bash", ["-euc", `source '${script}'\ncheck_installer_set "$RUNNER_TEMP/packages"`], {
        cwd: scratch, env: { ...process.env, RUNNER_TEMP: scratch }, encoding: "utf8",
    });
    const fill = () => { for (const name of names) writeFileSync(join(packages, name), "package fixture"); };
    return { packages, check, fill, close: () => rmSync(scratch, { recursive: true, force: true }) };
}

test("package inventory admits the exact arm64, x86_64, Windows and Linux set and refuses every incomplete, extra or same-size substituted set", () => {
    const { packages, check, fill, close } = inventory();
    try {
        fill();
        assert.equal(check().status, 0, "the exact set must be admitted");
        for (const name of names) {
            rmSync(join(packages, name));
            assert.notEqual(check().status, 0, `missing ${name} must be refused`);
            writeFileSync(join(packages, name), "package fixture");
        }
        writeFileSync(join(packages, "voboost-installer-1.0.0-beta1.dmg"), "legacy fixture");
        assert.notEqual(check().status, 0, "an extra unsuffixed DMG must be refused");
        rmSync(join(packages, names[0]));
        assert.notEqual(check().status, 0, "an unsuffixed DMG replacing arm64 keeps the file count but must be refused");
        rmSync(join(packages, "voboost-installer-1.0.0-beta1.dmg"));
        writeFileSync(join(packages, names[0]), "package fixture");
        assert.equal(check().status, 0, "the restored exact set must be admitted again");
    } finally {
        close();
    }
});
