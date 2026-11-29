package ru.fornax.fornaxcitadel.paper.modules

import org.bukkit.Server
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import ru.fornax.fornaxcitadel.core.citadel.Position
import ru.fornax.fornaxcitadel.core.resolver.CitadelResolutionUnavailableException
import java.util.UUID

internal typealias ChunkLoadCheck = (world: UUID, chunkX: Int, chunkZ: Int) -> Boolean

private fun World.hasLoadedBlock(x: Int, y: Int, z: Int): Boolean =
    Position.isSupported(x, y, z) && y in minHeight until maxHeight && isChunkLoaded(x shr 4, z shr 4)

/** Looks up blocks in loaded chunks on the owning server thread. */
class BlockFinderService(
    private val server: Server,
    private val isChunkLoaded: ChunkLoadCheck
) {
    internal val isPrimaryThread: Boolean get() = server.isPrimaryThread

    /** Reads a loaded Bukkit block independently of reinforcement data. */
    fun findLoadedWorldBlock(position: Position): Block? {
        val world = server.getWorld(position.world) ?: return null
        if (!world.hasLoadedBlock(position.x, position.y, position.z)) return null
        return world.getBlockAt(position.x, position.y, position.z)
    }

    /** Requires both the Bukkit chunk and its reinforcement data to be available. */
    fun findLoadedBlock(position: Position): Block =
        requireAvailable(position).getBlockAt(position.x, position.y, position.z)

    /** Returns null for a neighbor outside world or storage bounds. Unavailable chunks raise a resolution error. */
    fun findLoadedRelative(block: Block, direction: BlockFace): Block? {
        val source = Position(block.world.uid, block.x, block.y, block.z)
        val world = requireAvailable(source)
        val related = Position(
            source.world, source.x + direction.modX, source.y + direction.modY, source.z + direction.modZ
        )
        if (!Position.isSupported(related.x, related.y, related.z) ||
            related.y !in world.minHeight until world.maxHeight) return null
        return findLoadedBlock(related)
    }

    internal fun requireAvailable(position: Position): World {
        val world = server.getWorld(position.world) ?: throw CitadelResolutionUnavailableException(position)
        return requireAvailable(world, position.x, position.y, position.z)
    }

    /** Accepts scalar coordinates so successful ray steps need no position allocation. */
    internal fun requireAvailable(world: World, x: Int, y: Int, z: Int): World {
        if (!world.hasLoadedBlock(x, y, z) || !isChunkLoaded(world.uid, x shr 4, z shr 4)) {
            throw CitadelResolutionUnavailableException(Position(world.uid, x, y, z))
        }
        return world
    }
}
