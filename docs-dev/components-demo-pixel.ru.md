# Попиксельное сравнение компонентов

[English](components-demo-pixel.md) | **Русский**

[demo-pixel](../../voboost-components/src/demo-pixel) рисует компоненты на изображении 1920×720 и сравнивает результат со снимками с оборудования. `PixelComparator` показывает различия и сверяет долю совпавших пикселей с `expected-diff.json`. Снижение этой доли означает регрессию. При первом запуске программа может записать отсутствующее значение, поэтому успешный тест не заменяет просмотра результата.

Из `voboost-components` выполните:

```sh
./gradlew :demo-pixel:demoPixelVerify
```

Отдельный запуск `./gradlew :demo-pixel:testReleaseUnitTest --rerun-tasks --tests "ru.voboost.components.demo.pixel.<TestClassName>"` нужен для диагностики конкретного случая и не заменяет полную проверку. См. [как сверять отчёты и эталоны и удалять временные изображения](components-visual-testing.ru.md).

Сборка: `./gradlew :demo-pixel:assembleRelease`. Установка на разрешённое устройство: отдельная команда `./gradlew :demo-pixel:installRelease`. Изображение с компьютера не подтверждает работу в автомобиле.
