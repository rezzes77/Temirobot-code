# Temirobot NEXT для программиста

За первое занятие откройте правильный Gradle-проект, проверьте один пример без робота и проследите путь от левого стика до результата. После этого возьмите одно небольшое изменение в отдельной ветке. Допуск к оборудованию оформляется с наставником по [чек-листу](MENTOR.md).

## С чего начать

Для работы с камерой сначала попробуйте [симуляцию двух серий замеров крепления](CAMERA_MOUNT.md). Сравните отчёт из браузера с результатом `node tools/vision/mount_report.cjs data/demo/mount-tune.jsonl data/demo/mount-test.jsonl data/demo/mount.csv`.

| Что есть под рукой | Действие | Ожидаемый результат |
|---|---|---|
| Только ZIP с исходниками | Распакуйте целиком в новый каталог. Откройте [sim/index.html](../sim/index.html) | В браузере доступны готовые матчи, уроки Duo и разбор записей |
| Готовый комплект с JAR и JDK 21 | Откройте `Start.command` на Mac или `Start.cmd` на Windows | Локальный тренажёр с произвольными условиями. Адрес терминала начинается с `http://127.0.0.1:` |
| Только проект для Android | Подготовьте SDK, выполните `./tools/verify.sh prepare-android` и откройте [android](../android/) | Модули TeamCode и FtcRobotController, возможность собрать RC без стендовых библиотек для Mac |
| Нужны все тесты | Используйте Python 3.11 и `./tools/verify.sh prepare` | Контроль источников, чтение записей, изображения, тесты с настоящими классами SDK и имитаторами |
| Уже подготовленный Mac команды | Откройте существующий вложенный каталог `Temirobot-code/android` | Существующие кэши, локальный путь SDK и настройки Gradle можно использовать повторно |

Все команды ниже запускаются **из папки с README.md и каталогами android, data, docs, limelight, sim, tests и tools**, если явно не указан переход в другую папку. В Terminal можно напечатать `cd ` с пробелом и перетащить папку из Finder. В пути допустимы пробелы. Команды проверки компилируют и читают локальные данные. Ни одна из них не устанавливает приложение на Hub.

### Окружение сборки

На Mac команды проверена Android Studio 2026.2 со встроенной JBR 25.0.4.1. У проекта отдельно выбран Temurin 21 через `GRADLE_LOCAL_JAVA_HOME`. Это выбор для сборки Gradle. Конфигурация конкретного компьютера отсутствует в ZIP. При распаковке на другой машине укажите JDK 21 и путь к SDK на этой машине.

