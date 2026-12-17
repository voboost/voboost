# Пример компонентов на Compose

[English](components-demo-compose.md) | **Русский**

Activity использует `setContent` и `VoboostDemoApp`. За состояние отвечает `DemoViewModel`, а обёртки `AndroidView` вызывают Java View. При обновлении коллекций сохраняйте идентификаторы элементов и не меняйте владельца жизненного цикла.

Текущая реализация: [MainActivity.kt](../../voboost-components/src/demo-compose/java/ru/voboost/components/demo/compose/MainActivity.kt). Общие данные и локализация: [demo-shared](../../voboost-components/src/demo-shared). Примеры API для Java, Kotlin и Compose приведены в [руководствах компонентов](components.ru.md).

Команды из `voboost-components` с JDK 17 и закреплённым Android SDK:

```sh
./gradlew :demo-compose:assembleRelease
./gradlew :demo-compose:testReleaseUnitTest
```

Установка на разрешённое устройство выполняется отдельно: `./gradlew :demo-compose:installRelease`. Задачи `demos`, `demosTest`, `demosInstall` в корне библиотеки охватывают все шесть примеров, включая оба варианта CunBA. Последняя задача устанавливает их все. Отладочные сборки отключены.

Проверьте смену языка, светлой и тёмной темы, профиля Free или Dreamer, выбор элементов и подъём экрана. Вкладки и начальные значения задают `DemoContent` и `DemoState`. При ошибке сначала сверьте переданные `Theme`, `Language`, словари переводов и фактический API компонента.

Тесты на компьютере и снимки не подтверждают время отклика, частоту кадров или работу в автомобиле. Если изменилась отрисовка, выполните [полную визуальную проверку](components-visual-testing.ru.md).
