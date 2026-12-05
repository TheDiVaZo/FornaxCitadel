package ru.fornax.fornaxcitadel.paper

import org.bukkit.configuration.file.YamlConfiguration
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.paper.material.BukkitMaterialRegistry
import ru.fornax.fornaxcitadel.paper.config.ConfigPlugin
import ru.fornax.fornaxcitadel.paper.modules.placement.CitadelTypeSettings
import ru.fornax.fornaxcitadel.paper.modules.placement.CitadelTypesSettings
import ru.fornax.fornaxcitadel.modules.health.HealthDefinition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CitadelTypesSettingsTest {
    @Test
    fun `missing catalog provides all seven defaults and ignores obsolete health settings`() {
        val config = YamlConfiguration().apply {
            set("health.reinforced", 123.0)
            set("health.dev", -1.0)
        }
        val types = ConfigPlugin.read(config).settings.citadelTypes.types

        assertEquals(linkedMapOf(
            "reinforced_light" to CitadelTypeSettings(
                Key("minecraft", "copper_ingot"), 1,
                health = HealthDefinition(10.0)
            ),
            "reinforced" to CitadelTypeSettings(
                Key("minecraft", "iron_ingot"), 2,
                health = HealthDefinition(20.0)
            ),
            "reinforced_heavy" to CitadelTypeSettings(
                Key("minecraft", "diamond"), 3,
                health = HealthDefinition(30.0)
            ),
            "maturing_fast" to CitadelTypeSettings(
                Key("minecraft", "amethyst_shard"), 2,
                health = HealthDefinition(20.0), maturingSeconds = 300
            ),
            "maturing" to CitadelTypeSettings(
                Key("minecraft", "emerald"), 4,
                health = HealthDefinition(40.0), maturingSeconds = 600
            ),
            "maturing_strong" to CitadelTypeSettings(
                Key("minecraft", "netherite_ingot"), 5,
                health = HealthDefinition(80.0), maturingSeconds = 1800
            ),
            "invulnerable" to CitadelTypeSettings(Key("minecraft", "nether_star"), 999,
                HealthDefinition(null, invulnerable = true), permission = "fornaxcitadel.place.invulnerable")
        ), types)
        types.values.forEach { assertNotNull(BukkitMaterialRegistry.getType(assertNotNull(it.item))) }
        val bundled = requireNotNull(javaClass.getResourceAsStream("/config.yml")).bufferedReader().use {
            YamlConfiguration.loadConfiguration(it)
        }
        assertEquals(types, ConfigPlugin.read(bundled).settings.citadelTypes.types)
    }

    @Test
    fun `configured level must be a positive integer`() {
        val bundled = yaml("citadel-types: {reinforced: {item: iron_ingot, lvl: 2, health: 20}}")
        val invalid = listOf(0, -1, 1.5, Int.MAX_VALUE.toLong() + 1, Long.MAX_VALUE,
            Double.NaN, Double.POSITIVE_INFINITY, "2", true, emptyList<Int>(), emptyMap<String, Int>())
        for (value in invalid) {
            val config = yaml("citadel-types: {reinforced: {item: iron_ingot, health: 20}}").apply {
                set("citadel-types.reinforced.lvl", value)
            }
            for (withDefaults in listOf(false, true)) {
                if (withDefaults) {
                    config.setDefaults(bundled)
                    config.options().copyDefaults(true)
                }
                val exception = assertFailsWith<IllegalArgumentException>("lvl=$value, defaults=$withDefaults") {
                    ConfigPlugin.read(config)
                }
                assertTrue(exception.message.orEmpty().contains("citadel-types.reinforced.lvl"), exception.message)
            }
        }
        for (lvl in listOf(1, 999, Int.MAX_VALUE)) {
            val config = yaml("citadel-types: {custom: {item: nether_star, lvl: $lvl}}")
            assertEquals(lvl, ConfigPlugin.read(config).settings.citadelTypes.types.getValue("custom").lvl)
        }
        for (lvl in listOf(0, -1)) {
            assertFailsWith<IllegalArgumentException> {
                CitadelTypeSettings(Key("minecraft", "nether_star"), lvl, HealthDefinition(null, invulnerable = true))
            }
        }
    }

    @Test
    fun `custom catalog supports fixed health maturation and invulnerability`() {
        val config = yaml("""
            citadel-types:
              copper_wall:
                item: diamond
                lvl: 3
                health: 35.5
                permission: custom.wall.copper
              growing-wall:
                item: minecraft:emerald
                lvl: 4
                health: 12
                maturing: 90
              protected_wall:
                item: custommaterials:wand/defender
                lvl: 1
        """)
        val types = ConfigPlugin.read(config).settings.citadelTypes.types

        assertEquals(setOf("copper_wall", "growing-wall", "protected_wall"), types.keys)
        assertEquals(
            CitadelTypeSettings(Key("minecraft", "diamond"), 3, health = HealthDefinition(35.5), permission = "custom.wall.copper"),
            types["copper_wall"])
        assertEquals(
            CitadelTypeSettings(Key("minecraft", "emerald"), 4, health = HealthDefinition(12.0), maturingSeconds = 90),
            types["growing-wall"])
        assertEquals(
            CitadelTypeSettings(
                Key("custommaterials", "wand/defender"), 1,
                HealthDefinition(null, invulnerable = true)
            ),
            types["protected_wall"])
    }

    @Test
    fun `explicit catalogs and empty catalogs do not merge bundled defaults`() {
        val bundled = yaml("""
            citadel-types:
              reinforced:
                item: iron_ingot
                lvl: 2
                health: 20
              bundled_only:
                item: nether_star
                lvl: 999
        """)
        val custom = yaml("""
            citadel-types:
              reinforced:
                item: diamond
                lvl: 3
        """).apply {
            setDefaults(bundled)
            options().copyDefaults(true)
        }
        assertEquals(mapOf("reinforced" to CitadelTypeSettings(Key("minecraft", "diamond"), 3, HealthDefinition(null, invulnerable = true))),
            ConfigPlugin.read(custom).settings.citadelTypes.types)

        val empty = yaml("citadel-types: {}").apply {
            setDefaults(bundled)
            options().copyDefaults(true)
        }
        assertTrue(ConfigPlugin.read(empty).settings.citadelTypes.types.isEmpty())
        assertEquals(
            CitadelTypesSettings.DEFAULT_TYPES,
            ConfigPlugin.read(YamlConfiguration().apply { setDefaults(bundled) }).settings.citadelTypes.types)
    }

    @Test
    fun `omitted type settings stay absent even with bundled defaults`() {
        val config = yaml("""
            citadel-types:
              reinforced: {health: 20}
              heavy: {lvl: 1, health: 30}
              simple: {item: diamond, health: 40}
              invulnerable: {item: nether_star, lvl: 999}
        """).apply {
            setDefaults(yaml("""
                citadel-types:
                  reinforced: {item: iron_ingot, lvl: 2, health: 20, maturing: 100}
                  invulnerable: {permission: fornaxcitadel.place.invulnerable}
            """))
            options().copyDefaults(true)
        }
        val types = ConfigPlugin.read(config).settings.citadelTypes.types
        assertEquals(CitadelTypeSettings(health = HealthDefinition(20.0)), types.getValue("reinforced"))
        assertNull(types.getValue("heavy").item)
        assertEquals(1, types.getValue("heavy").lvl)
        assertEquals(Key("minecraft", "diamond"), types.getValue("simple").item)
        assertNull(types.getValue("simple").lvl)
        assertNull(types.getValue("invulnerable").permission)
    }

    @Test
    fun `configured item must be a valid key`() {
        val bundled = yaml("""
            citadel-types:
              reinforced:
                item: iron_ingot
                lvl: 2
                health: 20
        """)
        val invalidItems = listOf(
            "", " ", "DIAMOND", "Minecraft:diamond", "minecraft:DIAMOND",
            ":diamond", "minecraft:", "custom:extra:separator", "custom:invalid key", "diamond ",
            true, 42, listOf("diamond"), mapOf("name" to "diamond")
        )
        for (item in invalidItems) {
            val config = yaml("citadel-types: {reinforced: {lvl: 2, health: 20}}").apply {
                set("citadel-types.reinforced.item", item)
            }
            for (withDefaults in listOf(false, true)) {
                if (withDefaults) {
                    config.setDefaults(bundled)
                    config.options().copyDefaults(true)
                }
                val exception = assertFailsWith<IllegalArgumentException>("item=$item, defaults=$withDefaults") {
                    ConfigPlugin.read(config)
                }
                assertTrue(exception.message.orEmpty().contains("citadel-types.reinforced.item"), exception.message)
            }
        }
    }

    @Test
    fun `the same normalized item cannot select two citadel types`() {
        val config = yaml("""
            citadel-types:
              first:
                item: diamond
                lvl: 3
              second:
                item: minecraft:diamond
                lvl: 3
        """)
        val exception = assertFailsWith<IllegalArgumentException> { ConfigPlugin.read(config) }
        assertTrue(exception.message.orEmpty().contains("citadel-types.first.item"), exception.message)
        assertTrue(exception.message.orEmpty().contains("citadel-types.second.item"), exception.message)
        assertTrue(exception.message.orEmpty().contains("minecraft:diamond"), exception.message)

        val item = Key("custommaterials", "reinforcement")
        assertFailsWith<IllegalArgumentException> {
            CitadelTypesSettings(
                mapOf(
                    "first" to CitadelTypeSettings(item, 1, HealthDefinition(null, invulnerable = true)),
                    "second" to CitadelTypeSettings(item, 1, health = HealthDefinition(20.0))
                )
            )
        }
    }

    @Test
    fun `invalid structures identifiers and obsolete fields report their configuration path`() {
        val invalid = listOf(
            "citadel-types: []" to "citadel-types",
            "citadel-types: {bad: 123}" to "citadel-types.bad",
            "citadel-types: {Uppercase: {lvl: 1, item: diamond}}" to "citadel-types",
            "citadel-types: {'with.dot': {lvl: 1, item: diamond}}" to "citadel-types",
            "citadel-types: {bad: {lvl: 1, item: diamond, health: 10, maturing: []}}" to "citadel-types.bad.maturing",
            "citadel-types: {bad: {health: 10, maturing: {duration-seconds: 10, initial-damage-multiplier: 2}}}" to "citadel-types.bad.maturing",
            "citadel-types: {bad: {item: diamond, maturing: 10}}" to "citadel-types.bad.maturing",
            "citadel-types: {bad: {damage-policy: deny}}" to "citadel-types.bad.damage-policy",
            "citadel-types: {bad: {health: 10, damage-policy: allow}}" to "citadel-types.bad.damage-policy",
            "citadel-types: {bad: {permission: 2}}" to "citadel-types.bad.permission",
            "citadel-types: {bad: {permission: true}}" to "citadel-types.bad.permission",
            "citadel-types: {bad: {permission: []}}" to "citadel-types.bad.permission",
            "citadel-types: {bad: {permission: ''}}" to "citadel-types.bad.permission",
            "citadel-types: {bad: {permission: '   '}}" to "citadel-types.bad.permission"
        )
        for ((source, path) in invalid) {
            val exception = assertFailsWith<IllegalArgumentException>(source) { ConfigPlugin.read(yaml(source)) }
            assertTrue(exception.message.orEmpty().contains(path), exception.message)
        }
    }

    @Test
    fun `unknown type fields cannot silently enable damage`() {
        for (field in listOf("break-policy", "damage-polciy")) {
            val config = yaml("""
                citadel-types:
                  protected_wall:
                    item: diamond
                    lvl: 3
                    $field: unbreakable
                    health: 100
            """)
            val exception = assertFailsWith<IllegalArgumentException> { ConfigPlugin.read(config) }
            assertTrue(exception.message.orEmpty().contains("citadel-types.protected_wall.$field"), exception.message)
        }
    }

    @Test
    fun `health values are positive and duration is non-negative and representable`() {
        val invalidHealth = listOf(
            "0", "-1", ".nan", ".inf", "'20'", "true", "[]", "{}",
            "{max: 10}", "{invulnerable: true}", "{max: 10, invulnerable: false}"
        )
        for (value in invalidHealth) {
            val config = yaml("citadel-types: {bad: {health: $value}}")
            val exception = assertFailsWith<IllegalArgumentException>("health=$value") { ConfigPlugin.read(config) }
            assertTrue(exception.message.orEmpty().contains("citadel-types.bad.health"), exception.message)
        }
        for (invalid in listOf("-1", "0.5", "'10'", "true", ".nan", ".inf", "9223372036854775808")) {
            val config = yaml("citadel-types: {bad: {health: 4, maturing: $invalid}}")
            val exception = assertFailsWith<IllegalArgumentException>("maturing=$invalid") { ConfigPlugin.read(config) }
            assertTrue(exception.message.orEmpty().contains("citadel-types.bad.maturing"), exception.message)
        }
        for (duration in listOf(0L, 1L, Long.MAX_VALUE / 1000 + 1, Long.MAX_VALUE)) {
            val config = yaml("citadel-types: {valid: {health: 4, maturing: $duration}}")
            assertEquals(duration, ConfigPlugin.read(config).settings.citadelTypes.types.getValue("valid").maturingSeconds)
        }
    }

    @Test
    fun `programmatic settings preserve the same invariants`() {
        assertFailsWith<IllegalArgumentException> { CitadelTypeSettings(Key("", "diamond"), 3, HealthDefinition(null, invulnerable = true)) }
        assertFailsWith<IllegalArgumentException> {
            CitadelTypeSettings(
                Key("minecraft", ""), 1,
                HealthDefinition(null, invulnerable = true)
            )
        }
        assertFailsWith<IllegalArgumentException> { HealthDefinition(Double.NaN) }
        assertFailsWith<IllegalArgumentException> { HealthDefinition(0.0) }
        assertFailsWith<IllegalArgumentException> { CitadelTypeSettings(health = HealthDefinition(10.0), maturingSeconds = -1) }
        assertFailsWith<IllegalArgumentException> { CitadelTypeSettings(health = HealthDefinition(10.0), permission = "   ") }
        assertFailsWith<IllegalArgumentException> {
            CitadelTypeSettings(Key("minecraft", "diamond"), 3, HealthDefinition(null, invulnerable = true),
                maturingSeconds = 10)
        }
        assertFailsWith<IllegalArgumentException> {
            CitadelTypesSettings(
                mapOf(
                    "invalid.id" to CitadelTypeSettings(
                        Key("minecraft", "diamond"), 3,
                        HealthDefinition(null, invulnerable = true)
                    )
                )
            )
        }
    }

    private fun yaml(source: String): YamlConfiguration = YamlConfiguration().apply { loadFromString(source.trimIndent()) }
}
