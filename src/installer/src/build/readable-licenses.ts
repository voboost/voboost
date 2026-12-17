import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
const provenance = JSON.parse(
    fs.readFileSync(path.join(import.meta.dirname, 'license-provenance.json'), 'utf8')
);
export const LICENSE_IDENTITIES = {
    'installer-native-adb-NOTICES.txt':
        '9b8776cbf0eb80d7330fb14d8e013520fcfaaec3520cbbb2941b984bd5b32035',
    'android-jvm-NOTICES.txt': '91fdca4183a059ac2811dbb338f001caf7e0badee6fadf6ff3eb7596bf6c0602',
    'installer-windows-rust-NOTICES.txt':
        'e44409671ddad18e90d8aff64a5b64081d1a79fafdafd1314e1ccbba64a29be4',
    'rust-standard-library-NOTICES.html':
        '68129500b616d5838629e68f55ff3aed5e096dacf60ce9eb41bbe599a563afa6',
    'installer-mac-rust-NOTICES.txt': provenance.macRust.compaction.noticeSha256 as string,
    'installer-frontend-NOTICES.txt':
        '18dee0271a00c15d9a9e9b0d78cf9f4b7cef506c1329eef07a91b18e2eb50d9a',
    'native-runtime-NOTICES.txt':
        'db98806e173362991c8e6b26594fb5c7a4b34e3f6858d77be2bb7f36b47114ef',
    'installer-cli-rust-NOTICES.txt':
        '87b4427299509af043d23ecdd1c0e16972218a8d0ba0847260f5248d9602f364',
    'native-rust-NOTICES.txt': '189f8bb246dcd34af843a636e035802c091a481c93eb00fc7928ad8ae0ff5dd6',
    LICENSE: '1ad31a0a4fbab5c2e220a1ed351e48d6803a62798b492f8f7fd721d85b96cf84',
    'LICENSE.ru.md': '3ef383ba58ddfea59af2dfe34d1607744300ea800b76d7b2996a7c9a71cdb24e',
    'yyjson-LICENSE.txt': '45e384d3d52c73cba3a64d6e6c25d47cd738cd8a55c30629e3201046eda62947',
    'lsplant-LICENSE.txt': '09acdfb5bfb7aaed93d7d7fa5cebfc7350c555847d2ed07b5b9716da43670e04',
    'dobby-LICENSE.txt': '43070e2d4e532684de521b885f385d0841030efa2b1a20bafb76133a5e1379c1',
    'libsepol-COPYING.txt': '6095e9ffa777dd22839f7801aa845b31c9ed07f3d6bf8a26dc5d2dec8ccc0ef3',
} as const;
const source = path.resolve(import.meta.dirname, '../../src-tauri/resources/licenses');
export const LICENSE_NAMES = Object.keys(LICENSE_IDENTITIES).filter(
    (name) => !name.startsWith('installer-')
);
export const LINUX_LICENSE_NAMES = [...LICENSE_NAMES, 'installer-cli-rust-NOTICES.txt'];
export const MAC_LICENSE_NAMES = [
    'installer-native-adb-NOTICES.txt',
    ...LICENSE_NAMES,
    'installer-frontend-NOTICES.txt',
    'installer-mac-rust-NOTICES.txt',
];
export function verifyReadableLicenses(
    directory: string,
    names: readonly string[] = LICENSE_NAMES
): void {
    for (const name of names) {
        const expected = LICENSE_IDENTITIES[name as keyof typeof LICENSE_IDENTITIES];
        if (!expected) throw new Error(`Unknown license identity: ${name}`);
        const file = path.join(directory, name);
        const metadata = fs.lstatSync(file);
        if (
            !metadata.isFile() ||
            metadata.isSymbolicLink() ||
            crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex') !== expected
        ) {
            throw new Error(`Packaged readable license differs: ${name}`);
        }
    }
}
export function copyReadableLicenses(
    directory: string,
    names: readonly string[] = LICENSE_NAMES
): void {
    verifyReadableLicenses(source, names);
    for (const name of names)
        fs.copyFileSync(
            path.join(source, name),
            path.join(directory, name),
            fs.constants.COPYFILE_EXCL
        );
    verifyReadableLicenses(directory, names);
}

export const WINDOWS_LICENSE_NAMES = [
    ...LICENSE_NAMES,
    'installer-frontend-NOTICES.txt',
    'installer-windows-rust-NOTICES.txt',
];
