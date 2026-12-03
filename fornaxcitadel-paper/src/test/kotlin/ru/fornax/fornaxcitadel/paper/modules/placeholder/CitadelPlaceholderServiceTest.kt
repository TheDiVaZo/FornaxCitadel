package ru.fornax.fornaxcitadel.paper.modules.placeholder

import org.bukkit.configuration.file.YamlConfiguration
import ru.fornax.fornaxcitadel.core.citadel.CitadelDefinition
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.health.Health
import ru.fornax.fornaxcitadel.modules.health.HealthDefinition
import ru.fornax.fornaxcitadel.modules.health.Maturing
import ru.fornax.fornaxcitadel.paper.PaperTestFixture
import ru.fornax.fornaxcitadel.paper.config.ConfigLang
import ru.fornax.fornaxcitadel.paper.config.MessageRender
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CitadelPlaceholderServiceTest {
    @Test
    fun `display names follow the language on reload and distinguish addon namespaces`() {
        fun config(addonName: String) = YamlConfiguration().apply {
            set("citadel-types.reinforced", "Железо")
            set("citadel-types.myaddon:reinforced", addonName)
            set("upgrade.success.text", "{old_type_name} → {type_name} ({type_key})")
        }
        PaperTestFixture().use { fixture ->
            val language = ConfigLang.read(config("Обсидиан"))
            val service = CitadelPlaceholderService(fixture.coreGameplay, language.typeNames)
            val messages = MessageRender(language.messages, language.typeNames, service)
            val addon = Key("myaddon", "reinforced")
            assertNull(service.resolve("myaddon:reinforced_name"))
            fixture.coreGameplay.registerDefinition(CitadelDefinition(addon, emptyList()))
            val context = PlaceholderContext(service.snapshot(addon), service.snapshot(PaperCitadelTypes.REINFORCED))
            assertEquals("Железо", service.resolve("reinforced_name"))
            assertEquals("Железо", service.resolve("fornaxcitadel:reinforced_name"))
            assertEquals("Обсидиан", service.resolve("myaddon:reinforced_name"))
            assertEquals("Железо → Обсидиан (myaddon:reinforced)", messages.plainText("upgrade.success", context))

            language.reload(config("<red>{type}</red>"))
            assertSame(service, messages.placeholders)
            assertEquals("<red>{type}</red>", service.resolve("type_name", context))
            assertEquals("Железо → <red>{type}</red> (myaddon:reinforced)", messages.plainText("upgrade.success", context))
            language.reload(YamlConfiguration())
            assertEquals(addon.asString(), service.resolve("myaddon:reinforced_name"))
        }
    }

    @Test
    fun `message manager uses its explicit name registry with and without a gameplay service`() {
        val templates = ConfigLang.read(YamlConfiguration().apply {
            set("commands.info", "Type: {reinforced_name}")
            set("citadel-types.reinforced", "Template language")
        })
        val names = ConfigLang.read(YamlConfiguration().apply {
            set("citadel-types.reinforced", "Custom name")
        })
        PaperTestFixture().use { fixture ->
            val service = CitadelPlaceholderService(fixture.coreGameplay, templates.typeNames)
            val gameplay = MessageRender(templates.messages, names.typeNames, service)
            val standalone = MessageRender(templates.messages, names.typeNames)
            assertEquals("Template language", service.resolve("reinforced_name"))
            assertEquals("Type: Custom name", gameplay.plainText("commands.info"))
            assertEquals("Type: Custom name", standalone.plainText("commands.info"))

            names.reload(YamlConfiguration().apply { set("citadel-types.reinforced", "New name") })
            assertEquals("Type: New name", gameplay.plainText("commands.info"))
            assertEquals("Type: New name", standalone.plainText("commands.info"))
        }
    }

    @Test
    fun `bare names resolve live definitions including late addon registrations without a context`() {
        PaperTestFixture().use { f ->
            val service = CitadelPlaceholderService(f.coreGameplay)
            assertEquals("2", service.resolve("reinforced_lvl"))
            assertEquals("minecraft:iron_ingot", service.resolve("fornaxcitadel:reinforced_item"))
            assertEquals("600", service.resolve("maturing_maturing"))
            assertEquals("∞", service.resolve("invulnerable_max_health"))
            assertNull(service.resolve("type_health"))
            assertNull(service.resolve("unknown_lvl"))
            assertNull(service.resolve("a:b:c_lvl"))

            val key = Key("addon.test", "custom/reinforced_heavy")
            f.coreGameplay.registerDefinition(CitadelDefinition(key, emptyList()))
            val noProfile = service.snapshot(key)
            val context = PlaceholderContext(type = noProfile, oldType = noProfile)
            assertNull(service.resolve("addon.test:custom/reinforced_heavy_max_health"))
            assertNull(service.resolve("type_max_health", context))
            assertNull(service.resolve("old_type_max_health", context))
            f.coreGameplay.healthFacade.registerDefinition(key, HealthDefinition(37.5))
            assertEquals("37.5", service.resolve("addon.test:custom/reinforced_heavy_max_health"))
            assertNull(service.resolve("addon.test:custom/reinforced_heavy_item"))
            assertNull(service.resolve("addon.test:custom/reinforced_heavy_lvl"))
        }
    }

    @Test
    fun `snapshot preserves actual and maturation adjusted hp and the previous definition`() {
        PaperTestFixture().use { f ->
            val service = CitadelPlaceholderService(f.coreGameplay)
            f.place(PaperCitadelTypes.MATURING)
            val citadel = assertNotNull(f.citadels.findProtecting(f.position))
            citadel.editComponent(Health::class.java) { it.health = 36.0 }
            val startedAt = System.currentTimeMillis() - 300_000
            citadel.editComponent(Maturing::class.java) { it.startedAtMillis = startedAt }
            f.coreGameplay.maturationFacade.registerMultiplier { 2.0 }
            val old = service.snapshot(PaperCitadelTypes.INVULNERABLE)

            val before = System.currentTimeMillis()
            val current = assertNotNull(service.snapshot(citadel))
            val after = System.currentTimeMillis()
            val context = PlaceholderContext(current, old)
            val adjusted = assertNotNull(current.maturationHealth)
            val remaining = assertNotNull(service.resolve("type_maturation", context)).toLong()
            fun available(at: Long) = (40 * ((at - startedAt) / 1_200_000.0).coerceIn(0.0, 1.0) - 4).coerceAtLeast(0.0)
            fun seconds(at: Long) = (startedAt + 1_200_000 - at + 999).coerceAtLeast(0) / 1000
            assertTrue(adjusted in available(before)..available(after))
            assertTrue(remaining in seconds(after)..seconds(before))
            citadel.editComponent(Health::class.java) { it.health = 1.25 }
            assertEquals("36", service.resolve("type_health", context))
            assertNull(service.resolve("damage", context))
            assertEquals("fornaxcitadel:maturing", service.resolve("type", context))
            assertEquals("fornaxcitadel:maturing", service.resolve("type_key", context))
            assertEquals("fornaxcitadel:invulnerable", service.resolve("old_type", context))
            assertNull(service.resolve("type_old", context))
            assertNull(service.resolve("type_old_lvl", context))
            assertEquals("∞", service.resolve("old_type_max_health", context))
            assertEquals("999", service.resolve("old_type_lvl", context))
            assertEquals("0", service.resolve("old_type_maturing", context))
            assertNull(service.resolve("old_type_health", context))
            assertNull(service.resolve("old_type_maturation", context))

            citadel.editComponent(Maturing::class.java) { it.startedAtMillis = 0 }
            val mature = PlaceholderContext(service.snapshot(citadel))
            assertEquals("0", service.resolve("type_maturation", mature))
            assertEquals("1.3", service.resolve("type_maturation_health", mature))
            assertEquals("1.25", service.resolve("type_health", mature))

            f.coreGameplay.maturationFacade.registerMultiplier { Double.NaN }
            val invalidTiming = PlaceholderContext(service.snapshot(citadel))
            assertEquals("1.25", service.resolve("type_health", invalidTiming))
            assertNull(service.resolve("type_maturation_health", invalidTiming))
            assertNull(service.resolve("type_maturation", invalidTiming))
        }
    }
}
