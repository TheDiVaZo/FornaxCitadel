package ru.fornax.fornaxcitadel.paper.modules.acid

import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import ru.fornax.fornaxcitadel.core.citadel.CitadelDefinitionRegistry
import ru.fornax.fornaxcitadel.core.citadel.CitadelOwner
import ru.fornax.fornaxcitadel.core.citadel.Position
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.core.facade.CitadelHandle
import ru.fornax.fornaxcitadel.core.facade.MaturationFacade
import ru.fornax.fornaxcitadel.core.facade.ReadableHandle
import ru.fornax.fornaxcitadel.core.lifecycle.LifecycleService
import ru.fornax.fornaxcitadel.core.resolver.CitadelResolutionUnavailableException
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.acid.AcidAction
import ru.fornax.fornaxcitadel.paper.PaperActionRegistration
import ru.fornax.fornaxcitadel.paper.config.MessageRender
import ru.fornax.fornaxcitadel.paper.material.MaterialRegistry
import ru.fornax.fornaxcitadel.paper.modules.BlockFinderService
import ru.fornax.fornaxcitadel.paper.modules.resolver.MaterialPlacementService
import java.util.UUID
import java.util.logging.Level

/** No acid entities or timers: every operation resolves current material and existing components. */
class AcidService(
    private val plugin: Plugin,
    private val citadels: CitadelFacade,
    private val maturation: MaturationFacade,
    private val definitions: CitadelDefinitionRegistry,
    private val materials: MaterialRegistry,
    private val placement: MaterialPlacementService,
    private val blockFinder: BlockFinderService,
    val registry: AcidRegistry
) : LifecycleService {
    private var enabled = false
    private var busy = false
    private val activationEnabled get() = enabled && registry.settings.enabled
    private val multiplier = AcidMaturationMultiplier(registry, blockFinder)

    fun findTarget(player: Player): Block? {
        check(plugin.server.isPrimaryThread) { "Acid lookup requires the main server thread" }
        return LoadedBlockTarget.find(player, registry.settings.maxDistance, blockFinder)
    }

    override fun enable() {
        if (enabled) return
        maturation.registerMultiplier(multiplier)
        enabled = true
    }

    override fun disable() {
        enabled = false
    }

    fun inspect(player: Player, block: Block?): AcidResult = operation(AcidResult::Failed) {
        val acid = resolve(block?.let(::position))
        val candidates = candidates(acid)
        val owner = acid.citadel.getComponent(CitadelOwner::class.java)?.playerId
        AcidResult.Information(acid.type, acid.citadel, owner, acid.level,
            maturation.isMature(acid.citadel), candidates.size,
            minOf(candidates.size, acid.type.maxTargets))
    }

    /** Activates an authorized source and returns the reason if activation failed. */
    internal fun execute(position: Position): AcidFailure? = operation({ it }) {
        val acid = resolve(position)
        if (!maturation.isMature(acid.citadel)) fail(AcidFailure.IMMATURE)
        val selected = candidates(acid).take(acid.type.maxTargets)
        val source = Target(acid.block, mapOf(acid.citadel.runtimeId to acid.citadel))
        if (!destroy(source, acid.level)) return@operation AcidFailure.INVALID_REINFORCEMENT
        for (target in selected) {
            try {
                destroy(target, acid.level)
            } catch (_: CitadelResolutionUnavailableException) {
                continue
            }
        }
        null
    }

    private fun destroy(target: Target, sourceLevel: Int?): Boolean {
        if (!enabled || reinforcementsAt(target.block).keys != target.reinforcements.keys) return false
        if (!canDissolve(sourceLevel, target.reinforcements.values)) return false
        try {
            val material = materials.getTypeOrNull(target.block)
            for (citadel in target.reinforcements.values) {
                check(citadels.removeCitadel(citadel)) { "Destruction target expired" }
            }
            material?.breakNaturallyBlock(target.block, triggerEffect = true)
        } catch (failure: CitadelResolutionUnavailableException) {
            throw IllegalStateException("Chunk became unavailable during destruction", failure)
        }
        return true
    }

    private fun resolve(position: Position?): AcidBlock {
        if (!activationEnabled) fail(AcidFailure.DISABLED)
        if (position == null) fail(AcidFailure.NOT_FOUND)
        val block = blockFinder.findLoadedBlock(position)
        val citadel = citadels.findProtecting(position) ?: run {
            if (registry.isDisabled(block.type)) fail(AcidFailure.DISABLED)
            fail(if (registry.find(block.type) != null) AcidFailure.NOT_REINFORCED else AcidFailure.NOT_FOUND)
        }
        val anchor = if (position == citadel.position) block else blockFinder.findLoadedBlock(citadel.position)
        val type = registry.find(anchor.type) ?: fail(if (registry.isDisabled(anchor.type)) AcidFailure.DISABLED else AcidFailure.NOT_FOUND)
        return AcidBlock(anchor, citadel, type, definitions.level(citadel))
    }

    private fun candidates(acid: AcidBlock): List<Target> {
        val targets = mutableListOf<Target>()
        val seen = mutableSetOf(acid.citadel.runtimeId)
        for (face in FACES) {
            val block = blockFinder.findLoadedRelative(acid.block, face) ?: continue
            if (block.isEmpty) continue
            val reinforcements = reinforcementsAt(block)
            if (reinforcements.isEmpty() || reinforcements.keys.any { it in seen }) continue
            if (!canDissolve(acid.level, reinforcements.values)) continue
            seen.addAll(reinforcements.keys)
            targets.add(Target(block, reinforcements))
        }
        return targets
    }

    private fun canDissolve(sourceLevel: Int?, reinforcements: Collection<CitadelHandle>): Boolean =
        reinforcements.all { citadel ->
            val targetLevel = definitions.level(citadel)
            targetLevel == null || (sourceLevel != null && targetLevel <= sourceLevel)
        }

    private fun reinforcementsAt(block: Block): Map<Int, CitadelHandle> {
        val primary = citadels.findProtecting(position(block)) ?: return emptyMap()
        if (block.isEmpty) return emptyMap()
        val reinforcements = mutableMapOf(primary.runtimeId to primary)
        val partner = placement.getDestructionPartner(block)
        if (partner != null) {
            if (partner.isEmpty) return emptyMap()
            citadels.findProtecting(position(partner))?.let { reinforcements[it.runtimeId] = it }
        }
        return reinforcements
    }

    private inline fun <T> operation(onFailure: (AcidFailure) -> T, body: () -> T): T {
        if (!plugin.server.isPrimaryThread) return onFailure(AcidFailure.WRONG_THREAD)
        if (busy) return onFailure(AcidFailure.BUSY)
        busy = true
        return try { body() }
        catch (failure: Refused) { onFailure(failure.reason) }
        catch (_: CitadelResolutionUnavailableException) { onFailure(AcidFailure.CHUNK_UNAVAILABLE) }
        catch (failure: Exception) {
            plugin.logger.log(Level.SEVERE, "Could not complete acid operation", failure)
            onFailure(AcidFailure.ERROR)
        } finally { busy = false }
    }

    private fun fail(reason: AcidFailure): Nothing = throw Refused(reason)
    private class Refused(val reason: AcidFailure) : RuntimeException()

    private data class AcidBlock(val block: Block, val citadel: CitadelHandle, val type: AcidType, val level: Int?)
    private data class Target(val block: Block, val reinforcements: Map<Int, CitadelHandle>)

    companion object {
        internal fun register(
            plugin: Plugin,
            citadels: CitadelFacade,
            maturation: MaturationFacade,
            definitions: CitadelDefinitionRegistry,
            materials: MaterialRegistry,
            materialPlacement: MaterialPlacementService,
            blockFinder: BlockFinderService,
            settings: AcidSettings,
            actions: ActionFacade,
            actionRegistration: PaperActionRegistration,
            messages: MessageRender
        ): AcidService {
            val service = AcidService(
                plugin, citadels, maturation, definitions, materials, materialPlacement, blockFinder, AcidRegistry(settings)
            )
            val handler = AcidActionHandler(plugin.server, citadels, messages)
            val executor = AcidExecutor(service, messages)
            actionRegistration.forEachSource { sourceType ->
                actions.registerHandler(sourceType, Key("paper", "acid"), AcidAction::class.java, handler)
                actions.registerExecutor(sourceType, AcidAction::class.java, executor)
            }
            return service
        }

        private val FACES = listOf(BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST)
        private fun position(block: Block) = Position(block.world.uid, block.x, block.y, block.z)
    }
}

enum class AcidFailure(val message: String) {
    NOT_FOUND("not-found"), NOT_REINFORCED("not-reinforced"), DISABLED("disabled"), NOT_OWNER("not-owner"),
    IMMATURE("immature"),
    CHUNK_UNAVAILABLE("chunk-unavailable"), INVALID_REINFORCEMENT("invalid-reinforcement"),
    DENIED("denied"), BUSY("busy"), WRONG_THREAD("wrong-thread"), ERROR("error")
}

sealed interface AcidResult {
    data class Failed(val reason: AcidFailure) : AcidResult
    data class Information(val type: AcidType, val reinforcement: ReadableHandle, val owner: UUID?, val tier: Int?,
                           val mature: Boolean, val availableTargets: Int, val selectedTargets: Int) : AcidResult
}
