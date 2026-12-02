package ru.fornax.fornaxcitadel.modules.health

import java.time.Duration

/** Live settings for a citadel definition; never persisted in a citadel component. */
data class MaturationDefinition(val duration: Duration) {
    init {
        require(!duration.isNegative) { "Maturation duration must be non-negative" }
    }
}
