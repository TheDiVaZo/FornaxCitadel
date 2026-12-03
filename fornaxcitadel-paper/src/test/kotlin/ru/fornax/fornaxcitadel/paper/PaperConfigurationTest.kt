package ru.fornax.fornaxcitadel.paper

import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.Plugin
import org.junit.jupiter.api.io.TempDir
import ru.fornax.fornaxcitadel.core.citadel.Position
import ru.fornax.fornaxcitadel.core.citadel.CitadelKind
import ru.fornax.fornaxcitadel.modules.health.Health
import ru.fornax.fornaxcitadel.modules.health.Maturing
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.paper.config.ConfigPlugin
import ru.fornax.fornaxcitadel.paper.modules.placement.register
import ru.fornax.fornaxcitadel.paper.modules.breaking.damage.PlayerDamageSettings
import ru.fornax.fornaxcitadel.paper.modules.dismantle.DismantleSettings
import java.io.File
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PaperConfigurationTest {
    @Test
    fun `startup loads bundled defaults on first use and preserves an existing config file`(@TempDir directory: File) {
        val file = directory.resolve("config.yml")
        val plugin = paperProxy<Plugin>("configured plugin") { method, _ ->
            when (method.name) {
                "getDataFolder" -> directory
                "saveDefaultConfig" -> {
                    if (!file.exists()) {
                        checkNotNull(javaClass.getResourceAsStream("/config.yml")).use { resource ->
                            file.outputStream().use(resource::copyTo)
                        }
                    }
                    null
                }
                else -> unsupported(method)
            }
        }

        val config = ConfigPlugin.load(plugin)
        assertEquals(shippedSettings(), config.settings)
        assertTrue(file.isFile)
        val custom = "# Preserve this edit\nstorage:\n  max-chunks-per-tick: 3\n"
        file.writeText(custom)
        assertEquals(3, ConfigPlugin.load(plugin).settings.maxChunksPerTick)
        config.reload(file)
        assertEquals(3, config.settings.maxChunksPerTick)
        assertEquals(custom, file.readText())

        file.writeText("storage: [")
        val failure = assertFailsWith<InvalidConfigurationException> { ConfigPlugin.load(plugin) }
        assertTrue(failure.message.orEmpty().contains("config.yml"))
    }

    @Test
    fun `shipped config registers fixed health and independent maturation settings`() {
        val settings = shippedSettings()
        val fixture = PaperTestFixture(load = false, registerTypes = false, citadelSettings = settings.citadelTypes)
        settings.citadelTypes.register(fixture.coreGameplay)
        fixture.manager.loadChunk(fixture.worldId, 0, 0).join()

        fixture.installer.permissions.add("fornaxcitadel.admin")
        val handles = fixture.citadelTypes.keys.mapIndexed { index, type ->
            val position = Position(fixture.worldId, index, 64, 2)
            assertTrue(fixture.actions.runAction(fixture.installer.player, PlaceAction(position, type)).isSuccess)
            type.key to assertNotNull(fixture.manager.findCitadel(position.world, position.x, position.y, position.z))
        }.toMap()

        for ((name, type) in settings.citadelTypes.types) {
            val handle = handles.getValue(name)
            assertEquals(type.health.maxHealth, handle.getComponent(Health::class.java)?.health)
            assertEquals(type.health.maxHealth, fixture.coreGameplay.health.maxHealth(handle))
            assertTrue(assertNotNull(handle.getComponent(Maturing::class.java)).startedAtMillis > 0)
            val key = assertNotNull(handle.getComponent(CitadelKind::class.java)).definitionKey
            val profile = assertNotNull(fixture.coreGameplay.maturation.findDefinition(key))
            assertEquals(Duration.ofSeconds(type.maturingSeconds ?: 0), profile.duration)
            assertEquals(profile.duration.isZero, fixture.coreGameplay.maturation.isMature(handle))
        }
    }

    @Test
    fun `dismantle refund chance defaults to one half and accepts both probability endpoints`() {
        assertEquals(DismantleSettings(0.5), shippedSettings().dismantle)
        assertEquals(DismantleSettings(0.5), ConfigPlugin.read(YamlConfiguration()).settings.dismantle)
        for (chance in listOf(0, 0.25, 1)) {
            val config = YamlConfiguration().apply { set("dismantle.refund-chance", chance) }
            assertEquals(chance.toDouble(), ConfigPlugin.read(config).settings.dismantle.refundChance)
        }
    }

    @Test
    fun `invalid dismantle probabilities and malformed settings are rejected before startup`() {
        for (chance in listOf(-0.01, 1.01, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { DismantleSettings(chance) }
            val config = YamlConfiguration().apply { set("dismantle.refund-chance", chance) }
            assertFailsWith<IllegalArgumentException> { ConfigPlugin.read(config) }
        }
        for (value in listOf("0.5", true, listOf(0.5))) {
            val config = YamlConfiguration().apply { set("dismantle.refund-chance", value) }
            assertFailsWith<IllegalArgumentException> { ConfigPlugin.read(config) }
        }
        val malformed = YamlConfiguration().apply { set("dismantle", 0.5) }
        assertFailsWith<IllegalArgumentException> { ConfigPlugin.read(malformed) }
    }

    @Test
    fun `old and shipped configurations have the same autosave budget and explicit limits are respected`() {
        val config = YamlConfiguration().apply { set("storage.save-interval-ticks", 87L) }
        val legacy = ConfigPlugin.read(config).settings
        assertEquals(87L, legacy.saveIntervalTicks)
        assertEquals(8, legacy.maxChunksPerTick)
        assertEquals(8, shippedSettings().maxChunksPerTick)

        config.set("storage.max-chunks-per-tick", 3)
        assertEquals(3, ConfigPlugin.read(config).settings.maxChunksPerTick)
    }

    @Test
    fun `invalid autosave intervals and budgets are rejected before startup`() {
        assertFailsWith<IllegalArgumentException> { ConfigPlugin.Settings(saveIntervalTicks = 0) }
        assertFailsWith<IllegalArgumentException> { ConfigPlugin.Settings(maxChunksPerTick = 0) }
        for (value in listOf(0, -1, 0x1_0000_0001L, 1.5, "8", true)) {
            val config = YamlConfiguration().apply { set("storage.max-chunks-per-tick", value) }
            assertFailsWith<IllegalArgumentException> { ConfigPlugin.read(config) }
        }
    }

    @Test
    fun `player damage settings load toggles and convert newcomer hours to duration and ticks`() {
        assertEquals(PlayerDamageSettings(), shippedSettings().playerDamage)
        val config = YamlConfiguration().apply {
            set("player-damage.creative-mode", false)
            set("player-damage.newcomers.enabled", true)
            set("player-damage.newcomers.first-join-hours", 3)
            set("player-damage.newcomers.play-time-hours", 2)
        }

        val settings = ConfigPlugin.read(config).settings.playerDamage

        assertFalse(settings.creativeModeEnabled)
        assertTrue(settings.newcomersEnabled)
        assertEquals(Duration.ofHours(3), settings.newcomerFirstJoin)
        assertEquals(144_000L, settings.newcomerPlayTimeTicks)
    }

    @Test
    fun `invalid newcomer thresholds and overflowing hour conversions are rejected before startup`() {
        for (key in listOf("first-join-hours", "play-time-hours")) {
            for (value in listOf(0L, -1L)) {
                val config = YamlConfiguration().apply { set("player-damage.newcomers.$key", value) }
                assertFailsWith<IllegalArgumentException> { ConfigPlugin.read(config) }
            }
            val overflow = YamlConfiguration().apply { set("player-damage.newcomers.$key", Long.MAX_VALUE) }
            assertFailsWith<ArithmeticException> { ConfigPlugin.read(overflow) }
        }
        assertFailsWith<IllegalArgumentException> { PlayerDamageSettings(newcomerFirstJoin = Duration.ofNanos(1)) }
    }

    private fun shippedSettings(): ConfigPlugin.Settings {
        val config = checkNotNull(javaClass.getResourceAsStream("/config.yml")).bufferedReader().use {
            YamlConfiguration.loadConfiguration(it)
        }
        return ConfigPlugin.read(config).settings
    }
}
