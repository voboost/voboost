import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';

export function offlinePackageFixture(root: string, sourceArtifact?: string) {
    const closure = path.join(root, 'closure');
    fs.mkdirSync(closure);
    const manifest = JSON.parse(
        fs.readFileSync(
            path.join(import.meta.dirname, '../../../release/fixtures/voboost/valid/minimal.json'),
            'utf8'
        )
    );
    const module = manifest.artifacts.find(
        (artifact: { file: string }) => artifact.file === 'agent-settings.dex'
    );
    for (let index = 0; index < 50; index += 1) {
        manifest.artifacts.push({
            ...module,
            file: `agent-t${String(index).padStart(3, '0')}.dex`,
        });
    }
    if (sourceArtifact) manifest.artifacts.push({ ...module, file: sourceArtifact });
    for (const artifact of manifest.artifacts) {
        const bytes = Buffer.from(`artifact:${artifact.file}`);
        fs.writeFileSync(path.join(closure, artifact.file), bytes);
        artifact.size = bytes.length;
        artifact.sha256 = crypto.createHash('sha256').update(bytes).digest('hex');
    }
    const manifestBytes = Buffer.from(`${JSON.stringify(manifest)}\n`);
    const key = crypto.generateKeyPairSync('ed25519');
    const publicKey = path.join(root, 'product-public.pem');
    fs.writeFileSync(publicKey, key.publicKey.export({ type: 'spki', format: 'pem' }));
    fs.writeFileSync(path.join(closure, 'voboost.json'), manifestBytes);
    fs.writeFileSync(
        path.join(closure, 'voboost.json.sig'),
        crypto.sign(null, manifestBytes, key.privateKey)
    );
    const catalogSignature = path.join(root, 'catalog-role.sig');
    const installSignature = path.join(root, 'install-role.sig');
    const nativeSignature = path.join(root, 'native-role.sig');
    fs.writeFileSync(
        catalogSignature,
        crypto.sign(
            null,
            Buffer.from('voboost-role-trust-fixture-v1:release-catalog\n'),
            key.privateKey
        )
    );
    fs.writeFileSync(installSignature, Buffer.alloc(64, 1));
    fs.writeFileSync(nativeSignature, Buffer.alloc(64, 2));
    const executable = path.join(root, 'voboost-installer');
    const elf = Buffer.alloc(64);
    Buffer.from([0x7f, 0x45, 0x4c, 0x46, 2, 1, 1]).copy(elf);
    elf.writeUInt16LE(3, 16);
    elf.writeUInt16LE(62, 18);
    fs.writeFileSync(executable, elf, { mode: 0o755 });
    return {
        root,
        closure,
        publicKey,
        executable,
        manifest,
        fixtureSigningKey: key.privateKey,
        roleFixtureSignatures: [catalogSignature, installSignature, nativeSignature] as const,
    };
}
