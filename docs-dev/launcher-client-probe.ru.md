# Проверочное приложение для лаунчера

[English](launcher-client-probe.md) | **Русский**

[Отдельное приложение Android](../src/agents/stubs/launcher-client-probe) измеряет конфигурацию уже запущенной Activity. Оно не входит в родительскую сборку Gradle, исходники и DEX продукта, каталог агентов или зависимости выпуска. JUnit и Robolectric нужны только для тестов на компьютере. APK не требует дополнительных библиотек.

Из `src/agents` с настроенными JDK 17, Android SDK и кешем Gradle:

```sh
./gradlew -p stubs/launcher-client-probe --offline --no-daemon testDebugUnitTest assembleDebug
```

APK: `stubs/launcher-client-probe/build/outputs/apk/debug/launcher-client-probe-debug.apk`. Пакет: `ru.voboost.test.launcherclient`. Стартовая Activity: `.ProbeActivity`. Минимальный и целевой уровни API: 28 и 30. Сборка не устанавливает APK.

Найдите TextView по описанию `launcher-client-report`, затем прочитайте **текст**, а не описание. Это строки `key=value` со схемой `schema=launcher-client-v1`:

| Поля | Значение |
| --- | --- |
| `pid`, `instance` | Фактический PID и UUID Activity; оба сохраняются при проверке непрерывности |
| `resumeCount`, `configChangeCount`, `event` | Счётчики жизненного цикла и последнее событие. Обновление разметки не заменяет `event` |
| `densityDpi`, `orientation`, `locales`, `screenWidthDp`, `screenHeightDp` | Текущие ресурсы Activity. Ориентация — целое число из `Configuration`, языки — метки BCP47 через запятую |
| `callbackDensityDpi`, `callbackLocales` | Значения из последнего уведомления об изменении конфигурации. До него — ноль и пустая строка |
| `displayId`, `displayWidthPx`, `displayHeightPx` | Фактический дисплей Activity |
| `windowBounds`, `windowBoundsSource` | Четыре целых через запятую и API30 `windowMetrics` либо API28 `visibleDisplayFrame`; семантика границ различается |
| `viewWidthPx`, `viewHeightPx` | Размеры TextView после расчёта разметки |

В манифесте заявлена обработка изменений плотности, ориентации, размеров экрана, языка и направления письма. Повторный запуск через лаунчер должен вывести на передний план существующую задачу. Сверьте PID и UUID: замена любого из них означает потерю непрерывности. Считайте новый отчёт после уведомления об изменении конфигурации или возобновления работы и обновления разметки.

Тесты на компьютере моделируют изменение ресурсов на API 28 и 30, проверяют актуальность отчёта и сохранение Activity. Они не доказывают доставку конфигурации на устройстве. Сравнивайте значения у одного работающего клиента до и после реального изменения. Холодный запуск — отдельный сценарий: проверьте список языков у нового процесса. См. [проверки](testing.ru.md).
