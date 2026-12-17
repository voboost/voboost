# Компонент Buttons

[Screen](component-screen.ru.md) | [Tabs](component-tabs.ru.md) | [Panel](component-panel.ru.md) | [Section](component-section.ru.md) | [Radio](component-radio.ru.md) | [Checkbox](component-checkbox.ru.md) | [Button](component-button.ru.md) | **Buttons** | [Select](component-select.ru.md) | [Dialog](component-dialog.ru.md) | [Popup](component-popup.ru.md) | [Toast](component-toast.ru.md) | [Text](component-text.ru.md) | [Hint](component-hint.ru.md) | [Font](component-font.ru.md) | [Theme](component-theme.ru.md) | [Language](component-language.ru.md).

[English](component-buttons.md) | **Русский**

Используйте `Buttons` для ряда [кнопок](component-button.ru.md) с общим выбранным значением. Программная установка значения не равна нажатию пользователя.

## Архитектура

- **[Buttons.java](../../voboost-components/src/main/java/ru/voboost/components/buttons/Buttons.java)** — контейнер `LinearLayout` для заголовка, описания и ряда кнопок. Заголовок и описание необязательны. Каждая кнопка отвечает за собственную отрисовку
- **[Buttons.compose.kt](../../voboost-components/src/main/java/ru/voboost/components/buttons/Buttons.compose.kt)** — Kotlin-обёртка для Compose: связь через `AndroidView`

## Использование

### Java

```java
List<ButtonConfig> configs = Arrays.asList(
    new ButtonConfig("value1", "Вариант 1"),
    new ButtonConfig("value2", "Вариант 2")
);

Buttons buttons = new Buttons(context);
buttons.setButtons(configs);
buttons.setTheme(Theme.FREE_DARK);
buttons.setSelectedValue("value1");
buttons.setOnValueChangeListener(newValue -> {
    // Обработка изменения выбора
});
parentLayout.addView(buttons);
```

### Kotlin (рекомендуется — DSL)

В лямбде расширения из `Section.kt` настройте `Buttons.Builder`. Расширение само вызовет `create()` и `build()`.

```kotlin
section.addButtons(Theme.FREE_DARK, Language.EN, configs, "value1") {
    title(titles)
    margin(0, 20, 0, 20)
    onValueChange { /* Обработка изменения выбора */ }
}
```

### Kotlin (View API)

```kotlin
val configs = listOf(
    ButtonConfig("value1", "Вариант 1"),
    ButtonConfig("value2", "Вариант 2")
)

val buttons = Buttons(context).apply {
    setButtons(configs)
    setTheme(Theme.FREE_DARK)
    setSelectedValue("value1")
    setOnValueChangeListener { newValue ->
        // Обработка изменения выбора
    }
}
parentLayout.addView(buttons)
```

### Compose

```kotlin
val configs = listOf(
    ButtonConfig("value1", "Вариант 1"),
    ButtonConfig("value2", "Вариант 2")
)

Buttons(
    buttons = configs,
    theme = Theme.FREE_DARK,
    selectedValue = "value1",
    onValueChange = { newValue ->
        // Обработка изменения выбора
    }
)
```

## API

### Java Custom View

```java
// Конфигурация
void setButtons(List<ButtonConfig> buttons)
void setSelectedValue(String value)
String getSelectedValue()

// Необязательный текст
void setTitle(Map<String, String> text)              // Локализованный заголовок надо всем
void setDescriptionAbove(Map<String, String> text)    // Локализованное описание под заголовком
void setRightText(Map<String, String> text)           // Локализованный текст справа
void setDescription(Map<String, String> text)         // Локализованное описание снизу

// Тема и язык
void setTheme(Theme theme)
Theme getCurrentTheme()
void setLanguage(Language language)
Language getCurrentLanguage()

// Отступы (управляются родительским Section)
void setMargin(int left, int top, int right, int bottom)
int getMarginLeft()
int getMarginTop()
int getMarginRight()
int getMarginBottom()
boolean isMarginSet()

// События
void setOnValueChangeListener(OnValueChangeListener listener)

interface OnValueChangeListener {
    void onValueChange(String newValue);
}
```

Методы компонента и `Builder` сохраняют копию переводов в порядке добавления. Сначала берётся текст нужного языка, затем первое значение, отличное от `null`, затем пустая строка. Изменения исходного словаря не меняют подпись.

### Builder API

