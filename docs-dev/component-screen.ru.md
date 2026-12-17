# Компонент Screen

**Screen** | [Tabs](component-tabs.ru.md) | [Panel](component-panel.ru.md) | [Section](component-section.ru.md) | [Radio](component-radio.ru.md) | [Checkbox](component-checkbox.ru.md) | [Button](component-button.ru.md) | [Buttons](component-buttons.ru.md) | [Select](component-select.ru.md) | [Dialog](component-dialog.ru.md) | [Popup](component-popup.ru.md) | [Toast](component-toast.ru.md) | [Text](component-text.ru.md) | [Hint](component-hint.ru.md) | [Font](component-font.ru.md) | [Theme](component-theme.ru.md) | [Language](component-language.ru.md).

[English](component-screen.md) | **Русский**

`Screen` управляет боковой навигацией [Tabs](component-tabs.ru.md) и областью содержимого [Panel](component-panel.ru.md). В каждом из этих контейнеров своя прокрутка.

## Архитектура

- **[Screen.java](../../voboost-components/src/main/java/ru/voboost/components/screen/Screen.java)** — полноэкранный контейнер `ViewGroup`, который размещает панели и вкладки
- **[Screen.compose.kt](../../voboost-components/src/main/java/ru/voboost/components/screen/Screen.compose.kt)** — Kotlin-обёртка для Compose
- **[ScreenTheme.java](../../voboost-components/src/main/java/ru/voboost/components/screen/ScreenTheme.java)** — цвета тем и константы размеров/анимаций
- **[ScreenView.java](../../voboost-components/src/main/java/ru/voboost/components/screen/ScreenView.java)** — обёртка ScrollView с резиновой прокруткой; оборачивает Tabs и каждый Panel

## Использование

### Java

```java
Screen screen = new Screen(context);
screen.setTheme(Theme.FREE_LIGHT);
screen.setOffsetX(175);
screen.setOffsetY(50);
screen.setGapX(0);

// Установить панели до вкладок, чтобы выбранная вкладка сразу активировала контент
Panel[] panels = new Panel[] { panel1, panel2 };
screen.setPanels(panels);
Tabs tabs = new Tabs(context);
tabs.setItems(Arrays.asList(
    new TabItem("store", Map.of("en", "Store")),
    new TabItem("settings", Map.of("en", "Settings"))
));
tabs.setSelectedValue("store");
screen.setTabs(tabs);

// Подъём экрана
screen.setOnScreenLiftListener(state -> {
    // SCREEN_LOWERED (1) или SCREEN_RAISED (2)
});
```

### Kotlin

```kotlin
val screen = Screen(context).apply {
    setTheme(Theme.FREE_LIGHT)
    setPanels(arrayOf(panel1, panel2))
    setTabs(tabs)
}
```

### Compose

```kotlin
Screen(
    theme = Theme.FREE_LIGHT,
    language = Language.EN,
    tabs = listOf(
        TabItem("store", mapOf("en" to "Store", "ru" to "Магазин")),
        TabItem("settings", mapOf("en" to "Settings", "ru" to "Настройки"))
    ),
    panels = arrayOf(storePanel, settingsPanel),
    selectedTab = "store",
    onTabSelected = { /* обработать смену вкладки */ },
    offsetX = 175,
    offsetY = 50,
    gapX = 0,
    screenLiftState = 2,
    onScreenLift = { state -> /* обработать */ }
)
```

## API

### Java

