# Компонент Popup

[Screen](component-screen.ru.md) | [Tabs](component-tabs.ru.md) | [Panel](component-panel.ru.md) | [Section](component-section.ru.md) | [Radio](component-radio.ru.md) | [Checkbox](component-checkbox.ru.md) | [Button](component-button.ru.md) | [Buttons](component-buttons.ru.md) | [Select](component-select.ru.md) | [Dialog](component-dialog.ru.md) | **Popup** | [Toast](component-toast.ru.md) | [Text](component-text.ru.md) | [Hint](component-hint.ru.md) | [Font](component-font.ru.md) | [Theme](component-theme.ru.md) | [Language](component-language.ru.md).

[English](component-popup.md) | **Русский**

`Popup` управляет окном поверх основного интерфейса. Готовый диалог с действиями описан в [Dialog](component-dialog.ru.md), а выбор из списка — в [Select](component-select.ru.md).

## Архитектура

- **[Popup.java](../../voboost-components/src/main/java/ru/voboost/components/popup/Popup.java)** — подкласс `android.app.Dialog` с поддержкой анимаций
- **Нет обёртки для Compose** — базовая инфраструктура, используемая [Dialog](component-dialog.ru.md) и [Select](component-select.ru.md)

## Назначение

Возможности `Popup`:
- Полупрозрачный затемняющий фон
- Скруглённая панель содержимого в цветах темы
- Появление и исчезновение с изменением масштаба и прозрачности, 300 мс / 150 мс
- Закрытие по касанию вне панели (настраивается)

`Dialog` и `Select` передают своё содержимое в `Popup`.

## API

```java
Popup popup = new Popup(context);
popup.setTheme(Theme.FREE_DARK);
popup.getCurrentTheme();
popup.setPopupContentView(myView);
popup.setDismissOnTouchOutside(true);
popup.setAnimationDuration(300);   // -1 восстанавливает значение по умолчанию
popup.setOnDismissAction(() -> { /* очистка */ });
// Если обработчик больше не нужен, вызовите popup.clearOnDismissAction().
popup.show();
popup.dismissWithAnimation();
popup.getOverlayViewForTest();     // только для тестов: полный overlay-view
```

`setAnimationDuration` задаёт длительность появления в миллисекундах. Для исчезновения берётся половина с округлением вниз. `-1` возвращает стандартные 300 и 150 мс. Ноль и значения меньше `-1` вызывают `IllegalArgumentException`.

### Управление жизненным циклом

`Popup` ищет `Activity` во вложенных `ContextWrapper` с защитой от циклов. Если `Activity` реализует `LifecycleOwner`, во время показа действует один наблюдатель. Повторный `show()` заменяет его, а закрытие снимает ровно один раз. Уничтожение `Activity` закрывает окно. Без владельца жизненного цикла автоматического закрытия нет.

Задавайте обработчик закрытия через `setOnDismissAction`. Он вызывается один раз за завершённый показ. Для снятия используйте `clearOnDismissAction()`: старый `setOnDismissListener(Runnable)` оставлен для совместимости, и Java не может выбрать между ним и системным методом при передаче `null`.

### Рекомендации

- Для обычного закрытия используйте `dismissWithAnimation()`. Повторный вызов во время исчезновения ничего не меняет. `dismiss()` отменяет анимацию и сразу закрывает окно
- Без владельца жизненного цикла предусмотрите явное закрытие. Освободите ссылки после закрытия
- Не добавляйте содержимое окна одновременно в другой контейнер

## Размеры

| Свойство | Значение |
|----------|-------|
| Ширина панели | 1300px |
| Радиус скругления | 20px |
| Внутренний отступ | 0 пикселей |
| Длительность появления / скрытия | 300 мс / 150 мс |
| Диапазон масштаба | 0.8 → 1.0 |

## Структура файлов

```
popup/
├── Popup.java         # Основная реализация
├── PopupTheme.java    # Цвета, размеры
├── Popup.test/
│   ├── PopupTestUnit.java
│   └── PopupTestVisual.java
└── Popup.screenshots/
```
