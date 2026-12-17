# Исходные данные для отступов компонентов

[English](component-spacing.md) | **Русский**

Класс отступов для штатных настроек создаётся из проверенных снимков исходников компонентов в [`tools/component-spacing`](../src/agents/tools/component-spacing). Это входы сборки; их View не компилируются и не загружаются в Settings. `provenance.json` фиксирует исходные пути и контрольные суммы снимков.

[Java-генератор](../src/agents/tools/java/ru/voboost/spacing/ComponentSpacingGenerator.java) проверяет фиксированный набор, извлекает точные объявления и правила для флажка с описанием и без него, отклоняет отсутствующие, неоднозначные или изменённые входы. Обычная генерация не требует копии репозитория компонентов.

Из `src/agents` выполните:

```sh
./gradlew --offline generateComponentSpacing verifyComponentSpacing
./gradlew --offline :test --tests ru.voboost.ui.qinggan.ComponentSpacingProvenanceTest
./gradlew --offline :stubs:settings:testReleaseUnitTest --tests ru.voboost.ui.qinggan.SectionSpacingTest
```

`compileJava` запускает генератор перед компиляцией. Результат — `build/generated/sources/componentSpacing/ru/voboost/ui/qinggan/ComponentSpacing.java`; вручную его не редактируют. Проверки охватывают извлечение значений, байты результата и измерения тестовой разметки. Проверки на компьютере не заменяют снимки интерфейса и приёмку на оборудовании. Сохраняйте исходные снимки `_1original.png`.

При намеренном изменении значений сначала сопоставьте изменения снимков и сведений об их происхождении с фактическими исходниками компонентов. Генератор Java поддерживает `--verify-source <components>` и `--refresh <components>` вместе с `--project <agents>`; задача Gradle запускает только генерацию, а не обновление снимков.

Снимки сохраняют вложенные [лицензию Apache 2.0](../src/agents/tools/component-spacing/LICENSE) и [NOTICE](../src/agents/tools/component-spacing/NOTICE); они не заменяют лицензию кода агентов. См. [компоненты](components.ru.md), [разработку агентов](agent-development.ru.md) и [проверки](testing.ru.md).
