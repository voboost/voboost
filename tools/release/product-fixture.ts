import { execFileSync } from "node:child_process";
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import type { TestContext } from "node:test";
import { PRODUCT, components } from "./product-source.ts";

export function productFixture(t: TestContext) {
  const build = join(PRODUCT, "build");
  mkdirSync(build, { recursive: true });
  const dir = mkdtempSync(join(build, "source-test-"));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  const root = join(dir, "product");
  mkdirSync(root);
  const git = (...args: string[]) => execFileSync("git", ["-C", root, "-c", "user.name=Test", "-c", "user.email=test@example.invalid", "-c", "commit.gpgSign=false", ...args], { encoding: "utf8" }).trim();
  git("init", "-q");
  function commit(path: string, content: string) {
    mkdirSync(dirname(join(root, path)), { recursive: true });
    writeFileSync(join(root, path), content);
    git("add", ".");
    git("commit", "-qm", "fixture");
  }
  for (const name of [...components.map(n => `src/${n}`), "config"]) {
    mkdirSync(join(root, name), { recursive: true });
    writeFileSync(join(root, name, "input"), name);
  }
  commit("release/version.toml", readFileSync(join(PRODUCT, "release/version.toml"), "utf8"));
  return { root, git, commit, current: join(root, "release/version.toml"), inputs: join(dir, "inputs") };
}
