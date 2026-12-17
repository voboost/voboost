# Компонент Text

[Screen](component-screen.ru.md) | [Tabs](component-tabs.ru.md) | [Panel](component-panel.ru.md) | [Section](component-section.ru.md) | [Radio](component-radio.ru.md) | [Checkbox](component-checkbox.ru.md) | [Button](component-button.ru.md) | [Buttons](component-buttons.ru.md) | [Select](component-select.ru.md) | [Dialog](component-dialog.ru.md) | [Popup](component-popup.ru.md) | [Toast](component-toast.ru.md) | **Text** | [Hint](component-hint.ru.md) | [Font](component-font.ru.md) | [Theme](component-theme.ru.md) | [Language](component-language.ru.md).

[English](component-text.md) | **Русский**

`Text` расширяет штатный `TextView`. Он сам отображает подпись и не передаёт тему или язык дочерним элементам. Для подсказки с ручным переносом строк см. [Hint](component-hint.ru.md).

## Архитектура

- **[Text.java](../../voboost-components/src/main/java/ru/voboost/components/text/Text.java)** — отвечает за отрисовку текста, масштабирование и применение темы
- **[Text.compose.kt](../../voboost-components/src/main/java/ru/voboost/components/text/Text.compose.kt)** — Kotlin-обёртка для Compose + модель `TextData`

`Text` реализует `IThemable` и `ILocalizable`. Методы [`propagateTheme`](../../voboost-components/src/main/java/ru/voboost/components/text/Text.java#L115) и [`propagateLanguage`](../../voboost-components/src/main/java/ru/voboost/components/text/Text.java#L138) у него пустые.

## Использование

### Java

```java
// Статический текст
Text text = new Text(context);
text.setText("Hello World");
text.setTheme(Theme.FREE_LIGHT);
text.setRole(TextRole.CONTROL);
parentLayout.addView(text);

// Локализованный текст
Text localized = new Text(context);
localized.setText(Map.of(Language.EN, "Settings", Language.RU, "Настройки"));
localized.setLanguage(Language.EN);
localized.setTheme(Theme.FREE_LIGHT);
localized.setRole(TextRole.TITLE);
```

### Kotlin

```kotlin
val text = Text(context).apply {
    setText(mapOf(Language.EN to "Settings", Language.RU to "Настройки"))
    setLanguage(Language.EN)
    setTheme(Theme.FREE_LIGHT)
    setRole(TextRole.TITLE)
}
parentLayout.addView(text)
```

### Compose

```kotlin
// Простая строка
Text(
    text = "Hello World",
    theme = Theme.FREE_LIGHT,
    role = TextRole.CONTROL
)

// Локализованный
Text(
    text = TextData("settings", mapOf(Language.EN to "Settings", Language.RU to "Настройки")),
    language = Language.EN,
    theme = Theme.FREE_LIGHT,
    role = TextRole.TITLE
)
```

## API

### Java Custom View

```java
// Содержимое текста
void setText(Map<Language, String> localizedText)  // ключи — значения Language, не коды языков
void setText(CharSequence text)
void setText(CharSequence text, TextView.BufferType type)
CharSequence getText()

// Тема и роль
void setTheme(Theme theme)            // выбрасывает IllegalArgumentException при null
Theme getTheme()
Theme getCurrentTheme()
void setRole(TextRole role)           // выбрасывает IllegalArgumentException при null; TextRole.CONTROL, TextRole.TITLE
TextRole getRole()

// Локализация
void setLanguage(Language language)  // выбрасывает IllegalArgumentException при null
Language getLanguage()
Language getCurrentLanguage()        // переопределение ILocalizable (то же значение, что и getLanguage())

// Эти методы не передают свойства дальше: у текста нет дочерних элементов
void propagateTheme(Theme theme)     // IThemable: no-op
void propagateLanguage(Language lang) // ILocalizable: no-op
```

### Обёртка для Compose

```kotlin
// Локализованная версия
@Composable
fun Text(
    text: TextData,
    language: Language,
    theme: Theme,
    role: TextRole = TextRole.CONTROL,
    onViewCreated: ((Text) -> Unit)? = null
)

// Версия с простой строкой
@Composable
fun Text(
    text: String,
    theme: Theme,
    role: TextRole = TextRole.CONTROL,
    onViewCreated: ((Text) -> Unit)? = null
)
```

### TextData (Kotlin)

```kotlin
class TextData(
    val value: String,
    val label: Map<Language, String>
) {
    fun getText(language: Language): String
}
```

`TextData` вызывает `IllegalArgumentException`, если `value` пуст или состоит из пробелов, словарь `label` пуст или Java-код передал `null` вместо подписи. Объект хранит неизменяемую копию подписей в исходном порядке обхода.

`Text` выбирает точный язык, затем первое значение, отличное от `null`, затем пустую строку. Если важен порядок подстановки, используйте `LinkedHashMap`. Внутренний `TextData.value` не выводится. Пустой словарь или `null`, приведённый к типу словаря, очищает подпись. Обычный `setText(CharSequence)` отключает перевод до следующей передачи словаря. В Java вызов `setText(null)` без указания типа неоднозначен.

### TextRole

```java
enum TextRole {
    CONTROL,  // UI-контролы — определяет размер, вес и цвет
    TITLE;    // Заголовки секций — определяет размер, вес и цвет

    int getSizePx()
    int getWeight()
}
```

| Роль | Размер (px) | Вес | Назначение |
|------|-----------|--------|-----|
| `TextRole.CONTROL` | 24 | 500 | Переключатели, вкладки и другие элементы управления |
| `TextRole.TITLE` | 32 | 600 | Заголовки секций, выделенный текст |

Вес >= 600 выбирает жирный шрифт (`Font.getBold`); в противном случае — обычный шрифт (`Font.getRegular`). Роль определяет как внешний вид (размер + вес), так и цвет. Цвета заданы для каждой пары роль x тема в [TextTheme.java](../../voboost-components/src/main/java/ru/voboost/components/text/TextTheme.java).

## Темы

| Enum | Стиль |
|-----------------------|------------------------|
| `Theme.FREE_LIGHT` | Тёмный текст на светлом фоне |
| `Theme.FREE_DARK` | Светлый текст на тёмном фоне |
| `Theme.DREAMER_LIGHT` | Тёмный текст на светлом фоне |
| `Theme.DREAMER_DARK` | Светлый текст на тёмном фоне |

## Рендеринг

За отрисовку отвечает штатный `TextView`. В зависимости от роли используется `Font.getRegular(context)` или `Font.getBold(context, text)`. Изменение текста также обновляет шрифт.

## Структура файлов

```
text/
├── Text.java              # Основная реализация
├── Text.compose.kt                # Обёртка для Compose + TextData
├── TextRole.java          # Enum CONTROL / TITLE
├── TextTheme.java         # Цвета темы для каждой роли
└── Text.test/             # Тесты
```

## Тестирование

Из корня закреплённой версии библиотеки:

```bash
./gradlew :testJava --tests "*TextTest*"
```
