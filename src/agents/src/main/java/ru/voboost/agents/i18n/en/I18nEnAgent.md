# English language

**English** | [Русский](I18nEnAgent.ru.md) | [Agent catalog](../../../../../../../../../../docs-dev/agents-status.md)

Agent: i18n-en
Status: stable
Target processes: com.qinggan.app.setting | com.qinggan.app.launcher | com.qinggan.systemui | com.qinggan.media

## Compatibility

chip = 8155
vehicle = free
android = 9 | 11
powertrain = ev | hybrid
market = china

## Purpose

The agent corrects reviewed Chinese text left in the stock English interface. It preserves existing English wording, including English entries in mixed arrays. English and Russian support can run together. Choose the display language separately in stock Settings.

## Implementation

The existing `english.xml` dictionaries under `src/agents/src/i18n/ru` supply only corrections selected against effective native English. `english-native.xml` and `english-delta-ledger.json` retain bounded source baselines and native English witnesses. Local default/English aliases are resolved; unverified configuration qualifiers or external references are excluded. Strings, textual arrays and English one/other plurals use compiled exact readback. Six nonempty profiles contain 102 correction resources: Setting A11 (1), Launcher A9/A11 (18/22), SystemUI A9 (13), Media A9/A11 (25/23). Eight empty profiles produce no overlay. A missing or incompatible owner does not block another owner.

Each correction overlay has separate EN artifact, package and journal identities. Russian outputs contain only `values-ru`, retaining their prepared English fallback inside that configuration. They do not install the full English dictionary. Root owns signed delivery, compatibility probes, enable and cleanup; agent activation alone does not admit resources. Before EN enable or fresh rebind root disables its own EN candidates, and the agent checks actual unoverlaid English values against the exact immutable ledger. Still-cached applied corrections remain pending and cannot become native proof. Current English readback requires the actual owner locale to be English.

Setting A9 has no prepared resource delta and can report explicit `handler-only` readiness for the locale guard and system observation. SystemUI A11 and other zero matches have no prepared delta; this makes no claim that their whole native English interface is free of Chinese text. Resource readiness and handler readiness are separate.

Both language agents share one owner for the stock language controls and presenter. Chinese and English remain native selections, admitted Russian has English fallback, and unknown entries fall back to English instead of Chinese. Where the platform supports its own Russian/Arabic pair, verify both lists and preserve native handling. Registration never selects a language. Disabling English corrections preserves both the current selection and Russian support.

Do not extend that rule to launched apps. The Launcher window handler applies the system locale list only when Russian support is enabled and `ru` is first. When leaving that mode it restores the original list only if the activity still uses the value it applied.

## Verification boundary

Host tests and source metadata do not establish A9/A11 OMS/idmap, skin resource lookup, actual Binder configuration delivery, cached screen refresh, restart or cleanup. These need the delivered artifact and separate runtime verification. QNX English remains native; this agent does not replace its English slot.

## What still needs verification

Switch the stock language without enabling the Russian agent. Compare the native baseline without our corrections to a fresh read after activation. Preserve already English strings, array entries and plural forms. See [translation tooling](../../../../../../../../../../docs-dev/translation-tooling.md) for the source inventory.
