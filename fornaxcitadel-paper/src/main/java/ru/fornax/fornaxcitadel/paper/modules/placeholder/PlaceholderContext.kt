package ru.fornax.fornaxcitadel.paper.modules.placeholder

import ru.fornax.fornaxcitadel.core.util.Key

/** Immutable values captured while the reinforcement is still available. */
data class CitadelPlaceholderSnapshot(
    val key: Key,
    val level: Int?,
    val item: Key?,
    val maxHealth: Double?,
    val invulnerable: Boolean,
    val maturingSeconds: Long,
    val health: Double? = null,
    val maturationHealth: Double? = null,
    val remainingSeconds: Long? = null
)

data class PlaceholderContext(
    val type: CitadelPlaceholderSnapshot? = null,
    val oldType: CitadelPlaceholderSnapshot? = null
)
