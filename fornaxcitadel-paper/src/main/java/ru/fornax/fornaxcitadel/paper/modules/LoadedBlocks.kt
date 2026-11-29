package ru.fornax.fornaxcitadel.paper.modules

import org.bukkit.Server
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import ru.fornax.fornaxcitadel.core.citadel.CitadelPosition
import ru.fornax.fornaxcitadel.core.resolver.CitadelResolutionUnavailableException
import java.util.UUID

internal typealias ChunkLoadCheck = (world: UUID, chunkX: Int, chunkZ: Int) -> Boolean

private fun World.hasLoadedBlock(x: Int, y: Int, z: Int): Boolean =
    CitadelPosition.isSupported(x, y, z) && y in minHeight until maxHeight && isChunkLoaded(x shr 4, z shr 4)

/** Reads the Bukkit block without resolving or loading reinforcement data. */
internal fun Server.findLoadedBlock(position: CitadelPosition): Block? {
    val world = getWorld(position.world) ?: return null
    if (!world.hasLoadedBlock(position.x, position.y, position.z)) return null
    return world.getBlockAt(position.x, position.y, position.z)
}

/** Checks world and reinforcement data before callers access Bukkit blocks. Never loads chunks. */
internal object LoadedBlocks {
    fun findLoadedBlock(server: Server, isChunkLoaded: ChunkLoadCheck, position: CitadelPosition): Block =
        requireAvailable(server, isChunkLoaded, position).getBlockAt(position.x, position.y, position.z)

    /** Returns null for a neighbor outside world or storage bounds. Unavailable chunks raise a resolution error. */
    fun findLoadedRelative(server: Server, isChunkLoaded: ChunkLoadCheck, block: Block, direction: BlockFace): Block? {
        val source = CitadelPosition(block.world.uid, block.x, block.y, block.z)
        val world = requireAvailable(server, isChunkLoaded, source)
        val related = CitadelPosition(
            source.world, source.x + direction.modX, source.y + direction.modY, source.z + direction.modZ
        )
        if (!CitadelPosition.isSupported(related.x, related.y, related.z) ||
            related.y !in world.minHeight until world.maxHeight) return null
        return findLoadedBlock(server, isChunkLoaded, related)
    }

    fun requireAvailable(server: Server, isChunkLoaded: ChunkLoadCheck, position: CitadelPosition): World {
        val world = server.getWorld(position.world) ?: throw CitadelResolutionUnavailableException(position)
        return requireAvailable(world, isChunkLoaded, position.x, position.y, position.z)
    }

    /** Accepts scalar coordinates so successful ray steps need no position allocation. */
    fun requireAvailable(world: World, isChunkLoaded: ChunkLoadCheck, x: Int, y: Int, z: Int): World {
        if (!world.hasLoadedBlock(x, y, z) || !isChunkLoaded(world.uid, x shr 4, z shr 4)) {
            throw CitadelResolutionUnavailableException(CitadelPosition(world.uid, x, y, z))
        }
        return world
    }
}
