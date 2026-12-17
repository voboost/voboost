# Пример компонентов на Java

[English](components-demo-java.md) | **Русский**

Конструкторы и построители Java создают View и подключают обработчики. Данные и состояние поступают из `demo-shared`. Activity показывает `Screen` через `setContentView`.

Текущая реализация: [MainActivity.java](../../voboost-components/src/demo-java/java/ru/voboost/components/demo/java/MainActivity.java). Общие данные и локализация: [demo-shared](../../voboost-components/src/demo-shared). Примеры API для Java, Kotlin и Compose приведены в [руководствах компонентов](components.ru.md).

Команды из `voboost-components` с JDK 17 и закреплённым Android SDK:

```sh
./gradlew :demo-java:assembleRelease
./gradlew :demo-java:testReleaseUnitTest
```

Установка на разрешённое устройство выполняется отдельно: `./gradlew :demo-java:installRelease`. Задачи `demos`, `demosTest`, `demosInstall` в корне библиотеки охватывают все шесть примеров, включая оба варианта CunBA. Последняя задача устанавливает их все. Отладочные сборки отключены.

Проверьте смену языка, светлой и тёмной темы, профиля Free или Dreamer, выбор элементов и подъём экрана. Вкладки и начальные значения задают `DemoContent` и `DemoState`. При ошибке сначала сверьте переданные `Theme`, `Language`, словари переводов и фактический API компонента.

Тесты на компьютере и снимки не подтверждают время отклика, частоту кадров или работу в автомобиле. Если изменилась отрисовка, выполните [полную визуальную проверку](components-visual-testing.ru.md).
