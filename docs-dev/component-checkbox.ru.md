# Компонент Checkbox

[Screen](component-screen.ru.md) | [Tabs](component-tabs.ru.md) | [Panel](component-panel.ru.md) | [Section](component-section.ru.md) | [Radio](component-radio.ru.md) | **Checkbox** | [Button](component-button.ru.md) | [Buttons](component-buttons.ru.md) | [Select](component-select.ru.md) | [Dialog](component-dialog.ru.md) | [Popup](component-popup.ru.md) | [Toast](component-toast.ru.md) | [Text](component-text.ru.md) | [Hint](component-hint.ru.md) | [Font](component-font.ru.md) | [Theme](component-theme.ru.md) | [Language](component-language.ru.md).

[English](component-checkbox.md) | **Русский**

`Checkbox` показывает один независимый выбор. Для нескольких взаимоисключающих вариантов используйте [Radio](component-radio.ru.md). Отрисовка флажка сама по себе не подтверждает запись настройки.

## Архитектура

- **[Checkbox.java](../../voboost-components/src/main/java/ru/voboost/components/checkbox/Checkbox.java)** — контейнер `LinearLayout` отвечает за размещение и состояние. Отрисовку на `Canvas`, анимации и касания обрабатывает внутренний класс [CheckboxPrimitive.java](../../voboost-components/src/main/java/ru/voboost/components/checkbox/CheckboxPrimitive.java)
- **[Checkbox.compose.kt](../../voboost-components/src/main/java/ru/voboost/components/checkbox/Checkbox.compose.kt)** — Kotlin-обёртка для Compose: связь через `AndroidView`

## Использование

### Java

```java
Checkbox checkbox = new Checkbox(context);
checkbox.setTheme(Theme.FREE_DARK);
checkbox.setChecked(true);
checkbox.setOnCheckedChangeListener(isChecked -> {
    // Обработка изменения
});
parentLayout.addView(checkbox);
```

### Compose

```kotlin
var checked by remember { mutableStateOf(false) }

Checkbox(
    theme = Theme.FREE_DARK,
    checked = checked,
    onCheckedChange = { checked = it }
)
```

### Kotlin (рекомендуется — DSL)

Расширение из `Section.kt` выполняет лямбду на `Checkbox.Builder` и само вызывает `create()` и `build()`.

```kotlin
section.addCheckbox(Theme.FREE_DARK, Language.EN, true) {
    label(labelMap)
    margin(0, 10, 0, 10)
    onCheckedChange { /* Обработка изменения */ }
}
```

Средства доступности видят один переключатель с локализованной подписью и признаками `checkable`, `checked` и `enabled`. Рисующий элемент и копия подписи исключены из обхода. Нажатие через службу доступности обрабатывается так же, как нажатие на строку. Отключённый переключатель не меняет значения. Для независимого чтения состояния не нужно менять разметку, отрисовку или обработку касаний.

## API

### Java Custom View

```java
void setTheme(Theme theme)
Theme getCurrentTheme()

void setChecked(boolean checked)        // мгновенно, без анимации
void setCheckedAnimated(boolean checked) // с анимацией
boolean isChecked()

void setEnabled(boolean enabled)
boolean isEnabled()

void setLabel(Map<String, String> label)         // локализованный текст метки
void setDescription(Map<String, String> desc)    // локализованное описание ниже
void setLabelBold(boolean bold)                   // полужирный заголовок

void setMargin(int left, int top, int right, int bottom)  // управляется родительским Section
int getMarginLeft() / getMarginTop() / getMarginRight() / getMarginBottom()
boolean isMarginSet()

void setOnCheckedChangeListener(OnCheckedChangeListener listener)

interface OnCheckedChangeListener {
    void onCheckedChange(boolean isChecked);
}
```

Методы компонента и `Builder` копируют `label` и `description` с сохранением порядка. Если перевода на выбранный язык нет, берётся первое значение, отличное от `null`, либо пустая строка. Последующие изменения исходного словаря не влияют на подпись.

