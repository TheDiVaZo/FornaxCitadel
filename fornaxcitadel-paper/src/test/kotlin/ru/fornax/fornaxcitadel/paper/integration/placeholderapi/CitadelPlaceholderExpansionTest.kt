package ru.fornax.fornaxcitadel.paper.integration.placeholderapi

import org.bukkit.FluidCollisionMode
import org.bukkit.OfflinePlayer
import org.bukkit.entity.Player
import ru.fornax.fornaxcitadel.modules.health.Health
import ru.fornax.fornaxcitadel.paper.PaperTestFixture
import ru.fornax.fornaxcitadel.paper.paperProxy
import ru.fornax.fornaxcitadel.paper.unsupported
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CitadelPlaceholderExpansionTest {
    @Test
    fun `definition placeholders work without a player and never perform a target lookup`() {
        PaperTestFixture().use { f ->
            val expansion = f.expansion()
            assertEquals("fornaxcitadel", expansion.getIdentifier())
            assertTrue(expansion.persist())
            assertEquals("2", expansion.onRequest(null, "reinforced_lvl"))
            assertEquals("Железное укрепление", expansion.onRequest(null, "reinforced_name"))
            assertEquals("minecraft:emerald", expansion.onRequest(null, "fornaxcitadel:maturing_item"))
            assertEquals("∞", expansion.onRequest(f.installer.player, "invulnerable_max_health"))
            for (name in listOf("old_type", "old_type_name", "old_type_lvl", "unknown", "unknown_lvl")) {
                assertNull(expansion.onRequest(f.installer.player, name), name)
            }
            assertEquals(0, f.installer.targetLookups)
        }
    }

    @Test
    fun `context reads the reinforcement under the online player's crosshair`() {
        PaperTestFixture().use { f ->
            val expansion = f.expansion()
            f.place()
            val target = assertNotNull(f.citadels.findProtecting(f.position))
            target.editComponent(Health::class.java) { it.health = 62.5 }
            val online = paperProxy<Player>("player aiming at the reinforcement") { method, args ->
                if (method.name != "getTargetBlockExact") unsupported(method)
                assertEquals(listOf(6, FluidCollisionMode.NEVER), args.toList())
                f.block()
            }
            val requester = requester(online)
            assertEquals("fornaxcitadel:reinforced", expansion.onRequest(requester, "type_key"))
            assertEquals("62.5", expansion.onRequest(requester, "type_health"))
            assertEquals("0", expansion.onRequest(requester, "type_maturation"))
        }
    }

    @Test
    fun `requests return null with no live target or outside the owning thread`() {
        PaperTestFixture().use { f ->
            val expansion = f.expansion()
            val onlineRequest = requester(f.installer.player)
            assertNull(expansion.onRequest(null, "type_health"))
            assertNull(expansion.onRequest(requester(null), "type_health"))
            assertNull(expansion.onRequest(onlineRequest, "type_health"))
            f.installer.target = f.block()
            assertNull(expansion.onRequest(onlineRequest, "type_health"))
            f.place()
            f.manager.unloadChunk(f.worldId, 0, 0).join()
            assertNull(expansion.onRequest(onlineRequest, "type_health"))

            val lookups = f.installer.targetLookups
            f.mainThread = false
            assertNull(expansion.onRequest(onlineRequest, "type_health"))
            assertNull(expansion.onRequest(null, "reinforced_lvl"))
            assertEquals(lookups, f.installer.targetLookups)
            f.mainThread = true
        }
    }

    private fun PaperTestFixture.expansion() =
        CitadelPlaceholderExpansion(plugin, assertNotNull(messages.placeholders), citadels)

    private fun requester(online: Player?): OfflinePlayer = paperProxy("offline player handle") { method, _ ->
        when (method.name) {
            "getPlayer" -> online
            "isOnline" -> online != null
            else -> unsupported(method)
        }
    }
}
