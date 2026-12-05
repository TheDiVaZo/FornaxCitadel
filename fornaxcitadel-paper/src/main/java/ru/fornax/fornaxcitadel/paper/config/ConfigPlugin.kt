package ru.fornax.fornaxcitadel.paper.config

import org.bukkit.Material
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.plugin.Plugin
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.health.HealthDefinition
import ru.fornax.fornaxcitadel.paper.modules.acid.AcidSettings
import ru.fornax.fornaxcitadel.paper.modules.acid.AcidType
import ru.fornax.fornaxcitadel.paper.modules.breaking.damage.PlayerDamageSettings
import ru.fornax.fornaxcitadel.paper.modules.dismantle.DismantleSettings
import ru.fornax.fornaxcitadel.paper.modules.explosion.ExplosionPowerSettings
import ru.fornax.fornaxcitadel.paper.modules.observation.Full3DObservationSettings
import ru.fornax.fornaxcitadel.paper.modules.observation.PaperObservationSettings
import ru.fornax.fornaxcitadel.paper.modules.placement.BlockListType
import ru.fornax.fornaxcitadel.paper.modules.placement.CitadelTypeSettings
import ru.fornax.fornaxcitadel.paper.modules.placement.CitadelTypesSettings
import ru.fornax.fornaxcitadel.paper.modules.placement.PlacementSettings
import java.io.File
import java.time.Duration
import java.util.Locale

private const val DEFAULT_MAX_CHUNKS_PER_TICK = 8

class ConfigPlugin private constructor(initial: Settings) {
    var settings: Settings = initial
        private set

    data class Settings(
        val saveIntervalTicks: Long = 1200,
        val playerDamage: PlayerDamageSettings = PlayerDamageSettings(),
        val explosionPowers: ExplosionPowerSettings = ExplosionPowerSettings(),
        val citadelTypes: CitadelTypesSettings = CitadelTypesSettings(),
        val placement: PlacementSettings = PlacementSettings(),
        val observation: PaperObservationSettings = PaperObservationSettings(),
        val dismantle: DismantleSettings = DismantleSettings(),
        val acid: AcidSettings = AcidSettings(),
        val acidConfigurationError: String? = null,
        val maxChunksPerTick: Int = DEFAULT_MAX_CHUNKS_PER_TICK
    ) {
        init {
            require(saveIntervalTicks > 0) { "storage.save-interval-ticks must be positive" }
            require(maxChunksPerTick > 0) { "storage.max-chunks-per-tick must be positive" }
        }
    }

    internal fun reload(file: File) {
        settings = readSettings(loadYamlFile(file), tolerateInvalidAcid = false)
    }

