# Home Assistant: примеры

Планшет появляется в Home Assistant сам, через автообнаружение MQTT (SPEC.md, 13.4). Имена сущностей строятся так: `<домен>.kiosk_<id планшета>_<объект>`. Идентификатор планшета виден на экране «Статус» в блоке «Система». В примерах он `abcd1234ef`; подставьте свой.

Что важно помнить:

- **Спящий от батареи планшет не выполняет команды.** Перед командой проверяйте `binary_sensor.kiosk_<id>_sleeping`. Команды не откладываются.
- **Параметры применятся при пробуждении.** Переключатели и числа в группе «Конфигурация» брокер хранит, и планшет применит их, когда проснётся.
- **Только подписанные HA-параметры.** Из Home Assistant можно менять лишь параметры с отметкой «HA: да» в приложении A. PIN, жест выхода, разрешённые адреса и удалённый доступ недоступны.

## Карточка управления

```yaml
type: entities
title: Киоск у входа
entities:
  - entity: binary_sensor.kiosk_abcd1234ef_sleeping
  - entity: sensor.kiosk_abcd1234ef_battery
  - entity: binary_sensor.kiosk_abcd1234ef_charging
  - entity: binary_sensor.kiosk_abcd1234ef_online
  - entity: sensor.kiosk_abcd1234ef_url
  - entity: switch.kiosk_abcd1234ef_screen_power
  - entity: switch.kiosk_abcd1234ef_screensaver
  - entity: switch.kiosk_abcd1234ef_maintenance
  - entity: button.kiosk_abcd1234ef_reload
  - entity: button.kiosk_abcd1234ef_reset_session
  - entity: button.kiosk_abcd1234ef_restart_app
  - entity: number.kiosk_abcd1234ef_set_idle_timeoutsec
  - entity: number.kiosk_abcd1234ef_set_screen_brightness_battery
  - entity: text.kiosk_abcd1234ef_message
```

## Перезагрузить все планшеты

Скрипт нажимает кнопку перезагрузки у всех планшетов, которые не спят. Работает только в полном режиме.

```yaml
script:
  kiosk_reboot_all:
    alias: Перезагрузить все киоски
    sequence:
      - repeat:
          for_each: "{{ states.button | selectattr('entity_id', 'match', 'button.kiosk_.*_reboot') | map(attribute='entity_id') | list }}"
          sequence:
            - variables:
                sleeping: "{{ repeat.item | replace('button.', 'binary_sensor.') | replace('_reboot', '_sleeping') }}"
            - if: "{{ is_state(sleeping, 'off') }}"
              then:
                - action: button.press
                  target: { entity_id: "{{ repeat.item }}" }
```

## Заставка на всех планшетах перед закрытием

```yaml
automation:
  - alias: Киоски — заставка в 21:00
    triggers:
      - trigger: time
        at: "21:00:00"
    actions:
      - action: switch.turn_on
        target:
          entity_id: >
            {{ states.switch | selectattr('entity_id', 'match', 'switch.kiosk_.*_screensaver$') | map(attribute='entity_id') | list }}
```

## Оповещение «планшет пропал»

Планшет недоступен и при этом не спит дольше 10 минут: значит, он выключен, разряжен или потерял сеть.

```yaml
automation:
  - alias: Киоск у входа пропал
    triggers:
      - trigger: state
        entity_id: sensor.kiosk_abcd1234ef_battery
        to: unavailable
        for: "00:10:00"
    conditions:
      - condition: state
        entity_id: binary_sensor.kiosk_abcd1234ef_sleeping
        state: "off"
    actions:
      - action: notify.notify
        data:
          message: "Киоск у входа не на связи 10 минут и не спит"
```

## Сбои, о которых сообщает сам планшет

Оповещения из раздела 13.5 приходят в тему `kiosk/<id>/event/alert` с полями `code`, `level` и `message`.

```yaml
automation:
  - alias: Киоски — оповещения о сбоях
    triggers:
      - trigger: mqtt
        topic: kiosk/+/event/alert
    actions:
      - action: notify.notify
        data:
          message: "{{ trigger.payload_json.data.message }} ({{ trigger.topic.split('/')[1] }})"
```

## Сменить параметр из сценария

```yaml
action: mqtt.publish
data:
  topic: kiosk/abcd1234ef/settings/set/idle.timeoutSec
  payload: "180"
  retain: true
  qos: 1
```

Несколько параметров сразу, только пока планшет на связи:

```yaml
action: mqtt.publish
data:
  topic: kiosk/abcd1234ef/settings/set
  payload: '{"screensaver.type": "clock", "screensaver.afterSec.battery": 240}'
```

Результат приходит в `kiosk/abcd1234ef/command/result`.

## Команды через `mqtt.publish`

Команды публикуются без флага `retain`: сохранённые на брокере команды планшет игнорирует, иначе они выполнялись бы при каждом подключении. Команды `rebootDevice`, `restartApp`, `installUpdate` и `resetSession` требуют непустого тела (кнопки Home Assistant отправляют `PRESS`). Дело в том, что удаление сохранённого сообщения на брокере рассылает подписчикам пустое сообщение, и без этой проверки оно сработало бы как команда.

```yaml
action: mqtt.publish
data:
  topic: kiosk/abcd1234ef/command/rebootDevice
  payload: "PRESS"
```
