import { join } from "node:path";
import { releaseEnvironment } from "../../src/inject/tools/lib.ts";
import { PRODUCT } from "./product-source.ts";
import { captureProcess, runProcess, COMPONENT_BUILD_TIMEOUT_MS, METADATA_TIMEOUT_MS } from "./process.ts";

const makeOverrides = ["MAKEFLAGS", "MFLAGS", "GNUMAKEFLAGS", "MAKEOVERRIDES", "MAKEFILES", "MAKE", "GNUMAKE"];

// The handoff is keyed to this process lifetime. Never read a caller's explicit
// capture in place of the new build, or select a receipt by timestamp.
export async function buildNativeCapture(inject: string, authority: string, registry: string, home: string) {
  const units = join(inject, "tools/release-units.ts");
  const clean = { cwd: inject, unset: [...makeOverrides, "VOBOOST_RELEASE_CAPTURE"], timeoutMs: METADATA_TIMEOUT_MS };
  const target = (await captureProcess(process.execPath, [units, "--target"], clean)).replace(/\n$/, "");
  const env = {
    AGENT_CATALOG_PUBLIC_KEY_PEM: join(authority, "agent-catalog.pem"),
    RELEASE_CATALOG_PUBLIC_KEY_PEM: join(authority, "product.pem"),
    NATIVE_EXECUTABLE_PUBLIC_KEY_PEM: join(authority, "native-executable.pem"),
    RESTORE_PUBLIC_KEY_PEM: join(authority, "restore.pem"),
    ANDROID_NDK_HOME: home, NDK_HOME: home, CARGO_TARGET_DIR: target,
    NATIVE_REGISTRY: registry, VOBOOST_NATIVE_REGISTRY: registry, PYTHONDONTWRITEBYTECODE: "1",
  };
  const output = await captureProcess("make", ["-C", inject, "build-android"], {
    ...clean, env, timeoutMs: COMPONENT_BUILD_TIMEOUT_MS,
  });
  const lines = output.split("\n").filter(line => line.startsWith("VOBOOST_RELEASE_CAPTURE="));
  const token = /^VOBOOST_RELEASE_CAPTURE=([0-9a-f]{128})$/.exec(lines[0])?.[1];
  if (lines.length !== 1 || !token) throw new Error("missing or ambiguous native capture output");
  const accepted = await captureProcess(process.execPath, [units, "--accepted"], { ...clean, env });
  if (accepted !== token + "\n") throw new Error("native capture differs from caller handoff");
  return async (directory: string, adapter: "ts" | "sh" = "ts") => {
    const options = { ...clean, unset: makeOverrides, env: { ...env, VOBOOST_RELEASE_CAPTURE: token } };
    const script = join(inject, `tools/prepare-beta1-unsigned.${adapter}`);
    await runProcess(adapter === "ts" ? process.execPath : "bash", [script, directory], options);
    await runProcess(process.execPath, [units, "--export", directory, token], options);
  };
}

if (import.meta.main) {
  const [, , authority, registry, directory] = process.argv;
  const publish = await buildNativeCapture(join(PRODUCT, "src/inject"), authority, registry, releaseEnvironment().home);
  await publish(directory, "sh");
}
