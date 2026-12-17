// External test data only. Never a release input or a fallback for src/*.
import { execFileSync } from "node:child_process";
import { componentCommit, componentOrigin as origin, componentTree } from "./component-pin.ts";
import { realpathSync } from "node:fs";
import { resolve } from "node:path";

export const componentsRoot = resolve(process.env.VOBOOST_DOCS_COMPONENTS_ROOT ?? resolve(import.meta.dirname, "../../voboost-components"));
const root = componentsRoot;
const git = (...args: string[]) => execFileSync("git", ["--no-replace-objects", "-C", root, ...args], { encoding: "utf8", env: { ...process.env, GIT_OPTIONAL_LOCKS: "0" } }).trim();
export function checkComponents() {
    try {
        if (realpathSync(root) !== root || git("rev-parse", "--show-toplevel") !== root ||
            ![origin, origin.slice(0, -4), "git@github.com:voboost/voboost-components.git"].includes(git("config", "--get-all", "remote.origin.url")) ||
            git("rev-parse", "HEAD") !== componentCommit ||
            git("rev-parse", "HEAD^{tree}") !== componentTree ||
            git("status", "--porcelain", "--untracked-files=all", "--ignore-submodules=none") !== "")
            throw new Error("wrong owner, URL, revision or dirty checkout");
    } catch (cause) {
        throw new Error(`BLOCKED: verified ${origin} required at ${root}`, { cause });
    }
}
if (process.argv[1] && resolve(process.argv[1]) === import.meta.filename) checkComponents();
