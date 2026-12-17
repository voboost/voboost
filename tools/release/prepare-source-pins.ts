// Read-only compatibility entrypoint. There is nothing to pin in the authoring TOML.
import { resolve } from "node:path";
import { pathToFileURL } from "node:url";
import { productHead, productRoot } from "./product-source.ts";
import { deriveIdentity } from "./release-identity.ts";

export function prepareSourcePins(workspace: string, write: boolean) {
  if (write) throw new Error("--write is forbidden: the product cannot pin its own commit");
  const product = productRoot(workspace);
  const commit = productHead(product, true);
  const { definition, source, sha256 } = deriveIdentity(product);
  if (commit !== source.commit) throw new Error("product changed during resolution");
  return { release: definition.release, source, sha256 };
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  const [workspace, flag, extra] = process.argv.slice(2);
  if (!workspace || (flag !== undefined && flag !== "--write") || extra !== undefined)
    throw new Error("Usage: node tools/release/prepare-source-pins.ts WORKSPACE");
  console.log(JSON.stringify(prepareSourcePins(workspace, flag === "--write")));
}