### Builder API

`Checkbox.create(...)` возвращает `Builder`. Для Kotlin есть [расширение DSL](#kotlin-рекомендуется--dsl).

```java
Checkbox.create(context, theme, language, checked)
    .label(labels)                      // словарь подписей
    .description(descriptions)          // словарь описаний
    .margin(left, top, right, bottom)      // или marginTop/Bottom/Left/Right
    .onCheckedChange(listener)          // обработчик изменения
    .build();
```

Обязательные аргументы фабрики: `context`, `theme`, `language`, `checked` (boolean). Все цепочечные методы необязательны.

### Обёртка для Compose

```kotlin
@Composable
fun Checkbox(
    theme: Theme,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    label: Map<String, String>? = null,
    labelBold: Boolean = false,
    description: Map<String, String>? = null,
    language: Language? = null,
    onViewCreated: ((Checkbox) -> Unit)? = null,
)
```

Чтобы скрыть подпись или описание, передайте `null` в `label` или `description`. При `language = null` метод `resetLanguage()` возвращает язык по умолчанию (`en`). `labelBold` задаёт полужирное начертание заголовка и применяется при каждом обновлении, по умолчанию это `false`. `onViewCreated` вызывается не более одного раза при создании, но не при повторной композиции.

## Ввод

Нажатие в любом месте строки меняет значение один раз через `performClick()`. При отмене жеста, отключённом флажке, `UP` за границами строки или без предшествующего `DOWN` значение не меняется и обработчик не вызывается. Программный `performClick()` сбрасывает начатый жест.

## Отрисовка

`CheckboxPrimitive.onDraw` рисует три слоя:
1. **Фон дорожки** — изображение из `CheckboxPrimitiveBackground.getBackground(isDark)` по центру дорожки 83 × 42 пикселя. Цвет выключенного состояния уже есть на изображении. При блокировке применяется `disabledAlpha`
2. **Маска** — прямоугольник 82 × 40 пикселей цвета `trackOnEnd` с радиусом 20 пикселей. Он примыкает к левому краю, а с остальных трёх сторон оставляет по пикселю. Непрозрачность следует за ходом анимации в пределах от 0 до 1 и при блокировке умножается на `disabledAlpha`
3. **Бегунок** — изображение из `CheckboxPrimitiveKnob.getBitmap(isDark)`. Левая граница расчётного круга смещается от `KNOB_PADDING_PX` до `width - padding - diameter - 1`. Анимация использует `OvershootInterpolator` с коэффициентом 1. Непрозрачность умножается на `disabledAlpha`, а в зафиксированном тестовом кадре ещё и на `testMaskAlpha`

## Размеры

| Свойство | Значение |
|----------|-------|
| Ширина | 83px (TRACK_WIDTH_PX) |
| Высота | 42px (TRACK_HEIGHT_PX) |
| Радиус скругления | 21px |
| Бегунок | Расчётный диаметр всегда 34 пикселя. Изображение в светлой теме — 34 × 34, в тёмной — 40 × 40 пикселей |
| Отступ бегунка | 5 пикселей |
| Высота маски | 40px (MASK_HEIGHT_PX) |
| Длительность анимации | 400ms |

## Структура файлов

```
checkbox/
├── Checkbox.java            # Основная реализация
├── CheckboxPrimitive.java       # Рендеринг на canvas и касания (package-private)
├── CheckboxPrimitiveBackground.java # Битмап фона дорожки (package-private)
├── CheckboxPrimitiveKnob.java   # Битмап ручки (package-private)
├── Checkbox.compose.kt              # Обёртка для Compose
├── CheckboxTheme.java       # Цвета, размеры, схемы
├── Checkbox.test/
│   ├── CheckboxTestUnit.java
│   └── CheckboxTestVisual.java
└── Checkbox.screenshots/
```
