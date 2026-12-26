# От такта управления до Hub

Начните с [каталога Java](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/). В Android Studio откройте папку [android](../android/). Модуль FtcRobotController содержит каркас FIRST, модуль TeamCode содержит приложение команды. Драйверы и классы с аннотациями SDK живут по одну сторону границы, расчёт команд, правила и стратегия работают на обычной JVM по другую. Архив `teamcode (2)`, программы для ноутбука и подменные устройства из тестов не попадают в DEX.

## Кто принимает решение

`PracticeDrive` и `PracticeManual` оставляют знакомое управление T4. `PracticeDuo` добавляет двух операторов и чтение Limelight после явного выбора в INIT. При отсутствии камеры разрешённое ручное управление сохраняется. `Driver` и `MatchAuto` используют профиль с обязательными измерениями. В поставке он заблокирован для неподтверждённых движений. Ни результат симуляции, ни выбор в AutoCheck не открывают этот профиль.

```text
RobotMode       INIT → START → монотонное время → finally
    │
    ├─ Hub / Pads / камера → Inputs
    │
    └─ Session.tick
          ├─ Controller.beforeRead → при просрочке пропустить чтение
          ├─ Source.read → снимок Inputs этого такта
          ├─ Controller.step
          │     ├─ Drive + PracticeControl       T4
          │     ├─ TeleOpManager + PracticeControl + Inventory   T5
          │     └─ Route / Driver + Mechanisms   профиль Match
          └─ Command → OutputGuard → Hub → SDK
               │        ↑ проверка владельцев, связи, STOP и времени
               └─ DS / Recorder / Preview в DryRun
```

## Карта ответственности

В таблице первая колонка задаёт роль. При поиске в Android Studio используйте имена классов в средней колонке. Так, RobotCore обозначает жизненный цикл команды. Библиотека FIRST с тем же названием остаётся исходной.

| Роль | Основные классы | Граница ответственности |
|---|---|---|
| RobotCore | [RobotMode](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/opmode/RobotMode.java), [Session](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/Session.java), [Controller](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/Controller.java) | Одно состояние на START. Сначала проверка времени, затем вход, решение и исполнение. Выход через finally |
| HardwareManager | [Hub](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/hardware/Hub.java), [Ports](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/config/Ports.java), [Pads](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/hardware/Pads.java) | Один hardwareMap на режим. Привязка, проверка совпадений и опрос. Записи разрешает OutputGuard |
| Drivetrain | [Drive](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/drive/Drive.java), [Odometry](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/drive/Odometry.java) | Смешивание, ограничение, плавность и отдельная оценка пройденного пути при наличии измерений |
| Intake | [Beam](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/intake/Beam.java), [PracticeControl](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/PracticeControl.java), [Mechanisms](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/scoring/Mechanisms.java) | Ручные запросы и обработка импульсов подтверждённых датчиков разделены |
| Inventory | [Inventory](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/intake/Inventory.java) | Нижняя и верхняя границы запаса. Регистрация запроса, подтверждения и источника знания |
| GameMechanismInterface | [Контракт](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/scoring/GameMechanismInterface.java), Mechanisms, [Rollers](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/scoring/Rollers.java), [ShotTable](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/scoring/ShotTable.java) | Согласованный снимок входа, заслонки, выхода и дома при наличии датчиков. Расчёт предложения для командного вектора. Мощность T4/T5 и скорость Match имеют разные единицы |
| Vision | [ColorDetections](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/vision/ColorDetections.java), [CameraGeometry](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/vision/CameraGeometry.java), [FtcCamera](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/camera/FtcCamera.java) | Разбор пакета 7602 и лучей. Для отдельной UVC-камеры предусмотрен VisionPortal. Чёрные мячи имеют собственный формат |
| LimelightManager | [LimelightManager](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/camera/LimelightManager.java), [FrameGate](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/vision/FrameGate.java), [StreamMetrics](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/vision/StreamMetrics.java) | Опрос последнего результата SDK, проверка слота, возраста, порядка и прогрева. Кэш не продлевает срок видимости |
| AprilTagLocalization | [AprilTagLocalization](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/vision/AprilTagLocalization.java), [TagAdapter](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/camera/TagAdapter.java) | Группы 36h11, согласованность участников и относительная оценка. У UVC свой адаптер единиц |
| PoseEstimator | [PoseEstimator](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/navigation/PoseEstimator.java), WheelAgreement, BoundedPid, WaypointFollower | Оценка в симуляции и проверка данных. Для поправки требуется проверенный неподвижный ориентир. Тестовые коэффициенты не управляют шасси |
| AutonomousManager | [AutonomousManager](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/strategy/AutonomousManager.java), AutoSelection, [Route](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/Route.java) | Четыре виртуальных профиля, предварительный просмотр в AutoCheck. У физической ветки отдельные допуски Route |
| TeleOpManager | [TeleOpManager](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/TeleOpManager.java), CrewSetup, CrewMap, CrewNotice, DuoPanel | Привязка двух пультов, нейтраль, согласие, повторная проверка кнопок, приоритет отмены |
| MatchTimer | [MatchTimer](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/rules/MatchTimer.java) | Общие константы для модели и двух независимых периодов на RC. Время само не запускает режим |
| StrategyEngine | [StrategyEngine](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/strategy/StrategyEngine.java), [Scoreboard](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/rules/Scoreboard.java), Ranking | Виртуальные приоритеты, очки и RP. На роботе нет доступа к официальному счёту поля |
| SafetyManager | [OutputGuard](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/OutputGuard.java), Session, Controller | Допуск режима, каналов, срока и нейтрали, запрет повторного движения после окончательной остановки |
| Diagnostics | [ReadOnlyMode](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/opmode/ReadOnlyMode.java), DiagnosticMode, DuoRehearsal, [Diagnostics](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/Diagnostics.java) | Пассивные экраны для команды и накопление характеристик цикла |
| Telemetry | [Recorder](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/Recorder.java), [VisionJournal](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/camera/VisionJournal.java), LineJournal | Экран DS и два разных вида ограниченных журналов. Запрос остановки не ставится в очередь |
| Replay | [Desktop](../tests/sim/Desktop.java), [reader.js](../sim/reader.js), [replay.js](../sim/replay.js) | Воспроизведение записей на ноутбуке без отправки команд на RC |
| Configuration | [Profile](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/config/Profile.java), [LimelightConfig](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/config/LimelightConfig.java) | Привязки для RC меняются в исходном коде и проходят новую сборку |

