// Shared path policy for release outputs. The durable output of a build run
// must live under the canonical <voboost-repo>/build/ tree, must not exist
// yet, and must not escape that tree through symlinks or dot segments. The
// same policy also guards overlaps between the output and the inputs it is
// built from (source repositories, the signing authority, SDK roots).
//
// The policy functions are pure checks over a filesystem snapshot; tests use
// temporary roots under the OS tmpdir for layout, but every symlink/ancestor
// branch is exercised against real symlinks under the product build root so a
// /tmp rejection can never mask the symlink-to-source branch. Production
// validation never relaxes these rules.
import { existsSync, lstatSync, realpathSync } from "node:fs";
import { basename, dirname, isAbsolute, join, resolve } from "node:path";

export function failPath(message: string): never {
  throw new Error(`release-paths: ${message}`);
}

import { productRoot } from "./product-source.ts";

export type PathPolicyOptions = {
  /** Allow roots under the OS temporary trees (tests only; never in production). */
  allowTemporaryTrees?: boolean;
};

// Canonicalize a requested path by resolving the nearest EXISTING ancestor
// and appending the remaining components. This catches symlinked parents at
// any depth, not just an already-existing immediate parent.
export function canonicalizeNearest(requested: string): string {
  let current = requested;
  const missing: string[] = [];
  while (!existsSync(current)) {
    missing.unshift(basename(current));
    const parent = dirname(current);
    if (parent === current) return requested; // hit the filesystem root
    current = parent;
  }
  const canonicalBase = realpathSync(current);
  return missing.length === 0 ? canonicalBase : join(canonicalBase, ...missing);
}

export function productBuildRoot(workspaceRoot: string): string {
  return join(productRoot(workspaceRoot), "build");
}

function cacheRoots(): string[] {
  return [process.env.CARGO_HOME, process.env.CARGO_TARGET_DIR, process.env.GRADLE_USER_HOME,
    process.env.RUSTUP_HOME, process.env.npm_config_cache, process.env.XDG_CACHE_HOME]
    .filter((value): value is string => !!value).map(value => resolve(value));
}

function temporaryRoots(): string[] {
  return ["/tmp", "/var/tmp", process.env.TMPDIR ?? "/tmp"];
}

// Pure policy: is the canonicalized requested output confined to the product
// build tree and free of overlaps with the given input roots?
export function checkOutputPolicy(
  workspaceRoot: string,
  requested: string,
  inputs: { sources?: string[]; authority?: string[]; toolchains?: string[] } = {},
  options: PathPolicyOptions = {},
): { canonical: string } {
  if (!isAbsolute(requested)) failPath("output must be an absolute path");
  if (requested.split("/").some(part => part === "." || part === ".."))
    failPath("output must not contain dot segments");
  if (existsSync(requested)) failPath(`output must not exist: ${requested}`);

  const artifactRoot = productBuildRoot(workspaceRoot);
  const canonical = canonicalizeNearest(requested);

  // The canonicalized path (existing ancestors resolved through realpaths)
  // must remain inside the canonical artifact root. A symlink anywhere in the
  // existing prefix pointing at a source repository, the authority, or a
  // temporary tree will violate this.
  const canonicalArtifactRoot = existsSync(artifactRoot) ? realpathSync(artifactRoot) : artifactRoot;
  if (canonicalArtifactRoot !== artifactRoot || !canonical.startsWith(`${canonicalArtifactRoot}/`))
    failPath(
      `output must stay under the product build root ${canonicalArtifactRoot} (canonical: ${canonical})`,
    );

  // Temporary trees are never durable homes for release outputs, even when a
  // symlink or TMPDIR alias would otherwise hide them.
  for (const root of temporaryRoots()) {
    const canonicalRoot = existsSync(root) ? realpathSync(root) : root;
    if (canonical === canonicalRoot || canonical.startsWith(`${canonicalRoot}/`)) {
      if (options.allowTemporaryTrees !== true)
        failPath(`output must remain outside temporary trees: ${canonicalRoot}`);
    }
  }

  if (canonical !== requested || symlinkedComponents(requested).length) failPath("linked or noncanonical output");
  // A build tree may contain a second checkout or a configured package cache.
  for (let dir = dirname(canonical); dir !== dirname(artifactRoot); dir = dirname(dir)) {
    if (lstatSync(join(dir, ".git"), { throwIfNoEntry: false }) ||
        [".git", "target", "node_modules", ".cache", ".gradle", ".cargo", ".rustup", "Caches"].includes(basename(dir)))
      failPath("output inside a checkout or cache");
  }
  // No lexical or canonical overlap with any build input: sources, signing
  // authority, toolchain roots.
  for (const [kind, roots] of Object.entries({ ...inputs, caches: cacheRoots() })) {
    for (const root of roots ?? []) {
      if (!isAbsolute(root)) failPath(`input root must be absolute: ${root}`);
      const canonicalRoot = canonicalizeNearest(root);
      if (canonical === canonicalRoot || canonical.startsWith(`${canonicalRoot}/`))
        failPath(`output must not overlap the ${kind} input root: ${canonicalRoot}`);
      if (canonicalRoot === canonical || canonicalRoot.startsWith(`${canonical}/`))
        failPath(`output must not contain the ${kind} input root: ${canonicalRoot}`);
    }
  }

  return { canonical };
}

// Collect every path component of `directory` that is a symlink; used to
// reject output paths whose parents are not plain directories.
export function symlinkedComponents(directory: string): string[] {
  const symlinks: string[] = [];
  let current = directory;
  for (;;) {
    if (lstatSync(current, { throwIfNoEntry: false })?.isSymbolicLink()) symlinks.push(current);
    const parent = dirname(current);
    if (parent === current) break;
    current = parent;
  }
  return symlinks;
}

// Unlike a closure bundle, the final local package and its work sibling must
// survive checkout cleanup. The shell's durable policy also checks enclosing Git
// trees and cache names. Check configured roots and dangling links separately.
export function checkLocalDestination(requested: string, inputs: string[]) {
  if (!isAbsolute(requested) || resolve(requested) !== requested || /[\r\n]/.test(requested) ||
      symlinkedComponents(requested).length || canonicalizeNearest(requested) !== requested || existsSync(requested))
    failPath("unsafe or existing local destination");
  for (const root of [...inputs, ...temporaryRoots(), ...cacheRoots()]) {
    if (!root) continue;
    const input = canonicalizeNearest(resolve(root));
    if (requested === input || requested.startsWith(input + "/") || input.startsWith(requested + "/"))
      failPath("local destination overlaps an input, cache or temporary tree");
  }
  if (requested.split("/").some(part => [".git", ".cargo", ".rustup", ".npm"].includes(part)))
    failPath("local destination in a Git or cache tree");
  return requested;
}