    companion object {
        @JvmStatic
        fun load(plugin: Plugin): ConfigPlugin {
            plugin.saveDefaultConfig()
            return read(loadYamlFile(File(plugin.dataFolder, "config.yml")))
        }

        @JvmStatic
        fun read(config: ConfigurationSection): ConfigPlugin =
            ConfigPlugin(readSettings(config, tolerateInvalidAcid = true))

        private fun readSettings(config: ConfigurationSection, tolerateInvalidAcid: Boolean): Settings {
            var acidError: String? = null
            val acid = try {
                readAcid(config)
            } catch (failure: IllegalArgumentException) {
                if (!tolerateInvalidAcid) throw failure
                acidError = failure.message
                AcidSettings(enabled = false, types = emptyList())
            }
            return Settings(
                saveIntervalTicks = config.getLong("storage.save-interval-ticks", 1200),
                maxChunksPerTick = readChunkBudget(config),
                playerDamage = readPlayerDamage(config),
                explosionPowers = readExplosionPowers(config),
                citadelTypes = readCitadelTypes(config),
                placement = readPlacement(config),
                observation = readObservation(config),
                dismantle = readDismantle(config),
                acid = acid,
                acidConfigurationError = acidError
            )
        }

        private fun readChunkBudget(config: ConfigurationSection): Int {
            val path = "storage.max-chunks-per-tick"
            val value = config.get(path) ?: return DEFAULT_MAX_CHUNKS_PER_TICK
            val count = when (value) {
                is Int -> value.toLong()
                is Long -> value
                else -> throw IllegalArgumentException("$path must be a positive integer")
            }
            require(count in 1L..Int.MAX_VALUE.toLong()) { "$path must be a positive integer fitting in Int" }
            return count.toInt()
        }

        private fun readPlayerDamage(config: ConfigurationSection): PlayerDamageSettings = PlayerDamageSettings(
            creativeModeEnabled = config.getBoolean("player-damage.creative-mode", true),
            newcomersEnabled = config.getBoolean("player-damage.newcomers.enabled", false),
            newcomerFirstJoin = Duration.ofHours(config.getLong("player-damage.newcomers.first-join-hours", 48)),
            newcomerPlayTimeTicks = Math.multiplyExact(
                config.getLong("player-damage.newcomers.play-time-hours", 12), 20L * 60 * 60
            )
        )

        private fun readExplosionPowers(config: ConfigurationSection): ExplosionPowerSettings {
            val section = config.get("explosions", null)
            require(section == null || section is ConfigurationSection || section is Map<*, *>) {
                "explosions must be a mapping"
            }
            val blockPath = "explosions.block-powers"
            val configured = when (val value = config.get(blockPath)) {
                null -> emptyMap<String, Any>()
                is ConfigurationSection -> value.getValues(false)
                is Map<*, *> -> value
                else -> throw IllegalArgumentException("$blockPath must be a mapping of materials to powers")
            }
            val blockPowers = ExplosionPowerSettings.DEFAULT_BLOCK_POWERS.toMutableMap()
            for ((name, value) in configured) {
                require(name is String) { "$blockPath material names must be strings" }
                val material = Material.getMaterial(name.uppercase(Locale.ROOT))
                require(material != null && !material.isLegacy) { "Unknown $blockPath material: $name" }
                blockPowers[material] = readPower(value, "$blockPath.$name")
            }
            return ExplosionPowerSettings(
                defaultEntityPower = config.get("explosions.default-entity-power")?.let {
                    readPower(it, "explosions.default-entity-power")
                } ?: 4.0f,
                defaultBlockPower = config.get("explosions.default-block-power")?.let {
                    readPower(it, "explosions.default-block-power")
                } ?: 4.0f,
                blockPowers = blockPowers
            )
        }

        private fun readPower(value: Any?, path: String): Float {
            require(value is Number) { "$path must be a number" }
            val number = value.toDouble()
            require(number.isFinite() && number >= 0.0) { "$path must be finite and non-negative" }
            return number.toFloat().also { ExplosionPowerSettings.requirePower(it, path) }
        }

        private fun readCitadelTypes(config: ConfigurationSection): CitadelTypesSettings {
            // A user catalog replaces the bundled catalog, including when the user leaves it empty.
            val configured = config.get("citadel-types", null) ?: return CitadelTypesSettings()
            val types = readLocalMapping(configured, "citadel-types").mapValues { (id, value) ->
                CitadelTypesSettings.requireValidId(id)
                readType(value, "citadel-types.$id")
            }
            return CitadelTypesSettings(types)
        }

        private fun readType(value: Any?, path: String): CitadelTypeSettings {
            val values = readLocalMapping(value, path)
            val unknown = values.keys.firstOrNull { it !in setOf("item", "lvl", "health", "maturing", "permission") }
            require(unknown == null) { "Unknown configuration field $path.$unknown" }
            val item = values["item"]?.let { readItem(it, "$path.item") }
            val lvl = values["lvl"]?.let { readLevel(it, "$path.lvl") }
            val maximum = if ("health" in values) readPositive(values["health"], "$path.health") else null
            val health = HealthDefinition(maximum, invulnerable = maximum == null)
            val maturingSeconds = if ("maturing" in values) readDuration(values["maturing"], "$path.maturing") else null
            require(maturingSeconds == null || maximum != null) { "$path.maturing requires maximum HP in $path.health" }
            val permission = values["permission"]?.let {
                require(it is String && it.isNotBlank()) { "$path.permission must be a non-blank string" }
                it
            }
            return CitadelTypeSettings(item, lvl, health, maturingSeconds, permission)
        }

        private fun readItem(value: Any?, path: String): Key {
            require(value is String && value.isNotEmpty()) {
                "$path must be a lowercase item key (item or namespace:item)"
            }
            val separator = value.indexOf(':')
            val namespace = if (separator < 0) "minecraft" else value.substring(0, separator)
            val item = if (separator < 0) value else value.substring(separator + 1)
            require(namespace.isNotEmpty() && item.isNotEmpty() &&
                Key.parseableNamespace(namespace) && Key.parseableValue(item)) {
                "Invalid $path: $value; expected a lowercase item key (item or namespace:item)"
            }
            return Key(namespace, item)
        }

        private fun readLevel(value: Any?, path: String): Int {
            val message = "$path must be a positive whole number fitting in Int"
            require(value is Number) { message }
            val lvl = try {
                value.exactInt()
            } catch (exception: NumberFormatException) {
                throw IllegalArgumentException(message, exception)
            } catch (exception: ArithmeticException) {
                throw IllegalArgumentException(message, exception)
            }
            require(lvl > 0) { message }
            return lvl
        }

        private fun readPositive(value: Any?, path: String): Double {
            require(value is Number) { "$path must be a positive finite number" }
            return value.toDouble().also { number ->
                require(number.isFinite() && number > 0.0) { "$path must be a positive finite number" }
            }
        }

        private fun readDuration(value: Any?, path: String): Long {
            require(value is Number) { "$path must be a non-negative whole number of seconds" }
            val seconds = try {
                value.exactLong()
            } catch (exception: NumberFormatException) {
                throw IllegalArgumentException("$path must be a non-negative whole number of seconds", exception)
            } catch (exception: ArithmeticException) {
                throw IllegalArgumentException("$path must be a non-negative whole number of seconds fitting in Long", exception)
            }
            require(seconds >= 0) { "$path must be non-negative" }
            return seconds
        }

        private fun readPlacement(config: ConfigurationSection): PlacementSettings {
            val path = "placement.block-list"
            // Bundled whitelist defaults must not fill an explicitly configured blacklist.
            val placement = config.get("placement", null)
            require(placement == null || placement is ConfigurationSection || placement is Map<*, *>) {
                "placement must be a mapping"
            }
            val configured = when (placement) {
                is ConfigurationSection -> placement.get("block-list", null)
                is Map<*, *> -> placement["block-list"]
                else -> null
            }
            if (configured == null) return PlacementSettings()
            val values = when (configured) {
                is ConfigurationSection -> configured.getValues(false).filterKeys { configured.contains(it, true) }
                is Map<*, *> -> configured
                else -> throw IllegalArgumentException("$path must be a mapping with type and blocks")
            }
            val rawType = if (values.containsKey("type")) values["type"] else BlockListType.WHITELIST.name
            require(rawType is String) { "$path.type must be BLACKLIST or WHITELIST" }
            val listType = BlockListType.entries.firstOrNull { it.name.equals(rawType, ignoreCase = true) }
            requireNotNull(listType) { "Unknown $path.type: $rawType; expected BLACKLIST or WHITELIST" }
            val blocks = if (values.containsKey("blocks")) {
                readBlocks(values["blocks"], "$path.blocks")
            } else if (listType == BlockListType.BLACKLIST) emptySet() else PlacementSettings.DEFAULT_BLOCKS
            return PlacementSettings(listType, blocks)
        }

        private fun readBlocks(value: Any?, path: String): Set<Key> {
            require(value is List<*>) { "$path must be a list of material keys" }
            return value.mapTo(linkedSetOf()) { entry ->
                require(entry is String && entry.isNotBlank()) { "$path entries must be non-empty material keys" }
                val separator = entry.indexOf(':')
                if (separator >= 0) {
                    require(separator > 0 && separator < entry.lastIndex) {
                        "$path material keys must contain both namespace and value: $entry"
                    }
                    val namespace = entry.substring(0, separator)
                    val value = entry.substring(separator + 1)
                    require(Key.parseableNamespace(namespace) && Key.parseableValue(value)) {
                        "Invalid $path material key: $entry"
                    }
                    Key(namespace, value).also { PlacementSettings.requireValidKey(it) }
                } else {
                    val material = Material.getMaterial(entry.uppercase(Locale.ROOT))
                    require(material != null && !material.isLegacy) {
                        "Unknown $path Bukkit material: $entry; custom materials require namespace:key"
                    }
                    val key = material.key
                    Key(key.namespace, key.key)
                }
            }
        }

        private fun readObservation(config: ConfigurationSection): PaperObservationSettings = PaperObservationSettings(
            intervalTicks = config.getLong("observation.interval-ticks", 1),
            full3D = Full3DObservationSettings(
                horizontalRadiusChunks = config.getInt("observation.full-3d.horizontal-radius-chunks", 3),
                verticalRadiusSections = config.getInt("observation.full-3d.vertical-radius-sections", 3)
            )
        )

        private fun readDismantle(config: ConfigurationSection): DismantleSettings {
            val configured = when (val section = config.get("dismantle", null)) {
                null -> 0.5
                is ConfigurationSection -> section.get("refund-chance", 0.5)
                is Map<*, *> -> section["refund-chance"] ?: 0.5
                else -> throw IllegalArgumentException("dismantle must be a mapping")
            }
            require(configured is Number) { "dismantle.refund-chance must be a number" }
            return DismantleSettings(configured.toDouble())
        }

        private fun readAcid(config: ConfigurationSection): AcidSettings {
            val value = config.get("acid", null) ?: return AcidSettings()
            val acid = mapping(value, "acid", setOf("enabled", "activation", "types"))
            val activation = acid["activation"]?.let { mapping(it, "acid.activation", setOf("max-distance")) }.orEmpty()
            val types = if (acid.containsKey("types")) mapping(acid["types"], "acid.types").map { (id, raw) ->
                val path = "acid.types.$id"
                val type = mapping(raw, path, setOf("material", "max-targets", "maturation-multiplier", "enabled"))
                val name = type["material"]
                require(name is String) { "$path.material must name a Minecraft block" }
                val material = Material.matchMaterial(name)
                    ?: throw IllegalArgumentException("Unknown $path.material: $name")
                val multiplier = type["maturation-multiplier"]
                require(multiplier is Number) { "$path.maturation-multiplier must be a number" }
                AcidType(id, material, integer(type["max-targets"], "$path.max-targets"),
                    multiplier.toDouble(), boolean(type, "enabled", true, path))
            } else AcidSettings.defaults()
            return AcidSettings(boolean(acid, "enabled", true, "acid"),
                if (activation.containsKey("max-distance")) integer(activation["max-distance"], "acid.activation.max-distance") else 5,
                types)
        }

        private fun mapping(value: Any?, path: String, allowed: Set<String>? = null): Map<String, Any?> {
            val map = readLocalMapping(value, path)
            require(allowed == null || map.keys.all { it in allowed }) { "Unknown field in $path: ${map.keys - allowed.orEmpty()}" }
            return map
        }

        private fun boolean(map: Map<String, Any?>, key: String, default: Boolean, path: String): Boolean {
            if (!map.containsKey(key)) return default
            return map[key] as? Boolean ?: throw IllegalArgumentException("$path.$key must be a boolean")
        }

        private fun integer(value: Any?, path: String): Int {
            require(value is Number) { "$path must be an integer" }
            return try { value.exactInt() }
            catch (failure: RuntimeException) { throw IllegalArgumentException("$path must be an integer fitting in Int", failure) }
        }
    }
}
