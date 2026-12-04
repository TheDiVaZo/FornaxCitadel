package ru.fornax.fornaxcitadel.paper.modules.placement

import org.bukkit.block.Block
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.HandlerList
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin
import ru.fornax.fornaxcitadel.core.citadel.CitadelDefinitionRegistry
import ru.fornax.fornaxcitadel.core.citadel.Position
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.facade.HealthFacade
import ru.fornax.fornaxcitadel.core.facade.ReadableCitadelFacade
import ru.fornax.fornaxcitadel.core.facade.ReadableHandle
import ru.fornax.fornaxcitadel.core.lifecycle.LifecycleService
import ru.fornax.fornaxcitadel.core.resolver.CitadelResolutionUnavailableException
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.repair.RepairAction
import ru.fornax.fornaxcitadel.modules.upgrade.UpgradeAction
import ru.fornax.fornaxcitadel.paper.PaperActionRegistration
import ru.fornax.fornaxcitadel.paper.config.MessageRender
import ru.fornax.fornaxcitadel.paper.material.MaterialRegistry
import ru.fornax.fornaxcitadel.paper.material.consumeOneFromMainHand
import ru.fornax.fornaxcitadel.paper.modules.BlockFinderService
import ru.fornax.fornaxcitadel.paper.modules.placeholder.PlaceholderContext
import ru.fornax.fornaxcitadel.paper.modules.supportsCitadelData
import java.util.logging.Level