```java
// Тема и язык
void setTheme(Theme theme)                   // выбрасывает исключение при null
Theme getCurrentTheme()
void setLanguage(Language language)          // выбрасывает исключение при null
Language getCurrentLanguage()

// Раскладка
void setOffsetX(int offsetX)         // X-смещение контента (px)
void setOffsetY(int offsetY)         // Y-смещение контента (px)
void setGapX(int gapX)               // зазор между Tabs и Panel (px)
int getOffsetX()
int getOffsetY()
int getGapX()
int getAvailableHeight()             // фиксированная высота контента (ScreenTheme.AVAILABLE_HEIGHT = 720)

// Компоненты
void setTabs(Tabs tabs)
Tabs getTabs()
ScreenView getTabsScrollView()       // ScrollView, оборачивающий Tabs
void setPanels(Panel[] panels)       // null очищает список; внутри запрещены null и повторные ссылки на один объект
Panel[] getPanels()                  // защитная копия
void setActivePanel(int index)       // некорректный индекс очищает логический и видимый выбор
Panel getActivePanel()
ScreenView getPanelWrapper(int index) // обёртка панели (null до первой активации)

// Анимации
void setAnimationsEnabled(boolean enabled) // отключает анимации панели/вкладок (напр. в пиксельных тестах)
boolean isAnimationsEnabled()

// Подъём экрана
void onScreenLift(int state)         // SCREEN_LOWERED=1, SCREEN_RAISED=2
int getScreenLiftState()
void setOnScreenLiftListener(OnScreenLiftListener listener)

// Toast
void showToast(Toast toast)               // Screen добавляет, показывает и удаляет уведомление
void showToast(String text, long duration) // вызывает showToast(Toast)
void dismissToast()
Toast getCurrentToast()

// Распространение
void propagateTheme(Theme theme)
void propagateLanguage(Language language)
```

### Обёртка для Compose

```kotlin
@Composable
fun Screen(
    tabs: List<TabItem>,
    panels: Array<Panel>,
    selectedTab: String,
    onTabSelected: (String) -> Unit,
    theme: Theme,
    language: Language,
    offsetX: Int = 175,
    offsetY: Int = 50,
    gapX: Int = 0,
    screenLiftState: Int = 2,
    onScreenLift: ((Int) -> Unit)? = null,
    onScreenReady: ((ru.voboost.components.screen.Screen) -> Unit)? = null
)
```

Укажите `tabs`, `panels`, `selectedTab`, `onTabSelected`, `theme` и `language`. Фабрика Compose создаёт один пустой экземпляр `Tabs`. Первое обновление задаёт свойства экрана, устанавливает панели, настраивает вкладки и обработчик и только затем активирует выбор. Каждое начальное свойство применяется один раз. После этого `onScreenReady` получает готовый `Screen`, например для вызова `showToast`.

При повторной композиции одинаковые массивы и обработчики не устанавливаются заново. Каждое событие получает последняя переданная функция, а `onScreenLift = null` снимает обработчик. При освобождении экрана обёртка отсоединяет обработчики, вкладки и панели.

> **Значение `offsetX` по умолчанию зависит от API:** обёртка Compose по умолчанию использует `175`, тогда как экземпляр Java `Screen` по умолчанию использует `ScreenTheme.DEFAULT_OFFSET_X = 145`. Передавайте `offsetX` явно, если значение важно.

## Builder API

Чтобы собрать `Screen` в Java, задайте параметры цепочкой вызовов.

Точки входа:

```java
static Screen.Builder create(Context context, Theme theme)
static Screen.Builder create(Context context, Theme theme, Language language) // предпочтительно для Kotlin DSL
```

`create(context, theme)` остаётся совместимым. Предпочтительная перегрузка `create(context, theme, language)` применяет тему и язык при `build()` и является точкой входа для двухфазного Kotlin DSL. Обязательные аргументы немедленно отвергают null.

Пример:

```java
Screen screen = Screen.create(context, Theme.FREE_LIGHT, Language.EN)
        .offsets(175, 50, 0)
        .animationsEnabled(false)
        .tabs(tabs)
        .panels(new Panel[] { panel1, panel2 })
        .backgroundColorHex("#ffffff")
        .onScreenLift(listener)
        .build();
```

`offsets(x, y, gapX)` задаёт смещения содержимого и зазор между вкладками и панелью вместе; все три должны быть неотрицательными, и отрицательное значение выбрасывает исключение до того, как будет применено любое из трёх. `build()` применяет смещения и переключатель анимации перед панелями и вкладками, устанавливает панели перед вкладками, чтобы `setActivePanel()` их нашёл, и возвращает полностью настроенный, неприкреплённый `Screen`.

