package ru.fornax.fornaxcitadel.paper

import ru.fornax.fornaxcitadel.paper.event.CitadelActionExecutedEvent
import ru.fornax.fornaxcitadel.paper.event.CitadelActionEventPublisher
import org.bukkit.Chunk
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Server
import org.bukkit.Statistic
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.BlockState
import org.bukkit.block.Container
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.inventory.Inventory
import ru.fornax.fornaxcitadel.paper.command.CitadelCommand
import ru.fornax.fornaxcitadel.paper.config.MessageRender
import ru.fornax.fornaxcitadel.paper.config.ConfigLang
import ru.fornax.fornaxcitadel.paper.config.ConfigPlugin
import ru.fornax.fornaxcitadel.paper.modules.BlockFinderService
import ru.fornax.fornaxcitadel.paper.modules.acid.AcidSettings
import ru.fornax.fornaxcitadel.paper.modules.acid.AcidService
import org.bukkit.block.data.BlockData
import org.bukkit.block.data.Directional
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.PlayerInventory
import org.bukkit.inventory.meta.ItemMeta
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.plugin.EventExecutor
import org.bukkit.plugin.Plugin
import org.bukkit.plugin.PluginManager
import org.bukkit.plugin.RegisteredListener
import org.bukkit.scheduler.BukkitScheduler
import org.bukkit.scheduler.BukkitTask
import ru.fornax.fornaxcitadel.addon.CoreGameplay
import ru.fornax.fornaxcitadel.core.citadel.Position
import ru.fornax.fornaxcitadel.core.component.TypeManager
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.core.facade.CitadelManager
import ru.fornax.fornaxcitadel.core.lifecycle.LifecycleService
import ru.fornax.fornaxcitadel.core.resolver.CitadelResolver
import ru.fornax.fornaxcitadel.core.scheduler.ScheduledTask
import ru.fornax.fornaxcitadel.core.scheduler.Scheduler
import ru.fornax.fornaxcitadel.core.serialization.ChunkCordSnapshotMapper
import ru.fornax.fornaxcitadel.core.storage.ChunkBackendLifecycleCoordinator
import ru.fornax.fornaxcitadel.core.storage.ChunkCordSnapshot
import ru.fornax.fornaxcitadel.core.storage.DBStorage
import ru.fornax.fornaxcitadel.core.storage.WXZCord
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.health.Health
import ru.fornax.fornaxcitadel.modules.health.HealthDefinition
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.paper.action.OwnerActionValidator
import ru.fornax.fornaxcitadel.paper.material.CombineMaterialRegistry
import ru.fornax.fornaxcitadel.paper.material.MaterialAdapter
import ru.fornax.fornaxcitadel.paper.material.MaterialFacade
import ru.fornax.fornaxcitadel.paper.material.MaterialRegistry
import ru.fornax.fornaxcitadel.paper.modules.breaking.PaperBreakingListener
import ru.fornax.fornaxcitadel.paper.modules.breaking.PaperBreakingService
import ru.fornax.fornaxcitadel.paper.modules.breaking.damage.PlayerDamageModifierService
import ru.fornax.fornaxcitadel.paper.modules.breaking.damage.PlayerDamageSettings
import ru.fornax.fornaxcitadel.paper.modules.dismantle.DismantleSettings
import ru.fornax.fornaxcitadel.paper.modules.dismantle.PaperDismantleService
import ru.fornax.fornaxcitadel.paper.modules.environment.PaperEnvironmentListener
import ru.fornax.fornaxcitadel.paper.modules.environment.PaperEnvironmentService
import ru.fornax.fornaxcitadel.paper.modules.explosion.PaperExplosionListener
import ru.fornax.fornaxcitadel.paper.modules.explosion.PaperExplosionService
import ru.fornax.fornaxcitadel.paper.modules.explosion.ExplosionPowerSettings
import ru.fornax.fornaxcitadel.paper.modules.health.PaperDamageValidator
import ru.fornax.fornaxcitadel.paper.modules.permission.PaperPermissionValidator
import ru.fornax.fornaxcitadel.paper.modules.placement.CitadelTypeSettings
import ru.fornax.fornaxcitadel.paper.modules.placement.CitadelTypesSettings
import ru.fornax.fornaxcitadel.paper.modules.placement.register
import ru.fornax.fornaxcitadel.paper.modules.resolver.MaterialPlacementService
import ru.fornax.fornaxcitadel.paper.modules.repair.PaperRepairService
import ru.fornax.fornaxcitadel.paper.modules.upgrade.PaperUpgradeService
import ru.fornax.fornaxcitadel.paper.modules.validation.PaperActionStateValidator
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes
import ru.fornax.fornaxcitadel.paper.modules.placeholder.snapshotAt
import ru.fornax.fornaxcitadel.paper.modules.placeholder.CitadelPlaceholderService
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperPlacementListener
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperPlacementService
import ru.fornax.fornaxcitadel.paper.modules.placement.isReinforceable
import ru.fornax.fornaxcitadel.paper.modules.placement.PlacementSettings
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.logging.Logger
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

