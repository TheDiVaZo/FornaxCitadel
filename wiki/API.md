# API

Добро пожаловать на страницу по API плагина

Если что-то не понятно, задавайте вопросы на моем [дискорд сервере](https://discord.gg/fRGBdHZQBP)

## Загрузка зависимости

Если вы разрабатываете плагин для [Paper 26.3](https://jd.papermc.io/paper/26.3/), используйте модуль
[`fornaxcitadel-paper`](https://github.com/TheDiVaZo/FornaxCitadel/tree/master/fornaxcitadel-paper).

Артефакты доступны через публичный Maven-репозиторий [JitPack](https://docs.jitpack.io/building/#multi-module-projects).

### [Maven](https://maven.apache.org/guides/getting-started/index.html)

Добавьте репозиторий:

```xml
<repositories>
    <repository>
        <id>jitpack.io</id>
        <url>https://jitpack.io</url>
    </repository>
</repositories>
```

Добавьте зависимость:

```xml
<dependency>
    <groupId>com.github.TheDiVaZo.FornaxCitadel</groupId>
    <artifactId>fornaxcitadel-paper</artifactId>
    <version>1.0.1</version>
    <scope>provided</scope>
</dependency>
```

### [Gradle (Kotlin DSL)](https://docs.gradle.org/current/userguide/kotlin_dsl.html)

Добавьте репозиторий:

```kotlin
repositories {
    maven("https://jitpack.io")
}
```

Добавьте зависимость:

```kotlin
dependencies {
    compileOnly("com.github.TheDiVaZo.FornaxCitadel:fornaxcitadel-paper:1.0.1")
}
```

## Начало работы

[FornaxCitadel](https://github.com/TheDiVaZo/FornaxCitadel) использует архитектуру [Entity–Component–System (ECS)](https://docs.unity3d.com/Packages/com.unity.entities@1.3/manual/concepts-intro.html).
Сущность в данной системе - укрепление в мире, или же **Цитадель** (это название будет использовано далее). Его состояние описывают [компоненты](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/component/Component.kt).

Например, [`CitadelOwner`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/citadel/CitadelOwner.kt) хранит UUID владельца, [`Health`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/modules/health/Health.java) — текущую прочность,
а [`Maturing`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/modules/health/Maturing.kt) - время начала созревания.

![В ряду из семи блоков две Цитадели. У обеих есть CitadelOwner и Health, а у второй также есть Maturing.](../attachment/citadel-components.png)

У одного укрепления может быть несколько компонентов. Когда игрок ремонтирует
блок, [сервис ремонта](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/modules/repair/PaperRepairService.kt) изменяет его [`Health`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/modules/health/Health.java). [Система наблюдения](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/modules/hpdisplay/CrackHealthObservationSystem.kt) читает прочность
и обновляет трещины, которые видят игроки. Так одни и те же данные участвуют
и в игровой механике, и в её отображении.

![Игрок повреждает укрепление киркой и ремонтирует его железным слитком.](../attachment/citadel-damage-and-repair.gif)

Аддон может добавить укреплению собственный компонент.

## Интеграция

Существует 2 способа интеграции, которые дополняют друг-друга. Интеграция через интерфейс [`Addon`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/addon/Addon.kt) и интеграция через [`FornaxCitadeAPI`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/FornaxCitadelAPI.kt)

### [Addon](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/addon/Addon.kt)

Интерфейс [`Addon`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/addon/Addon.kt) содержит 1 обязательный и 2 не обязательных для реализации метода

```java
public final class MyAddon extends JavaPlugin implements Addon {
    private static final Key CHARGES_KEY = new Key("myaddon", "marker");
    private static final Key ADDON_KEY = new Key("myaddon", "main");

    // ОБЯЗАТЕЛЬНЫЙ
    @Override
    public Key getKey() {
        return ADDON_KEY;
    }

    // НЕОБЯЗАТЕЛЬНЫЙ
    @Override
    public List<ComponentRegistration> defaultComponents() {
        // У этого аддона пока нет собственных компонентов.
        return List.of(new ComponentRegistration(CHARGES_KEY, Charges.class));
    }

    // НЕОБЯЗАТЕЛЬНЫЙ
    @Override
    public void registerDefinitions(
        CitadelDefinitionRegistry definitions,
        HealthFacade health,
        MaturationFacade maturation
    ) {
        // Здесь можно объявить типы укреплений, их прочность и параметры созревания.
        // TODO чонить тут написать
    }
    
    ...
}
```

#### Компоненты

[Компонент](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/component/Component.kt) - это просто набор данных. В нем нет никакой логики (кроме логики поддержки консистетности данных, но мб не обязательно), он просто хранит данные внутри себя

Вот шаблон компонента, который хранит какое-то кол-во неких зарядов. Применение этим зарядам вы можете придумать сами.

Каждый компонент **ДОЛЖЕН**:
- иметь пустой конструктор и возможность ставить значение по умолчанию (для хранимыхъ объектов - null. Для примитивов - их значения по умолчанию)
- иметь [Readable](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/component/ReadableComponent.kt) интерфейс, методы которого позволяют **ТОЛЬКО ЧИТАТЬ** состояние компонента.
- реализовывать методы [`read`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/serialization/ReadAndWriteAble.java#L57) и [`write`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/serialization/ReadAndWriteAble.java#L51), которые нужны для сериализации

```java
import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

import ru.fornax.fornaxcitadel.core.component.Component;

public final class Charges extends Component<ReadableCharges>
        implements ReadableCharges {

    private int charges;

    // FornaxCitadel вызывает этот конструктор при загрузке из сохранения.
    public Charges() {}

    public Charges(int charges) {
        this.charges = charges;
    }

    @Override
    public int getCharges() {
        return charges;
    }

    @Override
    public ReadableCharges getReadable() {
        return this;
    }

    @Override
    protected void write(DataOutput output) throws IOException {
        output.writeInt(charges);
    }

    @Override
    protected void read(DataInput input) throws IOException {
        charges = input.readInt();
    }
}
```

#### [Definitions](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/citadel/CitadelDefinition.kt)
// TODO

### [FornaxCitadelAPI](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/FornaxCitadelAPI.kt)
[`FornaxCitadelAPI`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/FornaxCitadelAPI.kt) представляет собой класс с доступными фасадами для работы с плагином

```kotlin
class FornaxCitadelAPI(
    val citadel: CitadelFacade,
    val action: ActionFacade,
    val resolver: CitadelResolver,
    val observation: ObservationFacade<Player>,
    val materials: MaterialFacade,
    /** Modifiers for damage dealt by players mining reinforced blocks. */
    val playerDamage: PlayerDamageModifierService,
    /** Shared with the gameplay services. Register addon types on the server's main thread. */
    val definitions: CitadelDefinitionRegistry,
    val health: HealthFacade,
    val maturation: MaturationFacade
)
```

Он позволяет регестрировать аддону свое поведение

Его можно получить через [систему сервисов Bukkit'а](https://jd.papermc.io/paper/26.3/org/bukkit/plugin/ServicesManager.html#load%28java.lang.Class%29)

```java
getServer().getServicesManager().load(FornaxCitadelAPI.class)
```

Рассмотрим каждый фасад отдельно и посмотрим на примеры

#### [CitadelFacade](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/facade/CitadelFacade.kt) (`citadel`)

Данный фасад позволяет работать с существующими в мире цитаделями и их компонентами. Его методы описанны в [javadoc](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/facade/CitadelFacade.kt)

Например, так можно проверить, есть ли у цитадели компонент [Charges](#компоненты)

```java
var citadel = api.getCitadel().findAvailableProtecting(pos);
if (citadel == null) return; // Укрепление отсутствует или его данные недоступны.

boolean marked = citadel.getComponent(Charges.class) != null;
```

> На самом деле цитадель не обязательно всегда будет иметь тот компонент, который она должна иметь. Ваша система должна сама контролировать наличие компонента, и если по правилам вашей системы он должен быть - то должна предусматриваться логика работы по умолчанию
> 
> Например, таким образом работает система, завязанная на [Health](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/modules/health/Health.java) компоненте

#### [ActionFacade](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/facade/ActionFacade.kt) (`action`)

Данный фасад позволяет запросить действие от имени игрока или любой другой сущности. Например, при [запросе ремонта](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/modules/repair/RepairAction.kt) FornaxCitadel проверит права игрока, состояние цитадели и предмет в руке. Аддон также может регистрировать собственные правила и исполнители действий.

```java
boolean repaired = api.getAction()
        .execute(Player.class, player, new RepairAction(pos))
        .isSuccess();
```

Вы можете регестрировать [ActionHandler](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/systems/dispatcher/ActionHandler.kt)'ы, которые будут проверять действие на корректность и [Executor](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/systems/dispatcher/Executor.kt)'ы, которые будут выполнять действие от имени игрока/сущности.

Данные механизмы написанны в javaDocs соответствующих классов

TODO привести примеры

#### [CitadelResolver](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/resolver/CitadelResolver.kt) (`resolver`)

Позволяет определить, к какой позиции привязать укрепление при попытке укрепления части какой-то мультиблочной структуры

Например, такой механизм реализован при укреплении [сундука](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/modules/resolver/ChestMaterialPlacementRule.kt), [кровати](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/modules/resolver/BedMaterialPlacementRule.kt) и [двери](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/modules/resolver/DoorMaterialPlacementRule.kt).

Например, если игрок укажет на верхнюю половину целой двери, для установки будет выбрана нижняя половина. Таким же образом если игрок будет пытаться ломать верхнюю половину двери, то урон будет перенаправлен в нижнюю - где стоит цитадель

![Укрепление двери при взаимодействии с её верхней половиной.](../attachment/door-reinforcement.gif)

```java
Position placementPos = api.getResolver().getResponsiblePosition(pos);
```

#### [ObservationFacade<Player>](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/facade/ObservationFacade.kt) (`observation`)

Фасад, позволяющий обрабатывать цитадели находящиеся в поле зрения игроков. Именно с помощью него сделана [система отображения трещин](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/modules/hpdisplay/CrackHealthObservationSystem.kt)

Например, аддон может один раз зарегистрировать свою [ObservationSystem<Player>](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/systems/observation/ObservationSystem.kt), которая выбирает Цитадели с [Charges](#компоненты) и показывает наблюдающим игрокам частицы.

```java
import java.util.List;
import java.util.Set;

import org.bukkit.entity.Player;
import ru.fornax.fornaxcitadel.core.citadel.Position;
import ru.fornax.fornaxcitadel.core.component.Component;
import ru.fornax.fornaxcitadel.core.facade.ReadableHandle;
import ru.fornax.fornaxcitadel.core.systems.observation.ObservationSystem;
import ru.fornax.fornaxcitadel.core.systems.observation.ObservationTarget;

public final class MarkerParticleSystem implements ObservationSystem<Player> {

    @Override
    public Set<Class<? extends Component<?>>> getRequiredComponents() {
        // В tick() попадут только Цитадели с этим компонентом.
        return Set.of(Charges.class);
    }

    // Метод вызывается каждый серверный тик
    // список viewers кешируется и не пересоздается заного каждый тик, если наблюдатели остались теми же
    @Override
    public void tick(ReadableHandle citadel, ObservationTarget target,
                     List<? extends Player> viewers) {
        Position position = target.getPosition();

        // Лучше использовать перебор по индексам, т.к. foreach аллокации делает лишние
        for (int i = 0; i < viewers.size(); i++) {
            Player viewer = viewers.get(i);
            showParticlesAbove(viewer, position);
        }
    }

    private void showParticlesAbove(Player viewer, Position position) {
        ...
    }
}
```

Ну и далее наш observer нужно [зарегестрировать](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/facade/ObservationFacade.kt#L10)

```java
api.getObservation().registerSystem(new MarkerParticleSystem());
```

#### [MaterialFacade](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/material/MaterialFacade.kt) (`materials`)

Через [MaterialFacade](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/material/MaterialFacade.kt) аддон может зарегистрировать свои материалы и использовать их в механиках FornaxCitadel. Например, аддон добавляет стальной слиток с ключом myaddon:steel_ingot. После регистрации администратор сервера сможет указать этот ключ в [config.yml](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/resources/config.yml#L103), а игроки — устанавливать и ремонтировать цитадели стальным слитком.

Для этого аддон реализует два интерфейса:
- [`MaterialAdapter`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/material/MaterialAdapter.kt) описывает один материал. Для стального слитка он возвращает ключ myaddon:steel_ingot, распознаёт соответствующий [ItemStack](https://jd.papermc.io/paper/26.3/org/bukkit/inventory/ItemStack.html) и создаёт стопку таких слитков через [createItemStack(amount)](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/material/MaterialAdapter.kt#L18). Например, сталь можно отличать от обычного железа по метке аддона в [PersistentDataContainer](https://jd.papermc.io/paper/26.3/org/bukkit/persistence/PersistentDataContainer.html).
- [`MaterialRegistry`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/material/MaterialRegistry.kt) объединяет материалы аддона. Он возвращает нужный адаптер по ключу, предмету или блоку. Если предмет ему незнаком, метод [getTypeOrNull(...)](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/material/MaterialRegistry.kt#L15) возвращает null, и FornaxCitadel продолжает [поиск у других поставщиков](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/material/CombineMaterialRegistry.kt).

Свой реестр достаточно зарегистрировать один раз в [onEnable()](https://jd.papermc.io/paper/26.3/org/bukkit/plugin/java/JavaPlugin.html#onEnable%28%29), после получения API. Здесь MyAddonMaterials — реализация [MaterialRegistry](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/material/MaterialRegistry.kt) в вашем аддоне, а myaddon — общая часть ключей его материалов:

```kotlin
var materials = api.getMaterials();
if (!materials.registerMaterial("myaddon", new MyAddonMaterials())) {
    throw new IllegalStateException("Пространство имён myaddon уже занято");
}
```

Теперь в секции [citadel-types](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/resources/config.yml#L103) файла [config.yml](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/resources/config.yml) можно объявить укрепление, для которого стальной слиток будет основным предметом:

```yml
citadel-types:
  steel:
    item: myaddon:steel_ingot
    health: 40.0
```

Прочитаю текущий `API.md` и сверю четыре раздела с API, чтобы примеры продолжали документацию и использовали те же имена.

#### [PlayerDamageModifierService](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/modules/breaking/damage/PlayerDamageModifierService.kt) (`playerDamage`)

[`api.getPlayerDamage()`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/FornaxCitadelAPI.kt#L21) позволяет аддону изменить урон, который игрок наносит Цитадели при добыче блока. Расчёт начинается с `1.0`. Каждый [модификатор](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/modules/breaking/damage/PlayerDamageModifier.kt) получает результат предыдущего, поэтому через [`currentDamage`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/modules/breaking/damage/PlayerDamageModifier.kt#L14) можно учесть уже применённые правила.

Например, зарегистрируем в [`onEnable()`](https://jd.papermc.io/paper/26.3/org/bukkit/plugin/java/JavaPlugin.html#onEnable%28%29) правило: пока у Цитадели есть хотя бы один заряд [`Charges`](#компоненты), она получает вдвое меньше урона от игроков.

```java
api.getPlayerDamage().register((player, citadel, currentDamage) -> {
    var charges = citadel.getComponent(Charges.class);
    if (charges != null && charges.getCharges() > 0) {
        return currentDamage * 0.5;
    }
    return currentDamage;
});
```

Модификатор только рассчитывает урон. В этом примере заряды при ударе сохраняются.

#### [CitadelDefinitionRegistry](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/citadel/CitadelDefinition.kt#L35) (`definitions`)

TODO

#### [HealthFacade](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/facade/HealthFacade.kt) (`health`)

[`api.getHealth()`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/FornaxCitadelAPI.kt#L24) позволяет узнать текущую и максимальную прочность Цитадели, проверить её неуязвимость и зарегистрировать [модификатор обычного урона](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/modules/health/DamageModifier.kt).

```java
var health = api.getHealth();
Double current = health.currentHealth(citadel);
Double max = health.maxHealth(citadel);

if (current != null && max != null) {
    player.sendMessage("Прочность: " + current + " / " + max);
}
```

Если у загруженной Цитадели ещё нет компонента [`Health`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/modules/health/Health.java), [`currentHealth()`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/modules/health/HealthService.java#L68) вернёт максимум из профиля. Если в профиле тоже нет числового значения, результатом будет `null`.

#### [MaturationFacade](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/facade/MaturationFacade.kt) (`maturation`)

[`api.getMaturation()`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/FornaxCitadelAPI.kt#L25) позволяет узнать, насколько созрела Цитадель и сколько секунд осталось до полного созревания. Компонент [`Maturing`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/modules/health/Maturing.kt) хранит момент начала, а [профиль типа](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/modules/health/MaturationDefinition.kt) задаёт длительность. Аддон также может зарегистрировать [множитель](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/modules/health/MaturationMultiplier.kt) этой длительности: например, `0.5` сокращает время созревания вдвое.

Чтобы показать игроку и процент, и оставшееся время, удобно использовать [`withTiming()`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/facade/MaturationFacade.kt#L16). Оба значения вычисляются на один и тот же момент:

```java
String status = api.getMaturation().withTiming(citadel, (progress, secondsLeft) -> {
    long percent = Math.round(progress * 100);
    return "Созревание: " + percent + "%, осталось " + secondsLeft + " с";
});

player.sendMessage(status);
```

Если у Цитадели нет компонента [`Maturing`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/modules/health/Maturing.kt) или профиля созревания, она считается полностью созревшей: прогресс равен `1.0`, оставшееся время — `0` секунд.

Проверю, когда плагин отправляет событие и какие данные получает слушатель. По коду подготовлю текст для Wiki с коротким Java-примером.

### Событие [`CitadelActionExecutedEvent`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/event/CitadelActionExecutedEvent.kt#L10)

Когда действие проходит проверки и его [исполнитель возвращает `true`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/systems/dispatcher/Dispatcher.kt#L48), FornaxCitadel отправляет синхронное событие Bukkit [`CitadelActionExecutedEvent`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/event/CitadelActionExecutedEvent.kt#L10). Это работает как для встроенных действий, например ремонта, так и для действий аддона, выполненных через [`ActionFacade`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/facade/ActionFacade.kt#L16). К моменту вызова слушателя действие уже завершено. Если аддону нужно запретить его заранее, для этого используется [`ActionHandler`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/systems/dispatcher/ActionHandler.kt#L7). [Исходный код события](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/event/CitadelActionExecutedEvent.kt)

У события есть два метода:

- [`getSource()`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/event/CitadelActionExecutedEvent.kt#L10) возвращает инициатора действия. В Java это `Object`: источником может быть игрок или другой объект, от имени которого выполнено действие.
- [`getAction()`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/event/CitadelActionExecutedEvent.kt#L10) возвращает выполненное действие. По его типу можно определить, что произошло, и получить связанные данные. Например, у [`RepairAction`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/modules/repair/RepairAction.kt#L8) есть метод [`getPosition()`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-core/src/main/java/ru/fornax/fornaxcitadel/core/systems/dispatcher/CitadelAction.kt#L6) с координатами ремонта.

Так выглядит слушатель, который сообщает игроку координаты отремонтированной Цитадели:

```java
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import ru.fornax.fornaxcitadel.modules.repair.RepairAction;
import ru.fornax.fornaxcitadel.paper.event.CitadelActionExecutedEvent;

public final class RepairListener implements Listener {
    @EventHandler
    public void onActionExecuted(CitadelActionExecutedEvent event) {
        if (event.getAction() instanceof RepairAction repair
                && event.getSource() instanceof Player player) {
            var pos = repair.getPosition();
            player.sendMessage("Вы отремонтировали Цитадель на координатах %d, %d, %d"
                    .formatted(pos.getX(), pos.getY(), pos.getZ()));
        }
    }
}
```

[Зарегистрируйте слушатель](https://jd.papermc.io/paper/26.3/org/bukkit/plugin/PluginManager.html#registerEvents%28org.bukkit.event.Listener,org.bukkit.plugin.Plugin%29) один раз в [`onEnable()`](https://jd.papermc.io/paper/26.3/org/bukkit/plugin/java/JavaPlugin.html#onEnable%28%29) вашего плагина:

```java
getServer().getPluginManager().registerEvents(new RepairListener(), this);
```