Методы настройки возвращают `Builder`, а `build()` — готовый экран.

| Метод | Описание |
|--------|-------------|
| `backgroundColor(int)` | Сплошной цвет фона |
| `backgroundColorHex(String)` | Цвет фона из hex-строки (напр. `"#ffffff"`) |
| `offsets(int, int, int)` | Смещения содержимого `offsetX`, `offsetY` и `gapX` (все неотрицательные) |
| `animationsEnabled(boolean)` | Включает/выключает анимацию перехода панелей |
| `tabs(Tabs)` | Компонент боковых вкладок |
| `panels(Panel[])` | Массив панелей |
| `onScreenLift(OnScreenLiftListener)` | Слушатель подъёма экрана |
| `build()` | Возвращает настроенный `Screen` (применяет смещения/анимацию перед панелями/вкладками) |

## Kotlin Screen DSL (Слой 2)

В пакете `ru.voboost.components.dsl` есть `screen { }` и фабрики `panel`, `dialog` и `toast`. Сначала DSL собирает и проверяет описание всего экрана. Только затем вызываются средства построения Java и добавляются представления. В Kotlin не нужно вызывать `create()` и `build()`. После создания по-прежнему можно менять свойства через `screen.setTheme()` и другие методы.

```kotlin
import ru.voboost.components.dsl.screen
import ru.voboost.components.dsl.panel

val screen = screen(context, theme, language) {
    offsets(175, 50, 0)
    animationsEnabled(false)
    panels.forEach { panel(it) }
    tabs(items, selectedValue = "settings", onValueChange = { value -> /* ... */ }) {
        topPadding(50)
        animationsEnabled(false)
    }
    onScreenLift { state -> /* SCREEN_LOWERED / SCREEN_RAISED */ }
}
```

До подключения представлений и обработчиков проверяется, что блок `tabs {}` ровно один, значения вкладок непусты и уникальны, а `selectedValue` есть среди них. Панелей должно быть столько же, сколько вкладок. Каждая панель — отдельный экземпляр без родителя. При ошибке указывается проблемное значение или индекс, и построение прерывается до изменений. `ScreenDsl` не открывает изменяемое поле `screen`. DSL задаёт только начальный выбор, дальше им управляет сам компонент.

## Структура раскладки

Screen размещает дочерние элементы:
1. **Tabs** — на `offsetX`, во всю высоту, внутри `ScreenView` ScrollView
2. **Panel** — после Tabs + `gapX`, на `offsetY` от верха, внутри обёртки `ScreenView`

Экран передаёт тему и язык непосредственно `Tabs`, панелям и текущему `Toast`, а не их обёрткам. Каждый явный вызов обновляет каждого получателя один раз. Новые вкладки и панели один раз наследуют уже заданные значения. Перестановка панелей не повторяет передачу, но удалённая и добавленная заново панель считается новой.

Повторный `setPanels` с теми же экземплярами ничего не меняет. При перестановке сохраняются активная панель и её обёртка, а при удалении активной панели выбор сбрасывается. Во время анимации подключены обе обёртки, затем остаётся только новая. Неверный индекс в `setActivePanel` отключает все обёртки панелей, и `getActivePanel()` возвращает `null`.

Изменение переданного массива или копии из `getPanels()` не меняет порядок в `Screen`. Массив `null` очищает панели. До любых изменений `setPanels` отклоняет `null` внутри массива, повтор одной панели и чужого родителя с `IllegalArgumentException`. Допустима обёртка, уже принадлежащая этому экрану.

`setTabs` выполняет такую же предварительную проверку до удаления текущих Tabs. Tabs с чужим родителем отклоняются с `IllegalArgumentException`, а текущие Tabs и их обёртка остаются на месте; повторная установка текущих Tabs этого Screen разрешена.

`Screen` добавляет свой обработчик через `Tabs.addOnTabChangeListener`, не заменяя пользовательский `Tabs.setOnTabChangeListener`. При вложенном вызове индекс события может устареть, поэтому экран заново читает выбор. При отсоединении внутренний обработчик снимается, при подключении восстанавливается и синхронизирует выбор.