/** Resolves reinforcement item use into placement, repair or upgrade through core actions. */
class PaperPlacementService private constructor(
    private val plugin: Plugin,
    private val actions: ActionFacade,
    private val citadels: ReadableCitadelFacade,
    private val health: HealthFacade,
    private val definitions: CitadelDefinitionRegistry,
    private val materials: MaterialRegistry,
    private val messages: MessageRender,
    internal val blockList: PlacementBlockListValidator
) : LifecycleService {
    @JvmOverloads
    constructor(
        plugin: Plugin,
        actions: ActionFacade,
        citadels: ReadableCitadelFacade,
        health: HealthFacade,
        definitions: CitadelDefinitionRegistry,
        materials: MaterialRegistry,
        blockFinder: BlockFinderService,
        settings: PlacementSettings = PlacementSettings(),
        messages: MessageRender = MessageRender.defaults()
    ) : this(plugin, actions, citadels, health, definitions, materials, messages,
        PlacementBlockListValidator(blockFinder, materials, settings.listType, settings.blocks, citadels))

    private val listener = PaperPlacementListener(this)
    private var enabled = false

    override fun enable() {
        if (enabled) return
        try {
            plugin.server.pluginManager.registerEvents(listener, plugin)
            enabled = true
        } catch (failure: Throwable) {
            HandlerList.unregisterAll(listener)
            throw failure
        }
    }

    override fun disable() {
        if (!enabled) return
        HandlerList.unregisterAll(listener)
        enabled = false
    }

    /**
     * Binds an item key to a citadel definition without resolving its adapter.
     * The material provider may register later; item recognition uses the current registry on each interaction.
     */
    fun registerMaterial(materialKey: Key, definitionKey: Key) =
        definitions.registerItemAlias(materialKey, definitionKey)

    fun heldMaterialKey(player: Player, item: ItemStack?): Key? {
        val key = resolveMaterialKey(item) ?: return null
        if (definitions.findByItem(key) == null) return null
        return key.takeIf { resolveMaterialKey(player.inventory.itemInMainHand) == it }
    }

    /** Called by the listener after checking the hand, click type and item-use cancellation. */
    fun interact(event: PlayerInteractEvent) {
        if (!enabled) return
        val block = event.clickedBlock ?: return
        val player = event.player
        if (block.type.isInteractable && !player.isSneaking) return
        val materialKey = resolveMaterialKey(event.item) ?: return
        val destination = definitions.findByItem(materialKey) ?: return
        val held = player.inventory.itemInMainHand
        if (resolveMaterialKey(held) != materialKey) return
        var messageGroup = "placement"
        var target: ReadableHandle? = null
        try {
            val position = Position(block.world.uid, block.x, block.y, block.z)
            val citadel = if (block.supportsCitadelData()) citadels.findProtecting(position) else null
            if (citadel != null) {
                target = citadel
                val action = if (definitions.itemKey(citadel) == materialKey) {
                    messageGroup = "repair"
                    val currentHealth = health.currentHealth(citadel)
                    val maximum = health.maxHealth(citadel)
                    if (currentHealth == null || maximum == null || currentHealth >= maximum) return
                    RepairAction(position)
                } else {
                    messageGroup = "upgrade"
                    UpgradeAction(position, destination.key)
                }
                denyUse(event)
                val result = actions.execute(Player::class.java, player, action)
                messages.reportUnhandled(player, result)
                return
            }
            denyUse(event)
            place(player, block, destination.key, held)
        } catch (_: CitadelResolutionUnavailableException) {
            denyUse(event)
            val key = "$messageGroup.denied"
            val context = messages.contextFor(player, key) {
                messages.placeholders?.let { placeholders ->
                    val previous = target?.let(placeholders::snapshot)
                    val type = if (messageGroup == "repair" && previous != null) previous else placeholders.snapshot(destination.key)
                    PlaceholderContext(type, oldType = previous)
                }
            }
            messages.sendGameplay(player, key, context)
        } catch (exception: Exception) {
            denyUse(event)
            plugin.logger.log(Level.SEVERE, "Could not use a reinforcement item", exception)
            messages.sendGameplay(player, "$messageGroup.error")
        }
    }

    private fun denyUse(event: PlayerInteractEvent) {
        event.setUseInteractedBlock(Event.Result.DENY)
        event.setUseItemInHand(Event.Result.DENY)
    }

    fun place(player: Player, block: Block, materialKey: Key) {
        if (!enabled) return
        val definitionKey = definitions.findByItem(materialKey)?.key ?: return
        val held = player.inventory.itemInMainHand
        if (resolveMaterialKey(held) != materialKey) return
        place(player, block, definitionKey, held)
    }

    private fun place(player: Player, block: Block, definitionKey: Key, held: ItemStack) {
        if (!block.supportsCitadelData()) {
            messages.sendGameplay(player, "placement.invalid-block")
            return
        }

        val result = try {
            actions.execute(Player::class.java, player, PlaceAction(
                Position(block.world.uid, block.x, block.y, block.z),
                definitionKey
            ))
        } catch (exception: Exception) {
            plugin.logger.log(Level.SEVERE, "Could not place a citadel", exception)
            messages.sendGameplay(player, "placement.error")
            return
        }
        messages.reportUnhandled(player, result)
        if (result.isSuccess) {
            try {
                player.consumeOneFromMainHand(held)
            } catch (failure: Exception) {
                plugin.logger.log(Level.SEVERE, "Could not consume the item after placing its reinforcement", failure)
            }
        }
    }

    private fun resolveMaterialKey(item: ItemStack?): Key? {
        if (item == null || item.amount <= 0) return null
        return materials.getTypeOrNull(item)?.getKey()
    }

    companion object {
        internal fun register(
            plugin: Plugin,
            actions: ActionFacade,
            citadels: ReadableCitadelFacade,
            health: HealthFacade,
            definitions: CitadelDefinitionRegistry,
            materials: MaterialRegistry,
            blockFinder: BlockFinderService,
            settings: PlacementSettings,
            messages: MessageRender,
            actionRegistration: PaperActionRegistration
        ): PaperPlacementService {
            val blockList = PlacementBlockListValidator(
                blockFinder, materials, settings.listType, settings.blocks, citadels, actionRegistration::deny
            )
            val service = PaperPlacementService(plugin, actions, citadels, health, definitions, materials, messages, blockList)
            actionRegistration.commonRule("block_list", CitadelAction::class.java, blockList)
            return service
        }
    }
}
