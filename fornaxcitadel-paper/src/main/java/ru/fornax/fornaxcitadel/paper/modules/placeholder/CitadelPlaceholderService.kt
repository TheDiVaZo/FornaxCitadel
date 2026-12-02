package ru.fornax.fornaxcitadel.paper.modules.placeholder

import ru.fornax.fornaxcitadel.addon.CoreGameplay
import ru.fornax.fornaxcitadel.core.citadel.CitadelDefinitionRegistry
import ru.fornax.fornaxcitadel.core.citadel.CitadelKind
import ru.fornax.fornaxcitadel.core.facade.HealthFacade
import ru.fornax.fornaxcitadel.core.facade.MaturationFacade
import ru.fornax.fornaxcitadel.core.facade.ReadableHandle
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.health.HealthService
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.logging.Level
import java.util.logging.Logger

/** Resolves bare placeholder names on the owning game thread. Unknown or unavailable values return null. */
class CitadelPlaceholderService @JvmOverloads constructor(
    private val definitions: CitadelDefinitionRegistry,
    private val health: HealthFacade,
    private val maturation: MaturationFacade,
    internal val typeNameRegistry: TypeNameRegistry? = null
) {
    @JvmOverloads
    constructor(core: CoreGameplay, typeNameRegistry: TypeNameRegistry? = null) :
        this(core.definitions, core.healthFacade, core.maturationFacade, typeNameRegistry)

    fun snapshot(key: Key): CitadelPlaceholderSnapshot {
        val definition = definitions.find(key)
        val healthProfile = health.findDefinition(key)
        return CitadelPlaceholderSnapshot(key, definition?.level, definition?.itemKey, healthProfile?.maxHealth,
            healthProfile?.invulnerable == true, maturation.findDefinition(key)?.duration?.seconds ?: 0L)
    }

    fun snapshot(handle: ReadableHandle): CitadelPlaceholderSnapshot? {
        val key = handle.getComponent(CitadelKind::class.java)?.definitionKey ?: return null
        val profile = snapshot(key)
        val maximum = profile.maxHealth
        val saved = health.currentHealth(handle)
        val current = when {
            saved == null -> if (profile.invulnerable) Double.POSITIVE_INFINITY else null
            !saved.isFinite() || saved < 0.0 -> null
            maximum == null -> saved
            else -> saved.coerceAtMost(maximum)
        }
        // A misbehaving addon multiplier must not interrupt an action or suppress its other feedback.
        return try {
            maturation.withTiming(handle) { progress, remaining ->
                val available = if (current != null && maximum != null)
                    HealthService.availableHealth(current, maximum, progress) else current
                profile.copy(health = current, maturationHealth = available, remainingSeconds = remaining)
            }
        } catch (failure: Exception) {
            LOGGER.log(Level.WARNING, "Could not read maturation for ${handle.position}", failure)
            profile.copy(health = current)
        }
    }

    @JvmOverloads
    fun resolve(name: String, context: PlaceholderContext? = null): String? =
        resolve(name, context, this, typeNameRegistry)

    private fun resolveDefinitionField(name: String): String? {
        val (suffix, field) = PROFILE_FIELDS.entries.firstOrNull { name.endsWith(it.key) } ?: return null
        val key = definitionKey(name.removeSuffix(suffix)) ?: return null
        if (definitions.find(key) == null) return null
        return field(snapshot(key))
    }

    companion object {
        private val LOGGER: Logger = Logger.getLogger(CitadelPlaceholderService::class.java.name)
        private val PROFILE_FIELDS: Map<String, (CitadelPlaceholderSnapshot) -> String?> = mapOf(
            "_max_health" to { if (it.invulnerable) "∞" else it.maxHealth?.let(::number) },
            "_lvl" to { it.level?.toString() },
            "_maturing" to { it.maturingSeconds.toString() },
            "_item" to { it.item?.asString() }
        )
        private val CONTEXT_FIELDS: Map<String, (PlaceholderContext) -> String?> = buildMap {
            put("type_health") { it.type?.health?.let(::number) }
            put("type_maturation_health") { context -> context.type?.maturationHealth?.let { number(it, scale = 1) } }
            put("type_maturation") { it.type?.remainingSeconds?.toString() }
            for ((prefix, select) in mapOf("type" to PlaceholderContext::type, "old_type" to PlaceholderContext::oldType)) {
                put(prefix) { select(it)?.key?.asString() }
                put("${prefix}_key") { select(it)?.key?.asString() }
                for ((suffix, field) in PROFILE_FIELDS) {
                    put(prefix + suffix) { context -> select(context)?.let(field) }
                }
            }
        }

        private val NAME_FIELDS = mapOf("type_name" to PlaceholderContext::type, "old_type_name" to PlaceholderContext::oldType)

        internal fun needsContext(name: String): Boolean = name in CONTEXT_FIELDS || name in NAME_FIELDS

        internal fun resolve(
            name: String, context: PlaceholderContext?, service: CitadelPlaceholderService?, typeNameRegistry: TypeNameRegistry?
        ): String? {
            val field = CONTEXT_FIELDS[name]
            if (field != null) return context?.let(field)
            if (!name.endsWith("_name")) return service?.resolveDefinitionField(name)
            val select = NAME_FIELDS[name]
            val key = if (select != null) {
                context?.let(select)?.key ?: return null
            } else {
                val id = definitionKey(name.removeSuffix("_name")) ?: return null
                if (service == null) return typeNameRegistry?.typeName(id)
                if (service.definitions.find(id) == null) return null
                id
            }
            return typeNameRegistry?.typeName(key) ?: key.asString()
        }

        internal fun definitionKey(id: String): Key? {
            val separator = id.indexOf(':')
            val namespace = if (separator < 0) "fornaxcitadel" else id.substring(0, separator)
            val value = id.substring(separator + 1)
            if (namespace.isEmpty() || value.isEmpty() || !Key.parseableNamespace(namespace) || !Key.parseableValue(value))
                return null
            return Key(namespace, value)
        }

        private fun number(value: Double, scale: Int? = null): String? {
            if (value == Double.POSITIVE_INFINITY) return "∞"
            if (!value.isFinite()) return null
            val decimal = BigDecimal.valueOf(value)
            val rounded = if (scale == null) decimal.stripTrailingZeros() else decimal.setScale(scale, RoundingMode.HALF_UP)
            return rounded.toPlainString()
        }
    }
}
