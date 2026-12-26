# Java за один маршрут от кнопки до серво

> Пример ниже относится к проверяемой ветке Match. Для T4, T5 Duo и Limelight используйте [маршруты программиста](PROGRAMMER.md).

Откройте [Controller.java](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/Controller.java) и найдите `m.fire`. Это место, где новый X превращается в просьбу выдать **один** мяч. На реальном роботе профиль по умолчанию закрыт. Упражнения ниже выполняются без него.

## Привычная идея из JavaScript

В игре на JS каждый кадр вызывает update. Здесь [RobotMode](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/opmode/RobotMode.java) делает цикл, пока Driver Station разрешает работу. Вместо setTimeout у каждого действия есть состояние и время его начала. Это позволяет на следующем шаге увидеть STOP.

```js
let lastX = false
function update(pad) {
  const fire = pad.x && !lastX
  lastX = pad.x
  return fire
}
```

В Java аналогичный фрагмент из Controller.manual выглядит так.

```java
m.fire = g.x && !lastX;
lastX = g.x;
```

Здесь `boolean` — тип со значениями true и false, `&&` требует обоих условий, `!` меняет истину на ложь. Объект Controller сохраняет lastX между тактами одного запуска. После START сначала требуется нейтраль.

| Номер такта | X нажат | Был нажат | Новое нажатие |
|---|---|---|---|
| 1 | нет | нет | нет |
| 2 | да | нет | да |
| 3 | да | да | нет |
| 4 | нет | да | нет |
| 5 | да | нет | да |

**Уровень** полезен для Y, пока водитель просит вращать ролики. **Фронт** нужен для X. Нажатие в такте 2 при неготовом механизме будет отклонено. Даже если к такту 3 ролики готовы, автоматического повтора не произойдёт.

## Пять остановок в исходниках

1. [Pads.read](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/hardware/Pads.java) копирует отчёт SDK. X и квадрат попадают в одно поле. Поищите также знак стика вперёд.
2. Controller.step проверяет время, разрешения, владельца движения, неподвижность и пригодность цели. В manual собираются намерения. В AUTO их создаёт [Route](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/Route.java), без геймпада.
3. [Mechanisms.spin](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/scoring/Mechanisms.java) проверяет две скорости и предыдущий READY. При новом разрешённом запросе Inventory.beginRelease помечает выход незавершённым. Пока не пришёл импульс EXIT, факт выдачи неизвестен.
4. [OutputGuard.apply](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/core/OutputGuard.java) ещё раз проверяет STOP и время. В DryRun расчёт можно увидеть без записи в Hub. В Inspect этот путь вообще не вызывается.
5. [Hub](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/hardware/Hub.java) вызывает setPosition только для заданного положения. `Double gate = null` означает отсутствие записи. `0.0` — конкретная команда движения серво к одному краю.

У мотора setPower(0.5) задаёт долю мощности. Скорость зависит от нагрузки и других условий. В этом проекте setVelocity для DcMotorEx задаёт тики в секунду, Hub старается удерживать цель в RUN_USING_ENCODER. Готовность определяется измеренными скоростями и положениями обеих сторон. Формулу пересчёта в обороты ролика проверьте в [MECHANISMS](MECHANISMS.md).

## Как распознать неверную карту

Представьте, что AmirRight и frontRight в одной конфигурации указывают на разные устройства. При выборе первого попавшегося имени шасси могло бы запустить чужой мотор. [Ports](../android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode/config/Ports.java) вернёт ALIAS FR. Проверьте на выключенном роботе провод и разъём, затем сравните активную конфигурацию и Inspect. Имя само по себе ничего не говорит о механике. Шаблон записи лежит в [PROFILE](PROFILE.md).

## Три упражнения без робота

1. В [CoreTest.axes](../tests/core/CoreTest.java) добавьте `close(Drive.mix(Layout.MECANUM, 0, -1, 0), 1, -1, -1, 1);` в конец метода. Из корня выполните `./tools/verify.sh jvm`. Попробуйте изменить один **ожидаемый** знак, прочитайте ошибку и верните верный знак. Производственный профиль менять не нужно.
2. В [MatchTest.tele](../tests/core/MatchTest.java) проследите за ранним X, удержанием и новой попыткой. В отдельной копии теста потеряйте CELL на один такт до нажатия. Добавьте утверждение `ok(r.opens == 0, "no stale grant");`. Восстановите триггер только новым нажатием после READY.
3. Запустите `./tools/verify.sh stress 1 20261296 .verify/lesson.csv` с новым именем файла. В столбце gate найдите первое число после null. Сравните low и high до выхода. Затем выполните `python3 -B tools/replay.py data/demo/robot.csv --run D001` и объясните, почему выход без нового подбора возможен. Оба примера синтетические.

## Для портфолио

Исходная работа — [репозиторий команды](https://github.com/rezzes77/Temirobot-code/tree/51be3452d5b7de2a7b7c989896458e8fd43d28ca). Шаблон Android и лицензия — [FIRST FTC SDK v12.0](../android/LICENSE). Адаптация, тестовый стенд, анализ статистики и русская документация подготовлены с помощью OpenAI Codex. Полевых измерений в исходных данных нет. Отдельно зафиксируйте, кто из участников что измерил, какое решение принял и чем его подтвердил. Не приписывайте симулятору результаты на поле.

[К началу](../README.md) · [Карта миграции](MIGRATION.md) · [Источники](SOURCES.md)
