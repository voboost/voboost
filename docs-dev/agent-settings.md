# `settings` agent and the Voboost tab

**English** | [Русский](agent-settings.ru.md)

The [settings agent](../src/agents/src/main/java/ru/voboost/agents/settings/SettingsAgent.md) describes a panel for `com.qinggan.app.setting`. The [Qinggan executor](../src/agents/src/main/java/ru/voboost/ui/qinggan/QingganExecutor.md) attaches it to the stock menu, creates controls and handles dialogs. No separate settings app is involved.

## Ownership

Publish the panel only after receiving confirmed daemon state. A missing reply does not mean the user disabled every feature. The tab never reads `/data/voboost`, DEX or manifests directly. If stock resources match ambiguously or binding is incomplete, remove the controls created so far and report the reason.

## Selection, persistence and application

1. Show the latest choice immediately. Prevent duplicate submissions while waiting for a reply. On delivery failure, retain the checkbox selection for retry and show the error.
2. Match the reply to the request and `userRevision`. A late reply cannot undo newer input. After a lost reply, read back the owner's state without creating a new input.
3. Distinguish a saved choice from a running feature. The header sends one `group` change for `groups/<group-id>`. It is not a summary of the checked rows. Switching a section off preserves individual choices. Reopening it does not select everything.

Enabling one keyboard excludes its alternative through the catalog's `disables` relation. Read both choices back after the save without overwriting newer input. This restriction does not apply to the translation agents themselves.

## System language

The [panel](../src/agents/src/main/java/ru/voboost/agents/settings/SettingsPanelSpec.java) starts with version and startup mode. English localization (`i18n-en`, `keyboard-en`) and Russian localization (`i18n-ru`, `keyboard-ru`, `font-cyrillic`) follow. Nonempty Vehicle, Interface, Cluster, Media and System sections come next. The panel defines an Unstable section between Cluster and Media, but the `release` build has no rows for it, so it does not appear. [Uninstall](uninstall.md) comes last.

The two groups control features independently and do not change the system language. [SettingsLocalizationSectionsTestUnit](../src/agents/src/main/java/ru/voboost/agents/settings/SettingsPanelSpec.test/SettingsLocalizationSectionsTestUnit.java) checks group membership and order, titles in three languages and that selecting a feature does not enable the entire section.

Grouping does not change catalog categories. Choose the language in stock settings. After Android configuration changes or `ACTION_LOCALE_CHANGED`, reread it. Russian labels need an available translation provider, otherwise they use English. This is separate from changing the system locale. For an unknown language, the [shared handler](../src/agents/src/main/java/ru/voboost/agents/i18n/I18nSettingsLocale.java) can request English through `LocalePicker`, verify the entire system list and update the radio and preferences itself. Manual EN/ZH setter calls pass through. Testing only the original presenter branch does not verify this path.

## Verification

Check [section order and row uniqueness](../src/agents/src/main/java/ru/voboost/agents/settings/SettingsPanelSpec.test/SettingsSectionsTestUnit.java), [keyboard conflicts](../src/agents/src/main/java/ru/voboost/agents/settings/SettingsMutations.test/SettingsKeyboardChoiceTestUnit.java) and [save receipts](../src/agents/src/main/java/ru/voboost/agents/settings/SettingsMutations.test/SettingsMutationsSavedTestUnit.java). On the target system separately check theme and language changes, geometry, tab recreation, write failures, restart and disappearance after removal. Rendering alone cannot prove persistence.

For the integration check use a kit with English labels, metadata and resources built from one consistent revision. In one run keep both translations selected, switch keyboards in both directions, then turn a section off and back on. Compare the child settings at the owner and on the tab. A save receipt does not establish that both translations ran in the stock processes.

## Related pages

- [Agent runtime](agents-runtime.md)
- [Application](application.md)
- [Contracts](contracts.md)
- [Testing](testing.md)
