import { execFileSync } from "node:child_process";
import { realpathSync } from "node:fs";
import { existsSync, readdirSync, readFileSync, statSync, writeFileSync } from "node:fs";
import { basename, dirname, isAbsolute, join, relative, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { formatRussianMarkdown } from "./format-russian-docs.ts";

const defaultRoot = resolve(dirname(fileURLToPath(import.meta.url)), "..");

export type AgentsCheckoutProbe = (root: string) => { head: string; status: string };

const gitProbe: AgentsCheckoutProbe = (root) => {
    const product = resolve(root, "../..");
    const git = (...args: string[]) => execFileSync("git", ["--no-replace-objects", "-C", root, ...args], { encoding: "utf8" }).trim();
    if (git("rev-parse", "--show-toplevel") !== product || realpathSync(root) !== join(product, "src/agents") ||
        git("cat-file", "-t", "HEAD:src/agents") !== "tree") throw new Error("foreign agents root");
    return { head: git("rev-parse", "HEAD"), status: git("status", "--porcelain", "--ignore-submodules=none") };
};

export function validateReleaseAgentsCheckout(
    root: string,
    expectedCommit: string,
    probe: AgentsCheckoutProbe = gitProbe,
): string {
    if (!isAbsolute(root)) throw new Error("release VOBOOST_AGENTS_ROOT must be absolute");
    if (!/^[0-9a-f]{40}$/u.test(expectedCommit)) throw new Error("release product SHA must be a full lowercase commit");
    if (!existsSync(root) || !statSync(root).isDirectory()) throw new Error(`release agents checkout is absent: ${root}`);
    for (const required of ["src/main/java/ru/voboost/agents", "src/main/cpp/agents", "release-profile.json"]) {
        if (!existsSync(join(root, required))) throw new Error(`release agents checkout is incomplete: ${required}`);
    }
    const actual = probe(root);
    if (actual.head !== expectedCommit) throw new Error(`release agents checkout HEAD ${actual.head} differs from ${expectedCommit}`);
    if (actual.status !== "") throw new Error("release agents checkout must be clean");
    return root;
}

function selectedAgentsRoot(productRoot: string): string {
    const configured = process.env.VOBOOST_AGENTS_ROOT;
    const agents = resolve(productRoot, "src/agents");
    if (configured !== undefined && configured !== agents) throw new Error("foreign agents root");
    return process.env.VOBOOST_DOCS_RELEASE_MODE === "1"
        ? validateReleaseAgentsCheckout(agents, process.env.GITHUB_SHA ?? "") : agents;
}

type Locale = "ru" | "en";

type Metadata = {
    id: string;
    title: Record<Locale, string>;
    status: "stable" | "unstable" | "planned";
    target?: string | string[];
    applicability: Record<string, Array<string | number>>;
};
type ExecutorMetadata = Pick<Metadata, "id"> & { target: string | string[] };

type Entry = {
    path: string;
    agentsRoot: string;
    metadata: Metadata;
    qnx?: string[];
};

function files(directory: string): string[] {
    return readdirSync(directory, { withFileTypes: true }).flatMap((entry) => {
        const path = join(directory, entry.name);
        if (entry.isDirectory() && /\.(?:test|screenshots)$/u.test(entry.name)) return [];
        return entry.isDirectory() ? files(path) : entry.isFile() ? [path] : [];
    });
}

function compact(values: Array<string | number>): string {
    return values.join("/");
}

const plural = new Intl.PluralRules("ru");

function target(value: string | string[], locale: Locale): string {
    const values = Array.isArray(value) ? value : [value];
    if (values.length > 3) {
        const form = plural.select(values.length);
        const noun = form === "one" ? "процесс" : form === "few" ? "процесса" : "процессов";
        return `${values.length} ${locale === "ru" ? noun : "processes"}`;
    }
    return values.map((item) => `\`${item}\``).join(", ");
}

function applicability(value: Metadata["applicability"]): string {
    return [
        compact(value.chip),
        compact(value.vehicle),
        `A${compact(value.android)}`,
        compact(value.powertrain),
        compact(value.market),
    ].join("; ");
}

function relativeFromDeveloper(productRoot: string, path: string): string {
    return relative(join(productRoot, "docs-dev"), path).replaceAll("\\", "/");
}

function canonicalOwnerPath(agentsRoot: string, productRoot: string, sourcePath: string): string {
    const canonicalRoot = resolve(productRoot, "src/agents");
    return join(canonicalRoot, relative(agentsRoot, sourcePath));
}

function documentLink(metadataPath: string, productRoot: string, agentsRoot: string, locale: Locale): string {
    const path = metadataPath.replace(/\.json$/u, locale === "ru" ? ".ru.md" : ".md");
    const document = canonicalOwnerPath(agentsRoot, productRoot, path);
    const label = locale === "ru" ? "Документ" : "Document";
    return `[${label}](${relativeFromDeveloper(productRoot, document)})`;
}

// Verification belongs to an agent, not to a requirement title. A single
// section can describe several distinct observations (for example, a working
// Settings row and a separate vehicle readback). Never count or deduplicate them.
function agentRow(entry: Entry, productRoot: string, locale: Locale): string {
    const { path, agentsRoot, metadata, qnx } = entry;
    const ru = locale === "ru";
    const document = path.replace(/\.json$/u, ru ? ".ru.md" : ".md");
    const link = relativeFromDeveloper(productRoot, canonicalOwnerPath(agentsRoot, productRoot, document));
    const heading = ru ? "Что ещё проверить" : "What still needs verification";
    const text = readFileSync(document, "utf8").replace(/<!--[\s\S]*?-->/gu, "");
    const sections = text.split(/^## /mu).slice(1).filter(section => section.split(/\r?\n/u)[0].trim() === heading);
    if (sections.length !== 1 || !sections[0].slice(heading.length).trim()) {
        throw new Error(`Expected one nonempty '${heading}' section in ${document}`);
    }
    const anchor = heading.toLowerCase().replaceAll(" ", "-");
    const platforms = [];
    if (metadata.target) platforms.push(`Android: ${target(metadata.target, locale)}`);
    if (qnx) platforms.push(`QNX: ${target(qnx, locale)}`);
    const title = metadata.title[locale];
    const checks = ru ? "Что ещё проверить" : "What to verify";
    return `| \`${metadata.id}\` | \`${metadata.status}\` | ${platforms.join("; ")} | ${applicability(metadata.applicability)} | [${title}](${link}) · [${checks}](${link}#${anchor}) |`;
}

const rank = { stable: 0, unstable: 1, planned: 2 } as const;

function names(value: unknown, field: string): string[] {
    if (!Array.isArray(value) || !value.length || new Set(value).size !== value.length ||
        value.some(item => typeof item !== "string" || !item.trim())) {
        throw new Error(`Expected distinct nonempty names in ${field}`);
    }
    return value;
}

function entries(sourceFiles: string[], agentsRoot: string): Entry[] {
    const profile = JSON.parse(readFileSync(join(agentsRoot, "release-profile.json"), "utf8"));
    const stable = new Set(names(profile.stableAgents, "stableAgents"));
    const candidates = profile.developmentCandidates ?? [];
    if (!Array.isArray(candidates)) throw new Error("Invalid developmentCandidates in release profile");
    const expected = new Set(names([...stable, ...candidates], "release profile"));
    const native = new Map<string, string[]>();
    for (const path of sourceFiles.filter(path => basename(path) === "agent.json")) {
        const { id, platform, processes } = JSON.parse(readFileSync(path, "utf8"));
        if (platform !== "qnx" || native.has(id) || !expected.has(id)) {
            throw new Error(`Unexpected or duplicate native descriptor: ${path}`);
        }
        native.set(id, names(processes, path));
    }
    const result: Entry[] = [];
    for (const path of sourceFiles.filter(path => path.endsWith("Agent.json"))) {
        const metadata = JSON.parse(readFileSync(path, "utf8")) as Metadata;
        const { id, status, target } = metadata;
        if (!expected.delete(id) || !Object.hasOwn(rank, status) || stable.has(id) !== (status === "stable")) {
            throw new Error(`Agent ${id} (${status}) disagrees with release profile or is duplicated`);
        }
        const qnx = native.get(id);
        if (target !== undefined) names(typeof target === "string" ? [target] : target, path);
        else if (!qnx) throw new Error(`Missing processes for agent ${id}`);
        result.push({ path, agentsRoot, metadata, qnx });
    }
    if (expected.size) throw new Error(`Missing agent metadata: ${[...expected].join(", ")}`);
    return result.sort((left, right) => rank[left.metadata.status] - rank[right.metadata.status]
        || left.metadata.id.localeCompare(right.metadata.id));
}

function executorSection(sourceFiles: string[], productRoot: string, agentsRoot: string, locale: Locale): string {
    const executors = sourceFiles
        .filter((path) => path.endsWith("Executor.json"))
        .map((path) => ({ path, metadata: JSON.parse(readFileSync(path, "utf8")) as ExecutorMetadata }))
        .sort((left, right) => left.metadata.id.localeCompare(right.metadata.id));
    if (executors.length === 0) return "";

    const heading = locale === "ru" ? "## Внутренние исполнители" : "## Internal executors";
    const intro = locale === "ru"
        ? "Исполнители выполняют работу агентов в штатных процессах. Их подключением управляет среда выполнения."
        : "Executors do work on behalf of agents in stock processes. The runtime manages their activation.";
    const table = locale === "ru" ? "| Исполнитель | Процессы | Документ |" : "| Executor | Processes | Document |";
    const rows = executors.map(({ path, metadata }) => `| \`${metadata.id}\` | ${target(metadata.target, locale)} | ${documentLink(path, productRoot, agentsRoot, locale)} |`);
    return `\n\n${heading}\n\n${intro}\n\n${table}\n| --- | --- | --- |\n${rows.join("\n")}`;
}

// Android agents live under src/main/java; QNX-only agents keep their metadata and
// native descriptor under src/main/cpp/agents. Both are indexed from the same tree.
function agentSourceFiles(agentsRoot: string): string[] {
    return ["src/main/java", "src/main/cpp/agents"].flatMap((root) => files(join(agentsRoot, root)));
}

function generate(productRoot: string, agentsRoot: string, locale: Locale): string {
    const sourceFiles = agentSourceFiles(agentsRoot);
    const all = entries(sourceFiles, agentsRoot);
    const counts = Object.fromEntries(
        ["stable", "unstable", "planned"].map((status) => [
            status,
            all.filter((entry) => entry.metadata.status === status).length,
        ]),
    );
    const rows = all.map(entry => agentRow(entry, productRoot, locale));
    const executors = executorSection(sourceFiles, productRoot, agentsRoot, locale);

    if (locale === "en") {
        return `# Agent status

**English** | [Русский](agents-status.ru.md)

The release profile and agent metadata in \`src/agents\` must agree. Android targets and QNX processes come from separate descriptors.

Composition: **${counts.stable} stable**, **${counts.unstable} unstable**, **${counts.planned} planned**.

Applicability notation: chip (\`8155\` or \`nxp\`); vehicle (\`free\` or \`dreamer\`); Android version; powertrain (\`ev\` or \`hybrid\`); market (\`china\` or \`global\`).

The agent guide explains why the change is needed and how it works. Follow “What to verify” for the remaining observations on the target. A stable status means release inclusion, not proof of behavior in a vehicle.

| Agent | Status | Processes | Applicability | Guide and checks |
| --- | --- | --- | --- | --- |
${rows.join("\n")}${executors}

## Changing a status

Update the metadata and \`release-profile.json\` together. Before promotion to stable, verify stop and removal behavior, stubs, tests, paired guides and target behavior. Regenerate both pages with \`node tools/generate-agent-status.ts\` and run the full agent checks.
`;
    }

    return formatRussianMarkdown(`# Статус агентов

[English](agents-status.md) | **Русский**

Профиль выпуска и метаданные агентов в \`src/agents\` должны совпадать. Целевые процессы Android и QNX указаны в отдельных описаниях.

Состав: **${counts.stable} stable**, **${counts.unstable} unstable**, **${counts.planned} planned**.

Обозначения применимости: chip — процессор \`8155\` или \`nxp\`; vehicle — \`free\` или \`dreamer\`; версия Android; powertrain — \`ev\` или \`hybrid\`; market — \`china\` или \`global\`.

В руководстве агента описано, для чего и как он работает. Ссылка «Что ещё проверить» ведёт к наблюдениям, которые нужны в целевой среде. Статус stable означает включение в выпуск, но не подтверждает поведение в автомобиле.

| Агент | Статус | Процессы | Применимость | Руководство и проверки |
| --- | --- | --- | --- | --- |
${rows.join("\n")}${executors}

## Как изменить статус

Обновите метаданные вместе с \`release-profile.json\`. Перед переводом в stable проверьте остановку и удаление, заглушки, тесты, обе языковые версии руководства и поведение в целевой среде. Обновите обе страницы командой \`node tools/generate-agent-status.ts\` и выполните полные проверки агентов.
`);
}

export function generateAgentStatus(
    productRoot = defaultRoot,
    agentsRoot = selectedAgentsRoot(productRoot),
): string {
    return generate(productRoot, agentsRoot, "ru");
}

export function generateEnglishAgentStatus(
    productRoot = defaultRoot,
    agentsRoot = selectedAgentsRoot(productRoot),
): string {
    return generate(productRoot, agentsRoot, "en");
}

export function checkAgentStatus(
    productRoot = defaultRoot,
    agentsRoot = selectedAgentsRoot(productRoot),
): boolean {
    const russian = join(productRoot, "docs-dev/agents-status.ru.md");
    const english = join(productRoot, "docs-dev/agents-status.md");
    return readFileSync(russian, "utf8") === generateAgentStatus(productRoot, agentsRoot)
        && readFileSync(english, "utf8") === generateEnglishAgentStatus(productRoot, agentsRoot);
}

if (process.argv[1] !== undefined && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
    const russian = join(defaultRoot, "docs-dev/agents-status.ru.md");
    const english = join(defaultRoot, "docs-dev/agents-status.md");
    const release = process.argv.includes("--release");
    const rootIndex = process.argv.indexOf("--agents-root");
    const commitIndex = process.argv.indexOf("--agents-commit");
    if (release && !process.argv.includes("--check")) throw new Error("release mode is check-only and cannot author documentation evidence");
    let agentsRoot: string;
    if (release) {
        if (rootIndex < 0 || commitIndex < 0 || process.argv[rootIndex + 1] === undefined || process.argv[commitIndex + 1] === undefined) {
            throw new Error("release mode requires --agents-root and --agents-commit");
        }
        agentsRoot = validateReleaseAgentsCheckout(process.argv[rootIndex + 1], process.argv[commitIndex + 1]);
    } else {
        agentsRoot = selectedAgentsRoot(defaultRoot);
    }
    if (process.argv.includes("--check")) {
        if (!checkAgentStatus(defaultRoot, agentsRoot)) {
            console.error(`${russian} or ${english} is stale; run node tools/generate-agent-status.ts`);
            process.exitCode = 1;
        }
    } else {
        const ru = generateAgentStatus(defaultRoot, agentsRoot);
        const en = generateEnglishAgentStatus(defaultRoot, agentsRoot);
        writeFileSync(russian, ru);
        writeFileSync(english, en);
    }
}