internal object ExactTestCitadelResolver : CitadelResolver {
    override fun getResponsiblePosition(position: Position) = position
    override fun getProtectionCandidates(position: Position) = sequenceOf(position)
}

/** Real core lifecycle with a deliberately small Bukkit interface boundary. */
internal class PaperTestFixture(
    load: Boolean = true,
    registerTypes: Boolean = true,
    initializeSystems: Boolean = true,
    private val trackListenerLifecycle: Boolean = false,
    explosionPowers: ExplosionPowerSettings = ExplosionPowerSettings(),
    placementSettings: PlacementSettings = PlacementSettings(),
    val citadelSettings: CitadelTypesSettings = CitadelTypesSettings(
        linkedMapOf(
            "reinforced" to CitadelTypeSettings(
                Key("minecraft", "iron_ingot"), 2,
                health = HealthDefinition(100.0)
            ),
            "maturing" to CitadelTypeSettings(
                Key("minecraft", "emerald"), 4,
                health = HealthDefinition(40.0), maturingSeconds = 600
            ),
            "invulnerable" to CitadelTypeSettings(
                Key("minecraft", "nether_star"), 999,
                health = HealthDefinition(null, invulnerable = true), permission = "fornaxcitadel.place.invulnerable"
            )
        )
    ),
    language: ConfigLang = ConfigLang.defaults(),
    creativeModeEnabled: Boolean = true,
    resolveMaterials: Boolean = true,
    dismantleSettings: DismantleSettings = DismantleSettings(),
    dismantleRandom: () -> Double = { 0.0 },
    acidSettings: AcidSettings? = null,
    serviceMaterials: (MaterialRegistry) -> MaterialRegistry = { it }
) : AutoCloseable {
    val worldId = UUID(1L, 2L)
    val position = Position(worldId, 1, 64, 2)
    var mainThread = true
    var enabled = true
    var worldChunkLoaded = true
    val loadedWorldChunks = mutableSetOf(0 to 0)
    var worldAvailable = true
    var worldSaveCount = 0
    var worldSaveFailure: RuntimeException? = null
    var schedulerFailure: RuntimeException? = null
    var pdcAccesses = 0
    var freshChunkWrappers = false
    var vanillaBlockChanges = 0
    var blockLookups = 0
    val playerBreaks = mutableListOf<Pair<Player, Block>>()
    val naturalBreaks = mutableListOf<Pair<Block, Boolean>>()
    var beforeNaturalBreak: (Block) -> Unit = {}
    var afterNaturalBreak: (Block) -> Unit = {}
    var beforeBreakEvent: (BlockBreakEvent) -> Unit = {}
    var afterBreakEvent: (BlockBreakEvent) -> Unit = {}
    var beforeEvent: (Event) -> Unit = {}
    var afterEvent: (Event) -> Unit = {}
    val calledEvents = mutableListOf<Event>()
    val inventories = mutableMapOf<Triple<Int, Int, Int>, Array<ItemStack?>>()
    val droppedItems = mutableListOf<Pair<Location, ItemStack>>()
    val scheduledTasks = mutableListOf<TestScheduledTask>()
    private var currentTick = 0L
    private val listenerHistory = mutableListOf<Pair<Listener, Plugin>>()
    private val listenerHandlers by lazy { HandlerList() }
    var listenerRegistrationFailure: RuntimeException? = null
    var failingListenerType: Class<out Listener> = Listener::class.java
    val listenerRegistrations: List<Pair<Listener, Plugin>>
        get() = if (!trackListenerLifecycle) listenerHistory else listenerHandlers.registeredListeners.map {
            it.listener to it.plugin
        }
    val players = mutableMapOf<UUID, TestPlayer>()
    private val blocks = mutableMapOf<Triple<Int, Int, Int>, Block>()
    private val blockMaterials = mutableMapOf<Triple<Int, Int, Int>, Material>()
    private val blockData = mutableMapOf<Triple<Int, Int, Int>, BlockData>()
    private val chunkContainers = mutableMapOf<Pair<Int, Int>, TestPersistentData>()
    val chunkData get() = chunkDataAt(0, 0)
    val chunk: Chunk by lazy { chunkWrapper() }
    val world: World = paperProxy("world") { method, args ->
        when (method.name) {
            "getUID" -> worldId
            "getName" -> "test_world"
            "getMinHeight" -> -64
            "getMaxHeight" -> 320
            "isChunkLoaded" -> worldChunkLoaded && (args[0] as Int to args[1] as Int) in loadedWorldChunks
            "getLoadedChunks" -> if (worldChunkLoaded) loadedWorldChunks.map { (x, z) ->
                if (x == 0 && z == 0 && !freshChunkWrappers) chunk else chunkWrapper(x, z)
            }.toTypedArray() else emptyArray<Chunk>()
            "save" -> { worldSaveFailure?.let { throw it }; worldSaveCount++; null }
            "getBlockAt" -> {
                blockLookups++
                if (args.size == 3) block(args[0] as Int, args[1] as Int, args[2] as Int)
                else (args[0] as Location).let { block(it.blockX, it.blockY, it.blockZ) }
            }
            "getChunkAt" -> error("Tests must never auto-load a Bukkit chunk")
            "dropItemNaturally" -> {
                val entry = (args[0] as Location).clone() to (args[1] as ItemStack).clone()
                droppedItems.add(entry)
                paperProxy<org.bukkit.entity.Item>("dropped item") { call, _ ->
                    when (call.name) {
                        "remove" -> { droppedItems.remove(entry); null }
                        "getItemStack" -> entry.second
                        else -> unsupported(call)
                    }
                }
            }
            else -> unsupported(method)
        }
    }
    val server: Server = paperProxy("server") { method, args ->
        when (method.name) {
            "getWorld" -> world.takeIf { worldAvailable && (args[0] == worldId || args[0] == "test_world") }
            "getWorlds" -> if (worldAvailable) listOf(world) else emptyList<World>()
            "getPlayer", "getPlayerExact" -> if (args[0] is UUID) players[args[0]]?.player
                else players.values.firstOrNull { it.name == args[0] }?.player
            "getOnlinePlayers" -> players.values.filter { it.online }.map { it.player }
            "getCurrentTick" -> currentTick.toInt()
            "isPrimaryThread" -> mainThread
            "getLogger" -> Logger.getLogger("PaperTest")
            "getName", "getVersion", "getBukkitVersion" -> "PaperTest"
            "getScheduler" -> bukkitScheduler
            "getPluginManager" -> pluginManager
            else -> unsupported(method)
        }
    }
    private val bukkitScheduler: BukkitScheduler = paperProxy("scheduler") { method, args ->
        when (method.name) {
            "runTask", "runTaskTimer" -> {
                schedulerFailure?.let { throw it }
                val delay = if (method.name == "runTaskTimer") args[2] as Long else 1L
                val period = if (method.name == "runTaskTimer") args[3] as Long else 0L
                TestScheduledTask(args[1] as Runnable, delay, period, currentTick + delay.coerceAtLeast(1L))
                    .also(scheduledTasks::add).task
            }
            else -> unsupported(method)
        }
    }
    private val pluginManager: PluginManager = paperProxy("plugin manager") { method, args ->
        when (method.name) {
            "callEvent" -> {
                val event = args[0] as Event
                calledEvents.add(event)
                beforeEvent(event)
                if (event is BlockBreakEvent) dispatch(breakingListener, event, plugin)
                if (event is CitadelActionExecutedEvent) {
                    for ((listener, owner) in listenerRegistrations.toList()) {
                        if (listener.javaClass.methods.any {
                            it.isAnnotationPresent(EventHandler::class.java) &&
                                it.parameterTypes.contentEquals(arrayOf(event.javaClass))
                        }) dispatch(listener, event, owner)
                    }
                }
                afterEvent(event)
                null
            }
            "registerEvents" -> {
                val listener = args[0] as Listener
                val owner = args[1] as Plugin
                listenerHistory.add(listener to owner)
                if (trackListenerLifecycle) {
                    // Real Bukkit subscription bookkeeping; event dispatch is tested separately below.
                    listenerHandlers.register(RegisteredListener(listener, EventExecutor { _, _ -> },
                        EventPriority.NORMAL, owner, false))
                }
                if (failingListenerType.isInstance(listener)) listenerRegistrationFailure?.let { throw it }
                null
            }
            else -> unsupported(method)
        }
    }
    val plugin: Plugin = paperProxy("plugin") { method, _ ->
        when (method.name) {
            "getName" -> "FornaxCitadel"
            "namespace" -> "fornaxcitadel"
            "getServer" -> server
            "getLogger" -> Logger.getLogger("PaperTest")
            "isEnabled" -> enabled
            else -> unsupported(method)
        }
    }
    val publisher = CitadelActionEventPublisher(plugin)
    val types = TypeManager()
    val backend = MemoryBackend()
    val storage = ChunkBackendLifecycleCoordinator(backend, DirectScheduler, ChunkCordSnapshotMapper(types), Executor(Runnable::run))
    val manager = CitadelManager(storage, types)
    val blockFinder = BlockFinderService(server, manager::isChunkLoaded)
    val materials = CombineMaterialRegistry()
    val materialPlacement = MaterialPlacementService(materials, blockFinder)
    val actions = ActionFacade(publisher)
    val citadels = CitadelFacade(manager, if (resolveMaterials) materialPlacement else ExactTestCitadelResolver)
    val coreGameplay = CoreGameplay(citadels, blockFinder::isReinforceable)
    val citadelTypes = coreGameplay.definitions

    val settings = ConfigPlugin.Settings(
        playerDamage = PlayerDamageSettings(creativeModeEnabled = creativeModeEnabled),
        placement = placementSettings, citadelTypes = citadelSettings, dismantle = dismantleSettings,
        explosionPowers = explosionPowers, acid = acidSettings ?: AcidSettings()
    )
    val placeholders = CitadelPlaceholderService(coreGameplay, language.typeNames)
    val messages = MessageRender(language.messages, language.typeNames, placeholders)
    private val actionRegistration = PaperActionRegistration(
        actions, messages, coreGameplay, citadels, placeholders, OwnerActionValidator(server, citadels)
    )
    init {
        PaperActionStateValidator.register(actionRegistration)
    }
    val placementService = PaperPlacementService.register(
        plugin, actions, citadels, coreGameplay.healthFacade, citadelTypes, materials, blockFinder,
        placementSettings, messages, actionRegistration
    )
    val materialFacade = MaterialFacade(materials, materialPlacement, placementService)
    val playerDamage = PlayerDamageModifierService.register(settings.playerDamage)
    init {
        PaperDamageValidator.register(actionRegistration, creativeModeEnabled)
        PaperPermissionValidator.register(actions, coreGameplay.definitions, messages)
    }
    // Vanilla item creation normally needs the running server's item factory; use the test stack at that boundary.
    val dismantleMaterials = object : MaterialRegistry by materials {
        override fun getType(key: Key): MaterialAdapter? {
            val adapter = materials.getType(key) ?: return null
            return wrap(adapter)
        }
        override fun getTypeOrNull(block: Block): MaterialAdapter? = materials.getTypeOrNull(block)?.let(::wrap)
        override fun getType(block: Block): MaterialAdapter = checkNotNull(getTypeOrNull(block))
        private fun wrap(adapter: MaterialAdapter): MaterialAdapter {
            val key = adapter.getKey()
            if (key.namespace != "minecraft") return adapter
            return object : MaterialAdapter by adapter {
                override fun createItemStack(amount: Int): ItemStack =
                    TestItemStack(checkNotNull(Material.matchMaterial(key.asString())), amount)
            }
        }
    }
    val dismantleService = PaperDismantleService.register(
        plugin, citadels, coreGameplay.healthFacade, citadelTypes, serviceMaterials(dismantleMaterials), blockFinder,
        dismantleSettings, messages, actionRegistration, dismantleRandom
    )
    val repairService = PaperRepairService.register(
        blockFinder, citadels, coreGameplay.healthFacade, citadelTypes, serviceMaterials(materials),
        messages, placeholders, actionRegistration
    )
    val upgradeService = PaperUpgradeService.register(
        plugin, citadels, coreGameplay.healthFacade, citadelTypes, serviceMaterials(dismantleMaterials), blockFinder,
        dismantleSettings, messages, placeholders, actionRegistration, dismantleRandom
    )
    val breakingService = PaperBreakingService(plugin, actions, citadels, playerDamage, messages, creativeModeEnabled)
    val acidService = acidSettings?.let {
        AcidService.register(
            plugin, citadels, coreGameplay.maturationFacade, citadelTypes, dismantleMaterials, materialPlacement,
            blockFinder, it, actions, actionRegistration, messages
        )
    }
    val explosionService = PaperExplosionService.register(plugin, actions, citadels, explosionPowers)
    val environmentService = PaperEnvironmentService(plugin, citadels)
    private val services = listOfNotNull<LifecycleService>(
        placementService, dismantleService, repairService, upgradeService,
        breakingService, acidService, explosionService, environmentService
    )
    val placementListener get() = listenerRegistrations.map { it.first }.filterIsInstance<PaperPlacementListener>().single()
    val breakingListener get() = listenerRegistrations.map { it.first }.filterIsInstance<PaperBreakingListener>().single()
    val explosionListener get() = listenerRegistrations.map { it.first }.filterIsInstance<PaperExplosionListener>().single()
    val environmentListener get() = listenerRegistrations.map { it.first }.filterIsInstance<PaperEnvironmentListener>().single()
    val installer = player(UUID(3L, 4L), "installer")
    val stranger = player(UUID(5L, 6L), "stranger")

    init {
        if (registerTypes) citadelSettings.register(coreGameplay)
        actionRegistration.registerBaseActions()
        if (initializeSystems) services.forEach { it.enable() }
        if (load) manager.loadChunk(worldId, 0, 0).join()
    }

    fun command(
        materials: MaterialRegistry = this.materials,
        language: ConfigLang? = null,
        acid: AcidService? = null,
        reload: () -> Unit = {},
        save: () -> Unit = {}
    ) = CitadelCommand(plugin, actions, citadels, coreGameplay.healthFacade,
        materials, citadelTypes, language?.let { MessageRender(it.messages, it.typeNames, CitadelPlaceholderService(coreGameplay, it.typeNames)) }
            ?: messages, acid, reload = reload, save = save)

    fun commandWithInfo(template: String) = command(language = ConfigLang.read(YamlConfiguration().apply {
        set("commands.info", template)
    }))

    fun player(id: UUID, name: String): TestPlayer = TestPlayer(id, name, world, server).also { player ->
        player.breakBlockHandler = { block -> breakBlock(player.player, block) }
        players[id] = player
    }

    private fun breakBlock(player: Player, block: Block): Boolean {
        playerBreaks.add(player to block)
        val event = BlockBreakEvent(block, player)
        beforeBreakEvent(event)
        dispatch(breakingListener, event, plugin)
        afterBreakEvent(event)
        if (event.isCancelled) return false
        block.type = Material.AIR
        return true
    }

    /** Small native-world stub, separate from the player mining/event path and provider item factories. */
    private fun breakNaturally(block: Block, triggerEffect: Boolean): Boolean {
        naturalBreaks.add(block to triggerEffect)
        beforeNaturalBreak(block)
        if (block.isEmpty) return false
        val material = block.type
        val data = block.blockData
        val related = materialPlacement.getRule(block).getRelatedBlock(block)
        val parts = if ((data is org.bukkit.block.data.type.Door || data is org.bukkit.block.data.type.Bed) && related != null)
            listOf(block, related) else listOf(block)
        val contents = parts.flatMap { part ->
            val key = Triple(part.x, part.y, part.z)
            val items = inventories[key]?.filterNotNull()?.map(ItemStack::clone).orEmpty()
            if (key in inventories) inventories[key] = arrayOfNulls(inventories[key]!!.size)
            items
        }
        parts.forEach { it.setType(Material.AIR, true) }
        if (data is org.bukkit.block.data.type.Chest && related != null) {
            val partner = related.blockData as org.bukkit.block.data.type.Chest
            partner.type = org.bukkit.block.data.type.Chest.Type.SINGLE
            related.setBlockData(partner, true)
        }
        val location = block.location.add(0.5, 0.5, 0.5)
        contents.forEach { world.dropItemNaturally(location, it) }
        if (material.isItem) {
            val drop = if (material == Material.STONE) Material.COBBLESTONE else material
            world.dropItemNaturally(location, TestItemStack(drop, 1))
        }
        afterNaturalBreak(block)
        return true
    }

    fun chunkDataAt(x: Int, z: Int): TestPersistentData = chunkContainers.getOrPut(x to z, ::TestPersistentData)

    fun chunkWrapper(x: Int = 0, z: Int = 0): Chunk = paperProxy("chunk wrapper") { method, _ ->
        when (method.name) {
            "getWorld" -> world
            "getX" -> x
            "getZ" -> z
            "isLoaded" -> worldChunkLoaded && (x to z) in loadedWorldChunks
            "getPersistentDataContainer" -> { pdcAccesses++; chunkDataAt(x, z).container }
            else -> unsupported(method)
        }
    }

    fun block(x: Int = position.x, y: Int = position.y, z: Int = position.z): Block {
        val key = Triple(x, y, z)
        return blocks.getOrPut(key) {
            paperProxy("block $key") { method, args ->
                when (method.name) {
                    "getWorld" -> world
                    "getX" -> x
                    "getY" -> y
                    "getZ" -> z
                    "getType" -> blockMaterials[key] ?: Material.STONE
                    "getBlockData" -> blockData[key] ?: paperProxy<Directional>("piston facing") { property, _ ->
                        when (property.name) {
                            "getFacing" -> BlockFace.SOUTH
                            "getAsString" -> (blockMaterials[key] ?: Material.STONE).name
                            else -> unsupported(property)
                        }
                    }
                    "getState" -> blockState(block(x, y, z), key)
                    "setBlockData" -> { blockData[key] = args[0] as BlockData; null }
                    "rayTrace" -> if (players.values.any { it.target === block(x, y, z) })
                        org.bukkit.util.RayTraceResult(org.bukkit.util.Vector(x + 0.5, y + 0.5, z + 0.5), block(x, y, z), BlockFace.NORTH)
                        else null
                    "isEmpty" -> (blockMaterials[key] ?: Material.STONE) in
                        listOf(Material.AIR, Material.CAVE_AIR, Material.VOID_AIR)
                    "isLiquid" -> false
                    "getChunk" -> if (x shr 4 == 0 && z shr 4 == 0) chunk else chunkWrapper(x shr 4, z shr 4)
                    "getLocation" -> Location(world, x.toDouble(), y.toDouble(), z.toDouble())
                    "getRelative" -> if (args[0] is BlockFace) {
                        val direction = args[0] as BlockFace
                        val distance = if (args.size == 2) args[1] as Int else 1
                        block(x + direction.modX * distance, y + direction.modY * distance, z + direction.modZ * distance)
                    } else block(x + args[0] as Int, y + args[1] as Int, z + args[2] as Int)
                    "setType" -> { vanillaBlockChanges++; blockMaterials[key] = args[0] as Material; blockData.remove(key); null }
                    "breakNaturally" -> {
                        check(args.size == 1 && args[0] is Boolean) { "Expected native breakNaturally(triggerEffect)" }
                        breakNaturally(block(x, y, z), args[0] as Boolean)
                    }
                    else -> unsupported(method)
                }
            }
        }
    }

    private fun blockState(block: Block, key: Triple<Int, Int, Int>): BlockState {
        val inventory = paperProxy<Inventory>("local inventory $key") { method, _ ->
            when (method.name) {
                "getContents" -> inventories[key] ?: emptyArray<ItemStack?>()
                "clear" -> { inventories[key] = arrayOfNulls(inventories[key]?.size ?: 0); null }
                else -> unsupported(method)
            }
        }
        fun property(method: Method): Any? = when (method.name) {
            "getInventory", "getBlockInventory", "getSnapshotInventory" -> inventory
            "getType" -> block.type
            "getBlockData" -> block.blockData
            "getBlock" -> block
            else -> unsupported(method)
        }
        return when {
            block.blockData is org.bukkit.block.data.type.Chest -> paperProxy<org.bukkit.block.Chest>("chest state") { m, _ -> property(m) }
            block.type == Material.CHISELED_BOOKSHELF -> paperProxy<TestInventoryBlockState>("bookshelf state") { m, _ -> property(m) }
            key in inventories -> paperProxy<Container>("container state") { m, _ -> property(m) }
            else -> paperProxy<BlockState>("block state") { m, _ -> property(m) }
        }
    }

    fun material(material: Material, position: Position = this.position) {
        blockMaterials[Triple(position.x, position.y, position.z)] = material
    }

    fun blockData(data: BlockData, position: Position = this.position) {
        blockData[Triple(position.x, position.y, position.z)] = data
    }

    fun loadChunk(x: Int, z: Int) {
        loadedWorldChunks.add(x to z)
        manager.loadChunk(worldId, x, z).join()
    }

    fun typeSnapshot() = assertNotNull(placeholders.snapshotAt(citadels, position))
    fun typeSnapshot(key: Key) = placeholders.snapshot(key)

    fun place(type: Key = PaperCitadelTypes.REINFORCED) {
        assertEquals(true, coreGameplay.place.place(PlaceAction(position, type), installer.id))
    }

    fun health(): Double = assertNotNull(manager.findCitadel(worldId, position.x, position.y, position.z))
        .getComponent(Health::class.java)!!.health

    fun reinforcementStack(type: Key = PaperCitadelTypes.REINFORCED, amount: Int = 2): TestItemStack {
        val item = checkNotNull(citadelTypes.itemKey(type))
        require(item.namespace == "minecraft") { "Use an external adapter to create custom test items" }
        return TestItemStack(checkNotNull(Material.matchMaterial(item.asString())), amount)
    }

    fun runScheduledTasks() = advanceTicks(1)

    fun advanceTicks(ticks: Int) {
        require(ticks >= 0)
        mainThread = true
        repeat(ticks) {
            currentTick++
            val batch = scheduledTasks.filter { !it.cancelled && it.nextRunTick <= currentTick }
            scheduledTasks.removeAll { it.cancelled || it in batch }
            for (task in batch) {
                if (task.cancelled) continue
                try {
                    task.action.run()
                } finally {
                    if (task.repeating && !task.cancelled) {
                        task.nextRunTick = currentTick + task.periodTicks
                        scheduledTasks.add(task)
                    }
                }
            }
        }
    }

    override fun close() {
        services.asReversed().forEach { it.disable() }
        HandlerList.unregisterAll(plugin)
    }
}

