# Voboost Components

Отдельная библиотека воспроизводит интерфейс настроек Voyah Free и Dreamer на Android 9 и 11. Она не рассчитана на Passion, Courage или HarmonyOS. В основе — ядро на Java, вспомогательные функции Kotlin и обёртки Compose.

[English](components.md) | **Русский**

Здесь описана отдельная библиотека `voboost-components`, а не состав установщика. Ссылки на код и команды демо относятся к [закреплённой ревизии](repository.ru.md) библиотеки. Для модульных тестов продукта `make init` готовит только эталоны. Для проверки всей документации нужен полный чистый каталог библиотеки.

## Зачем

Эталонный экран настроек имеет фиксированный размер 1920 × 720 пикселей. Компоненты используют эти размеры вместо адаптивной разметки. Сравнение снимков не гарантирует полного совпадения на каждой машине и не проверяет доступность. Состояние приложения восстанавливает вызывающий код.

## Архитектура

Одно ядро на Java, три слоя доступа:

```
Слой 3 — Compose     Component.compose.kt   @Composable fun Component(...)
Слой 2 — Kotlin      ComponentFactory.kt     fun component(...) { ... }
Слой 1 — Java        Component.java          Component.create(...).build()
```

- **Слой 1 (ядро на Java и Builder)**: отрисовка, обработка касаний, анимация, тема, локализация. Публичный API для приложений на Java
- **Слой 2 (Kotlin)**: фабрики и расширения используют средства построения Java. Набор функций зависит от компонента. Например, `addSelect` находится в `Section.kt`
- **Слой 3 (Compose)**: обёртка `@Composable` в `Component.compose.kt` подключает представление через `AndroidView`

Все слои используют одно ядро на Java. У компонентов нет общей базовой реализации или глобального хранилища темы и языка. Общие интерфейсы и утилиты — `IThemable`, `ILocalizable`, `Theme`, `Language`, `Font`, `I18nUtils`.

Обоснование см. в разделе [«Архитектурные решения»](components-architecture-decisions.ru.md).

## Компоненты

| Компонент | Описание | Документация |
|---|---|---|
| Screen | Корневой контейнер с обработкой подъёма экрана и переключением панелей | [Screen.ru.md](component-screen.ru.md) |
| Panel | Контейнер содержимого внутри экрана | [Panel.ru.md](component-panel.ru.md) |
| Tabs | Навигация по вкладкам с анимацией индикатора выбора | [Tabs.ru.md](component-tabs.ru.md) |
| Section | Сворачиваемая секция с заголовком и всплывающим окном | [Section.ru.md](component-section.ru.md) |
| Radio | Группа переключателей с горизонтальным выбором | [Radio.ru.md](component-radio.ru.md) |
| Button | Кнопка с жирным текстом, отступами и описанием | [Button.ru.md](component-button.ru.md) |
| Buttons | Группа кнопок с заголовком и настройкой каждой | [Buttons.ru.md](component-buttons.ru.md) |
| Checkbox | Флажок с меткой и анимированным переключателем | [Checkbox.ru.md](component-checkbox.ru.md) |
| Select | Колёсный выбор со всплывающим окном | [Select.ru.md](component-select.ru.md) |
| Text | Текст с выбором веса и цвета по роли | [Text.ru.md](component-text.ru.md) |
| Hint | Текстовая подсказка | [Hint.ru.md](component-hint.ru.md) |
| Dialog | Модальное окно с заголовком, сообщением и кнопками | [Dialog.ru.md](component-dialog.ru.md) |
| Popup | Всплывающее окно с заданным содержимым | [Popup.ru.md](component-popup.ru.md) |
| Toast | Уведомление с длительностью и кнопкой закрытия | [Toast.ru.md](component-toast.ru.md) |
| Font | Загрузчик шрифтов: обычный, жирный ASCII, жирный Unicode | [Font.ru.md](component-font.ru.md) |
| Theme | Перечисление тем: Free и Dreamer, светлая и тёмная | [Theme.ru.md](component-theme.ru.md) |
| Language | Перечисление языков (EN, RU) и утилиты локализации | [Language.ru.md](component-language.ru.md) |

## Быстрый старт

### Требования

- JDK 17 для сборки, исходный код и байт-код Java 11
- Android SDK API 28+ (compile SDK 34)
- Gradle 8.9 (через `./gradlew`)

### Сборка

Выполняйте команды из корня закреплённой версии библиотеки в рабочем каталоге для разработки, не из монорепозитория. `format` меняет исходники. Для проверки документации продукта нужен чистый каталог.

```bash
./gradlew build          # Собрать, проверить и протестировать (только release)
./gradlew format         # Исправить стиль автоматически (ktlint + Spotless)
./gradlew validate       # Тесты + ktlint + проверка Spotless
```

