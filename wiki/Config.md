Полная конфигурация плагина выглядит таким образом

<details>
<summary>Конфигурация</summary>

```yaml
# Manual acid activation; see docs/acid-blocks.md for configuration and integration rules.
acid:
  enabled: true
  activation:
    max-distance: 5
  # Types are determined by the reinforced block's material, not reinforcement item.
  # max-targets caps the first reinforced neighbors in up, down, north, south, east, west order.
  # After restart these values also apply to existing blocks. Activation consumes acid even without targets.
  # Material adapters handle natural block drops; acid never refunds reinforcement materials.
  types:
    gold:
      enabled: true
      material: GOLD_BLOCK
      max-targets: 1
      maturation-multiplier: 2.0
    diamond:
      enabled: true
      material: DIAMOND_BLOCK
      max-targets: 2
      maturation-multiplier: 3.0
    netherite:
      enabled: true
      material: NETHERITE_BLOCK
      max-targets: 6
      maturation-multiplier: 4.0

# Copies dirty core data into loaded chunks' PDC. Minecraft saves PDC to disk
# with the chunk; this interval is not a disk durability guarantee.
storage:
  save-interval-ticks: 1200
  # Maximum number of chunk candidates processed per autosave tick across all worlds.
  max-chunks-per-tick: 8

# Systems process all observed citadels at this interval. Discovery updates after cell/data changes.
observation:
  interval-ticks: 1
  full-3d:
    # Inclusive radii around the player's 16x16x16 cell: 3 includes seven cells per axis.
    horizontal-radius-chunks: 3
    vertical-radius-sections: 3

# Ordinary player hits start at 1 damage before applying player-specific modifiers.
player-damage:
  # Creative hits remove any reinforcement, including invulnerable types, and break the block.
  # Permissions and protection validators still apply. False uses ordinary damage rules.
  creative-mode: true
  newcomers:
    enabled: false
    # Damage grows from 10% to 100%; reaching either threshold restores full damage.
    first-join-hours: 48
    play-time-hours: 12

# Dismantling removes the owner's reinforcement and preserves the targeted block.
dismantle:
  # Chance to return one stored reinforcement item when dismantling a damaged citadel.
  # Full health or no Health component always returns the item, even when this chance is 0.
  # Applies to survival, creative and command placements alike.
  refund-chance: 0.5

# Entity power comes from ExplosionPrimeEvent; this value is its fallback.
explosions:
  default-entity-power: 4.0
  default-block-power: 4.0
  # Defaults for beds and respawn anchors. Other materials can be added.
  block-powers:
    RESPAWN_ANCHOR: 5.0
    STRAW_BED: 5.0
    WHITE_BED: 5.0
    ORANGE_BED: 5.0
    MAGENTA_BED: 5.0
    LIGHT_BLUE_BED: 5.0
    YELLOW_BED: 5.0
    LIME_BED: 5.0
    PINK_BED: 5.0
    GRAY_BED: 5.0
    LIGHT_GRAY_BED: 5.0
    CYAN_BED: 5.0
    PURPLE_BED: 5.0
    BLUE_BED: 5.0
    BROWN_BED: 5.0
    GREEN_BED: 5.0
    RED_BED: 5.0
    BLACK_BED: 5.0

# Item keys default to the minecraft namespace when omitted.
# External providers register their own namespace (e.g. otherplugin:reinforcement).
# Materials are resolved on use; providers may register after FornaxCitadel enables.
# lvl is optional. A configured level must be a positive integer and applies to existing citadels.
# Upgrades require levels on both types and a strictly higher destination level.
# item is optional and enables placement by item, repair and reinforcement refunds.
# Types without an item can still be placed by command.
# health sets maximum HP and must be a positive, finite number.
# Omit health to make the type immune to ordinary damage from all sources.
# A type with maturing requires a numeric health value.
# Acid, authorized creative destruction and administrative removal can remove invulnerable types.
# The maximum comes from current settings. Only actual HP is stored in a citadel.
# Reducing max keeps saved HP: saved 80 with max 50 displays 50/50; taking 1 damage saves 49.
# Increasing the maximum preserves saved HP.
# maturing sets the time in whole seconds for an undamaged block to reach full strength.
# On a hit, available HP = maximum HP times maturation progress minus damage already taken.
# Omit maturing or set it to 0 for instant maturity, including acid blocks.
# Current settings apply to existing reinforcements after restart.
citadel-types:
  reinforced_light:
    item: minecraft:copper_ingot
    lvl: 1
    health: 10.0
  reinforced:
    item: minecraft:iron_ingot
    lvl: 2
    health: 20.0
  reinforced_heavy:
    item: minecraft:diamond
    lvl: 3
    health: 30.0
  maturing_fast:
    item: minecraft:amethyst_shard
    lvl: 2
    health: 20.0
    maturing: 300
  maturing:
    item: minecraft:emerald
    lvl: 4
    health: 40.0
    maturing: 600
  maturing_strong:
    item: minecraft:netherite_ingot
    lvl: 5
    health: 80.0
    maturing: 1800
  invulnerable:
    item: minecraft:nether_star
    lvl: 999
    # Omitting health makes this type invulnerable. Placement requires administrator permission.

placement:
  # Solid blocks only; pistons and piston parts are always rejected.
  block-list:
    # WHITELIST permits only listed materials; BLACKLIST permits everything except them.
    type: BLACKLIST
    # Uses material registry identities. Plugin materials use their own namespace, e.g. otherplugin:stone.
    blocks: []
```
</details>

