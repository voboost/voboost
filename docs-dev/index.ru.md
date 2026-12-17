# Документация разработчика

[English](index.md) | **Русский**

## Первое знакомство

1. Найдите сценарий в [руководстве пользователя](../docs-user/index.ru.md) и его владельца в [репозитории](repository.ru.md)
2. Подготовьте инструменты и выполните [`make init`](build.ru.md) из корня продукта
3. Выберите [проверки](testing.ru.md). Для модульных тестов на компьютере используйте `make test`, для документации — `npm --prefix tools run docs:check` с [внешним эталоном](repository.ru.md)
4. Перед правкой прочитайте [как внести изменение](contributing.ru.md) и [правила оформления](codestyle-integration.ru.md)

[Архитектура](architecture.ru.md) объясняет распределение ответственности, [контракты](contracts.ru.md) — форматы и пределы, [безопасность](security.ru.md) — кому доверять при передаче данных. Термины собраны в [словаре](../GLOSSARY.ru.md).

## Работа над компонентом

| Компонент | Основная страница | Смежные контракты | Что проверять |
| --- | --- | --- | --- |
| Android-приложение | [Приложение](application.ru.md) | [Контракты](contracts.ru.md), [Файлы](storage.ru.md), [Логи](logs.ru.md) | [Тестирование](testing.ru.md) |
| Агент | [Разработка агента](agent-development.ru.md) | [Среда агентов](agents-runtime.ru.md), [Статус агентов](agents-status.ru.md) | метаданные, контракт, жизненный цикл и очистка |
| Вкладка Voboost | [Агент `settings`](agent-settings.ru.md) | [Контракты](contracts.ru.md), [Удаление](uninstall.ru.md) | представление состояния, ABI ресурсов, жизненный цикл интерфейса и запрос удаления |
| Системная часть | [Системная часть](native.ru.md) | [Контракты](contracts.ru.md), [Безопасность](security.ru.md) | допуск, откат `ptrace`, ABI, время жизни FD и JNI, очистка |
| Системная операция | [Установка](install.ru.md), [Обновления](updates.ru.md), [Восстановление](restore.ru.md), [Удаление](uninstall.ru.md) | [Файлы](storage.ru.md), [Безопасность](security.ru.md) | точки прерывания, идемпотентность, откат и конечный результат |
| Установщик | [`src/installer`](installer.ru.md) | [Контракты](contracts.ru.md), [Выпуск](release.ru.md) | равенство GUI и CLI, фиксированные команды, переподключение и проверка артефактов |
| Выпуск и CI | [Выпуск](release.ru.md), [CI](ci.ru.md) | [Сборка](build.ru.md), [Безопасность](security.ru.md) | готовность, подпись, происхождение, продвижение и отсутствие пересборки |

## Что считать подтверждением

Статус в [каталоге](agents-status.ru.md) описывает исходники. В каталоге есть ссылки на документы отдельных агентов и непроверенные требования. Не выводите из статуса состав конкретного пакета или результат испытаний. [Снимок beta0](beta0-state.ru.md) относится только к тому этапу.

При смене протокола найдите владельца схемы, обновите отправителя и всех получателей. Проверьте допустимые и повреждённые сообщения, предел размера и несовпадение версий. Пересоздайте производные файлы штатным генератором. Укажите, какую ревизию и какой комплект проверили и в какой среде.

## Компоненты интерфейса и примеры

- [Voboost Components](components.ru.md)
- [Архитектурные решения компонентов](components-architecture-decisions.ru.md)
- [Визуальная проверка компонентов](components-visual-testing.ru.md)
- [Java — примеры](components-demo-java.ru.md)
- [Kotlin — примеры](components-demo-kotlin.ru.md)
- [Compose — примеры](components-demo-compose.ru.md)
- [Pixel — примеры](components-demo-pixel.ru.md)

## Ресурсы, лаунчер и приборка

- [Инструменты переводов](translation-tooling.ru.md)
- [Исходные данные для отступов компонентов](component-spacing.ru.md)
- [Проверка клиента лаунчера](launcher-client-probe.ru.md)
- [Шрифты приборки](cluster-font-runtime.ru.md)
- [Визуальная проверка предупреждения пешеходов на приборке](cluster-pw-visual-observer.ru.md)
- [Зависимости системной части](native-dependencies.ru.md)
- [Входные файлы компоновщика QNX](cluster-link-inputs.ru.md)

## Установщик

- [Темы и стили установщика](installer-themes.ru.md)
- [Интернационализация (i18n)](installer-i18n.ru.md)
- [Сборка и распространение](installer-build.ru.md)
- [Чек-лист реализации](installer-implementation-checklist.ru.md)
- [Обработка ошибок](installer-error-handling.ru.md)
- [Конфигурация Tauri](installer-tauri-config.ru.md)
- [Диагностика проблем](installer-troubleshooting.ru.md)
- [Контракт выпуска компонентов](installer-cross-repository-release-contract.ru.md)
- [Приёмка нативного GUI](installer-gui-acceptance.ru.md)
- [Минимальная приёмка GUI beta1](installer-gui-test-cases.ru.md)
- [Прямой ADB для macOS](installer-native-adb.ru.md)
- [Ресурсы ADB установщика](installer-adb-resources.ru.md)
- [Защищённое сопряжение приборки](installer-cluster-pairing.ru.md)

## Локальная разработка

- [Пересобрать и установить изменённый Voboost](build-modified.ru.md)
- [Voboost Code Style](codestyle-integration.ru.md)
- [Журнал резервирования отправки Voyemu](voyemu-journal.ru.md) — отдельный компонент хоста и его ограничения
