package ru.fornax.fornaxcitadel.core.systems.dispatcher

import ru.fornax.fornaxcitadel.core.util.Key
import java.util.UUID

/** Identifies an addon origin and optionally attributes its changes to an actor. */
data class NamedSource @JvmOverloads constructor(val key: Key, val actorId: UUID? = null)
