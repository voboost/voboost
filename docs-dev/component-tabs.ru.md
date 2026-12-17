# Компонент Tabs

[Screen](component-screen.ru.md) | **Tabs** | [Panel](component-panel.ru.md) | [Section](component-section.ru.md) | [Radio](component-radio.ru.md) | [Checkbox](component-checkbox.ru.md) | [Button](component-button.ru.md) | [Buttons](component-buttons.ru.md) | [Select](component-select.ru.md) | [Dialog](component-dialog.ru.md) | [Popup](component-popup.ru.md) | [Toast](component-toast.ru.md) | [Text](component-text.ru.md) | [Hint](component-hint.ru.md) | [Font](component-font.ru.md) | [Theme](component-theme.ru.md) | [Language](component-language.ru.md).

[English](component-tabs.md) | **Русский**

`Tabs` показывает боковую навигацию и перемещает индикатор выбора. Связь вкладок с панелями описана в [Screen](component-screen.ru.md).

## Архитектура

- **[Tabs.java](../../voboost-components/src/main/java/ru/voboost/components/tabs/Tabs.java)** — вертикальная боковая панель с анимацией выбора и отрисовкой на `Canvas`
- **[Tabs.compose.kt](../../voboost-components/src/main/java/ru/voboost/components/tabs/Tabs.compose.kt)** — Kotlin-обёртка для Compose

## Использование

### Java

```java
Tabs tabs = new Tabs(context);
tabs.setTheme(Theme.FREE_LIGHT);
tabs.setLanguage(Language.EN);

tabs.setItems(Arrays.asList(
    new TabItem("store", Map.of("en", "Store", "ru", "Магазин")),
    new TabItem("settings", Map.of("en", "Settings", "ru", "Настройки"))
));
tabs.setSelectedValue("store");

tabs.setOnValueChangeListener(value -> {
    // Обработка выбора вкладки
});
```

### Kotlin

```kotlin
val tabs = Tabs(context).apply {
    setTheme(Theme.FREE_LIGHT)
    setLanguage(Language.EN)
    setItems(listOf(
        TabItem("store", mapOf("en" to "Store", "ru" to "Магазин")),
        TabItem("settings", mapOf("en" to "Settings", "ru" to "Настройки"))
    ))
    setSelectedValue("store")
    setOnValueChangeListener { value -> /* обработка */ }
}
```

### Compose

```kotlin
var selectedTab by remember { mutableStateOf("store") }

Tabs(
    items = listOf(
        TabItem("store", mapOf("en" to "Store", "ru" to "Магазин")),
        TabItem("settings", mapOf("en" to "Settings", "ru" to "Настройки"))
    ),
    language = Language.EN,
    theme = Theme.FREE_LIGHT,
    value = selectedTab,
    onValueChange = { selectedTab = it }
)
```

## API

### Java

```java
// Конфигурация
void setItems(List<TabItem> items)
void setTheme(Theme theme)
void setLanguage(Language language)

// Значение
void setSelectedValue(String value)
void setSelectedValue(String value, boolean triggerCallback)
String getSelectedValue()
int getSelectedIndex()                         // -1 если совпадений нет

// Состояние
Theme getCurrentTheme()
Language getCurrentLanguage()
static int getSidebarWidth()                   // px; контейнеры раскладки позиционируют контент относительно этого значения
int getPaddingBottom()                         // авто: 25 если хотя бы у одной вкладки more=true, иначе 5
int getTopPadding()
void setTopPadding(int topPadding)             // px; вызывает перераскладку

// Анимация
void setAnimationsEnabled(boolean enabled)     // по умолчанию true; false = без скольжения
boolean isAnimationsEnabled()

// События
void setOnValueChangeListener(OnValueChangeListener listener)
void setOnTabChangeListener(OnTabChangeListener listener)
void addOnTabChangeListener(OnTabChangeListener listener)
void removeOnTabChangeListener(OnTabChangeListener listener)

interface OnValueChangeListener {
    void onValueChange(String value);
}

interface OnTabChangeListener {
    void onTabChanged(int newIndex);
}
```

`setOnTabChangeListener` заменяет или снимает только основной обработчик индекса. `Screen` и другие наблюдатели подключаются через `addOnTabChangeListener`. Повторное добавление того же объекта не дублирует вызов. Перед рассылкой компонент сохраняет выбор и список обработчиков. Если обработчик меняет выбор, внешний вызов не перезаписывает новое значение. Изменения состава обработчиков действуют со следующего события.