После отмены, нового выбора или отсоединения экрана завершение прежней анимации не может удалить или сдвинуть текущую панель.

## Структура файлов

```
screen/
├── Screen.java          # Основная реализация (ViewGroup)
├── Screen.compose.kt            # Обёртка для Compose
├── ScreenTheme.java     # Цвета тем, размеры, константы анимаций
├── ScreenView.java      # ScrollView с резиновой прокруткой, обёртка Tabs и Panels (внутренний helper; не часть публичного API Screen)
├── Screen.test/         # Тесты
└── Screen.screenshots/  # Эталонные изображения
```

## Ограничения

- Screen должен быть измерён до того, как анимации начнут корректно работать
- Первая панель появляется без анимации. Для следующих переходов нужна положительная высота обёртки: в компактном режиме это высота экрана, иначе — высота за вычетом `offsetY`
- Быстрое переключение панелей (быстрее 300 мс) может отменять предыдущие анимации
- Сообщения Toast не сохраняются при изменении конфигурации
- При отсоединении Screen окончательно освобождает и удаляет текущий Toast и очищает `getCurrentToast()`; после повторного присоединения старого Toast-потомка нет
- Максимальное количество панелей ограничено доступной памятью

## Производительность

- Анимации перехода между панелями выполняются в UI-потоке в течение 300 мс
- Измеряется активная обёртка, а при переходе ещё и уходящая. Остальные панели не измеряются
- Экран передаёт тему и язык текущему списку получателей. Дальнейшую передачу выполняют сами компоненты
- При большом количестве дочерних компонентов рассмотрите ленивую загрузку
- Toast-представления добавляются в иерархию Screen и удаляются при закрытии или отсоединении Screen

## Устранение неполадок

### Переходы между панелями не анимируются
- Убедитесь, что Screen был измерён перед вызовом setActivePanel
- Проверьте, что размеры панели корректны (ширина > 0, высота > 0)
- Убедитесь, что Screen имеет корректные значения offsetX и offsetY

### Панели не видны
- Убедитесь, что setActivePanel вызван с корректным индексом; некорректный индекс намеренно очищает контент
- Проверьте, что массив панелей установлен через setPanels()
- Убедитесь, что тема установлена перед установкой панелей

### Toast не отображается
- Убедитесь, что тема установлена перед показом toast
- Укажите неотрицательную длительность в миллисекундах. Ноль отключает автоматическое закрытие
- Убедитесь, что Screen прикреплён к окну

### Утечки памяти
- Убедитесь, что слушатели вкладок корректно удаляются при замене вкладок
- Проверьте, что ссылки на панели очищаются, когда они больше не нужны
- Убедитесь, что toast-представления удаляются после закрытия

## Потокобезопасность

Компонент Screen **не является потокобезопасным**. Все методы должны вызываться в UI-потоке (основном потоке).

### Методы главного потока

Из главного потока вызывайте и методы изменения, и методы чтения состояния:

- `setTheme(Theme)` - изменяет иерархию представлений
- `setLanguage(Language)` - изменяет иерархию представлений
- `setOffsetX(int)`, `setOffsetY(int)`, `setGapX(int)` - запускают раскладку
- `setTabs(Tabs)` - изменяет иерархию представлений
- `setPanels(Panel[])` - изменяет внутреннее состояние
- `setActivePanel(int)` - запускает анимации и изменения раскладки
- `onScreenLift(int)` - изменяет состояние и запускает раскладку
- `setOnScreenLiftListener(OnScreenLiftListener)` - изменяет ссылку на слушатель
- `showToast(String, long)` и `showToast(Toast)` - изменяют иерархию представлений
- `dismissToast()` - изменяет иерархию представлений
- `getCurrentTheme()`, `getCurrentLanguage()`, методы чтения размеров, `getPanels()`, `getTabs()` и `getCurrentToast()` — читают текущее состояние

### Потокобезопасность анимаций
Анимации перехода между панелями выполняются в UI-потоке с использованием ObjectAnimator. Быстрые вызовы `setActivePanel()` безопасны — текущая анимация будет отменена перед запуском новой.

