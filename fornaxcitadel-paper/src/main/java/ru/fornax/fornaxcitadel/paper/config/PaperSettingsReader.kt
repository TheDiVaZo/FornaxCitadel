package ru.fornax.fornaxcitadel.paper.config

import org.bukkit.configuration.ConfigurationSection
import ru.fornax.fornaxcitadel.paper.modules.acid.AcidSettings

object PaperSettingsReader {
    fun read(config: ConfigurationSection): PaperSettings {
        val acid = try {
            Result.success(AcidSettingsReader.read(config))
        } catch (failure: IllegalArgumentException) {
            Result.failure(failure)
        }
        return PaperSettings(
            saveIntervalTicks = config.getLong("storage.save-interval-ticks", 1200),
            maxChunksPerTick = readChunkBudget(config),
            playerDamage = PlayerDamageSettingsReader.read(config),
            explosionPowers = ExplosionPowerSettingsReader.read(config),
            citadelTypes = CitadelTypesSettingsReader.read(config),
            placement = PlacementSettingsReader.read(config),
            observation = PaperObservationSettingsReader.read(config),
            dismantle = DismantleSettingsReader.read(config),
            acid = acid.getOrElse { AcidSettings(enabled = false, types = emptyList()) },
            acidConfigurationError = acid.exceptionOrNull()?.message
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
}
