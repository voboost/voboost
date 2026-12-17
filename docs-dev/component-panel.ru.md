# Компонент Panel

[Screen](component-screen.ru.md) | [Tabs](component-tabs.ru.md) | **Panel** | [Section](component-section.ru.md) | [Radio](component-radio.ru.md) | [Checkbox](component-checkbox.ru.md) | [Button](component-button.ru.md) | [Buttons](component-buttons.ru.md) | [Select](component-select.ru.md) | [Dialog](component-dialog.ru.md) | [Popup](component-popup.ru.md) | [Toast](component-toast.ru.md) | [Text](component-text.ru.md) | [Hint](component-hint.ru.md) | [Font](component-font.ru.md) | [Theme](component-theme.ru.md) | [Language](component-language.ru.md).

[English](component-panel.md) | **Русский**

`Panel` располагает [секции](component-section.ru.md) вертикально. В [Screen](component-screen.ru.md) панель представляет содержимое вкладки.

## Архитектура

- **[Panel.java](../../voboost-components/src/main/java/ru/voboost/components/panel/Panel.java)** — вертикальный контейнер `LinearLayout` для секций
- **[Panel.compose.kt](../../voboost-components/src/main/java/ru/voboost/components/panel/Panel.compose.kt)** — Kotlin-обёртка для Compose
- **[Panel.kt](../../voboost-components/src/main/java/ru/voboost/components/panel/Panel.kt)** — Kotlin DSL-расширения (`addSection`)

## Назначение

Panel — **прозрачный контейнер**, предназначенный для:

- Вертикальной группировки одного или нескольких компонентов `Section`
- Плавных переходов между панелями в `Screen` через `Screen.setActivePanel()`
- Применения компактного режима (верхний отступ) и опционального фонового изображения для компактных раскладок
- Распространения темы и языка на дочерние компоненты

**Прокрутка:** Panel **не** обеспечивает прокрутку. Вертикальная прокрутка — ответственность окружающего `ScreenView` в `Screen`.

## Использование

### Java

```java
// Простой случай (одна Section)
Panel panel = new Panel(context);
panel.setTheme(Theme.FREE_LIGHT);

Section section = new Section(context);
section.setTitle(titleMap);
section.addView(radio);
panel.addView(section);

// У каждой новой секции должны быть собственные дочерние элементы.
for (Section extra : additionalSections) {
    panel.addView(extra);
}
// Передайте панель в Screen.setPanels(). Обёртку для прокрутки создаёт сам экран.
```

### Java Builder (рекомендуется для нового Java-кода)

`Panel.create(...)` возвращает одноразовый `Builder`. Он копирует список, не меняя оригинал. До добавления первой секции проверяется весь набор: нет `null`, повторных ссылок на один объект и секций с другим родителем. При ошибке проверки ни одна секция не будет добавлена. Готовую панель подключает `Screen`.

```java
Panel panel = Panel.create(context, Theme.FREE_LIGHT, Language.EN)
        .compact(true)
        .image(backgroundBitmap)
        .sections(sections)   // снимок списка; либо addSection(...) для каждого ребёнка
        .build();
// panel сконфигурирован и не прикреплён; Screen забирает владение через setPanels(...).
```

Повторный `build()` на том же Builder бросает `IllegalStateException`.

### Kotlin (рекомендуется — DSL)

Если первый параметр `addSection` — тема, лямбда настраивает `Section.Builder`. Передайте непустой словарь заголовка, хотя параметр допускает `null`. Добавляйте элементы в возвращённую секцию. Если первым указан заголовок, лямбда получает саму секцию. При подключении приоритет имеют уже заданные тема и язык панели.

```kotlin
val panel = Panel(context).apply { setTheme(Theme.FREE_LIGHT) }

val settings = panel.addSection(Theme.FREE_LIGHT, Language.EN, mapOf("en" to "Settings")) {
    titleCheckbox(true)
}
settings.addRadio(Theme.FREE_LIGHT, Language.EN, buttons, "en") { /* ... */ }
```

Для самостоятельного создания используйте фабрику `panel()` из `PanelFactory.kt`:

```kotlin
val panel = panel(context, Theme.FREE_DARK, Language.EN) {
    compact(true)
    addSection(section)
}
```

### Kotlin (View API)

```kotlin
val panel = Panel(context).apply {
    setTheme(Theme.FREE_LIGHT)
    addView(section)
}
```

