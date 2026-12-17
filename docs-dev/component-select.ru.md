# Компонент Select

[Screen](component-screen.ru.md) | [Tabs](component-tabs.ru.md) | [Panel](component-panel.ru.md) | [Section](component-section.ru.md) | [Radio](component-radio.ru.md) | [Checkbox](component-checkbox.ru.md) | [Button](component-button.ru.md) | [Buttons](component-buttons.ru.md) | **Select** | [Dialog](component-dialog.ru.md) | [Popup](component-popup.ru.md) | [Toast](component-toast.ru.md) | [Text](component-text.ru.md) | [Hint](component-hint.ru.md) | [Font](component-font.ru.md) | [Theme](component-theme.ru.md) | [Language](component-language.ru.md).

[English](component-select.md) | **Русский**

`Select` открывает колесо выбора поверх экрана. При прокрутке меняется предварительный выбор. Чтобы зафиксировать его, подтвердите действие. Для постоянно видимого списка вариантов см. [Radio](component-radio.ru.md).

## Архитектура

- **[Select.java](../../voboost-components/src/main/java/ru/voboost/components/select/Select.java)** — вертикальный контейнер `LinearLayout` для заголовка, описания и элемента выбора
- **[SelectPrimitive.java](../../voboost-components/src/main/java/ru/voboost/components/select/SelectPrimitive.java)** — рисует на `Canvas` скруглённую кнопку с текстом и стрелкой. Открывает окно выбора и управляет им
- **[Select.compose.kt](../../voboost-components/src/main/java/ru/voboost/components/select/Select.compose.kt)** — Обёртка для Compose
- **[SelectWheel.java](../../voboost-components/src/main/java/ru/voboost/components/select/SelectWheel.java)** — 3D-цилиндрический выбор (преобразования Camera/Matrix)
- **[SelectPopup.java](../../voboost-components/src/main/java/ru/voboost/components/select/SelectPopup.java)** — связывает `Popup` и `SelectWheel`
- **[SelectOption.java](../../voboost-components/src/main/java/ru/voboost/components/select/SelectOption.java)** — Модель данных (значение + локализованная метка)

## Использование

### Java

```java
Select select = new Select(context);
select.setOptions(Arrays.asList(
    new SelectOption("auto", Map.of("en", "Automatic", "ru", "Авто")),
    new SelectOption("manual", Map.of("en", "Manual", "ru", "Ручной"))
));
select.setLanguage(Language.EN);
select.setTheme(Theme.FREE_DARK);
select.setSelectedValue("auto");
select.setOnValueChangeListener(newValue -> {
    // Обработка выбора
});
```

### Compose

```kotlin
var selected by remember { mutableStateOf("auto") }

Select(
    options = listOf(
        SelectOption("auto", mapOf("en" to "Automatic", "ru" to "Авто")),
        SelectOption("manual", mapOf("en" to "Manual", "ru" to "Ручной"))
    ),
    language = Language.EN,
    theme = Theme.FREE_DARK,
    value = selected,
    onValueChange = { selected = it }
)
```

Обёртка Compose сохраняет один обработчик и через `rememberUpdatedState` вызывает последнюю функцию `onValueChange`. Передача `null` скрывает соответствующий текст (`title`, `descriptionAbove`, `description`) или возвращает стандартную подпись кнопки (`confirmText`, `cancelText`). Режим `mode` применяется при каждом обновлении. `onViewCreated` вызывается только при создании представления.

### Kotlin (рекомендуется — DSL)

Расширение из `Section.kt` само вызывает `create()` и `build()`. В лямбде настройте `Select.Builder`, например задайте заголовок, отступы и обработчик.

```kotlin
section.addSelect(Theme.FREE_DARK, Language.EN, options, "auto") {
    title(titleMap)
    margin(0, 10, 0, 10)
    onValueChange { /* Обработка выбора */ }
}
```

## Публичный API

### Варианты и выбор

- `setOptions(List<SelectOption>)` — варианты выбора. `null` равнозначен пустому списку
- `setSelectedValue(String)` игнорирует `null`, пустую строку и строку из пробелов. Остальные значения сохраняются без изменений и без поиска в списке. Замена вариантов не сбрасывает значение. Если совпадения нет, колесо начнёт с первого варианта. При пустом списке окно не откроется
- `getSelectedValue()` — текущее значение
- `setOnValueChangeListener(OnValueChangeListener)` — обработчик нового подтверждённого значения. Программная установка или повторное подтверждение того же значения не вызывает обработчик

### Текст (необязательно, локализованный `Map<String,String>`)

- `setTitle(Map<String,String>)` — заголовок над кнопкой выбора
- `setDescriptionAbove(Map<String,String>)` — описание над кнопкой
- `setDescription(Map<String,String>)` — описание справа от кнопки

