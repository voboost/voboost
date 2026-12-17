// Behavioral contract of the root `make` targets, executed with safe stub
// executors only (no real Gradle/npm/cargo/keys/network):
//   test-e2e / test-candidate — operator-supplied values (lanes, method
//     patterns, package paths) must reach the delegating executor through
//     the environment as exact literal data — one argument each, including
//     values with spaces, quotes, dollar signs and glob characters — an
//     unset or empty value keeps the default run (the argument is not
//     invented), --offline stays the first argument, the fixed
//     -PtrustScope=local-input stays last, and a non-zero executor exit
//     surfaces as a non-zero make exit instead of success.
//   build — the trusted entry conditions stay fail-closed: missing
//     WORKSPACE/AUTHORITY/OUTPUT prints the usage banner and exits 2;
//     with all three present the script receives them as three exact
//     literal arguments.
// A dollar sign — and a hash — must stay literal when the value arrives
// from the environment and when it is set on the make command line (the
// Makefile re-captures command-line values verbatim with an explicit
// `override ... := $(value ...)` assignment, because a command-line value
// beats a plain := assignment on every GNU make, 3.81 included).
import { spawnSync } from 'node:child_process';
import { chmodSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import assert from 'node:assert/strict';
import test from 'node:test';

const root = join(import.meta.dirname, '../..');

function stubWorkspace(): { directory: string; stub: string } {
    const directory = mkdtempSync(join(tmpdir(), 'voboost-make-targets-'));
    const stub = join(directory, 'executor-stub');
    writeFileSync(
        stub,
        [
            '#!/bin/sh',
            '# Stand in for a delegating executor invoked as `<stub> <args>...`.',
            '# For such an invocation $0 is the stub itself and "$@" holds every',
            '# remaining argument, so record them verbatim, one line per argument,',
            '# into the log path given by STUB_ARGV_LOG (required, so a silently',
            '# lost capture fails the test instead of passing it).',
            'for argument in "$@"; do printf \'%s\\n\' "$argument" >> "${STUB_ARGV_LOG:?}"; done',
            'exit "${STUB_EXIT_CODE:-0}"',
            '',
        ].join('\n'),
    );
    chmodSync(stub, 0o755);
    return { directory, stub };
}

function runMake(target: string, stubAssignment: string, options: {
    commandLine?: Record<string, string>;
    environment?: Record<string, string>;
    stubExitCode?: string;
} = {}) {
    const logDirectory = mkdtempSync(join(tmpdir(), 'voboost-make-targets-log-'));
    const log = join(logDirectory, 'argv.log');
    writeFileSync(log, '');
    const command = ['make', '-C', root, target, stubAssignment];
    for (const [name, value] of Object.entries(options.commandLine ?? {})) command.push(`${name}=${value}`);
    const result = spawnSync(command[0], command.slice(1), {
        encoding: 'utf8',
        env: {
            ...process.env,
            STUB_ARGV_LOG: log,
            ...(options.stubExitCode === undefined ? {} : { STUB_EXIT_CODE: options.stubExitCode }),
            ...options.environment,
        },
    });
    const arguments_ = readFileSync(log, 'utf8').split('\n').filter((entry) => entry.length > 0);
    rmSync(logDirectory, { recursive: true, force: true });
    return { result, arguments_ };
}

const initSteps = [
    'node tools/release/native-submodules.ts --init',
    'node tools/unit-references.ts --init',
    ...['tools', 'src/inject', 'src/installer'].map((prefix) =>
        `npm --prefix ${prefix} ci --include=dev --ignore-scripts --no-audit --replace-registry-host=always`),
];

function exerciseInit(check: (run: (targets: string[], failure?: string) => void) => void) {
    const directory = mkdtempSync(join(tmpdir(), 'voboost-init-'));
    const log = join(directory, 'calls');
    try {
        for (const tool of ['node', 'npm', 'git']) {
            writeFileSync(join(directory, tool), `#!/bin/sh
printf '%s\\n' "${tool} $*" >> "$LOG"
if [ "${tool} $*" = "$FAIL" ] || [ "${tool}" = git ]; then exit 33; fi
`, { mode: 0o700 });
        }
        check((targets, failure = '') => {
            writeFileSync(log, '');
            const result = spawnSync('make', ['-C', root, '-j2', ...targets], {
                encoding: 'utf8',
                env: { PATH: `${directory}:${process.env.PATH}`, HOME: directory, TMPDIR: directory, LOG: log, FAIL: failure },
            });
            assert.equal(result.status, failure ? 2 : 0, result.stdout + result.stderr);
            const count = failure ? initSteps.indexOf(failure) + 1 : targets.includes('init') ? initSteps.length : 1;
            assert.deepEqual(readFileSync(log, 'utf8').trim().split('\n'), initSteps.slice(0, count));
        });
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
}

test('make init admits native sources once before installing every locked graph; init-native stays native-only', () => {
    exerciseInit((run) => {
        run(['init-native']);
        run(['init']);
        run(['init', 'init-native']);
    });
});

test('make init propagates each failure, stops immediately and retries from native admission', () => {
    exerciseInit((run) => {
        run(['init-native'], initSteps[0]);
        for (const step of initSteps) {
            run(['init'], step);
            run(['init']);
        }
    });
});

test('make test-e2e passes lane and method selections as exact single arguments', () => {
    const { directory, stub } = stubWorkspace();
    try {
        const { result, arguments_ } = runMake('test-e2e', `GRADLE=${stub}`, {
            environment: {
                SUITE: 'agent-media-apps',
                TESTS: 'EmulatorLaneTest.runs the whole lane',
                VOYEMU: '/opt/voyemu dir/voyemu',
            },
        });
        assert.equal(result.status, 0, result.stdout + result.stderr);
        assert.equal(arguments_[0], '--offline', arguments_.join('\n'));
        assert.equal(arguments_[1], 'emulatorCheck', arguments_.join('\n'));
        assert.ok(arguments_.includes('-Psuite=agent-media-apps'), arguments_.join('\n'));
        // The method pattern and a path containing spaces stay single arguments.
        assert.ok(arguments_.includes('--tests'), arguments_.join('\n'));
        assert.ok(arguments_.includes('EmulatorLaneTest.runs the whole lane'), arguments_.join('\n'));
        assert.ok(arguments_.includes('-Pvoyemu=/opt/voyemu dir/voyemu'), arguments_.join('\n'));
        assert.equal(arguments_[arguments_.length - 1], '-PtrustScope=local-input', arguments_.join('\n'));
        // Nothing is invented beyond the explicit operator selections.
        assert.ok(!arguments_.some((entry) => entry.startsWith('-PmachineName')), arguments_.join('\n'));
        assert.ok(!arguments_.some((entry) => entry.startsWith('-Pscenario')), arguments_.join('\n'));
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
});

test('emulator routes distinguish machine names from absolute paths without splitting them', () => {
    const { directory, stub } = stubWorkspace();
    try {
        for (const [target, runner] of [['test-e2e', 'GRADLE'], ['test-candidate', 'CANDIDATE_RUNNER']]) {
            for (const [machine, property] of [['free-1', 'machineName'], ['/opt/prepared machine', 'machine']]) {
                const { result, arguments_ } = runMake(target, `${runner}=${stub}`, { environment: { MACHINE: machine } });
                assert.equal(result.status, 0, result.stdout + result.stderr);
                assert.deepEqual(arguments_.filter(value => value.startsWith('-Pmachine')), [`-P${property}=${machine}`]);
            }
        }
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
});

test('make test-candidate keeps the default route when no operator value is set', () => {
    const { directory, stub } = stubWorkspace();
    try {
        const { result, arguments_ } = runMake('test-candidate', `CANDIDATE_RUNNER=${stub}`);
        assert.equal(result.status, 0, result.stdout + result.stderr);
        assert.equal(arguments_[0], '--offline', arguments_.join('\n'));
        assert.equal(arguments_[1], '-PtrustScope=local-input', arguments_.join('\n'));
        assert.equal(arguments_.length, 2, arguments_.join('\n'));
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
});

test('make test-candidate passes named cargo options as literal data', () => {
    const { directory, stub } = stubWorkspace();
    try {
        const { result, arguments_ } = runMake('test-candidate', `CANDIDATE_RUNNER=${stub}`, {
            environment: {
                CANDIDATE: '/Volumes/My Disk/voboost-installer-1.0.0-beta1.dmg',
                PREVIOUS: '/Volumes/My Disk/voboost-installer-0.9.0-beta1.dmg',
                PUB: '/keys/product.pub',
                SUITE: 'agents',
            },
        });
        assert.equal(result.status, 0, result.stdout + result.stderr);
        assert.equal(arguments_[0], '--offline', arguments_.join('\n'));
        assert.ok(arguments_.includes('-PcandidateDmg=/Volumes/My Disk/voboost-installer-1.0.0-beta1.dmg'), arguments_.join('\n'));
        assert.ok(arguments_.includes('-PpreviousDmg=/Volumes/My Disk/voboost-installer-0.9.0-beta1.dmg'), arguments_.join('\n'));
        assert.ok(arguments_.includes('-PproductPublicRoot=/keys/product.pub'), arguments_.join('\n'));
        assert.ok(arguments_.includes('-Psuite=agents'), arguments_.join('\n'));
        // Named options only: no arbitrary passthrough argument is invented.
        assert.equal(arguments_.filter((entry) => entry.startsWith('-P')).length, 5, arguments_.join('\n'));
        assert.equal(arguments_[arguments_.length - 1], '-PtrustScope=local-input', arguments_.join('\n'));
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
});

test('make test-e2e treats an empty selection as unset and does not pass it', () => {
    const { directory, stub } = stubWorkspace();
    try {
        const { result, arguments_ } = runMake('test-e2e', `GRADLE=${stub}`, {
            environment: { SUITE: '', TESTS: '' },
        });
        assert.equal(result.status, 0, result.stdout + result.stderr);
        assert.ok(!arguments_.some((entry) => entry.startsWith('-Psuite')), arguments_.join('\n'));
        assert.ok(!arguments_.includes('--tests'), arguments_.join('\n'));
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
});

test('make test-e2e passes quotes, dollar signs, hashes and glob characters literally', () => {
    const { directory, stub } = stubWorkspace();
    try {
        // Quotes, dollars, hashes and globs must arrive as data: no shell
        // re-parsing, no parameter expansion, no pathname expansion, no
        // makefile re-parse of the values (which would cut them at '#').
        const lane = 'agent "quoted" $lane`x#tag';
        const method = 'Emu#lator$Run.filter*Path?.*';
        const { result, arguments_ } = runMake('test-e2e', `GRADLE=${stub}`, {
            environment: { SUITE: lane, TESTS: method },
        });
        assert.equal(result.status, 0, result.stdout + result.stderr);
        assert.ok(arguments_.includes(`-Psuite=${lane}`), arguments_.join('\n'));
        assert.ok(arguments_.includes(method), arguments_.join('\n'));
        // The literal dollar is not $-expanded by any layer ($PATH would be).
        assert.ok(!arguments_.some((entry) => entry.includes('/usr/bin:') || entry.includes('SHELL=')), arguments_.join('\n'));
        // The lane and the method stay separate arguments, each exactly once.
        assert.equal(arguments_.filter((entry) => entry === `-Psuite=${lane}`).length, 1);
        assert.equal(arguments_.filter((entry) => entry === '--tests').length, 1);
        assert.equal(arguments_.filter((entry) => entry === method).length, 1);
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
});

test('make test-e2e keeps a command-line dollar sign and hash literal', () => {
    const { directory, stub } = stubWorkspace();
    try {
        // `make TESTS='Emu$Run.one#two'` on the make command line: a command
        // line value beats a plain := assignment, so the Makefile re-captures
        // it verbatim with an explicit override, and the bytes arrive in the
        // environment literally - dollar signs and the hash included.
        const pattern = 'Emu$Run.one#two$';
        const { result, arguments_ } = runMake('test-e2e', `GRADLE=${stub}`, {
            commandLine: { TESTS: pattern },
        });
        assert.equal(result.status, 0, result.stdout + result.stderr);
        assert.ok(arguments_.includes('--tests'), arguments_.join('\n'));
        assert.equal(arguments_.filter((entry) => entry === pattern).length, 1, arguments_.join('\n'));
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
});

test('make test-candidate keeps a command-line dollar sign and hash literal', () => {
    const { directory, stub } = stubWorkspace();
    try {
        const pattern = 'Emu#Run.one$';
        const lane = 'agent$"quoted"#suite';
        const { result, arguments_ } = runMake('test-candidate', `CANDIDATE_RUNNER=${stub}`, {
            commandLine: { TESTS: pattern, SUITE: lane },
        });
        assert.equal(result.status, 0, result.stdout + result.stderr);
        assert.ok(arguments_.includes('--tests'), arguments_.join('\n'));
        assert.equal(arguments_.filter((entry) => entry === pattern).length, 1, arguments_.join('\n'));
        assert.ok(arguments_.includes(`-Psuite=${lane}`), arguments_.join('\n'));
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
});

test('make test-e2e preserves a non-zero executor exit instead of reporting success', () => {
    const { directory, stub } = stubWorkspace();
    try {
        const { result, arguments_ } = runMake('test-e2e', `GRADLE=${stub}`, { stubExitCode: '33' });
        assert.notEqual(result.status, 0, result.stdout + result.stderr);
        // The stub ran and recorded the delegation before failing: a nested
        // failure is never reported as make success.
        assert.ok(arguments_.includes('emulatorCheck'), arguments_.join('\n'));
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
});

test('make test-candidate preserves a non-zero executor exit instead of reporting success', () => {
    const { directory, stub } = stubWorkspace();
    try {
        const { result, arguments_ } = runMake('test-candidate', `CANDIDATE_RUNNER=${stub}`, {
            stubExitCode: '33',
            environment: { CANDIDATE: '/abs/c.dmg' },
        });
        assert.notEqual(result.status, 0, result.stdout + result.stderr);
        assert.ok(arguments_.includes('-PcandidateDmg=/abs/c.dmg'), arguments_.join('\n'));
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
});

test('make build keeps the trusted entry conditions fail-closed', () => {
    const { directory, stub } = stubWorkspace();
    try {
        const { result } = runMake('build', `BUILD_SCRIPT=${stub}`, {
            environment: { WORKSPACE: '/abs/parent of checkout', AUTHORITY: '', OUTPUT: '/abs/new-out' },
        });
        assert.equal(result.status, 2, result.stdout + result.stderr);
        assert.match(result.stderr, /usage: make build WORKSPACE=/);
        assert.match(result.stderr, /macOS-only/);
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
});

test('make build passes the three trusted paths as exact literal arguments', () => {
    const { directory, stub } = stubWorkspace();
    try {
        const workspace = '/abs/workspace with space#one';
        const authority = '/abs/auth "quoted" $authority#two';
        const output = '/abs/out$put`x#three';
        const { result, arguments_ } = runMake('build', `BUILD_SCRIPT=${stub}`, {
            environment: { WORKSPACE: workspace, AUTHORITY: authority, OUTPUT: output },
        });
        assert.equal(result.status, 0, result.stdout + result.stderr);
        assert.deepEqual(arguments_, [workspace, authority, output], arguments_.join('\n'));
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
});

test('make build keeps a command-line hash in the authority path literal', () => {
    const { directory, stub } = stubWorkspace();
    try {
        const authority = '/abs/auth#rity $x';
        const { result, arguments_ } = runMake('build', `BUILD_SCRIPT=${stub}`, {
            commandLine: { AUTHORITY: authority },
            environment: { WORKSPACE: '/abs/workspace', OUTPUT: '/abs/new-out' },
        });
        assert.equal(result.status, 0, result.stdout + result.stderr);
        assert.deepEqual(arguments_, ['/abs/workspace', authority, '/abs/new-out'], arguments_.join('\n'));
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
});