### TabItem

```java
TabItem(String value, Map<String, String> label)
TabItem(String value, Map<String, String> label, boolean enabled)
TabItem(String value, Map<String, String> label, boolean enabled, int marginTop)
TabItem(String value, Map<String, String> label, boolean enabled, int marginTop, boolean more)

String getValue()
Map<String, String> getLabel()
String getText(String langCode)
boolean isEnabled()
int getMarginTop()
boolean hasMore()
boolean isSelected()
```

`TabItem` копирует подписи в порядке обхода исходного словаря. `getLabel()` возвращает неизменяемую копию. `getText` ищет точный язык, затем первую подпись, отличную от `null`, затем возвращает пустую строку. Внутреннее значение `value` вместо подписи не выводится.

> Примечание: `isSelected()` возвращает `false` для любого `TabItem`, созданного через обычные
> конструкторы `new TabItem(...)`. Реальный флаг `selected` несёт только `TabItem`, построенный
> через `Builder.build()` (хранится на анонимном подклассе). Используйте `Tabs.Builder`, который
> читает `TabItem.isSelected()`, чтобы автоматически выбрать соответствующую вкладку при `build()`.

#### Builder

```java
TabItem item = TabItem.create("vehicle", labels)
    .enabled(true)
    .selected(false)
    .marginTop(30)
    .more(true)
    .build();
```

Касание доступной вкладки с `more(true)` вызывает действие, а не выбор. При нажатии меняются цвет текста и значок справа размером 30 × 30 пикселей, но не фон выбора. Обычный и нажатый варианты PNG загружаются по мере необходимости для светлой или тёмной темы. При отпускании на той же вкладке срабатывает `OnValueChangeListener`, в том числе при повторном нажатии. `selectedValue` не меняется, индекс не отправляется. Уход с вкладки или отмена жеста сбрасывает нажатие. Программно выбрать такую вкладку через `setSelectedValue` по-прежнему можно.

### Обёртка для Compose

```kotlin
@Composable
fun Tabs(
    items: List<TabItem>,
    language: Language,
    theme: Theme,
    value: String,
    onValueChange: (String) -> Unit
)
```

### Builder API

В Java используйте `Tabs.create`. Метод копирует список и отклоняет `null` вместо контекста, темы, языка, списка или его элемента. До создания `Tabs` определяется начальный выбор: явный `selectedValue(value)` либо первый `TabItem`, у которого `isSelected()` возвращает `true`.

Точка входа:

```java
static Tabs.Builder create(Context context, Theme theme, Language language, List<TabItem> items)
```

Пример:

```java
Tabs tabs = Tabs.create(context, Theme.FREE_LIGHT, Language.EN, items)
        .selectedValue("settings")
        .topPadding(50)
        .animationsEnabled(false)
        .onValueChange(listener)
        .onTabChange(tabListener)
        .build();
```

Если заданное значение не найдено, `build()` вызывает `IllegalArgumentException` до изменения `Tabs`. Верхний отступ `topPadding(px)` не может быть отрицательным.

Методы настройки возвращают `Builder`, а `build()` — готовый компонент.

| Метод | Описание |
|--------|-------------|
| `selectedValue(String)` | Значение для автовыбора (проверяется по элементам при `build()`) |
| `topPadding(int)` | Верхний отступ в px (неотрицательный); переопределяет умолчание |
| `animationsEnabled(boolean)` | Включает/выключает анимацию индикатора выделения |
| `onValueChange(OnValueChangeListener)` | Обработчик значения |
| `onTabChange(OnTabChangeListener)` | Обработчик индекса |
| `build()` | Определяет начальный выбор и возвращает настроенные `Tabs` |

## Kotlin Tabs DSL (Слой 2)

В Kotlin используйте `tabs { }` из `ru.voboost.components.dsl`. DSL копирует и проверяет параметры до подключения представлений и обработчиков.

```kotlin
import ru.voboost.components.dsl.tabs

val tabs = tabs(context, theme, language, items, selectedValue = "settings") {
    topPadding(50)
    animationsEnabled(false)
}
```

