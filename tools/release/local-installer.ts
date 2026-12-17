import { lstatSync, readFileSync, realpathSync } from "node:fs";
import { join } from "node:path";
import { isDeepStrictEqual } from "node:util";
import { createHash } from "node:crypto";
import { NDK_REVISION } from "../../src/inject/tools/lib.ts";
import { buildLocalInstaller, androidCertificate, snapshotWorkspaceSources, type BuildClosureConfig, type RepositorySnapshot } from "./build-closure.ts";
import { COMPLETE_MARKER, isPublishedBundle } from "./closure-steps.ts";
import { verifyResolved } from "./release-identity.ts";
import { verifyMachineReceipt } from "./machine-receipt.ts";

export async function verifyLocalReceipt(config: BuildClosureConfig, definition: string) {
  const { authorityDir, workspaceRoot } = config;
  if (!lstatSync(join(authorityDir, "app.jks")).isFile()) throw new Error("unsafe local keystore");
  const certificate = await androidCertificate(authorityDir);
  const current = await snapshotWorkspaceSources(workspaceRoot, verifyResolved(definition), "local-working-tree");
  checkLocalBundleAgainst(config, definition, current, certificate);
}

// These observations come from the caller's directory and Git checkout, never
// from fields or paths supplied by the bundle being checked.
export function checkLocalBundleAgainst(config: BuildClosureConfig, definition: string,
    current: RepositorySnapshot[], certificate: string) {
  const { output, authorityDir } = config;
  if (config.sourceMode !== "local-working-tree" || config.profile !== "machine" || config.agentSet !== "release")
    throw new Error("not a local release-set machine build");
  if (!isPublishedBundle(output)) throw new Error("incomplete local bundle");
  for (const name of [COMPLETE_MARKER, "receipt.json", "closure-inventory.json"]) {
    const path = join(output, name);
    if (realpathSync(path) !== path || !lstatSync(path).isFile()) throw new Error("linked local bundle input");
  }
  const timestamp = readFileSync(join(output, COMPLETE_MARKER), "utf8");
  if (new Date(timestamp.trim()).toISOString() + "\n" !== timestamp) throw new Error("invalid bundle marker");
  const sha = (file: string) => createHash("sha256").update(readFileSync(file)).digest("hex");
  const keys = Object.fromEntries(["agent-catalog", "product", "native-executable", "restore"].map(role => {
    const file = join(authorityDir, role + ".pub");
    if (!lstatSync(file).isFile() || lstatSync(file).size !== 32) throw new Error("unsafe local public root");
    return [role, sha(file)];
  }));
  const { receipt } = verifyMachineReceipt(join(output, "receipt.json"), definition, join(output, "closure"),
    "local-working-tree", keys, certificate);
  if (!isDeepStrictEqual(current, receipt.sources) || !isDeepStrictEqual(config, receipt.requestedConfig) ||
      receipt.toolchain.androidNdkHome !== config.androidNdkHome || receipt.toolchain.androidNdkRevision !== NDK_REVISION ||
      sha(join(output, "closure-inventory.json")) !== receipt.closureInventorySha256)
    throw new Error("local build inputs or inventory changed");
}

if (import.meta.main) {
  buildLocalInstaller(process.argv[2], process.argv[3], process.argv[4]).catch((error: Error) => {
    console.error(error.message);
    process.exitCode = 1;
  });
}
