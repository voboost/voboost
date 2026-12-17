# Нативные зависимости

[English](native-dependencies.md) | **Русский**

Сначала выполните [`make init`](build.ru.md) из корня продукта. Остальные команды запускайте в `src/inject` с NDK r29, CMake и Ninja. Нативный код Android собирается для API 28. LSPlant и внедряемая библиотека используют `c++_static`. Для проверок исходников задайте временный каталог внутри проекта:

```sh
mkdir -p build/tmp
export TMPDIR="$PWD/build/tmp"
node ../../tools/release/native-submodules.ts
```

Реестр [подмодулей](../.gitmodules) находится в корне продукта. Перед загрузкой каждого уровня инструмент сверяет URL, режим и gitlink с HEAD и индексом. Не загружаются только тестовые `lsparself` и `lsprism` LSPlant. Команда выше повторяет проверку без загрузки.

## Dobby и LSPlant

### Проверка исходников

В репозитории продукта закреплены Dobby `5dfc8546954ce3b3198132ab13fddb89ee92cdd7` и LSPlant `a96c7978a9fe578e0e265cc8e45cb117fa8250a3`. Патчи проекта добавляют поддержку NDK r29. [Подготовка](../src/inject/tools/prepare-native-third-party-source.ts) проверяет состояние подмодулей и патчей, а затем готовит копии с известной ревизией в `build/third-party-source/`. Оригиналы не меняются. Неожиданные изменения и посторонние файлы исходников останавливают сборку.

```sh
make test-third-party-source-contract
```

Готовые архивы находятся в `src/inject/prebuilt/<abi>/`:

| Результат | `arm64-v8a` | `armeabi-v7a` | Потребитель |
| --- | --- | --- | --- |
| `prebuilt/<abi>/libdobby.a` | сборка из закреплённых исходников | готовый архив, исключение | статически включается в `libimplant.so` |
| `prebuilt/<abi>/liblsplant_static.a` | сборка из закреплённых исходников | сборка из закреплённых исходников | статически включается в `libimplant.so` |
| `prebuilt/<abi>/libdex_builder_static.a` | собирается с LSPlant | собирается с LSPlant | статически включается в `libimplant.so` |

После подключения к ART внедряемая библиотека напрямую вызывает LSPlant, отдельная динамическая библиотека LSPlant не нужна. Для каждого ABI статически включается одна копия среды C++. Исключения C++ и RTTI включены. Из результатов сборки в Git хранятся только архив Dobby для armv7 и сведения о его происхождении.

### Сохранённый armv7-архив Dobby

Закреплённая ревизия Dobby не собирается для ARM, поэтому `prebuilt/armeabi-v7a/libdobby.a` остаётся единственным готовым архивом в репозитории. Это точный файл `prefab/modules/dobby/libs/android.armeabi-v7a/libdobby.a` из Maven Central [`io.github.vvb2060.ndk:dobby:1.2`](https://repo.maven.apache.org/maven2/io/github/vvb2060/ndk/dobby/1.2/dobby-1.2.aar). SHA-256 AAR — `251f48ae21686d7f69276c50644ca345f450e45110057437f7d76bb14cddf3a1`; опубликованные метаданные — API 16, NDK 22 и STL `none`. [POM](https://repo.maven.apache.org/maven2/io/github/vvb2060/ndk/dobby/1.2/dobby-1.2.pom) указывает Apache-2.0 и [исходную лицензию](https://github.com/LSPosed/Dobby/blob/master/LICENSE). Эти сведения не заменяют требование NDK r29 для текущего проекта.

Исходный коммит, из которого собран архив, неизвестен. Репозиторий не заявляет, что его байты воспроизводятся из закреплённой ревизии Dobby или другой известной ревизии. [Запись происхождения](../src/inject/prebuilt/armeabi-v7a/libdobby.provenance.json) фиксирует опубликованный источник и хеши архива: SHA-256 `fbaeb9cfe18f6953ad4d24cad34ed4fdd04964fcea0f74ce09285e5dbd11e2fd`, Git blob `e9f6677dcbb3a859f742bbf6a4e681eb536c3e67`.

```sh
make test-armv7-dobby-prebuilt
```

Для замены нужно проверяемое происхождение исходников; эквивалентного бинарника или переименованного архива недостаточно.

### Проверка сборки

```sh
make build-native
make check-prebuilt
```

`make build-native` проверяет исходники до компиляции сторонних библиотек. `make check-prebuilt` проверяет динамические библиотеки обоих ABI: ET_DYN, целевую архитектуру, SONAME, доступность динамической секции и точный набор `DT_NEEDED`. `libc++_shared.so` недопустима: среда C++ подключена статически. Это проверка сборки, а не внедрения в ART или работы в автомобиле.

## libsepol

В `third_party/libsepol` закреплён коммит Android `c4882b81f186bc131f79ad0b28808bbeef6fc678` из `https://android.googlesource.com/platform/external/libsepol`. [Патч проекта](../src/inject/patches/libsepol/0001-android-xperms-layout.patch) с SHA-256 `d12b749a57b7eee47eae4b7b52aaac986ae516145bf161101dca0ae1370d04d9` добавляет итоговое представление Android ioctl xperms. При развёртывании правил он разделяет виды операций и драйверы. В патч включён регрессионный тест.

```sh
node tools/prepare-libsepol-source.ts --apply
make test-third-party-source-contract
```

[Инструмент подготовки](../src/inject/tools/prepare-libsepol-source.ts) принимает чистую закреплённую ревизию, если патч применим, или результат применения именно этого патча, если изменения можно обратить. Другие изменения отслеживаемых файлов и посторонние исходники запрещены. Неотслеживаемые `.o`, `.a` и `.d` считаются остатками компиляции, а не свидетельством состояния исходников или успешного теста. Полная проверка также сверяет `.gitmodules`, ссылки Git и применение патча в одноразовой чистой копии.

[Условия третьих сторон](../src/inject/THIRD_PARTY.md), исходные лицензии, патчи и сведения о происхождении находятся рядом с исходниками. Хеши зависимостей подтверждают происхождение, но не совместимость с прошивкой. См. [системную часть](native.ru.md) и [компоновку QNX](cluster-link-inputs.ru.md).
