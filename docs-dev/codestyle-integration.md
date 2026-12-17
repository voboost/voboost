# Voboost code style

**English** | [Русский](codestyle-integration.ru.md)

Shared rules live in [config](../config). The root [EditorConfig](../.editorconfig) applies to all components. In `src/agents` and `src/inject`, `.clang-format` and `.clang-tidy` link to `config/config-clang-*.cfg`. Checks read those local rules.

An example Gradle path from `src/app` or `src/agents` is `rootProject.file("../../config/config-versions.properties")`. The rules include [Gradle](../config/config-codestyle.gradle), [Checkstyle](../config/config-checkstyle.xml) and [Spotless](../config/config-spotless.gradle). Do not add another build or an external npm package.

Installer settings import [ESLint](../config/config-eslint.mjs) and [Prettier](../config/config-prettier.mjs). Run from the product root:

```sh
make init
npm --prefix src/installer run lint:check
npm --prefix src/installer run format:check
```

[MIT](../licenses/codestyle/LICENSE)
