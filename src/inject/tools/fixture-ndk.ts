import { mkdirSync, symlinkSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { ndkBin, type Host } from "./lib.ts";

export function fixtureNdk(home: string, host: Host) {
    const bin = ndkBin(home, host);
    const make = join(home, "prebuilt", dirname(bin).split("/").at(-1)!, "bin/make");
    mkdirSync(dirname(make), { recursive: true });
    mkdirSync(join(bin, "../sysroot"), { recursive: true });
    mkdirSync(bin, { recursive: true });
    for (const name of ["build/core/build-local.mk", "build/cmake/android.toolchain.cmake", "meta/abis.json", "meta/platforms.json", "meta/system_libs.json"]) {
        mkdirSync(dirname(join(home, name)), { recursive: true });
        writeFileSync(join(home, name), "");
    }
    for (const tool of [make, join(home, "ndk-build"), join(home, "build/ndk-build")])
        writeFileSync(tool, "#!/bin/sh\nexit 19\n", { mode: 0o755 });
    for (const name of ["clang", "aarch64-linux-android28-clang", "clang-scan-deps", "ld.lld", "llvm-ar", "llvm-ranlib",
        "llvm-nm", "llvm-strip", "llvm-objcopy", "llvm-readelf", "llvm-objdump"])
        writeFileSync(join(bin, name), "fixture", { mode: 0o755 });
    symlinkSync("clang", join(bin, "clang++"));
    return make;
}
