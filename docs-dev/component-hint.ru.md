# Компонент Hint

[Screen](component-screen.ru.md) | [Tabs](component-tabs.ru.md) | [Panel](component-panel.ru.md) | [Section](component-section.ru.md) | [Radio](component-radio.ru.md) | [Checkbox](component-checkbox.ru.md) | [Button](component-button.ru.md) | [Buttons](component-buttons.ru.md) | [Select](component-select.ru.md) | [Dialog](component-dialog.ru.md) | [Popup](component-popup.ru.md) | [Toast](component-toast.ru.md) | [Text](component-text.ru.md) | **Hint** | [Font](component-font.ru.md) | [Theme](component-theme.ru.md) | [Language](component-language.ru.md).

[English](component-hint.md) | **Русский**

Для подсказки с собственным переносом строк используйте `Hint`. Если нужен обычный `TextView` со стилем библиотеки, см. [Text](component-text.ru.md).

## Архитектура

- **[Hint.java](../../voboost-components/src/main/java/ru/voboost/components/hint/Hint.java)** — отрисовка текста на `Canvas` с ручным переносом строк

`Hint extends View` и реализует `IThemable` + `ILocalizable`. Отрисовка выполняется в `onDraw` на `Canvas`; XML-разметки и отдельного класса-примитива нет. `HintTheme` — хранилище констант на уровне пакета (`final class HintTheme`), доступ к нему имеет только `Hint`.

Отдельной обёртки Compose нет. Используйте Java View через `AndroidView`.

## Использование

### Java

```java
Hint hint = new Hint(context);
hint.setTheme(Theme.FREE_DARK);
hint.setLanguage(Language.EN);
hint.setText(Map.of(
    "en", "Stop all running applications to free memory.",
    "ru", "Остановите все запущенные приложения, чтобы освободить память."
));
section.addView(hint);
```

### Kotlin

```kotlin
val hint = Hint(context).apply {
    setTheme(Theme.FREE_DARK)
    setLanguage(Language.EN)
    setText(mapOf(
        "en" to "Stop all running applications to free memory.",
        "ru" to "Остановите все запущенные приложения, чтобы освободить память."
    ))
}
section.addView(hint)
```

## API

```java
// Конструкторы
Hint(Context context)
Hint(Context context, AttributeSet attrs)
Hint(Context context, AttributeSet attrs, int defStyleAttr)

// Текст (локализованный: код языка -> текст)
void setText(Map<String, String> textMap)   // ключи — "en", "ru" — НЕ Map<Language,String>

// Тема (IThemable) — null-тема допустима, используется тёмный цвет текста по умолчанию
void setTheme(Theme theme)
void propagateTheme(Theme theme)            // делегирует в setTheme

// Язык (ILocalizable)
void setLanguage(Language language)
Language getCurrentLanguage()
void propagateLanguage(Language language)   // делегирует в setLanguage
```

Примечания:

- `setText` принимает `Map<String, String>` с ключами в виде **строковых кодов языка** (`"en"`, `"ru"`), а не `Map<Language, String>`. Ключ сопоставляется с `Language.getCode()`
- У `Hint` нет `getCurrentTheme()` и `setMargin()`. Ширину задаёт родитель, внутренние отступы сверху и снизу — сам компонент

## Темы

Текст зависит от того, светлая тема или тёмная. Непрозрачность — около 50%. Цвета заданы в [HintTheme.java](../../voboost-components/src/main/java/ru/voboost/components/hint/HintTheme.java).

| Группа тем | Цвет текста |
|------------|-------------|
| Тёмные темы (`FREE_DARK`, `DREAMER_DARK`) | `#80ffffff` (полупрозрачный белый) |
| Светлые темы (`FREE_LIGHT`, `DREAMER_LIGHT`) и `null` | `#801a1e28` (полупрозрачный тёмный) |

Тему задаёт `setTheme()`. Значение `null` соответствует светлой теме.

## Локализация

Передайте переводы явно. Для предсказуемого выбора запасной строки используйте словарь с порядком вставки. `Map.of` не гарантирует порядок обхода.

```java
hint.setText(Map.of("en", "Stop all apps", "ru", "Остановить все приложения"));
```

Задайте язык через `setLanguage(Language.EN)` или `setLanguage(Language.RU)`. Метод `resolveText()` выбирает строку так:

1. Ищет в словаре ключ `currentLanguage.getCode()`, например `"en"`
2. Если ключа нет или язык не задан, берёт первое значение, отличное от `null`, в сохранённом порядке обхода. У английского нет приоритета
3. Если словарь пуст или равен `null`, `displayText` становится пустой строкой, а высота — нулевой

Метод `setText` копирует словарь с сохранением порядка. `setText(null)` очищает словарь, выбранный текст и кеш строк. Текст больше не занимает места. `setLanguage(null)` вызывает `IllegalArgumentException`.

## Детали реализации

### Рендеринг

Для отрисовки на `Canvas` служит один объект `textPaint` со сглаживанием:

1. `init()` задаёт размер текста (`TEXT_SIZE_PX`) и цвет по умолчанию
2. `setText` и `setLanguage` вызывают `resolveText()` для выбора строки и шрифта `Font.getRegular(...)`, затем запрашивают перерисовку и перерасчёт размеров
3. `onMeasure` переносит текст по словам и вычисляет высоту по полученному списку строк:
   - Пустой текст → высота `0`
   - Иначе `height = PADDING_TOP_PX + (int) (wrappedLines.size * lineHeight) + PADDING_BOTTOM_PX`, где `lineHeight = TEXT_SIZE_PX * 1.3f`
4. `onDraw` использует тот же список, не перенося текст повторно

Явные границы `\n`, пустые строки и последняя завершающая строка сохраняются. Каждый непустой абзац переносится через `Paint.breakText` с откатом к пробелу, когда это возможно.

### Размеры

Все размеры — в **пикселях** (требование автомобильной платформы). Константы в `HintTheme`.

| Свойство | Значение |
|----------|-------|
| Размер текста | 24px (`TEXT_SIZE_PX`) |
| Отступ сверху | 8px (`PADDING_TOP_PX`) |
| Отступ снизу | 8px (`PADDING_BOTTOM_PX`) |
| Высота строки | 31.2px (`TEXT_SIZE_PX * 1.3f`) |

Размер текста совпадает со стилем описания в Checkbox и Radio (24px).

## Структура файлов

```
hint/
├── Hint.java              # Основная реализация (View + onDraw)
├── HintTheme.java         # Размер текста, отступы, определитель цвета текста
└── Hint.test/
    ├── HintTestUnit.java   # Unit-тесты (init, текст, тема, язык, measure)
    └── HintTestVisual.java # Тесты визуальной регрессии (Roborazzi, 1920x720)
```

## Тестирование

- **Модульные тесты** `Hint.test/HintTestUnit.java` на Robolectric с SDK 33 проверяют начальное состояние, пустой текст, `null`, Юникод, выбор языка и запасной строки, все темы и `null`, высоту строки с отступами, нулевую высоту без текста, заданную ширину и повторное измерение
- **Визуальные тесты** `Hint.test/HintTestVisual.java` сохраняют снимки Roborazzi в `Hint.screenshots/`. Для сочетаний тем и языков проверяются короткий текст, переносы, пустой словарь и явные разрывы `\n` в альбомной ориентации 1920 × 720

Из корня закреплённого репозитория компонентов, а не продукта:

```bash
./gradlew :testJava --tests "*HintTest*"
```
