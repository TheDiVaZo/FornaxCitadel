package ru.fornax.fornaxcitadel.core.resolver

import ru.fornax.fornaxcitadel.core.citadel.Position

internal object ExactPositionResolver : CitadelResolver {
    override fun getResponsiblePosition(position: Position) = position

    override fun getProtectionCandidates(position: Position) = sequenceOf(position)
}
