# Компонент Toast

[Screen](component-screen.ru.md) | [Tabs](component-tabs.ru.md) | [Panel](component-panel.ru.md) | [Section](component-section.ru.md) | [Radio](component-radio.ru.md) | [Checkbox](component-checkbox.ru.md) | [Button](component-button.ru.md) | [Buttons](component-buttons.ru.md) | [Select](component-select.ru.md) | [Dialog](component-dialog.ru.md) | [Popup](component-popup.ru.md) | **Toast** | [Text](component-text.ru.md) | [Hint](component-hint.ru.md) | [Font](component-font.ru.md) | [Theme](component-theme.ru.md) | [Language](component-language.ru.md).

[English](component-toast.md) | **Русский**

`Toast` показывает временное уведомление. В Compose задавайте каждому новому уведомлению свой `eventKey`.

## Архитектура

- [Toast.java](../../voboost-components/src/main/java/ru/voboost/components/toast/Toast.java) — реализация `View`: отрисовка на Canvas, анимация, таймер, кнопка закрытия, жизненный цикл и очистка
- [Toast.compose.kt](../../voboost-components/src/main/java/ru/voboost/components/toast/Toast.compose.kt) — обёртка Compose. Она подключает View через `AndroidView`, создаёт один сеанс показа на `eventKey`, обновляет параметры и обработчики и завершает сеанс при замене ключа или выходе из композиции
- [ToastTheme.java](../../voboost-components/src/main/java/ru/voboost/components/toast/ToastTheme.java) содержит размеры в пикселях, цвета и длительности

## Использование в Android

Отдельный Toast сначала добавьте в существующий `ViewGroup`: `show()` управляет только видимостью и анимацией уже размещённого View.

```java
FrameLayout host = findViewById(R.id.overlay_host);
Toast toast = new Toast(host.getContext());
toast.setTheme(Theme.FREE_DARK); // необязательно: эта тема задана по умолчанию
toast.setContent("Настройки сохранены");
toast.setDuration(ToastTheme.DURATION_SHORT);
toast.setOnDismissListener(() -> host.removeView(toast));

FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
        ToastTheme.WIDTH,
        ToastTheme.HEIGHT,
        Gravity.TOP | Gravity.CENTER_HORIZONTAL);
params.topMargin = ToastTheme.TOP_OFFSET;
host.addView(toast, params);
toast.show();
```

### Java Builder (рекомендуется для нового Java-кода)

`Toast.create(...)` возвращает `Builder`. По умолчанию длительность равна `ToastTheme.DURATION_SHORT`, кнопка закрытия скрыта. `build()` создаёт скрытое уведомление без родителя и не показывает его. При подключении через `Screen` обработчик `onDismiss` сохраняется.

```java
Toast toast = Toast.create(context, Theme.FREE_DARK, "Настройки сохранены")
        .duration(ToastTheme.DURATION_SHORT)
        .showCloseButton(false)
        .onDismiss(() -> { /* обработчик вызывающего кода */ })
        .build();
// Для самостоятельного показа добавьте уведомление в контейнер перед show().
// Для показа, замены и удаления через Screen используйте screen.showToast(toast).
```

`Screen.showToast(Toast)` отклоняет `null` и любой уже подключённый элемент, даже на этом же экране, до замены текущего уведомления. Экран передаёт свою тему, если она задана, добавляет собственного наблюдателя, не заменяя ваш обработчик, и показывает уведомление. При завершении закрытия сначала срабатывает наблюдатель экрана: он удаляет элемент и сбрасывает ссылку. Затем вызывается ваш обработчик. При отсоединении или замене уведомления не рассчитывайте на этот вызов. `Screen.showToast(String, long)` использует тот же механизм.

### Kotlin (фабрика)

Используйте фабрику `toast()` из `ToastFactory.kt` — без `.create()`/`.build()`:

```kotlin
val toast = toast(context, Theme.FREE_DARK, "Настройки сохранены") {
    showCloseButton(true)
    onDismiss { /* обработчик приложения */ }
}
screen.showToast(toast)
```

## Использование в Compose

```kotlin
Toast(
    theme = Theme.FREE_DARK,
    text = "Настройки сохранены",
    duration = ToastTheme.DURATION_SHORT,
    showCloseButton = false,
    eventKey = notificationId,
    onDismiss = { /* обновить состояние вызывающей стороны */ },
)
```

