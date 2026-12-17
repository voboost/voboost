import { spawnSync } from "node:child_process";

// libtest returns success for an empty filter. Require both the terminal
// summary and each requested case, not just an aggregate count or --list.
export function complete(stdout: string, ids: string[], multiTarget = false): boolean {
    const required = new Set(ids);
    if (!ids.length || required.size !== ids.length) return false;
    const summaries = [...stdout.matchAll(/^test result: (.*)$/gm)];
    const results = summaries.filter(([, line]) => !multiTarget || !line.startsWith("ok. 0 passed; 0 failed; 0 ignored; 0 measured;"));
    if (results.length !== 1 || !results[0][1].startsWith(`ok. ${ids.length} passed; 0 failed; 0 ignored; 0 measured;`)) return false;
    for (const [, id, status] of stdout.matchAll(/^test (\S+) \.\.\. (.*)$/gm)) {
        if (status !== "ok" || !required.delete(id)) return false;
    }
    return required.size === 0;
}

export function checkedTest(args: string[], ids: string[], multiTarget = false, cwd = process.cwd()) {
    if (!ids.length || new Set(ids).size !== ids.length || !ids.every(id => /^[\w:]+$/u.test(id))) {
        throw new Error("expected distinct exact test names");
    }
    const result = spawnSync("cargo", args, { cwd, encoding: "utf8", stdio: ["ignore", "pipe", "inherit"], maxBuffer: 16 * 1024 * 1024 });
    process.stdout.write(result.stdout ?? "");
    if (result.error || result.status !== 0) throw result.error ?? new Error(`cargo test exited ${result.signal ?? result.status}`);
    if (!complete(result.stdout, ids, multiTarget)) throw new Error(`expected exactly ${ids.length} passing cases: ${ids.join(", ")}`);
}

if (import.meta.main) {
    // Keep cargo's TESTNAME -- --exact and -- --exact NAME... forms. Only
    // callers without an explicit target may also have empty sibling binaries.
    const args = process.argv.slice(2);
    const split = args.indexOf("--");
    const harness = args.slice(split + 1);
    if (split < 0 || !harness.includes("--exact")) throw new Error("-- --exact required");
    const ids = harness.filter((arg, i) => !arg.startsWith("-") && !["--color", "--format", "--test-threads"].includes(harness[i - 1]));
    if (!ids.length && args[split - 1]?.includes("::")) ids.push(args[split - 1]);
    const explicit = args.slice(0, split).some(arg => ["--lib", "--bin", "--test"].includes(arg));
    checkedTest(args, ids, !explicit);
}