Начнем с секции `placement`, который находится в самом низу

### `placement`

Данная секция содержит белый/черный список блоков, доступных (WHITELIST) или не доступных (BLACKLIST) для укрепления.

> Обращаю внимание, что не смотря на список, для укрепления доступны только те блоки, которые имеют следующие свойства: [isSolid](https://hub.spigotmc.org/javadocs/bukkit/org/bukkit/Material.html#isSolid()) и [isBlock](https://hub.spigotmc.org/javadocs/bukkit/org/bukkit/Material.html#isBlock())

В параметр `type` указывается тип списка, а в параметр `blocks` указывается блоки из [Bukkit Material](https://hub.spigotmc.org/javadocs/bukkit/org/bukkit/Material.html)
```yaml
placement:
  # Solid blocks only; pistons and piston parts are always rejected.
  block-list:
    # WHITELIST permits only listed materials; BLACKLIST permits everything except them.
    type: BLACKLIST
    # Uses material registry identities. Plugin materials use their own namespace, e.g. otherplugin:stone.
    blocks: ["BAMBOO_STAIRS"] 
```

### `citadel-types`

Данная секция позволяет настроить типы укреплений.

Каждый тип укрепления имеет:
* `item` - предмет, которым можно укрепить блок этим типом
* `lvl` - уровень укрепления. Нужен только для введения иерархии укреплений. Укрепление с уровнем 2 считается лучше, чем укрепление с уровнем 1.
* `health` — прочность укрепления. Если не указать поле `health`, укрепление будет неуязвимо к урону игроков и взрывов.
* `maturing` — время созревания в целых секундах. Для этого поля требуется `health`. Если пропустить `maturing` или указать `0`, укрепление сразу получает полную прочность.

Например, у этого типа 10 HP, а созревание занимает 100 секунд. Само укрепление созревает линейно.

```yaml
citadel-types:
  reinforced_light:
    item: minecraft:copper_ingot
    health: 10
    maturing: 100
```

### `explosions`

Укреплению также наносится урон взрывами. Для настройки урона от взрывов используется эта секция

```yaml
explosions:
  default-entity-power: 4.0 # урон от всяких криперов по умолчанию
  default-block-power: 4.0 # урон от взрывных блоков по умолчанию (якоря, динамит, кровать)
  # Defaults for beds and respawn anchors. Other materials can be added.
  block-powers: ## установка конкретного урона от конкретных взрывных блоков
    RESPAWN_ANCHOR: 5.0
    STRAW_BED: 5.0
    WHITE_BED: 5.0
    ...
```

### `player-damage`

Данная секция представляет собой настройку урона от игроков
* `creative-mode` - ломать ли укрепления моментально в креативе
* `newcomers` - настройки урона от новичков.

Если `newcomers.enabled: true`, новый игрок начинает с **10% обычного урона по укреплениям**. Урон зависит от двух показателей:

- `first-join-hours: 48` — через 48 часов после первого входа на сервер игрок наносит полный урон. Учитывается и время вне игры.
- `play-time-hours: 12` — игрок также получает полный урон, когда суммарно проведёт на сервере 12 часов. Это время накапливается за все игровые сессии.

Плагин сравнивает, какую долю каждого порога уже прошёл игрок, и берёт **большую из двух**. Например, если с первого входа прошло 24 часа из 48 (**50%**), а игрок провёл на сервере 9 часов из 12 (**75%**), он наносит **75% обычного урона**. Для полного урона достаточно достичь любого из двух порогов.

```yaml
player-damage:
  # Creative hits remove any reinforcement, including invulnerable types, and break the block.
  # Permissions and protection validators still apply. False uses ordinary damage rules.
  creative-mode: true
  newcomers:
    enabled: false
    # Damage grows from 10% to 100%; reaching either threshold restores full damage.
    first-join-hours: 48
    play-time-hours: 12
```

### `observation`

В плагине существует система позволяющая разработчикам делать какие-то визуальные эффекты с укреплениями, которые находятся рядом с игроками.

По умолчанию оно уже и так корректно настроено, поэтому трогать ее не нужно.

### `storage` 

Плагин все цитадели хранит в PDC чанка. Данная секция позволяет настроить автосохранение

Значения тут оптимальные, поэтому их лучше не трогать.
* `save-interval-ticks` - интервал автосохранения в тиках
* `max-chunks-per-tick` - сколько чанков можно сохранить за 1 тик

> Автосохранение размазывается по нескольким тикам, чтобы в моменте не вызвать лаги на сервере
```yaml
storage:
  save-interval-ticks: 1200
  # Maximum number of chunk candidates processed per autosave tick across all worlds.
  max-chunks-per-tick: 8
```

### `acid`

Данная секция описывает настройку механики кислотных блоков.

Сама механика работает следующим образом:
1. Пользователь укрепляет блок специального типа. Например, золото. Укрепленный золотой блок помимо того, что обладает прочностью, является еще и кислотным блоком.
2. Игрок наводится на золотой блок и пишет команду `/citadel acid`, после чего разрушается сам золотой блок и некоторые соседние укрепленные блоки
3. От типа кислотного блока зависит кол-во укрепленных блоков, которые кислотных блок может разрушить

![Minecraft_13-20-32.gif](../attachment/Minecraft_13-20-32.gif)

```yaml
acid:
  enabled: true
  activation:
    max-distance: 5
  types:
    gold:
      enabled: true
      material: GOLD_BLOCK
      max-targets: 1
      maturation-multiplier: 2.0
```
#### Настройки активации

- `acid.enabled` включает кислотные блоки на сервере. При `false` установленные укрепления сохраняются, а активация кислоты отключается.
- `acid.activation.max-distance` задаёт максимальное расстояние от глаз игрока до блока под прицелом. По умолчанию это 5 блоков.

#### Типы кислотных блоков

В `acid.types` поле `material` определяет, **какой блок нужно укрепить**. Например, при `material: GOLD_BLOCK` игрок ставит золотой блок и укрепляет его. Предмет в руке определяет тип укрепления и его базовое время созревания.

| Тип по умолчанию | `material` | `max-targets` | `maturation-multiplier` |
|---|---|---:|---:|
| Золотой | `GOLD_BLOCK` | 1 | 2.0 |
| Алмазный | `DIAMOND_BLOCK` | 2 | 3.0 |
| Незеритовый | `NETHERITE_BLOCK` | 6 | 4.0 |

`max-targets` задаёт, сколько соседних укреплений кислота может разрушить за одну активацию, от 1 до 6. Сам кислотный блок расходуется при активации.

`maturation-multiplier` умножает базовое время созревания укрепления. Например, при `maturing: 600` и множителе `2.0` золотой блок созреет за **20 минут**. Если поле `maturing` пропущено или равно `0`, ждать не нужно.

Перед активацией наведитесь на кислотный блок и введите `/citadel acid info`. Команда покажет, созрел ли блок, сколько рядом подходящих целей и сколько из них попадёт под действие кислоты.