Пока уведомление активно, повторная композиция с прежним ключом сохраняет представление и обновляет тему, текст, длительность и кнопку закрытия. Один обработчик вызывает последнюю функцию `onDismiss`. При `null` он снимается, а при следующей передаче функции подключается снова. Даже в последовательности `A → B → null → A` уведомление получает только текущая функция.

Для нового показа с собственным таймером смените `eventKey`. Выход из композиции отменяет таймер и анимацию, отсоединяет представление, снимает наблюдателя жизненного цикла и обработчик без вызова `onDismiss`.

## API

```java
void setTheme(Theme theme)
Theme getCurrentTheme()
void setContent(String text)
String getContent()
void setDuration(long millis)
long getDuration()
void setShowCloseButton(boolean show)
boolean isShowCloseButton()
void setOnDismissListener(OnDismissListener listener)
boolean isShowing()
void show()
void dismiss()
```

```kotlin
@Composable
fun Toast(
    theme: Theme,
    modifier: Modifier = Modifier,
    text: String = "",
    duration: Long = ToastTheme.DURATION_SHORT,
    showCloseButton: Boolean = false,
    eventKey: Any? = Unit,
    onDismiss: (() -> Unit)? = null,
)
```

## Жизненный цикл и состояние

- Все конструкторы задают `Theme.FREE_DARK`. Если не вызвать `setTheme`, текст и фон уже имеют разные цвета
- Повторный `show()` во время показа ничего не меняет. То же верно для `dismiss()` во время закрытия или после него. По завершении закрытия обработчик вызывается один раз
- Компонент ищет `Activity` во вложенных `ContextWrapper` с защитой от циклов. Если `Activity` реализует `LifecycleOwner`, её уничтожение закрывает уведомление и снимает наблюдателя. Без `Activity` автоматической привязки нет
- Закрытие и отсоединение отменяют отложенные вызовы. Отсоединение также останавливает анимацию, скрывает уведомление, снимает наблюдателя и обработчик. Отложенная работа не удерживает и не меняет отсоединённое представление
- Вызывайте `show()` и `dismiss()` в главном потоке

## Длительность и анимация

`setDuration(0)` отключает автоматическое закрытие. Положительное значение запускает таймер, отрицательное вызывает `IllegalArgumentException`. Повтор того же значения не перезапускает таймер. Изменение длительности во время показа заменяет таймер, а во время закрытия только задаёт длительность следующего показа.

| Константа | Значение |
|---|---:|
| `ToastTheme.DURATION_SHORT` | 3000 мс |
| `ToastTheme.DURATION_LONG` | 5000 мс |
| Сдвиг при появлении и скрытии | 400 мс |
| Изменение прозрачности | 100 мс |

При появлении уведомление сдвигается от `-HEIGHT` до `0`, непрозрачность растёт от 0 до 1. При закрытии изменения идут в обратную сторону. Используются `DecelerateInterpolator` с коэффициентом 3 и аппаратный слой.

## Отрисовка

На `Canvas` рисуются скруглённый фон текущей темы, жирный текст по центру и необязательный крестик. Если текст не помещается, он сокращается до многоточия с учётом места для кнопки. Область её нажатия — 50 × 50 пикселей.

| Размер | Значение |
|---|---:|
| Ширина | 1260px |
| Высота | 100px |
| Радиус | 20px |
| Размер текста | 36px |
| Кнопка закрытия | 50 пикселей |
| Значок закрытия | 24 пикселя |
| Верхний отступ в `Screen` | 10 пикселей |

Цвета всех четырёх тем определены в [ToastTheme.java](../../voboost-components/src/main/java/ru/voboost/components/toast/ToastTheme.java).

## Тесты

- [ToastTestUnit.java](../../voboost-components/src/main/java/ru/voboost/components/toast/Toast.test/ToastTestUnit.java) проверяет параметры, отрисовку по умолчанию, таймер, касания, уничтожение владельца, повторные показы и снятие обработчиков
- [ToastComposeLifecycleTestUnit.kt](../../voboost-components/src/main/java/ru/voboost/components/toast/Toast.test/ToastComposeLifecycleTestUnit.kt) проверяет подключение, видимость, обновление параметров, замену обработчика и ключа и выход из композиции
- [ToastTestVisual.java](../../voboost-components/src/main/java/ru/voboost/components/toast/Toast.test/ToastTestVisual.java) покрывает визуальные варианты
