# Компонент Radio

[Screen](component-screen.ru.md) | [Tabs](component-tabs.ru.md) | [Panel](component-panel.ru.md) | [Section](component-section.ru.md) | **Radio** | [Checkbox](component-checkbox.ru.md) | [Button](component-button.ru.md) | [Buttons](component-buttons.ru.md) | [Select](component-select.ru.md) | [Dialog](component-dialog.ru.md) | [Popup](component-popup.ru.md) | [Toast](component-toast.ru.md) | [Text](component-text.ru.md) | [Hint](component-hint.ru.md) | [Font](component-font.ru.md) | [Theme](component-theme.ru.md) | [Language](component-language.ru.md).

[English](component-radio.md) | **Русский**

Для выбора одного из нескольких видимых вариантов используйте `Radio`. Для независимых настроек добавьте отдельные [флажки](component-checkbox.ru.md).

## Архитектура

- **[Radio.java](../../voboost-components/src/main/java/ru/voboost/components/radio/Radio.java)** — контейнер `LinearLayout` отвечает за размещение и состояние. Отрисовку на `Canvas`, анимации и касания обрабатывает внутренний класс [RadioPrimitive.java](../../voboost-components/src/main/java/ru/voboost/components/radio/RadioPrimitive.java)
- **[Radio.compose.kt](../../voboost-components/src/main/java/ru/voboost/components/radio/Radio.compose.kt)** — Kotlin-обёртка для Compose: связь через `AndroidView`

## Использование

### Java

```java
Radio radio = new Radio(context);

radio.setButtons(Arrays.asList(
    new RadioButton("en", Map.of("en", "English", "ru", "Английский")),
    new RadioButton("ru", Map.of("en", "Russian", "ru", "Русский"))
));
radio.setLanguage(Language.EN);
radio.setTheme(Theme.FREE_LIGHT);
radio.setSelectedValue("en");
radio.setOnValueChangeListener(newValue -> {
    // Обработка изменения выбора
});

parentLayout.addView(radio);
```

### Kotlin (рекомендуется — DSL)

Расширение из `Section.kt` настраивает `Radio.Builder` и само вызывает `create()` и `build()`.

```kotlin
section.addRadio(Theme.FREE_LIGHT, Language.EN, buttons, "en") {
    title(titleMap)
    margin(0, 10, 0, 10)
    onValueChange { /* Обработка изменения выбора */ }
}
```

Для самостоятельного создания используйте фабрику `radio()` из `RadioFactory.kt`:

```kotlin
val radio = radio(context, Theme.FREE_LIGHT, Language.EN, buttons, "en") {
    title(titleMap)
    margin(0, 10, 0, 10)
    onValueChange { /* Обработка изменения выбора */ }
}
```

### Kotlin (View API)

```kotlin
val radio = Radio(context).apply {
    setButtons(listOf(
        RadioButton("en", mapOf("en" to "English", "ru" to "Английский")),
        RadioButton("ru", mapOf("en" to "Russian", "ru" to "Русский"))
    ))
    setLanguage(Language.EN)
    setTheme(Theme.FREE_LIGHT)
    setSelectedValue("en")
    setOnValueChangeListener { newValue ->
        // Обработка изменения выбора
    }
}

parentLayout.addView(radio)
```

### Compose

```kotlin
var selectedValue by remember { mutableStateOf("en") }

Radio(
    buttons = listOf(
        RadioButton("en", mapOf("en" to "English", "ru" to "Английский")),
        RadioButton("ru", mapOf("en" to "Russian", "ru" to "Русский"))
    ),
    language = Language.EN,
    theme = Theme.FREE_LIGHT,
    value = selectedValue,
    onValueChange = { selectedValue = it }
)
```

## API

### Java Custom View

```java
// Конфигурация
void setButtons(List<RadioButton> buttons)
void setLanguage(Language language)    // Language.EN, Language.RU
void setTheme(Theme theme)            // Theme.FREE_LIGHT, Theme.FREE_DARK и т.д.

// Текст (необязательно, локализованный)
void setTitle(Map<String, String> title)
void setDescriptionAbove(Map<String, String> text)
void setDescription(Map<String, String> text)   // описание снизу

// Значение
void setSelectedValue(String value)
void setSelectedValue(String value, boolean isTriggerCallback)
String getSelectedValue()

// Раскладка
void setWidth(int widthPx)            // фиксированная общая ширина (0 = авто по тексту)
void setMargin(int left, int top, int right, int bottom)
int getMarginLeft() / getMarginTop() / getMarginRight() / getMarginBottom()
boolean isMarginSet()

// Состояние
Theme getCurrentTheme()
Language getCurrentLanguage()

// События
void setOnValueChangeListener(OnValueChangeListener listener)
void setOptionHandler(String value, Consumer<Radio> handler)   // обработчик UI для отдельного пункта

interface OnValueChangeListener {
    void onValueChange(String newValue);
}
```

### Builder

