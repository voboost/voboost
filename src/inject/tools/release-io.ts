import { closeSync, constants, fchmodSync, fstatSync, lstatSync, openSync, readFileSync, realpathSync, writeFileSync } from "node:fs";
import { basename, dirname, resolve } from "node:path";

// The release CLIs are synchronous. Pin the directory as cwd before creating
// a relative name: a parent swap after validation must not redirect a write.
export function inDirectory<T>(directory: string, action: () => T): T {
    const path = resolve(directory), previous = process.cwd();
    const expected = lstatSync(path, { bigint: true });
    if (!expected.isDirectory() || realpathSync(path) !== path) throw new Error(`unsafe directory: ${path}`);
    const check = (name: string) => {
        const actual = lstatSync(name, { bigint: true });
        if (actual.dev !== expected.dev || actual.ino !== expected.ino || !actual.isDirectory())
            throw new Error(`directory replaced: ${path}`);
    };
    try {
        process.chdir(path);
        check(".");
        const result = action();
        check(path);
        return result;
    } finally { process.chdir(previous); }
}

export function createFile(path: string, bytes: string | Buffer, mode = 0o600): void {
    inDirectory(dirname(path), () => {
        const fd = openSync(basename(path), constants.O_WRONLY | constants.O_CREAT | constants.O_EXCL | constants.O_NOFOLLOW, 0o600);
        try {
            writeFileSync(fd, bytes);
            fchmodSync(fd, mode);
        } finally { closeSync(fd); }
    });
}

export function singleFile(path: string): Buffer {
    const fd = openSync(path, constants.O_RDONLY | constants.O_NOFOLLOW | constants.O_NONBLOCK);
    try {
        const stat = fstatSync(fd);
        if (!stat.isFile() || stat.nlink !== 1) throw new Error(`unsafe file: ${path}`);
        return readFileSync(fd);
    } finally { closeSync(fd); }
}
