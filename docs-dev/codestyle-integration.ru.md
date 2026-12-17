# Оформление кода Voboost

[English](codestyle-integration.md) | **Русский**

Общие правила находятся в [config](../config). Корневой [EditorConfig](../.editorconfig) действует во всех компонентах. В `src/agents` и `src/inject` ссылки `.clang-format` и `.clang-tidy` ведут к `config/config-clang-*.cfg`. Проверки читают конфигурацию из этого репозитория.

Пример пути в Gradle из `src/app` или `src/agents`: `rootProject.file("../../config/config-versions.properties")`. Набор правил включает [Gradle](../config/config-codestyle.gradle), [Checkstyle](../config/config-checkstyle.xml) и [Spotless](../config/config-spotless.gradle). Не подключайте дополнительную сборку или внешний пакет npm.

Установщик использует [ESLint](../config/config-eslint.mjs) и [Prettier](../config/config-prettier.mjs) через свои настройки. Выполните из корня:

```sh
make init
npm --prefix src/installer run lint:check
npm --prefix src/installer run format:check
```

[MIT](../licenses/codestyle/LICENSE).