### Compose

```kotlin
Panel(theme = Theme.FREE_LIGHT, language = Language.EN)
```

## API

### Java Custom View

```java
// Тема
void setTheme(Theme theme)                 // выбрасывает исключение при null
Theme getCurrentTheme()

// Язык
void setLanguage(Language language)        // выбрасывает исключение при null
Language getCurrentLanguage()

// Распространение (на дочерние компоненты)
void propagateTheme(Theme theme)
void propagateLanguage(Language language)

// Фоновое изображение (компактный режим) — рисуется за прозрачными промежутками между Section
Bitmap getImage()
void setImage(Bitmap image)
int getImageWidth()                         // px, PanelTheme.IMAGE_WIDTH
int getImageMarginRight()                   // px, отрицательное = выходит за край

// Компактный режим — применяет COMPACT_TOP_MARGIN как верхний отступ, PADDING_BOTTOM как нижний
boolean isCompact()
void setCompact(boolean compact)
```

После добавления или удаления секции `updateChildMargins()` убирает нижний внешний отступ только у последней `Section`. Нижний внутренний отступ самой панели сохраняется.

### Обёртка для Compose

```kotlin
@Composable
fun Panel(theme: Theme, language: Language = Language.EN)
```

Обёртка Compose принимает только тему и язык. Чтобы добавить содержимое, используйте API представлений и расширения Kotlin из `Panel.kt`:

```kotlin
// DSL (рекомендуется): построить Section через Section.Builder, применить config, добавить в Panel
fun Panel.addSection(
    theme: Theme,
    language: Language,
    title: Map<String, String>? = null,
    config: Section.Builder.() -> Unit = {}
): Section

// DSL: создать, настроить и добавить Section одним вызовом
fun Panel.addSection(
    title: Map<String, String>,
    theme: Theme,
    language: Language,
    content: Section.() -> Unit
): Section

// Добавить заранее настроенную Section
fun Panel.addSection(section: Section): Section
```

## Детали реализации

### Архитектура контейнера

- `Panel` — вертикальный `LinearLayout`
- Дочерние элементы добавляются непосредственно в Panel; промежуточного контейнера нет
- Panel не имеет визуального оформления — цвета фона и рамки `TRANSPARENT`
- Прокрутку обеспечивает окружающий `ScreenView` в `Screen`, а не Panel

### Переходы панелей

Переходом управляет `Screen.setActivePanel()`:

- Длительность перехода: 300 мс (определено в `ScreenTheme.PANEL_TRANSITION_DURATION`)
- Анимация использует `translationY` для плавного эффекта сдвига вверх/вниз
- Прежняя панель уходит за границу, одновременно появляется новая

### Распространение темы и языка

Панель запоминает список непосредственных дочерних элементов с `IThemable` или `ILocalizable` и один раз передаёт им тему или язык. Дальше значения передаёт сам дочерний контейнер. Обычный `ViewGroup` останавливает распространение. Новый элемент при добавлении один раз получает каждое уже заданное значение.

### Визуальное оформление

Panel намеренно не имеет визуального оформления:

- `CORNER_RADIUS`, `PADDING`, `ELEVATION`, `BORDER_WIDTH` равны 0
- Фон и рамки прозрачны (`TRANSPARENT`)
- Визуальное представление обрабатывается дочерними компонентами `Section`

У компактного режима и фонового изображения собственные ненулевые размеры.

## Размеры

Все размеры — в **пикселях** (требование автомобильной платформы). Константы в `PanelTheme`.

| Свойство | Значение |
|----------|-------|
| Ширина фонового изображения | 800px |
| Правый отступ фонового изображения | -30px (выходит за край) |
| Верхний внутренний отступ | 50 пикселей в компактном режиме |
| Нижний внутренний отступ | 25 пикселей после последней секции |

Цвета определены в [PanelTheme.java](../../voboost-components/src/main/java/ru/voboost/components/panel/PanelTheme.java).

## Структура файлов

```
panel/
├── Panel.java           # Основная реализация
├── Panel.compose.kt     # Обёртка для Compose
├── Panel.kt             # addSection-расширения (DSL)
├── PanelTheme.java      # Цвета и размеры темы
├── Panel.test/          # Тесты
└── Panel.screenshots/   # Эталонные изображения
```
