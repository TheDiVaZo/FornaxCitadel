package ru.fornax.fornaxcitadel.paper.modules.acid

import ru.fornax.fornaxcitadel.core.facade.ReadableHandle
import ru.fornax.fornaxcitadel.modules.health.MaturationMultiplier
import ru.fornax.fornaxcitadel.paper.modules.BlockFinderService

/** Resolves acid at the saved reinforcement anchor, without loading chunks. */
internal class AcidMaturationMultiplier(
    private val registry: AcidRegistry,
    private val blockFinder: BlockFinderService
) : MaturationMultiplier {
    override fun getMultiplier(citadel: ReadableHandle): Double {
        if (!registry.settings.enabled) return 1.0
        val block = blockFinder.findLoadedBlock(citadel.position)
        return registry.find(block.type)?.maturationMultiplier ?: 1.0
    }
}
