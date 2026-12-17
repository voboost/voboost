#!/usr/bin/env bash
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd -P)
NDK_HOME=$(node "$root/tools/lib.ts")
export NDK_HOME ANDROID_NDK_HOME="$NDK_HOME"
for variable in \
    VOBOOST_AGENT_CATALOG_PUBLIC_KEY_PEM \
    VOBOOST_RELEASE_CATALOG_PUBLIC_KEY_PEM \
    VOBOOST_NATIVE_EXECUTABLE_PUBLIC_KEY_PEM \
    VOBOOST_RESTORE_PUBLIC_KEY_PEM \
    VOBOOST_NATIVE_REGISTRY; do
    value=${!variable:-}
    [[ "$value" == /* && -f "$value" && ! -L "$value" ]] || {
        echo "daemon-versionless-reproducible: $variable must name an absolute regular input" >&2
        exit 2
    }
done

units="$root/tools/release-units.ts"
CARGO_TARGET_DIR=$(node "$units" --target)
export CARGO_TARGET_DIR
# CMake and ndk-build expand the generation path as Make words, not argv.
[[ "$CARGO_TARGET_DIR" =~ ^[a-zA-Z0-9_./+-]+$ ]] || {
    echo "unsupported native build path: use a simple absolute CARGO_TARGET_DIR" >&2
    exit 2
}

mkdir -p "$root/build"
revision=$(git -C "$root" rev-parse --verify HEAD)
generation=$(node "$units" --temporary)
echo "Android generation: $generation" >&2
# Recursive makes must not inherit the role-only linker flags.
native() {
    node "$root/tools/lib.ts" --run make -C "$root" --no-print-directory -j1 \
        VOBOOST_GENERATION_ROOT="$generation" CARGO_TARGET_DIR="$generation/second" "$@" >&2
}
produce() {
    node "$units" --empty "$generation" "$1"
    native "build-$1"
    node "$units" --seal "$generation" "$1"
}
native build-third-party build-injector
produce implant
native check-prebuilt
produce selinux

build() {
    local channel=$1 base=$2 beta=$3 pass=$4 binary log
    local bin
    bin=$(node "$units" --pass "$generation" "$pass")
    (
        export CARGO_TARGET_DIR="$generation/$pass"
        cd "$root/daemon"
        # cargo-ndk 4.1.2 consumes Cargo's JSON stream. Import its API 28
        # toolchain but let Cargo write the original records to the recorder.
        ndk_env=$(cargo ndk-env -t arm64-v8a -P 28 --json)
        for binary in voboost-daemon voboost-inject; do
            log="$CARGO_TARGET_DIR/$binary.jsonl"
            node "$units" --begin "$CARGO_TARGET_DIR" "$binary"
            SOURCE_DATE_EPOCH=0 \
            VOBOOST_BUILD_TARGET="${binary#voboost-}" \
            VOBOOST_RELEASE_CHANNEL="$channel" \
            VOBOOST_RELEASE_BASE_VERSION="$base" \
            VOBOOST_RELEASE_BETA="$beta" \
            RUSTFLAGS="${RUSTFLAGS:-}" \
                node -e '
                    const { spawnSync } = require("node:child_process");
                    const ndk = JSON.parse(process.argv[1]);
                    const bin = process.argv[2];
                    for (const [key, name] of Object.entries({ CLANG_PATH: "clang", "CC_aarch64-linux-android": "clang",
                        "CXX_aarch64-linux-android": "clang++", "AR_aarch64-linux-android": "llvm-ar" }))
                        if (ndk[key] !== bin + "/" + name) throw new Error("foreign cargo-ndk tool: " + key);
                    // The cargo-ndk linker proxy only works inside its own build command.
                    const linker = require("node:path").join(require("node:path").dirname(ndk.CLANG_PATH),
                        "aarch64-linux-android28-clang");
                    const result = spawnSync("cargo", process.argv.slice(3), {
                        env: { ...process.env, ...ndk, CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER: linker },
                        stdio: "inherit",
                    });
                    if (result.error) throw result.error;
                    process.exitCode = result.status ?? 1;
                ' "$ndk_env" "$bin" build --target aarch64-linux-android --release --locked --bin "$binary" \
                    --message-format=json-render-diagnostics | node "$units" --record "$log" || {
                    status=$?
                    echo "daemon-versionless-reproducible: failed to build or record $binary" >&2
                    exit "$status"
                }
            node "$units" --finish "$CARGO_TARGET_DIR" "$binary"
        done
    )
}

build beta 1.0.0 1 first >&2
build release 9.8.7 999 second >&2
for binary in voboost-daemon voboost-inject; do
    first="$generation/first/aarch64-linux-android/release/$binary"
    second="$generation/second/aarch64-linux-android/release/$binary"
    cmp "$first" "$second"
    echo "daemon-versionless-reproducible: identical Android ELF $binary" >&2
done
produce install
produce uninstall
produce restore
node "$units" --capture "$generation" "$revision"
