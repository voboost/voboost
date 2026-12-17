import { execFileSync, spawnSync } from 'node:child_process';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { describe, expect, it } from 'vitest';

describe('pinned universal macOS ADB source', () => {
    it('pins one exact binary, redistribution notice, and provenance gate', () => {
        const root = path.resolve(import.meta.dirname, '../src-tauri/resources/adb');
        const adb = fs.readFileSync(path.join(root, 'mac/adb'));
        const notice = fs.readFileSync(path.join(root, 'ADB-LICENSE.txt'));
        expect(crypto.createHash('sha256').update(adb).digest('hex')).toBe(
            'e50256fbd434d08f510d467ec36f6bdce4224d3b8fd82fe0e8dd73f4da33edcc'
        );
        expect(crypto.createHash('sha256').update(notice).digest('hex')).toBe(
            '619a0f10825d687640f4924a47286d2c285faa5339301cc92b9168ab334412ad'
        );
        expect(notice.toString('utf8')).toContain('Apache License');
        if (process.platform !== 'darwin') return;
        const file = path.resolve(import.meta.dirname, '../src-tauri/resources/adb/mac/adb');
        expect(fs.lstatSync(file).isFile()).toBe(true);
        const archs = execFileSync('/usr/bin/lipo', ['-archs', file], { encoding: 'utf8' });
        expect(archs.trim().split(/\s+/u).sort()).toEqual(['arm64', 'x86_64']);
        execFileSync('/usr/bin/codesign', ['--verify', '--strict', file]);
        const signature = spawnSync('/usr/bin/codesign', ['-dvvv', file], { encoding: 'utf8' });
        expect(signature.status).toBe(0);
        expect(signature.stderr).toMatch(/^Identifier=adb-.+$/mu);
        expect(signature.stderr).toMatch(/^Signature=adhoc$/mu);
        expect(signature.stderr).toMatch(/^TeamIdentifier=not set$/mu);
        expect(execFileSync(file, ['version'], { encoding: 'utf8' })).toMatch(
            /^Version 35\.0\.1-11580240$/mu
        );
    });
});