- Для Android используйте JDK 21, Gradle Wrapper 9.1.0, Android Gradle Plugin 8.13.2, compileSdk 30, Build Tools 35.0.0, minSdk 24, targetSdk 28. Эти версии относятся к комплекту [FIRST v12.0](https://github.com/FIRST-Tech-Challenge/FtcRobotController/tree/v12.0). Язык исходников TeamCode ограничен Java 8. Встроенный JDK Studio подходит, если его версия 21.
- В Android Studio выберите File → Open → `android`. В настройках Gradle выберите Wrapper и JDK 21. В SDK Manager проверьте Android 11 API 30, Platform Tools и Build Tools. Укажите текущую папку SDK через Studio или `ANDROID_HOME`. Не переносите чужой `local.properties`. Android Emulator для этой проверки не нужен.
- Для сценариев проверки на Mac используется Python 3.11. Полный режим ставит только пакеты [requirements.txt](../tools/vision/requirements.txt) в локальную `.venv`. У OpenCV разные варианты для Python, JVM на Mac и Android. Не подменяйте один другим.
- Для дополнительных проверок JavaScript достаточно Node.js 18 или новее. Отдельные браузерные тесты используют Playwright и установленный Chromium-совместимый браузер. Тренажёр обходится без Node и Playwright.

```sh
python3.11 --version
./tools/verify.sh layout
./tools/verify.sh jvm
```

Увидите строки `PASS`. При ошибке откройте `.verify/logs/имя_проверки.log` и найдите первый отказ выше последнего сообщения об ошибке. При следующем запуске с тем же именем файл заменяется. Внутри логов возможны локальные пути, сохраняйте их на машине команды.

### Два способа подготовки

Если требуется только отладочный APK, используйте минимальный путь. Нужны штатные зависимости Gradle и Android SDK.

```sh
./tools/verify.sh prepare-android
./tools/verify.sh android
```

Первая команда проверяет либо получает только стандартную отладочную подпись из [фиксированной ревизии FIRST](https://github.com/FIRST-Tech-Challenge/FtcRobotController/tree/e14c2aeb33e84d4ea21697beeea9ac49557be870/libs) и проверяет SHA-256. В архиве эта подпись отсутствует. Если файл отличается, скрипт остановится и сохранит его. Не подменяйте эталон личным ключом. Проверка APK при сборке ищет ID `com.qualcomm.ftcrobotcontroller`, ожидаемые классы и отсутствие тестовых устройств и настольного симулятора в DEX.

Для полной проверки исходников используйте следующий вариант.

```sh
./tools/verify.sh prepare
./tools/verify.sh all
```

[deps.py](../tools/deps.py) получает фиксированные зависимости JVM из Maven Central, проверяет их SHA-256, подготавливает стандартный файл FIRST и устанавливает локальные версии NumPy и OpenCV. На первой машине потребуется интернет. `all` объединяет девять программных этапов `check` и пять этапов Android. Живые прогоны по реальным часам запускаются отдельно. **Если всё уже установлено**, можно повторить без скачивания.

```sh
TEMIROBOT_OFFLINE=1 ./tools/verify.sh all
```

Для повторной сборки другой распакованной копии на том же Mac задайте `TEMIROBOT_CACHE` равным абсолютному пути к уже подготовленному `.verify/deps` той же платформы. Проверьте наличие стандартного файла FIRST, SDK, кэша Gradle и дистрибутива Wrapper. В новой папке создайте свою `.venv` через `prepare`. Папка кэша сама по себе не заменяет файлы Android. `TEMIROBOT_OFFLINE=1` запрещает скачивание в подготовительном скрипте и включает Gradle `--offline`. Отдельный Gradle Wrapper при отсутствии своего дистрибутива всё равно потребует первоначальную подготовку.

При успехе APK находится в `android/TeamCode/build/outputs/apk/debug/TeamCode-debug.apk`. Это приложение Robot Controller. Перед заменой на устройстве проверьте версии RC и DS, подпись, сохранённую конфигурацию и возможность восстановления. Установку проводит наставник отдельно.

### Проверка собранного APK без установки

После `assemble` локальный [проверяющий скрипт](../tools/inspect_apk.py) запускает три утилиты Android SDK Build Tools 35.0.0. Его можно повторить и для уже готовой копии файла на Mac.

```sh
python3.11 -B tools/inspect_apk.py
python3.11 -B tools/inspect_apk.py "/путь/к/комплекту/TeamCode-debug.apk" --json
```

- `apksigner` проверяет подпись v2, одного подписанта и совпадение отпечатка с открытым отладочным сертификатом FIRST. Сертификат доступен всем. При передаче комплекта сравнивайте также SHA-256 всего APK с доверенной копией.
- `aapt` проверяет пакет RC, версию, уровни SDK, стартовую Activity и наличие библиотек для обеих архитектур ARM.
- `dexdump` читает аннотации классов из всех DEX. Проверяются 17 названий и групп, доступный конструктор без аргументов, цепочка до LinearOpMode и отключение PortCheck. Содержимое сверяется с [картой имён](../tools/check_project.py). Любая новая регистрация требует явного обновления карты, карточки водителя и тестов.

Инструменты находятся по `android/local.properties`, переменным Android SDK или стандартному расположению SDK. Можно передать `--build-tools` с путём к каталогу версии. Скрипт не вызывает ADB. Это статическая проверка. На роботе проверьте успешную загрузку классов и фактический список, в том числе возможные программы из OnBot Java и Blocks.

### Повторить выпуск побайтно

При обычной сборке в Android Studio или запуске без параметров модуль FIRST записывает местное время сборки в `APP_BUILD_TIME`. Поэтому два исправных APK из одного кода могут иметь разные SHA-256. Для проверки одной версии в двух независимых каталогах можно передать обеим сборкам общее время начала подготовки комплекта. Это единственное изменение в логике времени сборки FIRST. Время матча измеряется отдельными монотонными часами.

1. На Mac откройте исходную папку. Подготовьте зависимости. Соберите ZIP из чистой ревизии через `./tools/verify.sh pack`. Подставьте абсолютный путь к этому архиву в `archive` ниже. Укажите новую папку для распаковки в `copy`. Предполагается, что JDK 21, Python 3.11, Node 18+, Android SDK и Gradle уже доступны в обеих папках. Без Node часть обычных проверок опциональна, для строгой сверки нужен полный комплект.
2. Для обеих копий используйте один SDK через `ANDROID_HOME`. В исходном каталоге может быть свой `android/local.properties`. Убедитесь, что он указывает на тот же SDK. Для автономного режима должны быть доступны пакеты из `prepare` и кэш Gradle. Shell ниже копирует только штатную публичную отладочную подпись FIRST из подтверждённого исходного каталога. Ключи команды не нужны.

```sh
(
  set -eu
  archive="/путь/к/архиву.zip"
  copy="/путь/к/новой папке"
  origin="$PWD"
  python3.11 -B tools/package_source.py --check "$archive"
  mkdir "$copy"
  unzip -q "$archive" -d "$copy"
  mkdir -p "$copy/android/libs"
  cp -n android/libs/ftc.debug.keystore "$copy/android/libs/"
  export TEMIROBOT_OFFLINE=1 TEMIROBOT_CACHE="$origin/.verify/deps"
  export TEMIROBOT_RELEASE_EPOCH="$(date -u +%s)"
  ./tools/verify.sh all
  cd "$copy"
  ./tools/verify.sh prepare
  ./tools/verify.sh all
  python3.11 -B tools/check_release.py "$archive" --against "$origin" --report release.json
)
```

3. Сохраните отчёт. Для сверки с уже выпущенным комплектом используйте его поле `runs[0].release_epoch` вместо нового времени. В Gradle время передаётся через свойство `-PtemirobotReleaseEpoch` в секундах Unix. Поле информации о приложении при таком выпуске содержит момент начала выпуска в UTC. Неверный формат или время из будущего прерывают сборку. Не устанавливайте переменную постоянно.
4. [Проверяющая программа](../tools/check_release.py) сравнивает каждый файл ZIP с обеими папками, заголовки и результаты всех 14 этапов, входные данные, APK, JAR и его ресурсы, отчёты JUnit и Android lint. Блокируются пропуски и смешанные запуски. Отдельная команда `verify.sh` с тем же именем этапа перезапишет его журнал. Тогда запустите `all` заново. Проверка с одним каталогом работает без `--against`. Она не доказывает воспроизводимость двух сборок.

Скрипт сверяет вычисленные хеши файлов и записи локальных тестов. Доверенность источника и физическую работу на реальном устройстве проверяют отдельно. Одинаковое окружение существенно. Другая версия инструментов может изменить содержимое APK или JAR.

## Пять маршрутов по коду

1. **Стик и колёса.** Откройте [RobotMode.read](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/opmode/RobotMode.java) → [Pads](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/hardware/Pads.java) → [Controller](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/Controller.java) → [TeleOpManager](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/TeleOpManager.java) → [PracticeControl](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/PracticeControl.java) → [Drive.manual](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/drive/Drive.java). Сравните шаг с [DuoTest](../tests/core/DuoTest.java) и виртуальным уроком. Положительное число в журнале — команда SDK. К ней применяется направление мотора.
2. **Последнее слово перед записью.** Из [Session.tick](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/Session.java) перейдите в [OutputGuard.apply](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/OutputGuard.java). Найдите `canWrite`. Проверьте, где перечитываются актуальные поля обоих геймпадов, где истекает разрешение и в каком порядке обнуляются моторы при исключении. Метод записи есть только у [Hub](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/hardware/Hub.java). Новый механизм должен вернуть предложение через `Command`.
3. **Сбор и выдача.** Проследите `count.unknown` в TeleOpManager и [Inventory](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/intake/Inventory.java). В ветке с датчиками путь начинается с [GameMechanismInterface.sample](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/scoring/GameMechanismInterface.java) и ведёт в [Mechanisms.step](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/scoring/Mechanisms.java). Отсутствующее наблюдение остаётся `null`. Молчание камеры и ток мотора не подтверждают вход или выход мяча.
4. **Координаты.** В [biobuzz.py](../limelight/biobuzz.py) найдите выходную сигнатуру 7602. Затем откройте [LimelightManager.poll](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/camera/LimelightManager.java), [FrameGate](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/vision/FrameGate.java) и [DuoPanel](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/opmode/DuoPanel.java). Визуальный слой получает только ещё пригодную оценку. Проверьте исчезновение цели, подав повтор одного кадра. Изменение длины пакета требует отдельного теста реального SDK-декодера.
5. **План.** Из [AutoSelection](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/strategy/AutoSelection.java) перейдите в [AutonomousManager](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/strategy/AutonomousManager.java) и [AutoPilot](../tests/sim/AutoPilot.java). Выберите номер старта в панели и сравните с тем же профилем при сбое. На RC движение проверяет отдельный [Route.block](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/Route.java). Предпросмотр не разрешает моторы.

Подробное распределение обязанностей дано в [архитектуре](ARCHITECTURE.md). Для чтения автомата состояний с нуля используйте [пример Java](JAVA_FOR_TEAM.md) по ветке Match.

## Какой профиль менять

Сначала с наставником сравните действующую конфигурацию с [картой XML](WIRING.md). При совпадении имён вводить номера портов для Drive, Manual и Duo не требуется.

| Канал | Имя в ручном профиле | Направление SDK |
|---|---|---|
| FL | `frontLeft` | REVERSE |
| FR | `AmirRight`, резервное `frontRight` | FORWARD |
| BL | `backLeft` | FORWARD |
| BR | `backRight` | REVERSE |
| Сбор | `intake` | FORWARD |
| Левый ролик | `shooterLeft` | FORWARD |
| Правый ролик | `shooterRight` | REVERSE |
| Заслонка | `servo` | Команда положения, фактический угол неизвестен |
| Limelight 3A | `limelight` | Только при выбранном источнике |

Это отображение исходных настроек команды. Записи `spinner` и неизвестные датчики не включают механизмов. Для хода по именам номера портов не вводят в исходники. Физическая конфигурация Driver Station всё равно должна связывать правильные устройства с этими именами. Два имени переднего правого не должны указывать на два разных двигателя. Имя «REV Hex» не даёт числа тиков на сантиметр.

- В [Profile](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/config/Profile.java) методы `namedDrive()`, `namedManual()` и `namedDuo()` получают одну базу. Изменение общей фабрики затрагивает все три режима. Сохраните предел команды 1,0 и точный режим 0,35, зону покоя 0,08 и нарастание 2 единицы за секунду, если нет специального задания на новый опыт.
- [CrewMap](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/config/CrewMap.java) проверяет назначение кнопок. При смене раскладки проверьте пары RB/LB и LT/RT в обоих направлениях и удержание отмены на каждом пульте. Обновите подсказку `guide()`, [карточку](T5_FIELD_RU.pdf), упражнения, тесты и макет тренажёра вместе.
- Для Match применяется `Profile.robot()`. Пройдите [лист измерений](PROFILE.md) на отдельной локальной ветке. Не переносите параметры из `tests/Fixture` или коэффициенты симуляции и не меняйте подтверждение всех механизмов одним флагом. Реальные адреса хабов и личные журналы храните у команды.

## Как проверить правку

В рабочем Git-каталоге сначала проверьте `git status --short --branch` и сохраните нужную точку возврата. В распакованном ZIP Git-истории нет. Выберите минимальный тест, на котором воспроизводится проблема. Запишите конкретное условие в тест, дождитесь его отказа на прежней версии, исправьте причину и повторите также соседние режимы. Снимок со штатной остановкой и с отказом нужен для каждого нового движения.

| Команда из корня проекта | Что она даёт |
|---|---|
| `./tools/verify.sh layout` | Меню OpMode, изоляция SDK, ссылки документации и единственное место записи приводов |
| `./tools/verify.sh jvm` | Тесты контроллера, смоделированных датчиков, матча, правил, навигации, журнала. Работает без Android |
| `./tools/verify.sh simulate` | Короткие сценарии взаимодействия, вывод в `.verify/integration.html` и `.verify/integration.csv` |
| `./tools/verify.sh sdk` | Компиляция против классов FTC, реальные типы Gamepad и LLResult, жизненный цикл с имитаторами и отказы между записями |
| `./tools/verify.sh python` | Сверка начисления, графиков, реальных протоколов, журналов и разметки |
| `./tools/verify.sh legacy` | Регрессии исходной программы вне сборки. `REPRODUCED` обозначает воспроизведение известной ошибки в старой модели |
| `./tools/verify.sh vision` | Изображения, пакеты, OpenCV, освещение, загрязнённый фон, задержки и метки |
| `./tools/verify.sh stress` и `./tools/verify.sh replay` | Быстрый прогон контроллера и побайтная сверка повторов на фиксированном старте |
| `./tools/verify.sh simulator` | Сверка модельных данных, проверка примеров, сборка JAR, при наличии Node также контракты интерфейса |
| `./tools/verify.sh check` | Все девять программных этапов. `simulate` выполняется внутри `jvm` |
| `./tools/verify.sh android` | Обзор модулей, задач Gradle, clean и assembleDebug, testDebugUnitTest, lintDebug |
| `./tools/verify.sh all` | Все этапы `check` и `android`. Отдельно смотрите предупреждения Android lint и строки SKIP |

### Отдельные длительные проверки

```sh
./tools/verify.sh loopcost
./tools/verify.sh endurance
./tools/verify.sh duration 1
python3.11 -B tools/sim/build.py full
```

1. `loopcost` сравнивает способы ожидания с одинаковыми скриптами SDK. Метод, единицы и исходные результаты приведены в [TELEMETRY](TELEMETRY.md).
2. `endurance` выполняет полный цикл двух OpMode с имитаторами по реальным часам. Проверьте последнюю ненулевую команду, первый ноль, отдельное время возврата из режима, три разрыва данных камеры и закрытие файлов.
3. `duration 1` выполняет один 158-секундный прогон автомата на JVM с виртуальными устройствами. Увеличивайте только количество матчей. `duration 10` занимает более 26 минут.
4. `build.py full` заново считает 91 200 виртуальных матчей. Временный файл удаляется после сверки. В обычном `check` проверяется ограниченная выборка и целостность сохранённого исследования. Обоснование эксперимента и зависимых серий дано в [VIRTUAL_MATCHES](VIRTUAL_MATCHES.md).

Для дополнительного теста интерфейса соберите `python3.11 -B tools/sim/build.py jar` и выполните `node tools/sim/test_browser.cjs` в среде с Playwright. Укажите путь к исполняемому файлу имеющегося Chromium-совместимого браузера в `CHROME_PATH` либо используйте Chromium среды Playwright. Используется временный профиль. Данные матчей и тренировки не отправляются на внешние серверы.

## Пример изменения без робота

Задача занятия — убедиться, что повтор старого кадра не создаёт новый мяч. Запустите команду проверки SDK. Откройте [SeasonPacketTest](../tests/sdk/SeasonPacketTest.java) и найдите проверку дубликата. Добавьте повтор того же результата между двумя последующими опросами. Требования к счётчикам зависят от интервала опроса. Когда опрос ещё не назначен, счётчик повторов не растёт. Когда приходит тот же результат, не растёт число новых кадров. Время исходного наблюдения нельзя освежить таким пакетом. После истечения допуска не должно быть координат. Для восстановления нужны разные пригодные результаты. В конце проверьте, что число подтверждённых сборов так и не изменилось в смежном сценарии Duo. Такой тест не требует доступа к камере или исполнительным устройствам.

## Замена версии и возврат

- В чистом репозитории `./tools/verify.sh pack` упаковывает конкретную ревизию Git без локальных настроек, стандартного ключа, SDK и кэшей. Проверка уже полученного архива выполняется командой `python3.11 -B tools/package_source.py --check "имя.zip"`. Идентификатор ревизии записан в комментарии ZIP. Файлы в архиве нужно извлекать инструментом, сохраняющим права запуска, например `unzip` на Mac.
- Для проверки исходной резервной копии в Git-каталоге выполните `git bundle verify "/путь/rollback-5fc9cc0.bundle"`. Для отдельной копии воспользуйтесь `git clone "/путь/rollback-5fc9cc0.bundle" Temirobot-before` в родительском каталоге, где ещё нет папки `Temirobot-before`, и проверьте `git -C Temirobot-before rev-parse --short HEAD`. Ожидается `5fc9cc0`. Резервная копия кода не содержит установленное приложение, хранилище Driver Station и физическую конфигурацию.
- Нельзя считать успешно собранный новый APK способом отката. До обновления нужен отдельно сохранённый рабочий вариант RC и план восстановления с наставником.

[Начало](../README.md) · [Инструкция на тренировку](MENTOR.md) · [Камера](LIMELIGHT_NEXT.md) · [Диагностика](DIAGNOSTICS.md)
