package ru.fornax.fornaxcitadel.paper.modules

import org.bukkit.Server
import org.bukkit.World
import org.bukkit.block.Block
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
