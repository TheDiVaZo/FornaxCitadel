package ru.fornax.fornaxcitadel.core.storage

internal class CitadelsData {

    private val data: Array<Array<Array<Array<CitadelEntity?>?>?>?> =
        arrayOfNulls(GROUP_COUNT)

    var size: Int = 0
        private set

    fun getCitadel(
        locX: Int,
        y: Int,
        locZ: Int
    ): CitadelEntity? {
        validatePosition(locX, y, locZ)

        return data[yGroup(y)]
            ?.get(yOffset(y))
            ?.get(locX)
            ?.get(locZ)
    }

    fun getPacked(packedPosition: Int): CitadelEntity? {
        return getCitadel(
            ChunkCord.unpackX(packedPosition),
            ChunkCord.unpackY(packedPosition),
            ChunkCord.unpackZ(packedPosition)
        )
    }

    fun putCitadel(
        locX: Int,
        locY: Int,
        locZ: Int,
        entity: CitadelEntity
    ) {
        validatePosition(locX, locY, locZ)

        val group = data[yGroup(locY)]
            ?: arrayOfNulls<Array<Array<CitadelEntity?>?>>(GROUP_HEIGHT).also {
                data[yGroup(locY)] = it
            }

        val plane = group[yOffset(locY)]
            ?: arrayOfNulls<Array<CitadelEntity?>>(ChunkCord.CHUNK_SIZE).also {
                group[yOffset(locY)] = it
            }

        val row = plane[locX]
            ?: arrayOfNulls<CitadelEntity>(ChunkCord.CHUNK_SIZE).also {
                plane[locX] = it
            }

        check(row[locZ] == null) {
            "Citadel position is already occupied: [$locX, $locY, $locZ]"
        }
        row[locZ] = entity
        size++
    }

    fun removeCitadel(
        locX: Int,
        locY: Int,
        locZ: Int
    ): CitadelEntity? {
        validatePosition(locX, locY, locZ)

        val groupIndex = yGroup(locY)
        val offset = yOffset(locY)
        val group = data[groupIndex] ?: return null
        val plane = group[offset] ?: return null
        val row = plane[locX] ?: return null
        val removed = row[locZ] ?: return null

        row[locZ] = null
        size--

        if (row.all { it == null }) {
            plane[locX] = null
        }
        if (plane.all { it == null }) {
            group[offset] = null
        }
        if (group.all { it == null }) {
            data[groupIndex] = null
        }

        return removed
    }

    fun forEachCitadel(
        action: (
            x: Int,
            y: Int,
            z: Int,
            entity: CitadelEntity
        ) -> Unit
    ) {
        forEachCitadelInYRange(ChunkCord.MIN_Y, ChunkCord.MIN_Y + ChunkCord.WORLD_HEIGHT - 1, action)
    }

    fun forEachCitadelInYRange(
        minY: Int,
        maxY: Int,
        action: (x: Int, y: Int, z: Int, entity: CitadelEntity) -> Unit
    ) {
        for (groupIndex in yGroup(minY)..yGroup(maxY)) {
            val group = data[groupIndex] ?: continue
            val groupBaseY = ChunkCord.MIN_Y + groupIndex * GROUP_HEIGHT
            val firstOffset = maxOf(0, minY - groupBaseY)
            val lastOffset = minOf(group.lastIndex, maxY - groupBaseY)
            for (offset in firstOffset..lastOffset) {
                val plane = group[offset] ?: continue
                val y = groupBaseY + offset

                for (x in plane.indices) {
                    val row = plane[x] ?: continue

                    for (z in row.indices) {
                        val entity = row[z] ?: continue
                        action(x, y, z, entity)
                    }
                }
            }
        }
    }

    fun forEachCitadel(y: Int, yDelta: Int, action: (CitadelEntity) -> Unit) {
        ChunkCord.requireValidYRange(y, yDelta)
        // Bound distances before arithmetic so even Int.MAX_VALUE visits at most WORLD_HEIGHT layers.
        val below = minOf(yDelta, y - ChunkCord.MIN_Y)
        val above = minOf(yDelta, ChunkCord.MIN_Y + ChunkCord.WORLD_HEIGHT - 1 - y)
        forEachCitadelAtY(y, action)
        for (distance in 1..maxOf(below, above)) {
            if (distance <= below) forEachCitadelAtY(y - distance, action)
            if (distance <= above) forEachCitadelAtY(y + distance, action)
        }
    }

    private fun forEachCitadelAtY(y: Int, action: (CitadelEntity) -> Unit) {
        val plane = data[yGroup(y)]?.get(yOffset(y)) ?: return
        for (row in plane) {
            if (row == null) continue
            for (entity in row) {
                if (entity == null) continue
                action(entity)
            }
        }
    }

    fun clear() {
        data.fill(null)
        size = 0
    }

    private fun validatePosition(x: Int, y: Int, z: Int) {
        ChunkCord.packPosition(x, y, z)
    }

    private companion object {
        const val GROUP_HEIGHT = 24
        const val GROUP_COUNT = ChunkCord.WORLD_HEIGHT / GROUP_HEIGHT

        fun yGroup(y: Int): Int = (y - ChunkCord.MIN_Y) / GROUP_HEIGHT

        fun yOffset(y: Int): Int = (y - ChunkCord.MIN_Y) % GROUP_HEIGHT
    }
}
