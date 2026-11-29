package ru.fornax.fornaxcitadel.core.resolver

import ru.fornax.fornaxcitadel.core.citadel.Position

/** A required world or chunk is unavailable; callers must not interpret this as no protection. */
class CitadelResolutionUnavailableException(val position: Position) :
    IllegalStateException("Citadel data is unavailable at $position")