Эти методы, их аналоги в `Builder`, подписи кнопок и `SelectOption` копируют переводы с сохранением порядка обхода. Сначала берётся точное совпадение языка, затем первая подпись, отличная от `null`, затем пустая строка. Внутреннее значение варианта не используется как подпись.

### Режим колеса и кнопки всплывающего окна

- `setMode(Mode)` — плоское (`Mode.FLAT`) или объёмное колесо (`Mode.CURVED`, по умолчанию)
- `setConfirmText(Map<String,String>)` — текст кнопки подтверждения во всплывающем окне (null сбрасывает на значение по умолчанию)
- `setCancelText(Map<String,String>)` — текст кнопки отмены во всплывающем окне (null сбрасывает на значение по умолчанию)

### Раскладка

- `setMargin(int left, int top, int right, int bottom)` — внешние отступы, которые учитывает родительская `Section`

## Builder API

Для Java вызовите `Select.create(context, theme, language, options, selectedValue)` и настройте полученный `Select.Builder`. Для Kotlin используйте [расширение DSL](#kotlin-рекомендуется--dsl).

```java
Select select = Select.create(context, Theme.FREE_DARK, Language.EN, options, "auto")
    .title(Map.of("en", "Drive mode", "ru", "Режим"))
    .mode(Select.Mode.CURVED)
    .confirmText(Map.of("en", "Confirm", "ru", "Подтвердить"))
    .cancelText(Map.of("en", "Cancel", "ru", "Отмена"))
    .onValueChange(listener)
    .build();
```

Методы builder: `title`, `descriptionAbove`, `description`, `marginTop`, `marginBottom`, `marginLeft`, `marginRight`, `margin`, `onValueChange`, `mode`, `confirmText`, `cancelText`, `build`.

## Колесо (FLAT / CURVED)

При `setMode(Select.Mode.CURVED)` варианты по краям колеса уходят в перспективу и бледнеют. В режиме `Select.Mode.FLAT` этих эффектов нет. Прокрутка показывает предварительный выбор. Кнопка подтверждения сохраняет его, кнопка отмены — отбрасывает.

| Возможность | Реализация | В окне выбора |
|-------------|-----------|-----------|
| **3D-кривая** | Camera + Matrix: rotateX + translate Z | Только CURVED |
| **Прокрутка** | `Scroller` и `VelocityTracker`: инерция и доводка до ближайшего пункта | Всегда |
| **Затухание** | Прозрачность зависит от расстояния до центра | Только CURVED |
| **Циклический режим** | Бесконечная прокрутка с заворотом | **Отключено** (нециклический: первый→последний) |
| **Индикатор** | Горизонтальные линии сверху/снизу от выбранного | **Отключено** |
| **Шторка** | Полупрозрачная подсветка на выбранном | **Отключено** |
| **Стиль выбранного** | Крупный шрифт, жирный, отличный цвет | Всегда |

`SelectWheel` поддерживает цикл, линии и полупрозрачную подсветку, но `SelectPopup.applyMode()` отключает их в обоих режимах. Выбор выделяется размером, начертанием и цветом текста.

Открытое окно хранит копию подписей и значений. Изменение вариантов, выбора, языка, темы, режима или текста кнопок закрывает окно. Повторная передача тех же данных его не закрывает. Смена языка также вызывает повторное измерение кнопки: ширина подписи может измениться. При подтверждении колесо сначала останавливается у ближайшей позиции. До вызова внешнего обработчика окно очищает свой обработчик и список значений, поэтому повторное подтверждение в том же окне невозможно.

Кнопка открывает окно только при `ACTION_UP` в своих границах. Колесо распознаёт нажатие при `ACTION_UP`. Перетаскивание и `ACTION_CANCEL` приводят к доводке до ближайшей позиции без нажатия. При любом закрытии, в том числе извне и при отсоединении, окно удаляет обработчик и данные выбора. Позднее подтверждение уже ничего не изменит. При отсоединении колесо сбрасывает жест и вновь разрешает родителю перехватывать касания.

## Структура файлов

```
select/
├── Select.java             # Публичный контейнер (LinearLayout)
├── SelectPrimitive.java    # Внутренний canvas-триггер
├── Select.compose.kt               # Обёртка для Compose
├── SelectOption.java        # Модель данных
├── SelectWheel.java         # 3D WheelView
├── SelectPopup.java         # Внутреннее всплывающее окно
├── SelectTheme.java         # Цвета, размеры
├── Select_arrow_*.png       # Ассеты стрелки триггера (по одному на тему: free-light/dark, dreamer-light/dark)
├── Select.test/
│   ├── SelectTestUnit.java
│   └── SelectTestVisual.java
└── Select.screenshots/
```
