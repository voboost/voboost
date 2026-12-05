import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import Ajv2020 from "ajv/dist/2020.js";

const readJson = (path: string) =>
  JSON.parse(readFileSync(new URL(`../../release/${path}`, import.meta.url), "utf8"));
const validate = new Ajv2020({ strict: true, strictTypes: false, strictRequired: false }).compile(
  readJson("voboost.schema.json"),
);

const digest = "a".repeat(64);
const englishProfiles = [
  ["setting-a11", "com.qinggan.app.setting", "setting.a11"],
  ["launcher-a9", "com.qinggan.app.launcher", "launcher"],
  ["launcher-a11", "com.qinggan.app.launcher", "launcher.a11"],
  ["systemui-a9", "com.qinggan.systemui", "systemui"],
  ["media-a9", "com.qinggan.media", "media"],
  ["media-a11", "com.qinggan.media", "media.a11"],
];

function manifestWithResource(locale: string, profile: string, targetPackage: string, overlayPackage: string) {
  const prefix = `resource-i18n-${locale}-${profile}`;
  const owner = `i18n-${locale}`;
  const coverageLedger = { file: `${prefix}.json`, size: 1, sha256: digest };
  const apk = {
    role: "resource-apk",
    activation: "agent-generation",
    file: `${prefix}.apk`,
    size: 1,
    sha256: digest,
    packageName: overlayPackage,
    versionCode: 1,
    certificateSha256: digest,
    resource: { owner, locale, targetPackage, compatibilitySchema: 1, overlayPackage, coverageLedger },
  };
  const ledger = { role: "resource-ledger", activation: "agent-generation", ...coverageLedger };
  const manifest = readJson("fixtures/voboost/valid/minimal.json");
  manifest.artifacts.push(apk, ledger);
  return { manifest, apk, ledger };
}

test("product schema admits the six Android English resource profiles and preserves Russian support", () => {
  for (const [profile, targetPackage, overlay] of englishProfiles) {
    const { manifest } = manifestWithResource("en", profile, targetPackage, `ru.voboost.translation.${overlay}.en`);
    assert.equal(validate(manifest), true, `${profile}: ${JSON.stringify(validate.errors)}`);
  }
  const { manifest } = manifestWithResource("ru", "launcher-a9", "com.qinggan.app.launcher", "ru.voboost.translation.launcher");
  assert.equal(validate(manifest), true, JSON.stringify(validate.errors));
});

test("product schema rejects unknown English profiles and inconsistent English APK metadata", () => {
  const example = () => manifestWithResource("en", "launcher-a9", "com.qinggan.app.launcher", "ru.voboost.translation.launcher.en");
  const mutations: [string, (value: ReturnType<typeof example>) => void][] = [
    ["unknown APK profile", ({ apk }) => { apk.file = "resource-i18n-en-launcher-a10.apk"; }],
    ["unknown ledger profile", ({ ledger }) => { ledger.file = "resource-i18n-en-launcher-a10.json"; }],
    ["wrong owner", ({ apk }) => { apk.resource.owner = "i18n-ru"; }],
    ["wrong locale", ({ apk }) => { apk.resource.locale = "ru"; }],
    ["wrong target", ({ apk }) => { apk.resource.targetPackage = "com.qinggan.media"; }],
    ["wrong overlay", ({ apk }) => { apk.resource.overlayPackage = "ru.voboost.translation.launcher.a11.en"; }],
    ["wrong APK package", ({ apk }) => { apk.packageName = "ru.voboost.translation.launcher.a11.en"; }],
    ["wrong ledger reference", ({ apk }) => { apk.resource.coverageLedger.file = "resource-i18n-en-launcher-a11.json"; }],
    ["English QNX ledger", ({ ledger }) => {
      Object.assign(ledger, { role: "qnx-resource-ledger", file: "qnx-resource-i18n-en-launcher-a9.json", abi: "qnx-aarch64" });
    }],
  ];
  for (const [name, mutate] of mutations) {
    const exampleWithMutation = example();
    mutate(exampleWithMutation);
    assert.equal(validate(exampleWithMutation.manifest), false, name);
  }
});
