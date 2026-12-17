# Russian language

**English** | [Русский](I18nRuAgent.ru.md) | [Agent catalog](../../../../../../../../../../docs-dev/agents-status.md)

Agent: i18n-ru
Status: stable
Target processes: com.qinggan.app.setting | com.qinggan.app.launcher | com.qinggan.app.vehiclesetting | com.qinggan.app.settingnewwork | com.qinggan.systemui | com.qinggan.bluetoothphone | com.qinggan.media

## Compatibility

chip = 8155
vehicle = free
android = 9 | 11
powertrain = ev | hybrid
market = china

## Purpose

Adds Russian to the native language selection only after root-owned resource admission. It does not choose Russian automatically. English and Chinese remain native choices; an unknown locale falls back to English.

## Current implementation

Resource components and completion ledgers are prepared for seven Android owners on A9/A11; exact inputs and commands are in the [translation tooling guide](../../../../../../../../../../docs-dev/translation-tooling.md). Compatibility uses actual controller methods, resource types, format contracts and resource readback, never an APK or firmware fingerprint. Root owns signed overlay delivery, idmap, context readback and early cleanup. Delivered-artifact integrity remains separate from compatibility. The agent reads its immutable registered coverage ledger and probes target resources without opening package files or accepting artifact fingerprints in admission; root verifies the delivered overlay before enable and resource readback. A five-key admission probe cannot publish Russian. Native controls retain OEM geometry, typography and animation.

Locale changes use the platform controller; readback directly queries ActivityManager configuration without LocalePicker's JVM fallback. Actual known locale observations use an authenticated generation-fenced event for root and QNX. No CAN language extension or English QNX slot replacement is performed.

Russian overlays supply only `values-ru`, including prepared English fallback for untranslated entries. They do not replace stock English with the full dictionary. Use unchanged native English strings for comparison. The independent `i18n-en` agent corrects only reviewed Chinese remnants in English. Both can be enabled.

In Settings, one process-local owner handles the controller, presenter and signal methods for both languages and native fallback. Registration does not select a locale. Disabling Russian support switches an active Russian selection to English; disabling English corrections preserves the current locale.

If an Android resource owner restarts while the system remains Russian, root keeps its unique enabled signed RU overlay and issues a new readback bound to the new process epoch. The restarted agent checks controller capabilities, the full native English resource contract and Russian readback again before admission. A missing, changed or ambiguously enabled overlay cannot reuse the old admission. New RU activation and English deltas retain the ordinary native-baseline preflight.

On QNX, stopping before any private `addKzbFile` attempt detaches the view selector while preserving the confirmed EN/ZH selection, so the next ON can initialize it again. A failed detach or an attempted private pack load still requires an owner restart; selecting a builtin dictionary does not prove private packs were unloaded.

## Limitations

Metadata classifies the agent as stable; this does not establish runtime admission. Completion ledgers retain admission=unverified and runtimeApplied=false. Host checks do not prove RRO admission, ordinary/skin readback, early cleanup or QNX acknowledgement. A9/A11 need separate runtime checks. Removing injection needs a fresh target process; root cleanup remains a separate acknowledged transaction.

## What still needs verification

Exercise language changes in each process independently. While VehicleSetting is inactive, do not infer its behavior from Setting. Test fallback for an unknown language. In SystemUI the [PM2.5 handler](I18nRuSystemUiPm25.java) changes only the leading `车外` after a successful OEM update with a nonnegative value and a Russian receiver locale. Neither temperature nor measurement changes. Recheck stock rendering after switching away or stopping. Check SystemUI [resources](../../../../../../../../../../docs-dev/translation-tooling.md) through refresh and rollback. On stop, replay the last observed integer for each retained view through the stock method. Check suffix, spans, color and visibility after a real update. An already visible view with no observed update is not proof. Incomplete cleanup requires a process restart.

The [clock guard](I18nRuSystemUiLocale.java) runs only in SystemUI. When the clock declares neither override it installs no hook. An incomplete pair fails the probe. It suppresses the clock override only for a Russian request in a Russian configuration. While active it preserves Chinese and English and maps other unsupported languages to English for this process. On close it restores the default saved before the first write, not necessarily the latest configuration. Check a language change between those events.

In VehicleSetting verify the activity, active fragments, open dialog and duration control. The floating-point route also needs the Energy callback. The [resource probe](I18nRuResourceProbe.java) compares three samples in English and `zz-ZZ` contexts. That does not establish a real language change. For that, observe the stock selection, system configuration and the owner’s actual English resources before and after delivery.