Группа Diagnostics имеет три варианта исполнения. Ветви IntakeCheck, FeederCheck, ShooterCheck, VisionCheck, BallCheck, ColorCheck, TagCheck и AutoCheck используют DiagnosticMode с Hub в режиме INSPECT без Session. DuoCheck работает через ReadOnlyMode без hardwareMap. Inspect не создаёт сеанс выдачи, DryRun передаёт расчёт в Preview. Скрытый стендовый PortCheck помечен `@Disabled` и к этим проверкам не относится.

Контроллер использует монотонное время. RobotMode берёт последний отсчёт перед подтверждённой проверкой INIT, чтобы долгий вызов на границе START не продлевал период. Срок команды привязан к началу такта. Паузы между дублирующимися отсчётами и влияние на загрузку разобраны в [телеметрии](TELEMETRY.md).

## Пять правил, которые надо сохранить при правках

[WheelCheck](WHEELS.md) также использует DiagnosticMode. Его Hub остаётся в INSPECT с привязкой четырёх имён от Drive. WheelSurvey работает с приращениями счётчиков, WheelJournal создаёт один файл после явного Y. Привязка имён не даёт права на запись в устройства. Любая попытка подготовки или выдачи в INSPECT перехватывается в самом Hub.

1. **Один владелец.** Только [Hub](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/hardware/Hub.java) ищет устройства и вызывает методы записи. [Ports](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/config/Ports.java) проверяет имя, альтернативу, тождество устройства, контроллер и номер, тип порта, ожидаемый адрес и знак. SPINNER пропущен всегда. Без всех обязательных колёс база не получает команд. Режим без камеры сохраняет проверенное ручное вождение.
2. **Один цикл, один снимок.** Монотонные миллисекунды System.nanoTime()/1 000 000. У робота, кадра и пультов разные часы. Время DS не вычитается из времени RC. Каждый отчёт копируется отдельно, физически синхронного чтения разных хабов нет. В Driver второй геймпад остаётся наблюдателем. В Duo он обязателен и отвечает за механизмы. В AUTO после старта оба пульта исключены. Перед отдельными записями перепроверяются актуальные разрешения. Отозвать право на ненулевую команду можно в середине такта.
3. **Сначала запреты.** [Controller](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/Controller.java) сначала проверяет STOP, профиль, связь, срок и паузу между циклами. Затем требуется нейтраль. Приоритеты — остановка, разрешения, команды водителя, помощь или выбранный маршрут. Контроль цели теряет право на движение при потере кадра. Для TELEOP ручной поворот сразу отбирает управление у помощи. B сбрасывает запросы и требует нейтраль. При отказе питания, связи, записи или прерванном ходе нужен осмотр и новый START после устранения причины.
4. **Полный выход.** Каждый такт получает новую команду с нулевыми моторами и gate=null. Число ноль у серво означало бы движение к краю. Закрытие — отдельное действие во время проверенного хода. [OutputGuard](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/OutputGuard.java) проверяет разрешённые каналы, согласованность роликов и подачи, конечность величин, живой STOP, связь и сроки перед каждой записью. При сбое выполняется попытка обнуления каждого принадлежащего режиму мотора, даже если другой мотор не ответил. Повторные ненулевые команды запрещены. В Inspect нет пути выдачи, в DryRun используется Preview, а аппаратный исполнитель пассивен даже для нулей.
5. **Сначала остановка, потом ресурсы.** [Session](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/Session.java) перехватывает ошибки чтения и расчёта. В finally исполнитель получает STOP до закрытия VisionPortal. Вызовы SDK могут блокироваться. Записи нескольких каналов не атомарны, а обнуление не останавливает инерцию. Программа не гарантирует остановку при зависании Android, обрыве питания или потере связи с Hub. Проверяйте штатную остановку DS и доступ к аппаратному выключателю под присмотром наставника.

