# Компонент Dialog

[Screen](component-screen.ru.md) | [Tabs](component-tabs.ru.md) | [Panel](component-panel.ru.md) | [Section](component-section.ru.md) | [Radio](component-radio.ru.md) | [Checkbox](component-checkbox.ru.md) | [Button](component-button.ru.md) | [Buttons](component-buttons.ru.md) | [Select](component-select.ru.md) | **Dialog** | [Popup](component-popup.ru.md) | [Toast](component-toast.ru.md) | [Text](component-text.ru.md) | [Hint](component-hint.ru.md) | [Font](component-font.ru.md) | [Theme](component-theme.ru.md) | [Language](component-language.ru.md).

[English](component-dialog.md) | **Русский**

`Dialog` показывает содержимое поверх окна через [Popup](component-popup.ru.md). Для действий используются [кнопки](component-button.ru.md). Отличайте нажатие кнопки от закрытия окна: `setOnDismissListener` сообщает о закрытии, а не о подтверждении действия.

## Архитектура

- **[Dialog.java](../../voboost-components/src/main/java/ru/voboost/components/dialog/Dialog.java)** — строит разметку содержимого внутри `Popup`
- **[Dialog.compose.kt](../../voboost-components/src/main/java/ru/voboost/components/dialog/Dialog.compose.kt)** — Kotlin-обёртка для Compose: управление жизненным циклом

## Использование

### Java

```java
Dialog dialog = new Dialog(context);
dialog.setTheme(Theme.FREE_DARK);
dialog.setTitle("Сбросить настройки");
dialog.setMessage("Вы уверены?");
dialog.setConfirmButton("Сбросить", () -> { resetSettings(); });
dialog.setCancelButton("Отмена", () -> {});
dialog.show();
```

### Java Builder (рекомендуется для нового Java-кода)

`Dialog.create(...)` возвращает `Builder`. Чтобы добавить кнопку, вызовите `confirmButton` или `cancelButton`. Подтверждение по умолчанию использует `ButtonStyle.PRIMARY`, отмена — `ButtonStyle.SECONDARY`. Метод `build()` создаёт независимый экземпляр при каждом вызове, но не показывает его. Для показа вызовите `show()`.

```java
Dialog dialog = Dialog.create(context, Theme.FREE_DARK)
        .title("Сбросить настройки")
        .message("Вы уверены?")
        .confirmButton("Сбросить", () -> resetSettings())
        .cancelButton("Отмена", null)
        .build();
dialog.show();
```

### Kotlin (фабрика)

Используйте фабрику `dialog()` из `DialogFactory.kt` — без `.create()`/`.build()`:

```kotlin
val dialog = dialog(context, Theme.FREE_DARK) {
    title("Сброс настроек")
    message("Вы уверены?")
    confirmButton("Сбросить") { resetSettings() }
    cancelButton("Отмена", null)
}
dialog.show()
```

### Compose

```kotlin
var showDialog by remember { mutableStateOf(false) }

if (showDialog) {
    Dialog(
        theme = Theme.FREE_DARK,
        title = "Сбросить настройки",
        message = "Вы уверены?",
        confirmText = "Сбросить",
        cancelText = "Отмена",
        onConfirm = { resetSettings(); showDialog = false },
        onCancel = { showDialog = false },
        onDismiss = { showDialog = false }
    )
}
```

## API

### Java

```java
void setTheme(Theme theme)
Theme getCurrentTheme()
void setTitle(String title)
String getTitle()
void setMessage(String message)
String getMessage()
void setConfirmButton(String text, Runnable action)
void clearConfirmButton()
void setConfirmButtonStyle(ButtonStyle style)
void setCancelButton(String text, Runnable action)
void clearCancelButton()
void setCancelButtonStyle(ButtonStyle style)
void setOnDismissListener(Runnable onDismiss)
void show()
void dismiss()
boolean isShowing()
void rebuildContent()
```

### Compose

