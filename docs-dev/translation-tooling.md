# Translation tooling

**English** | [Русский](translation-tooling.ru.md)

The `src/agents` Gradle build uses Java for translation generation, resource selection and validation. The [tools](../src/agents/tools/java/ru/voboost/i18n) and [tests](../src/agents/tools/java-test/ru/voboost/i18n) use Java 17, JDK XML and ZIP APIs and the existing `org.json` dependency. They are not packaged in the Android DEX or resource APK.

Run from `src/agents` with its SDK/JDK configuration:

```sh
./gradlew --offline testI18nResources
./gradlew --offline buildI18nResources
```

`buildI18nResources` runs when `i18n-ru` is selected. Explicit inputs declare A9/A11 profiles for `setting`, `launcher`, `vehiclesetting`, `settingnetwork`, `systemui`, `bluetoothphone` and `media`. Each profile under [`i18n/ru`](../src/agents/src/i18n/ru) supplies `strings.xml`, `english.xml`, `AndroidManifest.xml` and `completion-ledger.json`. The build verifies exact resource inventory/counts, readback, compatibility contract, English key parity and a code-free mutable overlay targeting the ledger's package.

`build/i18n-resources/` contains unsigned `resource-i18n-ru-<profile>.apk`, paired JSON ledgers and `resource-artifacts.json`. Each RU APK contains only `values-ru`, including prepared English fallback for untranslated Russian entries. The full `english.xml` remains an authoring/fallback input and is not installed as a custom English localization. RU actual-English witnesses in the paired ledger refer to unchanged native English strings. Product closure signing supplies authenticity; generation does not sign or admit resources at runtime.

`buildI18nEnglishResources` uses bounded `english-native.xml` snapshots and `english-delta-ledger.json` to select only prepared corrections to effective native English text that still contains Chinese characters. Local aliases and default/English fallback are resolved; external references and unverified configuration-dependent candidates are excluded. Compilation/readback preserves already English string wording and English leaves of mixed text arrays and one/other plurals. The six nonempty profiles are Setting A11, Launcher A9/A11, SystemUI A9 and Media A9/A11 (102 resources). Empty profiles produce no dummy overlay. Distinct EN identities and exact typed native/post readback keys accompany each output. The combined schema 2 index declares fourteen RU and six EN pairs. Native baseline verification runs after root has disabled its own EN overlays; cached corrections cannot count as native proof. Compatibility remains an actual owner-local Resources probe, without APK/firmware fingerprints.

The generator supports styled mixed XML, strings, generic/string arrays and plurals. It preserves mixed-text whitespace and namespace inheritance, disables external XML entities, and validates positional formats, array counts, plural quantities, reference closure and English fallback. Fallback requires explicit English input. A small admission subset cannot establish a complete owner; historical `src/i18n/ru/settings-a9.xml` is only such a probe.

The [compiler tests](../src/agents/tools/java-test/ru/voboost/i18n/I18nEnglishBuildTest.java) compare the Russian values with an RU-only build. Despite the historical test name there must be no English configuration in that APK. The separate correction APK has English only. Neither may contain a default or Chinese configuration. Removing the last correction also removes the previously generated EN pair. Missing English data, missing or extra keys, a changed type, format or array length, or an inconsistent correction inventory must fail before compilation. Excluding an unsupported candidate during selection is different from accepting a malformed build input.

Compatibility uses concrete methods, resource types, indexed format contracts and actual readback. APK/firmware digests, including ledger values, must not choose compatibility. Retained source-provenance records are historical evidence, not an allowlist.

QNX generation is separate; replace the manifest path with the actual input:

```sh
./gradlew --offline buildI18nQnxResources -PvoboostQnxLocaleInputs=path/to/manifest.json
```

The manifest names actual stock roots or QNX image inputs and bundle selections, as parsed by [KzbProductionBuild](../src/agents/tools/java/ru/voboost/i18n/kzb/KzbProductionBuild.java). It writes pack/ledger pairs and `qnx-resource-artifacts.json` under `build/i18n-qnx-resources/`; it does not sign, stage or activate them.