Укажите обязательные параметры в `Radio.create(...)`, затем добавьте подписи, отступы, ширину и обработчики. В Kotlin используйте [расширение DSL](#kotlin-рекомендуется--dsl).

```java
Radio.create(context, theme, language, buttons, selectedValue)
    .title(titles)
    .descriptionAbove(above)
    .description(below)
    .margin(0, 10, 0, 10)
    .width(600)
    .onValueChange(listener)
    .on("en", englishHandler)
    .build();
```

### Обёртка для Compose

```kotlin
@Composable
fun Radio(
    buttons: List<RadioButton>,
    language: Language,
    theme: Theme,
    value: String,
    onValueChange: (String) -> Unit,
    title: Map<String, String>? = null,
    descriptionAbove: Map<String, String>? = null,
    descriptionBelow: Map<String, String>? = null,
    width: Int? = null,
    onViewCreated: ((Radio) -> Unit)? = null  // для тестирования
)
```

Передайте `null` в `title`, `descriptionAbove` или `descriptionBelow`, чтобы скрыть текст, не пересоздавая `Radio`. Параметр `width` задаёт ширину в пикселях. Значение `null` сбрасывает её в `0`, и ширина снова зависит от текста кнопок. В Compose выбор обрабатывает `onValueChange`. Для отдельных действий по вариантам используйте `on(value, Consumer<Radio>)` в Java. `onViewCreated` срабатывает только при создании, не при повторной композиции.

### RadioButton

```java
RadioButton(String value, Map<String, String> label)

String getText(String lang)       // перевод или запасной текст
String getValue()
Map<String, String> getLabel()
RadioButton copy(String value, Map<String, String> label)
```

## Темы

| Enum | Стиль |
|------|-------|
| `Theme.FREE_LIGHT` | Светлая + синий градиент |
| `Theme.FREE_DARK` | Тёмная + синий градиент |
| `Theme.DREAMER_LIGHT` | Светлая + коричневый градиент |
| `Theme.DREAMER_DARK` | Тёмная + коричневый градиент |

Цвета темы определены в [RadioTheme.java](../../voboost-components/src/main/java/ru/voboost/components/radio/RadioTheme.java): `RadioColors`, `RadioColorSchemes`, `RadioDimensions`.

## Локализация

Передайте переводы в `Map<String, String>`:

```java
new RadioButton("en", Map.of("en", "English", "ru", "Английский"));
```

Язык задаёт `setLanguage(Language.EN)` или `language = Language.EN`. Компонент, `Builder` и `RadioButton` копируют переводы с сохранением порядка. Если перевода для нужного языка нет, берётся первая подпись, отличная от `null`. Изменения исходного или возвращённого словаря её не меняют.

## Детали реализации

### Рендеринг

На `Canvas` рисуются три слоя:
1. **Фон** — скруглённый прямоугольник с цветом темы
2. **Выделение** — отрисовывается по-разному в зависимости от темы:
   - **Free** — ползунок NinePatch (`RadioPrimitive.png`). Если изображение недоступно, ползунок строится по параметрам
   - **Dreamer** — скруглённый прямоугольник с заливкой `LinearGradient`
3. **Текст** — по центру, цвет меняется в зависимости от покрытия выделением

### Анимация

`ValueAnimator` и `OvershootInterpolator` за 400 мс меняют координату X и ширину индикатора. `LAYER_TYPE_NONE` означает, что отдельный слой не запрашивается. Аппаратное ускорение окна не отключается.

После касания обработчик вызывается с задержкой 300 мс, во время анимации длительностью 400 мс. Поколение и выбранное значение должны остаться прежними. `setSelectedValue(value)` не отправляет событие. Если вторым аргументом передать `true`, новое непустое значение после нормализации вызывает обработчик сразу. В обоих случаях сначала вызывается обработчик конкретного варианта, затем общий.

### Касание

Выбирать можно только в пределах сегментов по локальным координатам касания. Заголовок и описания не участвуют в выборе. Вертикальная прокрутка, отменённый жест и касание отключённого элемента не меняют значение. При завершении, отмене или отключении во время жеста родитель снова может перехватывать касания.

### Состояние выбора

При `null`, неизвестном или удалённом значении либо пустом списке результат равен `""`. Если значения повторяются, индикатор относится к первому совпадению. Пустой список сбрасывает размеры и координаты вариантов и индикатора. Смена значения из кода или замена вариантов отменяет прежние анимацию и отложенный вызов. Повтор того же нормализованного значения ничего не меняет и не отменяет ожидающее событие.

### Размеры

Все размеры в `RadioDimensions` заданы в пикселях. Если заголовка нет или он пуст, у описания над переключателем нет отступа от заголовка. При появлении заголовка стандартный отступ возвращается.

## Структура файлов

```
radio/
├── Radio.java              # Основная реализация
├── RadioPrimitive.java     # Рендеринг на canvas и касания (package-private)
├── Radio.compose.kt                # Обёртка для Compose
├── RadioButton.java        # Модель данных
├── RadioTheme.java         # Цвета, размеры, схемы
├── Radio.test/
│   ├── RadioTestUnit.java  # Unit-тесты
│   └── RadioTestVisual.java # Тесты визуальной регрессии
└── Radio.screenshots/      # Эталонные изображения
```

## Тестирование

- **Модульные тесты**: `Radio.test/RadioTestUnit.java` — инициализация, состояние, обработчики, граничные случаи и касания
- **Визуальные**: `Radio.test/RadioTestVisual.java` — все комбинации тема/язык, кадры анимации
- **Скриншоты**: `Radio.screenshots/` — эталонные изображения для визуальной регрессии

Выполняйте из корня закреплённого репозитория компонентов. Используйте `record` только для намеренного обновления снимков:

```bash
./gradlew :testJava --tests "*RadioTest*"
# ./gradlew :record  # Обновляет эталонные снимки всего репозитория
```

## Демонстрационные приложения

Четыре примера в [исходниках компонентов](../../voboost-components/src/):
- **demo-java** — Чистый Java
- **demo-kotlin** — Kotlin + Java Custom View
- **demo-compose** — Jetpack Compose
- **demo-pixel** — Пиксельно-точное визуальное тестирование