internal interface TestInventoryBlockState : BlockState, org.bukkit.inventory.BlockInventoryHolder

internal class TestPlayer(val id: UUID, val name: String, private val world: World, private val server: Server) {
    var online = true
    var isOp = false
    var location = Location(world, 0.0, 64.0, 0.0)
    var gameMode = GameMode.SURVIVAL
    var sneaking = false
    var firstPlayed = 0L
    var playTimeTicks = 0
    var actionBarFailure: RuntimeException? = null
    var blockDamageFailure: RuntimeException? = null
    var blockDamageAttempts = 0
    val blockDamagePackets = mutableListOf<TestBlockDamage>()
    val sentChunks = mutableSetOf(0L)
    var held: ItemStack = TestItemStack(Material.AIR, 0)
    var target: Block? = null
    var targetLookups = 0
    val permissions = mutableSetOf("fornaxcitadel.help", "fornaxcitadel.place", "fornaxcitadel.damage", "fornaxcitadel.dismantle", "fornaxcitadel.repair", "fornaxcitadel.acid")
    var breakBlockHandler: (Block) -> Boolean = { error("No player break handler installed") }
    val messages = mutableListOf<Any?>()
    val chatMessages = mutableListOf<Any?>()
    val actionBarMessages = mutableListOf<Any?>()
    val addedItems = mutableListOf<ItemStack>()
    val inventory: PlayerInventory = paperProxy("inventory $name") { method, args ->
        when (method.name) {
            "getItemInMainHand" -> held
            "setItemInMainHand" -> { held = args[0] as ItemStack? ?: TestItemStack(Material.AIR, 0); null }
            "addItem" -> {
                (args[0] as Array<*>).forEach { addedItems.add(it as ItemStack) }
                hashMapOf<Int, ItemStack>()
            }
            else -> unsupported(method)
        }
    }
    val player: Player = paperProxy("player $name") { method, args ->
        when (method.name) {
            "getUniqueId" -> id
            "getName" -> name
            "getServer" -> server
            "getWorld" -> location.world
            "getLocation" -> location.clone()
            "getEyeLocation" -> location.clone().apply {
                target?.let { direction = it.location.add(0.5, 0.5, 0.5).toVector().subtract(toVector()) }
            }
            "getGameMode" -> gameMode
            "isSneaking" -> sneaking
            "getFirstPlayed" -> firstPlayed
            "getStatistic" -> if (args.contentEquals(arrayOf(Statistic.PLAY_ONE_MINUTE))) playTimeTicks else unsupported(method)
            "getInventory" -> inventory
            "getTargetBlockExact" -> { targetLookups++; target }
            "isOnline" -> online
            "isChunkSent" -> (args.single() as Long) in sentChunks
            "isDead" -> false
            "hasPermission" -> args[0] in permissions
            "isOp" -> isOp
            "breakBlock" -> breakBlockHandler(args[0] as Block)
            "sendMessage" -> {
                chatMessages.add(args.lastOrNull())
                messages.add(args.lastOrNull())
                null
            }
            "sendActionBar" -> {
                actionBarFailure?.let { throw it }
                actionBarMessages.add(args.lastOrNull())
                messages.add(args.lastOrNull())
                null
            }
            "sendBlockDamage" -> {
                blockDamageAttempts++
                blockDamageFailure?.let { throw it }
                blockDamagePackets.add(TestBlockDamage((args[0] as Location).clone(),
                    args[1] as Float, args[2] as Int))
                null
            }
            else -> unsupported(method)
        }
    }
}

