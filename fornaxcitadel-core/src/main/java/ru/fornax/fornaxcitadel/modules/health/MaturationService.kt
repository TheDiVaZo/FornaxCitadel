package ru.fornax.fornaxcitadel.modules.health

import ru.fornax.fornaxcitadel.core.citadel.CitadelKind
import ru.fornax.fornaxcitadel.core.facade.ReadableHandle
import ru.fornax.fornaxcitadel.core.util.Key
import java.time.Clock
import java.util.logging.Logger
import kotlin.math.ceil

/** Resolves current settings by CitadelKind without modifying components or scheduling work. */
class MaturationService @JvmOverloads constructor(
    private val clock: Clock = Clock.systemUTC(),
    private val logger: Logger = Logger.getLogger(MaturationService::class.java.name)
) {
    private val definitions = mutableMapOf<Key, MaturationDefinition>()
    private val warnedKeys = mutableSetOf<Key?>()
    private var multipliers: List<MaturationMultiplier> = emptyList()

    /** Registering the same instance is idempotent. Unregister the current profile before replacing it. */
    fun registerDefinition(key: Key, definition: MaturationDefinition) {
        val existing = definitions.putIfAbsent(key, definition)
        require(existing == null || existing === definition) {
            "Maturation definition ${key.asString()} is already registered"
        }
        warnedKeys.remove(key)
    }

    fun unregisterDefinition(key: Key): Boolean = definitions.remove(key) != null

    fun findDefinition(key: Key): MaturationDefinition? = definitions[key]

    /** Duplicate instances are ignored; each calculation retains its registration snapshot. */
    fun registerMultiplier(multiplier: MaturationMultiplier) {
        if (multipliers.none { it === multiplier }) multipliers = multipliers + multiplier
    }

    fun unregisterMultiplier(multiplier: MaturationMultiplier): Boolean {
        if (multipliers.none { it === multiplier }) return false
        multipliers = multipliers.filterNot { it === multiplier }
        return true
    }

    private fun definition(citadel: ReadableHandle): MaturationDefinition? {
        val key = citadel.getComponent(CitadelKind::class.java)?.definitionKey
        return definitions[key] ?: run {
            if (warnedKeys.add(key)) logger.warning(
                "Unknown maturation definition '${key ?: "<missing CitadelKind>"}'; treating citadels as mature"
            )
            null
        }
    }

    fun progress(citadel: ReadableHandle): Double = withTiming(citadel) { progress, _ -> progress }

    /** Samples the clock and live duration multipliers once for both values. */
    fun <T> withTiming(citadel: ReadableHandle, read: (progress: Double, remainingSeconds: Long) -> T): T {
        val maturing = citadel.getComponent(Maturing::class.java) ?: return read(1.0, 0)
        val definition = definition(citadel) ?: return read(1.0, 0)
        if (definition.duration.isZero) return read(1.0, 0)
        // Converting seconds/nanos separately avoids Duration.toMillis()/toNanos() overflow.
        var duration = definition.duration.seconds.toDouble() * 1000.0 + definition.duration.nano / 1_000_000.0
        for (rule in multipliers) {
            val multiplier = rule.getMultiplier(citadel)
            require(multiplier.isFinite() && multiplier > 0.0) { "Maturation multiplier must be finite and positive" }
            duration *= multiplier
        }
        val now = clock.millis()
        val difference = now - maturing.startedAtMillis
        val elapsed = if ((now >= maturing.startedAtMillis) == (difference >= 0)) difference.toDouble()
            else now.toDouble() - maturing.startedAtMillis.toDouble()
        // Infinity represents a duration longer than the clock can express, never instant maturity.
        val progress = if (elapsed <= 0.0) 0.0 else (elapsed / duration).coerceAtMost(1.0)
        val remaining = ceil((duration - elapsed).coerceAtLeast(0.0) / 1000.0).toLong()
        return read(progress, remaining)
    }

    fun isMature(citadel: ReadableHandle): Boolean = progress(citadel) >= 1.0
}