### Подключение

В демонстрационных приложениях библиотеки она подключается как корневой проект Gradle. Это не объявление зависимости для монорепозитория продукта.

```kotlin
// build.gradle.kts
dependencies {
    implementation(project(":"))
}
```

Слой 1 (Java):
```java
Button.create(context, theme, language, "OK", ButtonStyle.SECONDARY)
        .boldText(true)
        .build();
```

Слой 2 (фабрика на Kotlin):
```kotlin
val panel = panel(context, Theme.FREE_DARK, Language.EN) {
    compact(true)
    addSection(section)
}
```

Слой 3 (Compose):
```kotlin
Button(text = "OK", theme = Theme.FREE_LIGHT, language = Language.EN, boldText = true, onClick = {})
```

## Демо

| Демо | Язык | Зачем нужно |
|---|---|---|
| [demo-java](../../voboost-components/src/demo-java) | Java | Показывает `Builder` (слой 1) для приложений на Java |
| [demo-kotlin](../../voboost-components/src/demo-kotlin) | Kotlin | Показывает слои 1 и 2 из Kotlin без Compose |
| [demo-compose](../../voboost-components/src/demo-compose) | Kotlin | Показывает обёртки Compose (слой 3) и обновление по ключам |
| [demo-pixel](../../voboost-components/src/demo-pixel) | Java | Пиксельные тесты: сравнение со скриншотами с оборудования |
| [demo-java-cunba](../../voboost-components/src/demo-java-cunba) | Java | CunBA 3 — поток активации на Java |
| [demo-kotlin-cunba](../../voboost-components/src/demo-kotlin-cunba) | Kotlin | CunBA 3 — поток активации на Kotlin |
| [demo-shared](../../voboost-components/src/demo-shared) | Java | Общий контент, состояние и вспомогательные функции для всех демо |

Последние две команды устанавливают и запускают приложения на выбранном устройстве. Используйте только разрешённое тестовое устройство.

```bash
./gradlew demos           # Собрать все демо
./gradlew demosTest       # Протестировать все демо
./gradlew demosInstall    # Установить все демо на устройство
./gradlew demoJavaStart   # Запустить демо на Java на устройстве
```

## Тестирование

Тесты расположены рядом с компонентами (структура BEM): `Component.test/ComponentTestUnit.java` — логика, `ComponentTestVisual.java` — визуальная регрессия через Roborazzi.

```bash
./gradlew testUnit                        # Все unit-тесты
./gradlew testVisual                       # Все визуальные тесты
./gradlew testUnit --tests "*RadioTest*"   # Один компонент
./gradlew :demo-pixel:demoPixelVerify                 # Пиксельная регрессия против оборудования
```

Тест сравнивает заданную область со снимком из автомобиля (`_1original.png`) с допуском по каждому цветовому каналу. Снижение процента совпадения относительно сохранённого значения считается ошибкой. Проверьте и отчёты: если снимка нет, сравнение пропускается с сообщением. Если нет базового значения, текущий результат может сохраниться как новый ориентир. Ни то ни другое не доказывает совпадение. Не заменяйте оригиналы снимков.

## Как внести изменения

1. Прочитать [AGENTS.md](../../voboost-components/AGENTS.md) — правила и ограничения проекта
2. Храните ядро Java, доступные функции Kotlin, обёртки Compose и тесты рядом. Руководства по использованию находятся в `docs-dev` продукта
3. Все размеры — в пикселях (не dp), все hex-коды цветов — в нижнем регистре
4. После любого визуального изменения запустить `./gradlew :demo-pixel:demoPixelVerify`
5. Перед передачей в репозиторий запустить `./gradlew format`
6. Перед предложением изменений сверьтесь с [архитектурными решениями](components-architecture-decisions.ru.md)

## Версии сборки

| Компонент | Версия | Обоснование |
|---|---|---|
| JDK для сборки | 17 | Требуется для Gradle и AGP |
| Java (источник) | 11 | Байт-код для Android 9 и 11 |
| AGP | 8.2.2 | Зафиксированная версия плагина |
| Gradle | 8.9 | Зафиксированная версия wrapper |
| Kotlin | 2.0.21 | Плагин компилятора Compose |
| Compile SDK | 34 | Требование AndroidX |
| Min SDK | 28 | Android 9 (парк автомобилей) |
| Target SDK | 28 | Базовый уровень Android 9 |

Только release-сборка — вариант `debug` отключён. `./gradlew build` собирает один release-вариант для библиотеки и каждого демо.

## Лицензия

Apache License 2.0. См. [LICENSE](../../voboost-components/LICENSE).
