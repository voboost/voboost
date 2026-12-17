import { strictEqual, throws } from "node:assert";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { test } from "node:test";
import { prepareSourcePins } from "./prepare-source-pins.ts";
import { PRODUCT } from "./product-source.ts";
import { parseReleaseDefinition } from "./release-identity.ts";

test("the current input has no self-reference; repinning cannot mutate either definition", () => {
  const current = join(PRODUCT, "release/version.toml");
  const history = join(PRODUCT, "release/1.0.0-beta1.toml");
  const input = readFileSync(current, "utf8"), historical = readFileSync(history, "utf8");
  strictEqual(parseReleaseDefinition(input, "authoring").schema, 2);
  strictEqual(parseReleaseDefinition(historical).schema, 1);
  throws(() => prepareSourcePins(dirname(PRODUCT), true), /forbidden/);
  strictEqual(readFileSync(current, "utf8"), input);
  strictEqual(readFileSync(history, "utf8"), historical);
  throws(() => parseReleaseDefinition(input + "\n[repositories]\n", "authoring"));
});