internal data class TestBlockDamage(val location: Location, val progress: Float, val sourceId: Int)

internal class TestScheduledTask(
    val action: Runnable,
    val delayTicks: Long = 1L,
    val periodTicks: Long = 0L,
    var nextRunTick: Long = 1L
) {
    var cancelled = false
    val repeating: Boolean get() = periodTicks > 0L
    val task: BukkitTask = paperProxy("scheduled task") { method, _ ->
        when (method.name) {
            "cancel" -> { cancelled = true; null }
            "isCancelled" -> cancelled
            "isSync" -> true
            "getTaskId" -> System.identityHashCode(this)
            else -> unsupported(method)
        }
    }
}

internal class TestPersistentData {
    val values = mutableMapOf<NamespacedKey, Any>()
    var writeFailure: RuntimeException? = null
    val container: PersistentDataContainer = paperProxy("PDC") { method, args ->
        when (method.name) {
            "get" -> values[args[0]]
            "getOrDefault" -> values[args[0]] ?: args[2]
            "has" -> values.containsKey(args[0])
            "set" -> { writeFailure?.let { throw it }; values[args[0] as NamespacedKey] = args[2]!!; null }
            "remove" -> { values.remove(args[0]); null }
            "isEmpty" -> values.isEmpty()
            "getKeys" -> values.keys.toSet()
            else -> unsupported(method)
        }
    }
}