## Знаки и единицы

[Drive](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/drive/Drive.java) получает X вперёд, Y влево и W против часовой стрелки. Команды в долях максимума. Pads переводит стики FTC в −left_stick_y, −left_stick_x и −right_stick_x. Положительный угол IMU совпадает с W при правильной установке. В T4 и T5 сохранена старая схема монтажа и левый стик из MyAmircode. Для этих режимов в микшер передаются `X = −strafe, Y = 0, W = −forward`. Например, при полностью отклонённом вперёд левом стике на стандартной раскладке после разгона получаем команды `+1, −1, +1, −1` до направления SDK. Не меняйте знаки наугад.

| Модель | FL | FR | BL | BR |
|---|---|---|---|---|
| DIFFERENTIAL_2 | X−W | X+W | нет | нет |
| DIFFERENTIAL_4 | X−W | X+W | X−W | X+W |
| MECANUM | X−Y−W | X+Y+W | X+Y−W | X−Y+W |

Весь вектор делится на максимум из единицы и абсолютных значений колёс. Знак механического монтажа задаётся один раз в Hub.prepare через setDirection. При смене направления SDK меняет знак тиков, поэтому ноль одометрии берётся после подготовки. Для добровольного режима поля на mecanum вращаем команду на минус текущий курс, начальная ось совпадает с положением базы. Потеря IMU снимает команду и требует вернуть органы управления в нейтраль, затем остаются оси робота.

### Изменение стика во время записи

Один отсчёт из `Pads.Reader` создаёт вектор для четырёх колёс. До каждой записи и после последней физической записи `OutputGuard` заново проверяет разрешения. Для ненулевых колёс в Drive и Manual сравниваются левый стик в `Session.latest` и текущие поля SDK, а в Duo проверяются оба пульта. Критерий `Drive.sameStick` требует хотя бы одну общую активную ось. У каждой общей активной оси знак должен сохраниться. Шум в мёртвой зоне игнорируется. Невалидные и бесконечные значения отбрасываются.

Если условие перестало выполняться, оставшиеся старые команды отбрасываются. Каждый привод независимо получает попытку нулевой мощности. В Drive при сохранённом RB сбрасывается только разгон, гистерезис LT сохраняется. В Manual и Duo отзывается и разрешение на механизмы. Потеря владельца пульта, STOP, ошибка нуля или истечение срока имеют приоритет. Проверки ограничивают окно гонки. Они не отменяют уже переданную мощность мгновенно и зависят от доставки нового состояния с DS. Граница аппаратной записи и тормозной путь требуют замера на стенде.