Список должен быть непустым, значения уникальными, `selectedValue` — из списка, а верхний отступ — неотрицательным. При ошибке DSL указывает значение или индекс и прекращает построение до изменений. `TabsDsl` не открывает изменяемое поле `tabs`.

## Детали реализации

За 400 мс `ValueAnimator` перемещает индикатор с `OvershootInterpolator(1.0)`. `onDraw` рисует боковую панель, прямоугольник выбора и подписи на `Canvas`. Размеры в `TabsTheme` заданы в пикселях. После смены конфигурации восстановите выбор через параметр `value` в Compose или `setSelectedValue`.

### Состояние выбора

`setItems(null)` очищает список. Если текущее значение исчезло из списка или `setSelectedValue` получил неизвестное значение, выбор становится `""`, а координаты индикатора сбрасываются. Для отрисовки нужны непустой выбор и допустимый индекс. При дубликатах положение индикатора определяет первое совпадение.

Программный выбор доступной вкладки отправляет индекс даже при повторе. Обработчик значения срабатывает отдельно: нужен `triggerCallback = true`, значение должно измениться и остаться текущим после вызова обработчиков индекса. Неизвестная непустая строка этому условию не соответствует. При явном сбросе через `""` или `null` вызов возможен, потому что `null` заменяется на `""`. Для отключённой вкладки выбор не меняется.

| Константа (TabsTheme) | Значение |
|----------------------|-------|
| `SIDEBAR_WIDTH` | 340 |
| `TAB_ITEM_HEIGHT` | 100 |
| `MORE_SIZE` | 30 |
| `ANIMATION_DURATION` | 400 |

## Структура файлов

```
tabs/
├── Tabs.java                          # Основная реализация
├── Tabs.compose.kt                            # Обёртка для Compose
├── TabItem.java                       # Модель данных
├── TabsTheme.java                     # Цвета тем и размеры
├── Tabs_theme_light.png               # Ассет индикатора (светлая тема)
├── Tabs_theme_light.Tabs_pressed.png  # Индикатор (светлая тема, нажатие)
├── Tabs_theme_dark.png                # Ассет индикатора (тёмная тема)
├── Tabs_theme_dark.Tabs_pressed.png   # Индикатор (тёмная тема, нажатие)
├── Tabs.test/
│   ├── TabsTestUnit.java              # Unit-тесты
│   └── TabsTestVisual.java            # Тесты визуальной регрессии
└── Tabs.screenshots/                  # Эталонные изображения
```

## Обработка ошибок

Компонент Tabs валидирует входные данные и выбрасывает исключения при некорректных аргументах:

- `setTheme(null)` → выбрасывает `IllegalArgumentException`
- `setLanguage(null)` → выбрасывает `IllegalArgumentException`
- `setItems(List<TabItem>)` с null-элементами → выбрасывает `IllegalArgumentException`
- `TabItem(null, label)` → выбрасывает `IllegalArgumentException`
- `TabItem(value, null)` → выбрасывает `IllegalArgumentException`

Отключённые вкладки игнорируются при выборе через касание или `setSelectedValue()`.

## Темы

У всех тем прозрачный фон боковой панели. Различаются цвета индикатора и текста.

| Enum | Фон выделения | Текст выделения | Текст невыбранный |
|------|-------------|---------------|-----------------|
| `Theme.FREE_LIGHT` | `#bfffffff` (полупрозрачный белый) | `#4099f3` | `#2d3442` |
| `Theme.FREE_DARK` | `#23272f` | `#4099f3` | `#cacaca` |
| `Theme.DREAMER_LIGHT` | `#ffffff` | `#1a1a1a` | `#2d3442` |
| `Theme.DREAMER_DARK` | `#2a2a2a` | `#ffffff` | `#888888` |

Цвета определены в [TabsTheme.java](../../voboost-components/src/main/java/ru/voboost/components/tabs/TabsTheme.java).

## Отключённые вкладки

Вкладки можно отключать, чтобы запретить пользовательское взаимодействие:

```java
TabItem enabledTab = new TabItem("settings", labels, true);
TabItem disabledTab = new TabItem("admin", labels, false);

tabs.setItems(Arrays.asList(enabledTab, disabledTab));
```

Отключённые вкладки:
- Используют цвет отключённого текста из текущей темы
- Не реагируют на касания
- Игнорируются при выборе через `setSelectedValue()`
- Не запускают `OnValueChangeListener`
