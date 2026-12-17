import assert from "node:assert/strict";
import { mkdirSync, mkdtempSync, rmSync, symlinkSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join, resolve } from "node:path";
import test from "node:test";
import {
    checkAgentStatus,
    generateAgentStatus,
    generateEnglishAgentStatus,
    validateReleaseAgentsCheckout,
} from "../generate-agent-status.ts";

test("release docs refuse an absent, foreign, dirty, relative or truncated agent checkout before use", () => {
    const base = mkdtempSync(join(tmpdir(), "voboost-docs-agents-"));
    const root = join(base, "agents");
    const expected = "a".repeat(40);
    try {
        assert.throws(() => validateReleaseAgentsCheckout(root, expected, () => ({ head: expected, status: "" })), /absent/u);
        mkdirSync(join(root, "src/main/java/ru/voboost/agents"), { recursive: true });
        mkdirSync(join(root, "src/main/cpp/agents"), { recursive: true });
        assert.throws(() => validateReleaseAgentsCheckout(root, expected), /release-profile/u);
        writeFileSync(join(root, "release-profile.json"), "{}");
        assert.equal(validateReleaseAgentsCheckout(root, expected, () => ({ head: expected, status: "" })), root);
        assert.throws(() => validateReleaseAgentsCheckout(root, expected, () => ({ head: "b".repeat(40), status: "" })), /differs/u);
        assert.throws(() => validateReleaseAgentsCheckout(root, expected, () => ({ head: expected, status: "?? changed" })), /clean/u);
        assert.throws(() => validateReleaseAgentsCheckout("relative", expected, () => ({ head: expected, status: "" })), /absolute/u);
        assert.throws(() => validateReleaseAgentsCheckout(root, "short", () => ({ head: expected, status: "" })), /full lowercase commit/u);
    } finally {
        rmSync(base, { recursive: true, force: true });
    }
});

test("agent links preserve separate observations, platform targets and the two localizations", () => {
    const base = mkdtempSync(join(tmpdir(), "voboost-agent-status-"));
    const root = join(base, "src/agents");
    const java = join(root, "src/main/java");
    const cpp = join(root, "src/main/cpp/agents");
    const profile = (stableAgents: string[], developmentCandidates: string[] = []) =>
        writeFileSync(join(root, "release-profile.json"), JSON.stringify({ stableAgents, developmentCandidates }));
    try {
        for (const dir of [java, cpp, join(base, "docs-dev")]) mkdirSync(dir, { recursive: true });
        profile(["one", "two"]);
        for (const id of ["one", "two"]) {
            writeFileSync(join(java, `${id}Agent.json`), JSON.stringify({
                id, status: "stable", title: { ru: "Тема", en: "Theme" },
                target: Array.from({ length: id === "one" ? 4 : 21 }, (_, i) => `app.${i}`),
                applicability: { chip: [8155], vehicle: ["free"], android: [9], powertrain: ["ev"], market: ["china"] },
            }));
            writeFileSync(join(java, `${id}Agent.md`), "## What still needs verification\n\nFirst frame.\n\nRollback.\n");
            writeFileSync(join(java, `${id}Agent.ru.md`), "## Что ещё проверить\n\nПервый кадр.\n\nОткат.\n");
        }
        const descriptor = join(cpp, "agent.json");
        writeFileSync(descriptor, JSON.stringify({ id: "one", platform: "qnx", processes: ["gauge", "light"] }));
        const ru = generateAgentStatus(base, root);
        const en = generateEnglishAgentStatus(base, root);
        assert.match(ru, /4 процесса; QNX: `gauge`, `light`/u);
        assert.match(ru, /21 процесс /u);
        for (const id of ["one", "two"]) {
            assert.ok(en.includes(`${id}Agent.md#what-still-needs-verification`));
            assert.ok(ru.includes(`${id}Agent.ru.md#что-ещё-проверить`));
        }
        writeFileSync(join(base, "docs-dev/agents-status.ru.md"), ru);
        writeFileSync(join(base, "docs-dev/agents-status.md"), en);
        assert.equal(checkAgentStatus(base, root), true);
        writeFileSync(join(base, "docs-dev/agents-status.md"), ru);
        assert.equal(checkAgentStatus(base, root), false);
        profile(["one"], ["two"]);
        assert.throws(() => generateAgentStatus(base, root), /release profile/u);
        profile(["one", "two"], ["one"]);
        assert.throws(() => generateAgentStatus(base, root), /distinct/u);
        profile(["one", "two", "three"]);
        assert.throws(() => generateAgentStatus(base, root), /Missing agent metadata/u);
        profile(["one", "two"]);
        for (const body of ["<!-- TODO -->", "\n## What still needs verification\nAgain", "\n## Other\nText"]) {
            writeFileSync(join(java, "oneAgent.md"), `## What still needs verification\n${body}`);
            assert.throws(() => generateEnglishAgentStatus(base, root), /one nonempty/u);
        }
        writeFileSync(descriptor, JSON.stringify({ id: "orphan", platform: "qnx", processes: ["light"] }));
        assert.throws(() => generateAgentStatus(base, root), /native descriptor/u);
    } finally {
        rmSync(base, { recursive: true, force: true });
    }
});

test("agent status includes QNX-only and mixed Android/QNX targets", () => {
    const guide = generateEnglishAgentStatus(resolve("."), resolve("src/agents"));
    assert.match(guide, /^\| `cluster-theme-minimalist` [^|]*\| [^|]+\| QNX: `point` \|/mu);
    for (const [id, targets] of [
        ["font-cyrillic", "`gauge`"],
        ["i18n-ru", "`gauge`, `point`, `light`"],
        ["vehicle-drive-pedestrian-warning", "`light`"],
    ]) {
        const row = guide.split("\n").find(line => line.startsWith(`| \`${id}\` |`));
        assert.ok(row?.includes("Android: ") && row.includes(`; QNX: ${targets} |`), id);
    }
});

test("agent status output is independent of the absolute checkout path", () => {
    const base = mkdtempSync(join(tmpdir(), "voboost-docs-path-"));
    const productRoot = resolve(".");
    const canonicalAgentsRoot = resolve("src/agents");
    const noncanonicalAgentsRoot = join(base, ".ci-agents-metadata");
    try {
        symlinkSync(canonicalAgentsRoot, noncanonicalAgentsRoot, "dir");
        assert.equal(
            generateAgentStatus(productRoot, noncanonicalAgentsRoot),
            generateAgentStatus(productRoot, canonicalAgentsRoot),
        );
        assert.equal(
            generateEnglishAgentStatus(productRoot, noncanonicalAgentsRoot),
            generateEnglishAgentStatus(productRoot, canonicalAgentsRoot),
        );
    } finally {
        rmSync(base, { recursive: true, force: true });
    }
});
