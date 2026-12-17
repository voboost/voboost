// Product unit tests use four data files, never the external build or its test suites.
import { execFileSync } from 'node:child_process';
import { existsSync, lstatSync, mkdirSync, mkdtempSync, readFileSync, realpathSync, renameSync, rmSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { componentCommit, componentOrigin, componentTree } from './component-pin.ts';

const cache = resolve(import.meta.dirname, '../.build-cache');
export const referenceRoot = join(cache, `unit-reference-${componentCommit}`);
const fonts = 'src/main/java/ru/voboost/components/font/';
const frames = 'src/demo-pixel/java/ru/voboost/components/demo/pixel/MainActivity.screenshots/';
const files = [fonts + 'Font.ttf', fonts + 'Font_bold_ascii.ttf',
    frames + 'button-01-free-dark_1original.png', frames + 'checkbox-01-free-dark_1original.png'];

function git(cwd: string, args: string[], fetch = false) {
    return execFileSync('git', ['--no-replace-objects', '-c', 'core.hooksPath=/dev/null',
        '-c', 'credential.helper=', '-c', 'http.followRedirects=false', ...args], {
        cwd, maxBuffer: 4 * 1024 * 1024, timeout: 120000,
        env: { PATH: process.env.PATH, TMPDIR: process.env.TMPDIR, GIT_CONFIG_NOSYSTEM: '1',
            GIT_CONFIG_GLOBAL: '/dev/null', GIT_TERMINAL_PROMPT: '0', GIT_ALLOW_PROTOCOL: fetch ? 'https' : '',
            GIT_NO_LAZY_FETCH: fetch ? '0' : '1', GIT_OPTIONAL_LOCKS: '0' },
    });
}

function verify(root: string) {
    if (!existsSync(root)) throw new Error('BLOCKED: run make init to prepare product reference data');
    if (realpathSync(root) !== root || !lstatSync(join(root, '.git')).isDirectory() ||
        git(root, ['rev-parse', '--show-toplevel']).toString().trim() !== root ||
        git(root, ['config', '--get-all', 'remote.origin.url']).toString().trim() !== componentOrigin ||
        git(root, ['rev-parse', 'HEAD']).toString().trim() !== componentCommit ||
        git(root, ['rev-parse', 'HEAD^{tree}']).toString().trim() !== componentTree)
        throw new Error('BLOCKED: invalid product reference source');
    for (const file of files) {
        const path = join(root, file);
        const stat = lstatSync(path);
        if (realpathSync(path) !== path || !stat.isFile() || stat.size > 4 * 1024 * 1024 ||
            !git(root, ['cat-file', 'blob', `${componentCommit}:${file}`]).equals(readFileSync(path)))
            throw new Error(`BLOCKED: product reference differs: ${file}`);
    }
}

// Check external documentation links against the same pinned tree, without checking out code.
export function referencePaths() {
    verify(referenceRoot);
    return new Set(git(referenceRoot, ['ls-tree', '-rtz', '--name-only', componentTree]).toString().split('\0').filter(Boolean));
}

function prepare() {
    mkdirSync(cache, { recursive: true });
    if (realpathSync(cache) !== cache) throw new Error('Linked reference cache');
    const root = mkdtempSync(join(cache, 'reference-'));
    try {
        git(root, ['init', '-q', '--template=']);
        git(root, ['remote', 'add', 'origin', componentOrigin]);
        git(root, ['fetch', '--no-tags', '--no-recurse-submodules', '--depth=1', '--filter=blob:none', 'origin', componentCommit], true);
        git(root, ['update-ref', 'HEAD', componentCommit]);
        git(root, ['checkout', componentCommit, '--', ...files], true);
        verify(root);
        renameSync(root, referenceRoot);
    } finally {
        if (existsSync(root) && realpathSync(root) === root) rmSync(root, { recursive: true });
    }
}

if (process.argv[1] && resolve(process.argv[1]) === import.meta.filename) {
    if (process.argv[2] === '--init' && !existsSync(referenceRoot)) prepare();
    verify(referenceRoot);
    if (process.argv[2] === '--path') console.log(referenceRoot);
}