A host build does not establish Android overlay admission, lookup in ordinary/skin contexts, cleanup, restart invalidation, early startup cleanup or QNX acknowledgement. Android ledgers currently retain `admission=unverified` and `runtimeApplied=false`. See the [agent's local documentation](../src/agents/src/main/java/ru/voboost/agents/i18n/ru/I18nRuAgent.md), [agent development](agent-development.md) and [testing](testing.md).

## Check language and resource lifetime

Check resources in each owning process, not just in Settings. Verify names, types, references, format arguments and actual values in BluetoothPhone, Media, SettingNetwork, Launcher, VehicleSetting and SystemUI. For BluetoothPhone check base values as well as English resources. For Media resolve aliases, keep data unchanged and match each plural form to its actual arguments. For SettingNetwork preserve array order and verify the language of each element. A `values-en` qualifier does not prove English wording. If a value is still Chinese, translate its reviewed source meaning. Preserve font family names, the status-bar component class and native language names. The overheating warning must retain both voice-output and touch restrictions.

For each Setting version check the complete `english.xml` against actual stock resources. Trace the value selected for English for every key, including fallback to base resources. Distinguish reviewed corrections from source values. A language probe does not replace the full inventory.

The [builder test](../src/agents/tools/java-test/ru/voboost/i18n/I18nEnglishBuildTest.java) compares a small fixture with a Russian-only build and checks rejection before compilation for a missing file or changes to keys, types, array length or format arguments. For the complete kit compare all compiled types, counts and values with each owner’s inventory. Compare RU against a Russian-only baseline. EN corrections must remain in a separate package and preserve verified stock strings.

On Android 9 and 11 trace the selection in Setting, system configuration over Binder, OMS registration, regular and skin resources in each process and rendered labels. Test RU and EN separately and together, preserving Chinese. For an unsupported locale trace fallback to English through to the visible screen. A read with English or an unknown locale forced does not establish that transition. Recheck locale, registration and accessibility after restart, rollback and disable.

For the RU profile’s [actual English check](../src/agents/src/main/java/ru/voboost/agents/i18n/ru/I18nRuResourceProbe.java), compare 1 to 64 strings from the signed inventory with the process’s own `Resources`. The first language must be `en` before and after the read. Reject a type or text mismatch. A match covers only these strings, not the whole UI.

Check the [package, profile and overlay](../src/agents/src/main/java/ru/voboost/agents/i18n/ru/I18nRuAdmission.java) and [configuration change callbacks](../src/agents/src/main/java/ru/voboost/agents/i18n/ru/I18nRuOwnerCapabilities.java) in the actual process. For example, SettingNetwork’s package `com.qinggan.app.settingnewwork` differs from its class namespace `com.qinggan.app.settingnetwork`. Matching methods do not establish resource delivery or a visible refresh.

Exercise Launcher, an open VehicleSetting tab and dialog, BluetoothPhone calls, the separate Media process and SettingNetwork lists. In SystemUI check the clock and an actual outdoor PM2.5 update after attachment. Changing the prefix must preserve the reading, quality level and text spans. Verify restoration of the stock label. Late attachment does not establish immediate redraw. A11 decompiled material is not the original APK and cannot establish runtime registration.

For each [Russian resource probe](../src/agents/src/main/java/ru/voboost/agents/i18n/ru/I18nRuAdmission.java) accept one or two distinct complete variants of the same target package, generation and probe revision. Bind the batch to the actual process and require current replies for all candidates and exactly one match. Mixed processes, duplicates, stale tickets, no match or multiple matches do not authorize a change. Resource-only owners use their own resources and cannot install the Setting language picker or publish the global locale.

Admission requires the complete signed inventory but each process confirms only its own resources. Do not start a lazy process for the sake of proof or block verified Setting controls while another owner has not started. Full coverage is a separate observation. Setting retains system language selection. A signed inventory failure revokes every owner’s admission. A late cancelled result cannot restore it. Require new readbacks after repair. Do not equate one owner’s lack of an optional English correction with corruption of the entire inventory.

Before cleanup authenticate the entire owned collection. With no resource packages, do not request a resource reboot. Otherwise remove the verified set before the single resource reboot. Do not publish a final receipt based on a partial absence check.

Historical four- and six-profile sets were expansion stages, not additional packages. For all fourteen RU profiles, test failure on the last two: one remaining registration blocks completion. Restore the native locale once per pass. After reboot check each file, package and registration for absence without requesting another reboot on replay. Verify EN separately. Compilation alone proves none of these results.

From `src/agents`, run `./gradlew testI18nResources`. This [Gradle task](../src/agents/build.gradle.kts) checks translation inventory, resource contracts and deterministic compilation. Both `check` and `testUnit` include it. If you use `--tests`, confirm which methods ran in the JUnit report and do not report the subset as a full run.

For Media keep `other` and the numeric argument in any added Russian `few` and `many` forms. Reject a donor that changes call state, action, placeholder or protocol data even if the key matches.