```kotlin
@Composable
fun Dialog(
    theme: Theme,
    title: String = "",
    message: String = "",
    confirmText: String? = null,
    cancelText: String? = null,
    onConfirm: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    onDialogCreated: ((Dialog) -> Unit)? = null
)
```

Параметры `confirmText` и `cancelText` управляют наличием кнопок. Если убрать подпись, передав `null`, кнопка исчезнет. Если передать `null` только вместо обработчика, кнопка останется и закроет диалог без выполнения действия. Сохранённые адаптеры вызывают последнюю переданную функцию. При `onDismiss = null` обновление снимает обработчик закрытия. Проверьте последовательность `A → B → null → A` для каждого обработчика.

`onDialogCreated` вызывается не более одного раза для нового диалога после начальной настройки и до первого `show()`. Повторная композиция и замена функции не повторяют вызов. Используйте его для тестов или прямого доступа к диалогу. Дальнейшие обновления определяются параметрами Compose. При выходе из композиции диалог немедленно закрывается и ссылки на обработчики освобождаются.

## Обновление содержимого

Содержимое можно менять до и после `show()`. Заголовок, сообщение, тема, стили, подписи и обработчики кнопок открытого диалога обновляются сразу, без пересоздания `Popup`. Методы `clearConfirmButton()` и `clearCancelButton()` удаляют кнопки и освобождают обработчики. Отсоединённые кнопки перестают работать. Если диалог закрыт, изменения сбросят кеш к следующему `show()`. Обычно вручную вызывать `rebuildContent()` не нужно.

```java
Dialog dialog = new Dialog(context);
dialog.setTheme(Theme.FREE_DARK);
dialog.setTitle("Шаг 1");
dialog.show();

// Позже обновляем содержимое
dialog.setTitle("Шаг 2");
// Открытый диалог обновляется сразу; повторный show() не нужен.
```

## Потокобезопасность

Все методы Dialog должны вызываться из главного потока UI. Вызов методов из фоновых потоков может привести к состояниям гонки и неопределённому поведению.

```java
// Правильно — вызов из потока UI
runOnUiThread(() -> {
    dialog.setTitle("Обновлено");
    dialog.show();
});

// Неправильно — может вызвать проблемы
new Thread(() -> {
    dialog.setTitle("Обновлено"); // Так делать нельзя
    dialog.show(); // Так делать нельзя
}).start();
```

## Длительность анимации

Dialog использует анимации Popup: 300 мс для появления и 150 мс для скрытия.

Compose показывает каждый диалог один раз. Передайте переведённые строки заголовка, сообщения и кнопок: при повторной композиции открытый диалог обновится на месте.

## Валидация

Dialog проверяет входные параметры:
- `setTheme()` выбрасывает `IllegalArgumentException`, если тема равна null
- `setConfirmButton()` выбрасывает `IllegalArgumentException`, если текст равен null или состоит только из пробелов
- `setCancelButton()` выбрасывает `IllegalArgumentException`, если текст равен null или состоит только из пробелов
- `setTitle()` и `setMessage()` допускают null (рассматривается как пустое значение)

```java
// Допустимо
dialog.setTitle("Заголовок");
dialog.setTitle(null); // OK — заголовок не отображается
dialog.setMessage("Сообщение");
dialog.setMessage(null); // OK — сообщение не отображается

// Недопустимо — выбрасывает IllegalArgumentException
dialog.setConfirmButton("", () -> {}); // Пустой текст
dialog.setConfirmButton("   ", () -> {}); // Текст только из пробелов
dialog.setConfirmButton(null, () -> {}); // Текст null
```

## Структура файлов

```
dialog/
├── Dialog.java            # Основная реализация
├── Dialog.compose.kt              # Обёртка для Compose
├── DialogTheme.java       # Цвета, размеры
├── Dialog.test/
│   ├── DialogTestUnit.java
│   └── DialogTestVisual.java
└── Dialog.screenshots/
```
