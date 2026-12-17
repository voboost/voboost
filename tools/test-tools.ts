import { globSync, realpathSync } from "node:fs";
import { run } from "node:test";
import { spec } from "node:test/reporters";

// Keep Node's isolated file execution and reporter. An explicitly filtered
// check must prove one distinct, completed test per requested expression.
const paths: string[] = [], patterns: RegExp[] = [];
const args = process.argv.slice(2);
for (let i = 0; i < args.length; ++i) {
    const arg = args[i];
    if (arg === "--test-name-pattern" || arg.startsWith("--test-name-pattern=")) {
        const source = arg.includes("=") ? arg.slice(arg.indexOf("=") + 1) : args[++i];
        if (!source) throw new Error("empty test name pattern");
        patterns.push(new RegExp(source));
    } else if (arg.startsWith("-")) throw new Error(`unknown test option ${arg}`);
    else {
        // Match node --test discovery: dependencies are never project tests.
        const matches = globSync(arg, { exclude: ["**/node_modules/**"] });
        if (!matches.length) throw new Error(`no test files for ${arg}`);
        paths.push(...matches.map(file => realpathSync(file)));
    }
}
if (!paths.length) throw new Error("no test files requested");
const stream = run({ files: paths.sort(), testNamePatterns: patterns.length ? patterns : undefined });
const results: { name: string; file: string; passed: boolean }[] = [];
const counts = new Map<string, number>();
stream.on("test:fail", () => { process.exitCode = 1; });
stream.on("test:pass", data => {
    if (data.details.type === "test") results.push({ name: data.name, file: data.file, passed: !data.skip && !data.todo });
});
stream.on("test:summary", data => {
    if (!data.success) process.exitCode = 1;
    if (data.file) counts.set(data.file, data.counts.tests);
});
stream.on("end", () => {
    // With no matches Node emits a successful pseudo-test for the file itself.
    const cases = results.filter(row => counts.get(row.file));
    const selected = patterns.map(pattern => cases.filter(row => pattern.test(row.name)));
    if (!cases.some(row => row.passed) || selected.some(rows => rows.length !== 1 || !rows[0].passed) ||
        (patterns.length && (cases.length !== patterns.length || new Set(selected.flat()).size !== cases.length))) {
        console.error("Node test selection differs:", patterns.map((pattern, i) => [pattern.source, selected[i]]));
        process.exitCode = 1;
    }
});
stream.pipe(new spec()).pipe(process.stdout);
