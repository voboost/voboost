#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
if (( !$# )); then exec make --no-print-directory test-selinux-real-policy; fi
work=$(mktemp -d "$PWD/build/host/metadata-baseline.XXXXXX")
trap 'rm -rf "$work"' EXIT HUP INT TERM
cp selinux/policy_inject.c "$work/policy_inject.c"
BASELINE_WORK="$work" node --input-type=module <<'JS'
import { readFileSync, writeFileSync } from "node:fs";
import { parsePolicy, renderPolicy } from "./tools/gen-policy-rules.ts";
const baseline = parsePolicy(readFileSync("selinux/voboost.te", "utf8"));
let removed = 0;
for (const [source, target, kind, permissions] of baseline.allows) {
  if (source !== "voboost" || target !== "domain" || kind !== "dir") continue;
  while (permissions.includes("getattr")) {
    permissions.splice(permissions.indexOf("getattr"), 1);
    removed++;
  }
}
if (!removed) throw new Error("missing metadata permission");
baseline.allows = baseline.allows.filter(([, , , permissions]) => permissions.length);
writeFileSync(`${process.env.BASELINE_WORK}/rules.gen.h`, renderPolicy(baseline));
JS
cc=${CC:-cc}
"$cc" -O1 -w -Iselinux "$@" \
  -Dvoboost_policy_inject=baseline_policy_inject -Dvoboost_policy_applied=baseline_policy_applied \
  -Dvoboost_policy_preserves_types=baseline_policy_preserves_types \
  -c "$work/policy_inject.c" -o "$work/baseline.o"
"$cc" -O1 -w -Iselinux "$@" \
  -DVOBOOST_METADATA_BASELINE test/selinux/test_real_policy.c selinux/policy_inject.c \
  "$work/baseline.o" build/host/libsepol.a -o "$work/test"
"$work/test" test/selinux/fixtures/f0506h-free-09-chinese-6.0.3-policy-v30.bin
