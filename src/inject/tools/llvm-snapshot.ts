import { spawnSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import { closeSync, fstatSync, lstatSync, openSync, unlinkSync, writeSync } from "node:fs";
import { basename, join } from "node:path";
import { Blocked, ROOT } from "./lib.ts";
import { inDirectory } from "./release-io.ts";

// On Darwin, llvm-readelf stalled with spawnSync's input pipe. Remove that
// dependency by giving each invocation a seekable, anonymous snapshot:
// no reopening a build artifact, shared file offset, or named payload on disk.
export function runLLVM(command: string, args: string[], input: Buffer): string {
    const timeout = basename(command) === "llvm-objdump" ? 10_000 : 5_000;
    const result = inDirectory(join(ROOT, "build"), () => {
        const name = `.llvm-${randomUUID()}`;
        const fd = openSync(name, "wx+", 0o600);
        try {
            const owned = fstatSync(fd, { bigint: true }), current = lstatSync(name, { bigint: true });
            if (current.dev !== owned.dev || current.ino !== owned.ino) throw new Error("replaced LLVM snapshot");
            unlinkSync(name);
            if (fstatSync(fd).nlink !== 0) throw new Error("linked LLVM snapshot");
            // Positional writes leave fd 0 at the start for the child.
            for (let offset = 0; offset < input.length;) {
                const count = writeSync(fd, input, offset, input.length - offset, offset);
                if (!count) throw new Error("short LLVM snapshot write");
                offset += count;
            }
            // Invoke the NDK executable directly. SIGTERM can be ignored;
            // spawnSync must kill and reap it before returning any result.
            return spawnSync(command, [...args, "-"], {
                cwd: ROOT, stdio: [fd, "pipe", "pipe"], encoding: "utf8", maxBuffer: 256 * 1024 * 1024,
                timeout, killSignal: "SIGKILL",
            });
        } finally { closeSync(fd); }
    });
    const label = `${basename(command)} ${args.join(" ")}`;
    if (result.error) {
        if ("code" in result.error && result.error.code === "ETIMEDOUT") throw new Blocked(`${label} timed out after ${timeout} ms`);
        throw new Blocked(`${label}: ${result.error.message}`);
    }
    if (result.status !== 0) throw new Error(`${label} failed (${result.signal ?? result.status}): ${result.stderr.trim()}`);
    return result.stdout;
}