internal class TestItemStack(private val material: Material, amount: Int) : ItemStack() {
    private var count = amount
    val data = TestPersistentData()
    private val metadata: ItemMeta by lazy {
        paperProxy("item meta") { method, _ ->
            when (method.name) {
                "getPersistentDataContainer" -> data.container
                "clone" -> metadata
                else -> unsupported(method)
            }
        }
    }
    override fun getType(): Material = material
    override fun getAmount(): Int = count
    override fun setAmount(amount: Int) { count = amount }
    override fun hasItemMeta(): Boolean = data.values.isNotEmpty()
    override fun getItemMeta(): ItemMeta = metadata
    override fun getPersistentDataContainer(): PersistentDataContainer = data.container
    override fun isEmpty(): Boolean = count == 0 || material == Material.AIR
    override fun equals(other: Any?): Boolean = other is TestItemStack && material == other.material && count == other.count && data.values == other.data.values
    override fun hashCode(): Int = 31 * (31 * material.hashCode() + count) + data.values.hashCode()
    public override fun clone(): ItemStack = TestItemStack(material, count).also { it.data.values.putAll(data.values) }
}

internal class MemoryBackend : DBStorage {
    private val snapshots = mutableMapOf<WXZCord, ByteArray>()
    var saves = 0
        private set
    override fun loadChunk(location: WXZCord): CompletableFuture<ChunkCordSnapshot?> =
        CompletableFuture.completedFuture(snapshots[location]?.let(ChunkCordSnapshot::fromByteArray))
    override fun saveChunk(snapshot: ChunkCordSnapshot): CompletableFuture<Void> {
        saves++
        snapshots[snapshot.location] = snapshot.toByteArray()
        return CompletableFuture.completedFuture(null)
    }
}

