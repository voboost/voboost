# Репозиторий и исходники

[English](repository.md) | **Русский**

Один репозиторий `voboost` содержит все четыре компонента. Путь и Git-дерево каждого берутся из одного коммита продукта.

| Каталог или внешний проект | Ответственность |
| --- | --- |
| [`voboost`](..) | Версия продукта, `voboost.json`, `channel.json`, сборка выпуска и документация |
| [`src/app`](../src/app) | Фоновая доставка обновлений Android и замена APK |
| [`src/agents`](../src/agents) | Среда агентов на Java, генерация DEX и каталога, заглушки штатных приложений |
| [`src/inject`](../src/inject) | Демон с правами root, внедрение кода, системные операции, SELinux и общие контракты |
| [`src/installer`](../src/installer) | Установщик для Windows, macOS и Linux и связь по ADB |
| `voboost-site` | Четыре варианта сайта: две аудитории и два языка |
| `voboost-license` | Архив прежних лицензий; не входит в сборку выпуска |
| [`src/installer/branding`](../src/installer/branding) | Три оригинала SVG под лицензией продукта |
| [`config`](../config) | Общие правила `config-*` |

## Целевая структура

В `src/app` находятся корневой `src/` и одно Android-приложение. В нём нет `app/`, agent project и Node package.

В `src/agents` находятся корневые `src/main/java/ru/voboost/agents` и `ru/voboost/reflect`, а Android fixture subprojects — в `stubs/`. В нём нет верхнеуровневых `agents/`, `reflect/`, `ui/`, `ui-res/` и Node package.

`src/inject` сохраняет `daemon/`, `injector/`, `implant/`, каталоги системных программ, `selinux/` и `shared/`. Межбинарные контракты находятся в плоских модулях [`contract`](../src/inject/contract); package и binary демона называются `voboost-daemon`.

Проект Gradle в [`tests`](../tests/build.gradle.kts) координирует проверки. В `release/` находится отдельный пакет Rust. Сборки компонентов, их обёртки и lock-файлы остаются раздельными.

## Правила ссылок на исходники

Ссылки на код ведут в `../src/` относительно документа. Исключение — внешний тестовый вход `../voboost-components` относительно корня продукта. [Проверка](../tools/check-components.ts) требует точного URL, коммита, дерева и чистого checkout. Для проверки документации по другому абсолютному пути задайте `VOBOOST_DOCS_COMPONENTS_ROOT`. Этот вход не участвует в выпуске.

Обе проверки используют [одну ревизию](../tools/component-pin.ts). Для модульных тестов `make init` сохраняет два шрифта, два снимка экрана и данные о дереве. Отдельной команде `npm --prefix tools run docs:check` нужен полный чистый внешний репозиторий.

## Граница сборки

Оркестратор вызывает штатные команды компонентов на одной ревизии. См. [сборку](build.ru.md).

## Связанные страницы

- [Архитектура](architecture.ru.md)
- [Сборка](build.ru.md)
- [Контракты](contracts.ru.md)
- [Выпуск](release.ru.md)
