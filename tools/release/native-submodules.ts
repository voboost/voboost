// Admit one level at a time. No checkout action or Git recursion may follow an
// unreviewed URL. Shared by the product CI and `make init` in src/inject.
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { existsSync, lstatSync, readdirSync, realpathSync } from "node:fs";
import { join, resolve } from "node:path";
import { PRODUCT } from "./product-source.ts";

const native = "src/inject/third_party/";
const dex = "lsplant/src/main/jni/external/dex_builder";
const tests = "test/src/main/jni/external/";
export type Link = { path: string; url: string; oid: string; name?: string; branch?: string; skip?: boolean; children?: Link[] };
export const reviewedNativeLinks: Link[] = [
    { path: native + "dobby", url: "https://github.com/jmpews/Dobby.git", oid: "5dfc8546954ce3b3198132ab13fddb89ee92cdd7" },
    { path: native + "libsepol", url: "https://android.googlesource.com/platform/external/libsepol", oid: "c4882b81f186bc131f79ad0b28808bbeef6fc678" },
    { path: native + "lsplant", url: "https://github.com/LSPosed/LSPlant.git", oid: "a96c7978a9fe578e0e265cc8e45cb117fa8250a3", children: [
        { path: "docs/doxygen-awesome-css", url: "https://github.com/jothepro/doxygen-awesome-css.git", oid: "df88fe4fdd97714fadfd3ef17de0b4401f804052" },
        { path: dex, name: "dex_builder", branch: "master", url: "https://github.com/LSPosed/DexBuilder.git", oid: "ac7fb2230954ee311808bad469b0db501f31bfb8", children: [
            { path: "external/parallel_hashmap", url: "https://github.com/greg7mdp/parallel-hashmap.git", oid: "0cd57d29a959256ed66b2afdd1009928fc625d09" },
        ] },
        { path: tests + "lsparself", url: "git@github.com:LSPosed/lsparself.git", oid: "4e2bdaadfa3818d2ffe226731e0690bd42614e0e", skip: true },
        { path: tests + "lsprism", url: "git@github.com:LSPosed/lsprism.git", oid: "c52e5087a434cdf0274e93ea35371872480d26ab", skip: true },
    ] },
];

function git(cwd: string, ...args: string[]): string {
    return execFileSync("git", ["--no-replace-objects", "-c", `submodule.${tests}lsparself.update=none`,
        "-c", `submodule.${tests}lsprism.update=none`, ...args], {
        cwd, encoding: "utf8", maxBuffer: 16 * 1024 * 1024,
        env: { ...process.env, GIT_ALLOW_PROTOCOL: "https", GIT_TERMINAL_PROMPT: "0", GIT_NO_LAZY_FETCH: "1" },
    });
}

function inspect(root: string, links: Link[], init: boolean): void {
    assert.equal(realpathSync(root), root);
    assert.equal(git(root, "rev-parse", "--show-toplevel").trim(), root);
    const tree = git(root, "ls-tree", "-rz", "HEAD").split("\0");
    assert.deepEqual(tree.filter(row => row.startsWith("160000 ")).sort(),
        links.map(({ path, oid }) => `160000 commit ${oid}\t${path}`).sort());
    const registries = tree.filter(row => /[\t/]\.gitmodules$/u.test(row));
    assert.equal(registries.length, links.length ? 1 : 0);
    const index = git(root, "ls-files", "--stage", "-z").split("\0");
    assert.deepEqual(index.filter(row => row.startsWith("160000 ")).sort(),
        links.map(({ path, oid }) => `160000 ${oid} 0\t${path}`).sort());
    if (links.length) {
        assert.match(registries[0], /^100644 blob [a-f0-9]{40}\t\.gitmodules$/u);
        assert.ok(lstatSync(join(root, ".gitmodules")).isFile());
        git(root, "diff", "--exit-code", "HEAD", "--", ".gitmodules");
        git(root, "diff", "--exit-code", "--cached", "HEAD", "--", ".gitmodules");
        const expected = links.flatMap(({ path, name = path, url, branch }) => {
            const key = `submodule.${name}`;
            return [`${key}.path=${path}`, `${key}.url=${url}`, ...(branch ? [`${key}.branch=${branch}`] : [])];
        });
        assert.deepEqual(git(root, "config", "--no-includes", "--blob", "HEAD:.gitmodules", "--list").trimEnd().split("\n").sort(), expected.sort());
    }
    // Check configured overrides as well as the committed registry before the
    // first fetch. Never reuse a detached module store with its own remotes.
    if (!links.length) return;
    const keys = new Set(git(root, "config", "--name-only", "--list", "-z").split("\0"));
    for (const { path, name = path, url } of links) {
        const key = `submodule.${name}.url`;
        if (keys.has(key) && git(root, "config", "-z", "--get-all", key) !== `${url}\0`)
            throw new Error(`unreviewed submodule URL override: ${path}`);
        if (git(root, "ls-remote", "--get-url", url).trim() !== url)
            throw new Error(`unreviewed URL rewrite: ${path}`);
    }
    const linked = git(root, "rev-parse", "--absolute-git-dir").trim() !==
        git(root, "rev-parse", "--path-format=absolute", "--git-common-dir").trim();
    for (const { path, name = path, url, oid, skip, children = [] } of links) {
        const dir = join(root, path);
        if (lstatSync(dir, { throwIfNoEntry: false })) assert.equal(realpathSync(dir), dir);
        if (skip) {
            if (existsSync(dir)) assert.deepEqual(readdirSync(dir), []);
            continue;
        }
        if (init && !existsSync(join(dir, ".git"))) {
            if (existsSync(dir)) assert.deepEqual(readdirSync(dir), []);
            const store = git(root, "rev-parse", "--path-format=absolute", "--git-path", `modules/${name}`).trim();
            assert.ok(!existsSync(store), `detached submodule store: ${path}`);
            // Linked worktrees share the parent's Git config. Keep registration
            // process-local there, but persist normal clone registrations.
            const options = linked ? ["-c", `submodule.${name}.url=${url}`, "-c", `submodule.${name}.active=true`] : [];
            git(root, ...options, "submodule", "update", "--checkout", ...(linked ? [] : ["--init"]), "--", path);
        } else if (init && !linked) {
            git(root, "submodule", "init", "--", path);
        }
        if (git(dir, "config", "-z", "--get-all", "remote.origin.url") !== `${url}\0` ||
            git(dir, "remote", "get-url", "origin").trim() !== url)
            throw new Error(`unreviewed checkout origin: ${path}`);
        assert.equal(git(dir, "rev-parse", "HEAD").trim(), oid);
        assert.equal(git(dir, "status", "--porcelain", "--untracked-files=all", "--ignore-submodules=none"), "");
        inspect(dir, children, init);
    }
}

export function checkNativeSources(init = false): void {
    inspect(PRODUCT, reviewedNativeLinks, init);
}
if (process.argv[1] && resolve(process.argv[1]) === import.meta.filename) {
    assert.ok(process.argv.length === 2 || (process.argv.length === 3 && process.argv[2] === "--init"));
    checkNativeSources(process.argv[2] === "--init");
}
