import crypto from 'node:crypto';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import {
    LICENSE_NAMES,
    LINUX_LICENSE_NAMES,
    MAC_LICENSE_NAMES,
    WINDOWS_LICENSE_NAMES,
    copyReadableLicenses,
    verifyReadableLicenses,
} from './readable-licenses.ts';
const scratch = path.resolve(import.meta.dirname, '../../build/license-tests');
fs.mkdirSync(scratch, { recursive: true });
for (const names of [LICENSE_NAMES, LINUX_LICENSE_NAMES, MAC_LICENSE_NAMES, WINDOWS_LICENSE_NAMES])
    test(`readable licenses ${names.length} preserve canonical own and original vendor bytes; missing/stale/symlink fail`, () => {
        const directory = fs.mkdtempSync(path.join(scratch, 'licenses-'));
        try {
            copyReadableLicenses(directory, names);
            for (const name of ['LICENSE', 'LICENSE.ru.md']) {
                assert.deepEqual(
                    fs.readFileSync(path.join(directory, name)),
                    fs.readFileSync(path.resolve(import.meta.dirname, '../../', name))
                );
            }
            verifyReadableLicenses(directory, names);
            assert.equal(fs.readdirSync(directory).length, names.length);
            for (const name of names) {
                const file = path.join(directory, name);
                const bytes = fs.readFileSync(file);
                fs.unlinkSync(file);
                assert.throws(() => verifyReadableLicenses(directory, names));
                fs.writeFileSync(file, Buffer.concat([bytes, Buffer.from('\nSTALE')]));
                assert.throws(() => verifyReadableLicenses(directory, names));
                fs.unlinkSync(file);
                fs.symlinkSync(
                    path.join(
                        directory,
                        names.find((other) => other !== name)!
                    ),
                    file
                );
                assert.throws(() => verifyReadableLicenses(directory, names));
                fs.unlinkSync(file);
                fs.writeFileSync(file, bytes);
            }
            verifyReadableLicenses(directory, names);
        } finally {
            fs.rmSync(directory, { recursive: true, force: true });
        }
    });

test('reviewed notices match the source lockfiles', () => {
    const { sourceLocks } = JSON.parse(
        fs.readFileSync(path.join(import.meta.dirname, 'license-provenance.json'), 'utf8')
    );
    const expected = {
        'package-lock.json': '4c5470c7886f917da7aa8025e6abe8bd1064e796f97f04b27949175e5f197c04',
        'src-tauri/Cargo.lock': '26c0cf7a264a4c81e4f5a69dfb44a6d553d1116823bbb428d2563c2a9df59b73',
        'native-Cargo.lock': '9c5f9bfd2f9cde7004bf774afcdde5e332c6ffbf1833f7f674cd14ce81a53cd4',
    };
    assert.deepEqual(sourceLocks, expected);
    for (const [name, digest] of Object.entries(expected)) {
        const file = name === 'native-Cargo.lock' ? '../inject/Cargo.lock' : name;
        const bytes = fs.readFileSync(path.resolve(import.meta.dirname, '../../', file));
        assert.equal(crypto.createHash('sha256').update(bytes).digest('hex'), digest, file);
    }
});

test('macOS ships the exact linked native ADB notice without changing other platform inventories', () => {
    const name = 'installer-native-adb-NOTICES.txt';
    assert.ok(MAC_LICENSE_NAMES.includes(name));
    assert.ok(!WINDOWS_LICENSE_NAMES.includes(name));
    assert.ok(!LINUX_LICENSE_NAMES.includes(name));
    assert.deepEqual(
        fs.readFileSync(
            path.resolve(import.meta.dirname, '../../src-tauri/resources/licenses', name)
        ),
        fs.readFileSync(path.resolve(import.meta.dirname, '../../src-tauri/adb/NOTICES.txt'))
    );
});