## Камера и механизмы

1. **Duo.** При явном выборе в INIT значение `COLORS` или `APRILTAG` задаёт ожидаемый источник. [Сезонная конфигурация](LIMELIGHT_NEXT.md) предполагает слоты 1 и 2. Опрос камеры не включает запись пайплайна. Кадр с неподходящим слотом, недопустимым возрастом, порядком или структурой отбрасывается. Из расчёта исключается предыдущая цель. Наблюдение попадает в DuoPanel, телеметрию и при наличии журнала в CSV. Состояние `BOTH_PRESS_A` может измениться только от действий водителей. Изображение не разрешает подачу и не меняет курс.
2. **Измерения.** Координаты `u, v` нормированы в изображении от левого верхнего угла. Для смещений AprilTag из Limelight оси направлены вправо, вниз и вперёд. Компоненты переводятся в сантиметры в адаптере SDK. Пересчёт в базу робота требует измеренного крепления. У платформы положительный угол налево. Сферу видимости и углы проверяйте по [фактическим замерам](CAMERA_LOG.md). Метки 30–45 на подвижных объектах не являются опорами для коррекции постоянной позиции.
3. **Отдельная ветка Match.** При подтверждённой UVC-камере пользовательская команда вправо в Driver и этап PICKUP в AUTO выбирают POLLEN, в остальных случаях анализируется CELL. После переключения требуется новый устойчивый кадр. В этом тракте `TagAdapter` принимает собственную осевую систему FTC с X вправо, Y вперёд, Z вверх. Смещение камеры до точки подачи измеряется на роботе. Расстояние от наклейки до центра CELL дважды не прибавляется. См. [VISION](VISION.md).
4. **Подтверждение.** Угловая подсказка, разрешение на подъезд, контролируемый запас, проход через датчик, разрешение выдачи, фактический выход, попадание и TIP означают разные события. [MECHANISMS](MECHANISMS.md) задаёт переходы ветки с датчиками. Выход увеличивает `released` только по подтверждённому импульсу. В Duo отдельное число от GP2 — наблюдение оператора. Отсутствие измерения на чек-листе обозначают вопросом. Попадание отмечает наблюдатель, TIP оценивают для альянса.

Для проверки смещения цели из-за запаздывания служит [FloorObservation](FLOOR.md). Этот расчёт требует независимо подтверждённой плоскости, привязки камеры и истории поз в момент экспозиции и получения. Во время обычной тренировки геометрия не задана. Пример с резервированием свободного места есть только в тестовом коде.

## Что делает AUTO

**Ноутбук и предпросмотр**. В [AutoCheck](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/opmode/AutoCheck.java) два направления крестовины меняют выбор в INIT. X фиксирует, B отменяет. На экране видны Conservative, Balanced, Navigation и Parking и отдельно статус фактического профиля. После выхода эти значения не переходят в MatchAuto. В [модели](VIRTUAL_MATCHES.md) планировщик выбирает промежуточную точку, проверяет запас времени, погрешность, наблюдение цели и подтверждение результата. `STOP` и `DONE` завершают автомат. Номер виртуальной попытки не является командой мотору.

**Match → Temirobot Auto**. Профиль на RC имеет собственный выбор и начинается с HOLD. В INIT доступны варианты ниже. Нажатие X фиксирует выбор, но не подтверждает геометрию, датчики или испытания. Для движения нужны все разрешения профиля.

[Route](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/Route.java) использует один измеренный прямой коридор. [Odometry](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/drive/Odometry.java) усредняет приращения тиков, проверяет допустимые скорость, расхождение колёс и курс. Боковое перемещение в AUTO не планируется. Спереди нужен проверенный дальномер CLEAR. Он не видит все препятствия. При скольжении всех колёс вместе возможна ошибка оценки.

