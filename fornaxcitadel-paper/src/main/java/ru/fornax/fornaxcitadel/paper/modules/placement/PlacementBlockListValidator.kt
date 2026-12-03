package ru.fornax.fornaxcitadel.paper.modules.placement

import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import org.bukkit.block.Block
import ru.fornax.fornaxcitadel.core.facade.ReadableCitadelFacade
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.upgrade.UpgradeAction
import ru.fornax.fornaxcitadel.paper.material.MaterialRegistry
import ru.fornax.fornaxcitadel.paper.modules.BlockFinderService

/** Applies a list to resolved material identities, including materials supplied by other plugins. */
class PlacementBlockListValidator internal constructor(
    private val blockFinder: BlockFinderService,
    private val materials: MaterialRegistry,
    listType: BlockListType,
    blocks: Set<Key>,
    private val citadels: ReadableCitadelFacade?,
    private val deny: (Any, Action) -> Result
) : ActionHandler<Any, CitadelAction> {
    @JvmOverloads
    constructor(
        blockFinder: BlockFinderService,
        materials: MaterialRegistry,
        listType: BlockListType,
        blocks: Set<Key>,
        citadels: ReadableCitadelFacade? = null
    ) : this(blockFinder, materials, listType, blocks, citadels, { _, _ -> Result.DENY })

    var listType = listType
        private set
    private var blocks = blocks.toSet()

    internal fun updateSettings(settings: PlacementSettings) {
        blocks = settings.blocks.toSet()
        listType = settings.listType
    }

    override fun handle(source: Any, action: CitadelAction): Result {
        if (action !is PlaceAction && action !is UpgradeAction) return Result.ABSTAIN
        if (listType == BlockListType.BLACKLIST && blocks.isEmpty()) return Result.ABSTAIN
        val block = blockFinder.findLoadedPlacementBlock(action.position, citadels) ?: return Result.ABSTAIN
        if (!isAllowed(block)) return deny(source, action)
        return Result.ABSTAIN
    }

    fun isAllowed(block: Block): Boolean {
        val listed = materials.getTypeOrNull(block)?.getKey() in blocks
        return when (listType) {
            BlockListType.BLACKLIST -> !listed
            BlockListType.WHITELIST -> listed
        }
    }
}