internal object DirectScheduler : Scheduler {
    override fun <T> runTask(location: WXZCord, task: Callable<T>): CompletableFuture<T> = try {
        CompletableFuture.completedFuture(task.call())
    } catch (failure: Exception) {
        CompletableFuture.failedFuture(failure)
    }

    override fun runTaskTimer(task: Runnable, delayTicks: Long, periodTicks: Long): ScheduledTask =
        error("Use ManualScheduler for tests that register periodic tasks")
}

/** Core timers stay under test control and do not affect the simulated Bukkit scheduler. */
internal class ManualScheduler : Scheduler by DirectScheduler {
    val tasks = mutableListOf<ManualTask>()

    override fun runTaskTimer(task: Runnable, delayTicks: Long, periodTicks: Long): ScheduledTask =
        ManualTask(task).also(tasks::add)

    class ManualTask(private val action: Runnable) : ScheduledTask {
        override var isCancelled = false
            private set

        override fun cancel() { isCancelled = true }

        fun run() {
            if (!isCancelled) action.run()
        }
    }
}

internal inline fun <reified T : Any> paperProxy(
    label: String,
    crossinline respond: (Method, Array<out Any?>) -> Any?
): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { instance, method, args ->
    when (method.name) {
        "toString" -> label
        "hashCode" -> System.identityHashCode(instance)
        "equals" -> instance === args?.get(0)
        else -> respond(method, args ?: emptyArray())
    }
} as T

internal fun unsupported(method: Method): Nothing = error("Unexpected Bukkit call: ${method.declaringClass.simpleName}.${method.name}")

/** Uses Bukkit's own cancellation dispatch instead of bypassing EventHandler semantics. */
internal fun dispatch(listener: Listener, event: Event, plugin: Plugin) {
    val methods = listener.javaClass.methods.filter {
        it.isAnnotationPresent(EventHandler::class.java) && it.parameterCount == 1 &&
            it.parameterTypes[0].isAssignableFrom(event.javaClass)
    }.sortedBy { it.getAnnotation(EventHandler::class.java).priority.ordinal }
    check(methods.isNotEmpty()) { "No handler for ${event.javaClass.simpleName}" }
    for (method in methods) {
        val handler = method.getAnnotation(EventHandler::class.java)
        RegisteredListener(listener, EventExecutor { _, received -> method.invoke(listener, received) },
            handler.priority, plugin, handler.ignoreCancelled).callEvent(event)
    }
}
