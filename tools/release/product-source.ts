import { execFileSync } from "node:child_process";
import { createHash } from "node:crypto";
import { realpathSync } from "node:fs";
import { dirname, join, resolve } from "node:path";

export const PRODUCT = resolve(import.meta.dirname, "../..");
export const components = ["app", "agents", "inject", "installer"] as const;
export type Component = typeof components[number];
export type ProductSource = {
  commit: string;
  tree: string;
  authoringSha256: string;
  inventoryVersion: 1;
  components: Record<Component, { path: string; tree: string }>;
  keys: Record<Component | "product", string>;
};

export function productRoot(workspace: string): string {
  if (realpathSync(workspace) !== dirname(PRODUCT)) throw new Error("workspaceRoot must own the running product");
  return PRODUCT;
}

export function git(root: string, ...args: string[]): string {
  return execFileSync("git", ["--no-replace-objects", "-C", root, ...args], {
    encoding: "utf8", maxBuffer: 64 * 1024 * 1024, timeout: 60000,
    env: { ...process.env, GIT_OPTIONAL_LOCKS: "0", GIT_NO_LAZY_FETCH: "1" },
  });
}

export function productHead(root: string, clean = false): string {
  for (const name of ["GIT_DIR", "GIT_WORK_TREE", "GIT_COMMON_DIR", "GIT_INDEX_FILE", "GIT_OBJECT_DIRECTORY", "GIT_ALTERNATE_OBJECT_DIRECTORIES"]) {
    if (process.env[name]) throw new Error("unexpected Git override: " + name);
  }
  for (const directory of [root, ...components.map(name => join(root, "src", name)), join(root, "config")]) {
    if (realpathSync(directory) !== directory || resolve(git(directory, "rev-parse", "--show-toplevel").trim()) !== root)
      throw new Error(`foreign product path or Git owner: ${directory}`);
  }
  const head = git(root, "rev-parse", "--verify", "HEAD^{commit}").trim();
  if (clean && git(root, "status", "--porcelain=v1", "--untracked-files=all", "--ignore-submodules=none") !== "")
    throw new Error("dirty product checkout");
  return head;
}

// Inventory v1. Use Git's byte order and NUL framing, including modes and
// gitlinks. Expand cross-producer edges; never salt a key with HEAD or a root
// tree. Notices and packaged Markdown are inputs, unlike developer guides.
const common = /^(?:tools\/release\/(?!.*\.test\.ts$|product-fixture\.ts$)|release\/(?:build-local-beta1\.sh|beta1-build-public-roots\.json)|tools\/package(?:-lock)?\.json$|\.github\/workflows\/beta1-build\.yml$)/;
const cargo = /^src\/inject\/(?:Cargo\.(?:toml|lock)$|common\/(?:contracts|qconn)\/|contract\/|shared\/)/;
const rules: Record<keyof ProductSource["keys"], (path: string) => boolean> = {
  app: p => /^(?:src\/app\/|config\/config-)/.test(p),
  agents: p => /^(?:src\/agents\/|src\/inject\/(?:contract\/|cluster\/|common\/|implant\/|shared\/)|config\/config-)/.test(p),
  inject: p => /^(?:src\/inject\/|\.gitmodules$|src\/agents\/|config\/config-)/.test(p),
  installer: p => cargo.test(p) || /^(?:src\/installer\/|tests\/emulator\/driver\/adb\/|config\/config-|release\/prepare-package-inputs\.sh$)/.test(p),
  product: p => cargo.test(p) || /^(?:release\/|tools\/beta1-evidence\.ts$|tests\/build\.gradle\.kts$)/.test(p),
};

export function productSource(root: string, commit: string, authoringSha256: string, release: string, versionCode: number): ProductSource {
  const oid = (expression: string) => git(root, "rev-parse", "--verify", expression).trim();
  const trees = {} as ProductSource["components"];
  for (const name of components) {
    const path = `src/${name}`;
    if (git(root, "cat-file", "-t", `${commit}:${path}`).trim() !== "tree") throw new Error(`missing component tree: ${path}`);
    trees[name] = { path, tree: oid(`${commit}:${path}`) };
  }
  const entries = git(root, "ls-tree", "-rz", commit).split("\0").filter(Boolean).map(entry => {
    const match = /^(100644|100755|120000|160000) (blob|commit) ([a-f0-9]{40})\t(.+)$/u.exec(entry);
    if (!match || entry.includes("\ufffd")) throw new Error("unsupported Git inventory entry");
    return { path: match[4], entry };
  });
  const keys = {} as ProductSource["keys"];
  for (const producer of Object.keys(rules) as Array<keyof typeof rules>) {
    const hash = createHash("sha256");
    hash.update(`v1\0${producer}\0machine\0release\0`);
    if (producer === "installer" || producer === "product") hash.update(`${release}\0`);
    if (producer === "app") hash.update(`${versionCode}\0`);
    for (const { path, entry } of entries) {
      if (/(^|\/)(?:README(?:\.ru)?\.md$|AGENTS\.md$|docs\/)/.test(path)) continue;
      if (common.test(path) || rules[producer](path)) hash.update(entry + "\0");
    }
    keys[producer] = hash.digest("hex");
  }
  return { commit, tree: oid(`${commit}^{tree}`), authoringSha256, inventoryVersion: 1, components: trees, keys };
}
