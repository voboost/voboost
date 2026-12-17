# Пример компонентов на Kotlin

[English](components-demo-kotlin.md) | **Русский**

Activity без Compose использует Java View и расширения `Section.addButton`, `addCheckbox`, `addRadio`, `addSelect`, `addButtons`. Тему и язык передают явно тому же ядру Java. Экран устанавливается через `setContentView`.

Текущая реализация: [MainActivity.kt](../../voboost-components/src/demo-kotlin/java/ru/voboost/components/demo/kotlin/MainActivity.kt). Общие данные и локализация: [demo-shared](../../voboost-components/src/demo-shared). Примеры API для Java, Kotlin и Compose приведены в [руководствах компонентов](components.ru.md).

Команды из `voboost-components` с JDK 17 и закреплённым Android SDK:

```sh
./gradlew :demo-kotlin:assembleRelease
./gradlew :demo-kotlin:testReleaseUnitTest
```

Установка на разрешённое устройство выполняется отдельно: `./gradlew :demo-kotlin:installRelease`. Задачи `demos`, `demosTest`, `demosInstall` в корне библиотеки охватывают все шесть примеров, включая оба варианта CunBA. Последняя задача устанавливает их все. Отладочные сборки отключены.

Проверьте смену языка, светлой и тёмной темы, профиля Free или Dreamer, выбор элементов и подъём экрана. Вкладки и начальные значения задают `DemoContent` и `DemoState`. При ошибке сначала сверьте переданные `Theme`, `Language`, словари переводов и фактический API компонента.

Тесты на компьютере и снимки не подтверждают время отклика, частоту кадров или работу в автомобиле. Если изменилась отрисовка, выполните [полную визуальную проверку](components-visual-testing.ru.md).