## Использование с Compose

В варианте с массивом сохраняйте экземпляры панелей между вызовами:

```kotlin
@Composable
fun MyScreen() {
    var selectedTab by remember { mutableStateOf("settings") }

    Screen(
        tabs = listOf(
            TabItem("settings", mapOf("en" to "Settings")),
            TabItem("profile", mapOf("en" to "Profile"))
        ),
        panels = remember { arrayOf(createSettingsPanel(), createProfilePanel()) },
        selectedTab = selectedTab,
        onTabSelected = { selectedTab = it },
        theme = Theme.FREE_LIGHT,
        language = Language.EN
    )
}
```

Обёртка Compose автоматически:
- Создаёт компонент Tabs
- Устанавливает панели до выбора вкладки и синхронизирует содержимое с `selectedTab`
- Применяет изменённые списки панелей и удаляет устаревшие обёртки
- Вызывает последнюю переданную функцию и снимает обработчик при `null`
- Освобождает обработчики и дочерние представления при завершении

### Содержимое Compose с ключами (слой 3, рекомендуется)

Вместо заранее созданного массива `Panel[]` опишите дерево в блоке `ScreenContentScope`. Это не функция `@Composable`. При каждой повторной композиции создаётся и проверяется новое неизменяемое описание. Если ключ и тип узла не меняются, `Screen` сохраняет тот же объект и при перестановке.

```kotlin
@Composable
fun MyScreen() {
    var selected by remember { mutableStateOf("settings") }

    Screen(
        selectedPanelKey = selected,
        onSelectedPanelChange = { selected = it },
        theme = Theme.FREE_LIGHT,
        language = Language.EN,
    ) {
        panel(TabItem("settings", mapOf("en" to "Settings"))) {
            section("sound", mapOf("en" to "Sound")) {
                checkbox("mute", checked = false, onCheckedChange = {})
                radio(
                    key = "mode",
                    buttons = listOf(RadioButton("stereo", mapOf("en" to "Stereo"))),
                    value = "stereo",
                    onValueChange = {},
                )
            }
        }
        panel(TabItem("profile", mapOf("en" to "Profile"))) {
            section("account", mapOf("en" to "Account")) {
                button("signOut", "Sign out", onClick = {})
                nativeView(
                    key = "avatar",
                    factory = { ctx -> android.widget.ImageView(ctx) },
                    update = { /* применить актуальное состояние */ },
                    onRelease = { /* ровно один раз при удалении */ },
                )
            }
        }
    }
}
```

Идентичность и жизненный цикл:
- Ключ панели — непустой `TabItem.value`. Для секций, элементов и кнопок ряда используйте стабильные ключи типа `Any`
- Если ключ и тип сохранились, используется прежний экземпляр. При смене типа после проверки старый экземпляр освобождается и создаётся новый
- Один адаптер на узел вызывает последнюю переданную функцию
- При синхронизации действуют переданные значения `selectedPanelKey`, `Radio`, `Select`, `Checkbox` и необязательных свойств. Если после касания состояние вызывающего кода не изменилось, повторная композиция восстановит прежнее значение
- В `nativeView` добавляйте только собственные представления Android, не компоненты Voboost или произвольное содержимое Compose. `factory` вызывается один раз, `update` — при каждой синхронизации, `onRelease` — один раз при освобождении
- `horizontalRow` рассчитан на ряд из двух кнопок с весами и не заменяет разметку Compose
- `onViewCreated` вызывается один раз после начальной установки свойств, обработчиков и дерева. Повторная композиция не повторяет вызов
- К моменту проверки корневой `Screen` уже создан. До изменения его свойств и создания дочерних элементов проверяются наличие хотя бы одной панели, непустые уникальные ключи панелей, соответствие `selectedPanelKey` и уникальность ключей внутри каждой панели, секции и строки. Ошибка вызывает `IllegalArgumentException`

Перегрузка `Screen(...)` на основе массива выше остаётся доступной в течение периода совместимости.