| Выбор в INIT | Действия | Ветка отказа |
|---|---|---|
| HOLD | Нет подготовки приводов и движения | Причина на DS, новый запуск после проверки |
| LEAVE_PARK | Только приводы колёс, без запуска камеры и подготовки роликов. Проверить путь, удерживать курс, уменьшить команду у цели и проверить покой | Нет прогресса, вышли из коридора, потерялись позиция или дистанция — остановка |
| PRELOAD_PARK | Вначале только подтверждённый стартовый мяч при устойчивой собственной CELL. Ограниченная поправка поворота. После выдачи — подтверждение выхода и восстановление | Нет готовности — без выдачи перейти на проверенную парковочную часть. Неясный результат начавшейся выдачи — остановка |
| CYCLE_PARK | После первого подтверждённого выхода максимум один дополнительный подбор в той же полосе, подтверждение входа, новая собственная CELL, второй независимый цикл подачи | При конфликте цветов или нескольких объектах у входа остановиться. При нехватке времени пропустить цикл. Зависший кадр сразу обнуляет слежение. При неопределённости на входе и невозможности безопасного продолжения — остановка |

Есть два отдельных набора измерений p.red и p.blue. Запрещено автоматически отражать незнакомый маршрут. Требуется удерживать габариты в пределах проверенного коридора на всей траектории, включая вылет при повороте. Позиция после подбора должна допускать ту же проверенную строку таблицы скоростей. Для двух разных дальностей проведите отдельную серию и настройте новый профиль. Пока в одном заезде автоматического переключения дальности нет.

Выбор полезен только при строгом неравенстве `remaining > cycleP95 + parkP95 + stopMarginMs`. Измерения и количество образцов задаёт команда, данные симулятора не переносятся. При отсутствии статистики используйте LEAVE_PARK после подтверждения его геометрии. Для любого нового хода подачи проверяется оставшийся срок до окончания, отдельно остаток ручного подтверждения позиции. Порог дедлайна 30 или 120 секунд минус резерв действует до принятия команды и повторно на выходе. ROUTE_COMPLETE_CHECK_PARK означает достижение расчётной позиции. Судейский PARK программа не присваивает.

## Время и телеметрия

Периоды AUTO и TeleOp на роботе имеют два независимых START и отдельные сеансы. Граница модели — 30 с, затем 8 с без движения и 120 с. В текущем профиле последние 500 мс каждого периода зарезервированы для остановки. При штатном ходе положительные и отрицательные запросы к моторам запрещены с 29,5 и 119,5 с соответственно. После завершения Session экран STOP может оставаться до 29,75 или 119,75 с. Запас учитывает возможное опоздание планировщика. Подвисание Android, SDK или транспорта не ограничивается этим таймером. Механический выбег измеряется отдельно на стенде.

Экран обновляется с ограничением частоты, в RobotMode интервал не меньше 175 мс. Статус `READY` профиля с датчиками берётся из актуального такта. В Duo обороты неизвестны. `Recent` сохраняет краткое объяснение причины отказа, не даёт права повторить действие и исчезает по времени.

| Источник | Единица записи | Что воспроизводится |
|---|---|---|
| [Recorder](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/Recorder.java) | CSV, 54 колонки, событие или разреженная выборка | Состояние, видимая цель, запросы, подтверждения, итог попыток обнуления, статистика работы потока. Старые файлы читаются с 15 и 39 колонками |
| [VisionJournal](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/camera/VisionJournal.java) | JSONL по отдельной команде в ColorCheck или TagCheck | Числовые наблюдения и события разрывов. Без изображений, координат поля или вывода управления |
| [Матч](SIMULATION.md) | Сценарий с seed, виртуальным временем и набором условий | Расчёт в симуляторе или просмотр сохранённых снимков. Реальные команды по этим данным не отправляются |
| [Наблюдатель](EXPERIMENTS.md) | CSV, одна строка на опыт | Командные и фактические результаты, которые программа не может подтвердить сама |

Обе очереди работают отдельно от записи на устройства. Закрывающая строка имеет отдельное место. Полный диск, принудительное завершение и потеря питания всё равно могут лишить нас части данных. Проверяйте счётчик пропусков и конечное состояние. [Измерения](TELEMETRY.md) описывают период такта, длительность обработки, CPU и кучу. [Разбор камеры](CAMERA_LOG.md) объясняет проверку возраста и связности пакетов. Проверьте старый пример командой `python3 -B tools/replay.py data/demo/robot.csv --run D001`.

[К началу](../README.md) · [Настройка](PROFILE.md) · [Java для команды](JAVA_FOR_TEAM.md)
