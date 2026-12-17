#!/usr/bin/env node

import { openRelease } from "./release-units.ts";
import { main, requireValue, ROOT } from "./lib.ts";
import { NAMES } from "./android-artifacts.ts";

main(() => {
    const forbidden = [Buffer.from(ROOT), Buffer.from("/Users/"), Buffer.from("/private/var/folders/"), Buffer.from("/tmp/voboost-native-role-keys-")];
    const release = openRelease("audited");
    let inspected = 0;
    for (const relative of NAMES) {
        if (relative === "voboost.rc") continue;
        const bytes = release.bytes[relative];
        requireValue(bytes.length > 64 && bytes.readUInt32BE(0) === 0x7f454c46, `not an ELF: ${relative}`);
        for (const prefix of forbidden) requireValue(!bytes.includes(prefix), `${relative} embeds host path ${prefix}`);
        inspected += 1;
    }
    release.recheck();
    requireValue(inspected === 8, "native remap gate requires all eight Android artifacts");
    console.log(`native-reproducible-paths: ${inspected} built artifacts contain no host prefix`);
}, "native-reproducible-paths");
