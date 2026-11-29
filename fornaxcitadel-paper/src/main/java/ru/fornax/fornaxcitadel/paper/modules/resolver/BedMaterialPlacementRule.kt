package ru.fornax.fornaxcitadel.paper.modules.resolver

import org.bukkit.Server
import org.bukkit.block.Block
import org.bukkit.block.data.type.Bed
import ru.fornax.fornaxcitadel.paper.modules.ChunkLoadCheck
import ru.fornax.fornaxcitadel.paper.modules.LoadedBlocks

/** Both bed halves place at the head; old reinforcement on either half stays accessible. */
class BedMaterialPlacementRule(
    private val server: Server,
    private val isChunkLoaded: ChunkLoadCheck
) : DefaultMaterialPlacementRule() {
    override fun getResponsibleBlock(block: Block): Block {
        val bed = block.blockData as? Bed ?: return block
        return if (bed.part == Bed.Part.FOOT) getRelatedBlock(block) ?: block else block
    }

    override fun getRelatedBlock(block: Block): Block? {
        val bed = block.blockData as? Bed ?: return null
        val direction = if (bed.part == Bed.Part.HEAD) bed.facing.oppositeFace else bed.facing
        val other = LoadedBlocks.findLoadedRelative(server, isChunkLoaded, block, direction) ?: return null
        if (other.type != block.type) return null
        val partner = other.blockData as? Bed ?: return null
        return other.takeIf { partner.part != bed.part && partner.facing == bed.facing }
    }
}