В Java используйте `Buttons.create`, в Kotlin — [расширение DSL](#kotlin-рекомендуется--dsl) для того же класса.

```java
Buttons buttons = Buttons.create(context, Theme.FREE_DARK, Language.EN, configs, "value1")
    .title(titles)
    .descriptionAbove(descAbove)
    .rightText(right)
    .description(desc)
    .margin(0, 20, 0, 20)
    .onValueChange(newValue -> { /* ... */ })
    .build();
```

```java
static Buttons.Builder create(Context, Theme, Language, List<ButtonConfig> buttons, String selectedValue)

// Методы builder (каждый возвращает Builder для цепочечного вызова)
Builder title(Map<String, String> title)
Builder descriptionAbove(Map<String, String> descriptionAbove)
Builder rightText(Map<String, String> rightText)
Builder description(Map<String, String> description)
Builder marginTop(int top)
Builder marginBottom(int bottom)
Builder marginLeft(int left)
Builder marginRight(int right)
Builder margin(int left, int top, int right, int bottom)
Builder onValueChange(OnValueChangeListener listener)
Buttons build()
```

### Обёртка для Compose

```kotlin
@Composable
fun Buttons(
    buttons: List<ButtonConfig>,
    theme: Theme,
    title: Map<String, String>? = null,
    descriptionAbove: Map<String, String>? = null,
    selectedValue: String? = null,
    onValueChange: ((String) -> Unit)? = null,
    rightText: Map<String, String>? = null,
    description: Map<String, String>? = null,
    language: Language? = null,
    onViewCreated: ((Buttons) -> Unit)? = null
)
```

Значение `null` скрывает соответствующую подпись или очищает выбранное значение. `language = null` возвращает язык по умолчанию (`en`). При `onValueChange = null` обработчик снимается. При следующем назначении тот же обработчик вызывает последнюю переданную функцию. После `A → B → null → A` вызов к B уже не поступит. `onViewCreated` срабатывает только при создании, а не при повторной композиции.

### ButtonConfig

```java
public class ButtonConfig {
    @NonNull
    private final String value;  // Уникальный идентификатор
    @NonNull
    private final String text;  // Отображаемый текст
    @NonNull
    private final ButtonStyle style;  // Только информационный — всегда рендерится как SECONDARY

    public ButtonConfig(@NonNull String value, @NonNull String text, @NonNull ButtonStyle style)
    public ButtonConfig(@NonNull String value, @NonNull String text)  // По умолчанию SECONDARY
}
```

Поле `ButtonConfig.style` сохранено для совместимости. `updateButtonStyles()` задаёт каждой кнопке стиль `SECONDARY` независимо от настроек и выбранного значения.

## Раскладка

```
┌───────┐ ┌─────────┐  Текст справа (необязательно)
│ Btn 1 │ │ Btn 2   │
└───────┘ └─────────┘
Текст описания снизу (необязательно, marginTop 14px)
```

## Темы

[ButtonsTheme](../../voboost-components/src/main/java/ru/voboost/components/buttons/ButtonsTheme.java) задаёт для подписей группы цвет `#ccffffff` в обеих тёмных темах и `#cc1a1e28` в обеих светлых. Фон определяет [Button](component-button.ru.md): белый в светлых темах, `#373f4a` в Free Dark и `#40444a` в Dreamer Dark.

## Выбор

- `getSelectedValue()` возвращает выбранное значение. Программный вызов `setSelectedValue()` не отправляет событие
- При каждом нажатии компонент запоминает значение кнопки и один раз вызывает назначенный обработчик, даже если это значение уже было выбрано

## Размеры

Все размеры — в **пикселях** (требование автомобильной платформы). Геометрия кнопки — в `ButtonTheme`; зазоры контейнера и размеры подписей — в `ButtonsDimensions`. Размер текста заголовка (32px) задаётся напрямую в `Buttons.init` и больше 24px для описания/текста справа.

| Свойство | Значение |
|----------|-------|
| Высота кнопки | 70px |
| Радиус скругления кнопки | 35px (форма таблетки) |
| Размер текста кнопки | 28px |
| Внутренний отступ кнопки слева и справа | 38 пикселей |
| Зазор между кнопками | 10px (каждый дочерний элемент имеет левый отступ 10px, включая первый) |
| Зазор от кнопок до текста | 20px |
| Зазор от кнопок до описания | 14px |
| Размер текста заголовка | 32px |
| Размер описания / текста справа | 24px |

## Производительность

`rebuildButtons()` повторно использует кнопки по позиции, обновляя подписи и обработчики. Он создаёт только недостающие кнопки и удаляет лишние. После перестановки проверьте, что нажатие передаёт новое значение для этой позиции.

## Структура файлов

```
buttons/
├── Buttons.java             # Основная реализация
├── Buttons.compose.kt               # Обёртка для Compose
├── ButtonConfig.java         # Конфигурация кнопки
├── ButtonsTheme.java         # Цвета, размеры, схемы
├── Buttons.test/
│   ├── ButtonsTestUnit.java  # Unit-тесты
│   └── ButtonsTestVisual.java # Тесты визуальной регрессии
└── Buttons.screenshots/     # Эталонные изображения
```
