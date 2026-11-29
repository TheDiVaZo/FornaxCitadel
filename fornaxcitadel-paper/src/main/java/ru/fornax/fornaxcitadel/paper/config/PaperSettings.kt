package ru.fornax.fornaxcitadel.paper.config

import ru.fornax.fornaxcitadel.paper.modules.acid.AcidSettings
import ru.fornax.fornaxcitadel.paper.modules.breaking.damage.PlayerDamageSettings
import ru.fornax.fornaxcitadel.paper.modules.dismantle.DismantleSettings
import ru.fornax.fornaxcitadel.paper.modules.explosion.ExplosionPowerSettings
import ru.fornax.fornaxcitadel.paper.modules.observation.PaperObservationSettings
import ru.fornax.fornaxcitadel.paper.modules.placement.CitadelTypesSettings
import ru.fornax.fornaxcitadel.paper.modules.placement.PlacementSettings

internal const val DEFAULT_MAX_CHUNKS_PER_TICK = 8

data class PaperSettings(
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
