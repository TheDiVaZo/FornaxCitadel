package ru.fornax.fornaxcitadel.paper

import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import ru.fornax.fornaxcitadel.core.citadel.CitadelKind
import ru.fornax.fornaxcitadel.core.citadel.CitadelOwner
import ru.fornax.fornaxcitadel.core.facade.CitadelHandle
import ru.fornax.fornaxcitadel.core.systems.action.Action
import ru.fornax.fornaxcitadel.core.systems.action.ActionHandler
import ru.fornax.fornaxcitadel.core.systems.action.ActionResult
import ru.fornax.fornaxcitadel.core.systems.action.ActionValidator
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.acid.AcidAction
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.health.Maturing
import ru.fornax.fornaxcitadel.modules.health.MaturationDefinition
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.paper.material.MaterialAdapter
import ru.fornax.fornaxcitadel.paper.material.MaterialRegistry
import ru.fornax.fornaxcitadel.paper.modules.acid.*
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes
import ru.fornax.fornaxcitadel.paper.modules.placement.CitadelTypesSettings
import java.time.Duration
import kotlin.test.*

class AcidServiceTest {
    @Test
    fun `unowned acid permits activation while source veto permission and another owner preserve it`() {
        for (reason in listOf("success", "veto", "permission", "claimed")) fixture().use { f ->
            checkNotNull(f.manager.findCitadel(f.worldId, 1, 64, 2)).removeComponent(CitadelOwner::class.java)
            val target = reinforce(f, f.block().getRelative(BlockFace.UP))
            val owner = target.getComponent(CitadelOwner::class.java)?.playerId
            when (reason) {
                "veto" -> f.vetoActivation()
                "permission" -> f.installer.permissions.remove("fornaxcitadel.acid")
                "claimed" -> checkNotNull(f.manager.findCitadel(f.worldId, 1, 64, 2)).putComponent(CitadelOwner::class.java, CitadelOwner(f.stranger.id))
            }
            if (reason == "success") {
                assertEquals(ActionResult.SUCCESS, activate(f))
                consumed(f)
                assertFalse(target.isCurrent)
            } else {
                assertEquals(ActionResult.DENIED, activate(f))
                unchanged(f)
                assertTrue(target.isCurrent)
                assertEquals(owner, target.getComponent(CitadelOwner::class.java)?.playerId)
                assertEquals(if (reason == "claimed") f.stranger.id else null,
                    f.citadels.findProtecting(f.position)?.getComponent(CitadelOwner::class.java)?.playerId)
            }
        }
    }

    @Test
    fun `natural destruction runs once per source and target without Bukkit break events`() =
        fixture(Material.DIAMOND_BLOCK).use { f ->
            val source = assertNotNull(f.citadels.findProtecting(f.position))
            val blocks = listOf(f.block().getRelative(BlockFace.UP), f.block().getRelative(BlockFace.DOWN))
            val targets = blocks.map { reinforce(f, it) }
            f.beforeNaturalBreak = { block ->
                assertFalse(source.isCurrent)
                if (block === f.block()) assertTrue(targets.all { it.isCurrent })
                else assertFalse(targets[blocks.indexOf(block)].isCurrent)
            }
            assertEquals(ActionResult.SUCCESS, activate(f))
            assertEquals((listOf(f.block()) + blocks).map { it to true }, f.naturalBreaks)
            assertTrue(f.calledEvents.isEmpty())
            assertTrue(f.playerBreaks.isEmpty())
        }

    @Test
    fun `ordinary acid destroys an invulnerable target`() = fixture().use { f ->
        f.installer.permissions.add("fornaxcitadel.admin")
        val block = f.block().getRelative(BlockFace.UP)
        val target = reinforce(f, block, PaperCitadelTypes.INVULNERABLE)
        f.installer.permissions.remove("fornaxcitadel.admin")
        assertEquals(ActionResult.SUCCESS, activate(f))
        assertFalse(target.isCurrent)
        assertTrue(block.isEmpty)
        consumed(f)
    }

    @Test
    fun `natural provider failure stops remaining targets without rolling back completed destruction`() =
        fixture(Material.NETHERITE_BLOCK).use { f ->
            val first = reinforce(f, f.block().getRelative(BlockFace.UP))
            val block = f.block().getRelative(BlockFace.DOWN)
            val target = reinforce(f, block)
            val last = reinforce(f, f.block().getRelative(BlockFace.NORTH))
            val adapter = object : MaterialAdapter by TestMaterialAdapter(Key("broken", "stone"), Material.PAPER, block) {
                override fun breakNaturallyBlock(block: Block, triggerEffect: Boolean): Boolean = error("Provider failed")
            }
            f.materials.register("broken", TestMaterialRegistry(adapter))
            val notified = mutableListOf<Action>()
            f.observeActions { notified.add(it) }
            assertEquals(ActionResult.DENIED, activate(f))
            assertFalse(first.isCurrent)
            assertFalse(target.isCurrent)
            assertFalse(block.isEmpty)
            assertTrue(last.isCurrent)
            consumed(f)
            assertEquals(listOf(f.block(), f.block().getRelative(BlockFace.UP)), f.naturalBreaks.map { it.first })
            assertEquals(listOf(Material.NETHERITE_BLOCK, Material.COBBLESTONE), f.droppedItems.map { it.second.type })
            assertTrue(notified.isEmpty())
        }

    @Test
    fun `provider chunk failure during execution is an error and stops remaining targets`() = fixture(Material.DIAMOND_BLOCK).use { f ->
        val block = f.block().getRelative(BlockFace.UP)
        val first = reinforce(f, block)
        val second = reinforce(f, f.block().getRelative(BlockFace.DOWN))
        val adapter = object : MaterialAdapter by TestMaterialAdapter(Key("broken", "stone"), Material.PAPER, block) {
            override fun breakNaturallyBlock(block: Block, triggerEffect: Boolean): Boolean {
                throw ru.fornax.fornaxcitadel.core.resolver.CitadelResolutionUnavailableException(block.testPosition())
            }
        }
        f.materials.register("broken", TestMaterialRegistry(adapter))

        assertEquals(ActionResult.DENIED, activate(f))
        consumed(f)
        assertFalse(first.isCurrent) // Unexpected execution failures do not roll back completed removals.
        assertFalse(block.isEmpty)
        assertTrue(second.isCurrent)
        assertEquals(listOf(f.block() to true), f.naturalBreaks)
        assertEquals(listOf(Material.DIAMOND_BLOCK), f.droppedItems.map { it.second.type })
    }

    @Test
    fun `missing or refusing physical providers remove reinforcements and continue activation`() {
        for (missing in listOf(false, true)) for (retainSource in listOf(false, true)) {
            fixture(Material.DIAMOND_BLOCK, settings = null).use { f ->
                val source = assertNotNull(f.citadels.findProtecting(f.position))
                val firstBlock = f.block().getRelative(BlockFace.UP)
                val secondBlock = f.block().getRelative(BlockFace.DOWN)
                val first = reinforce(f, firstBlock)
                val second = reinforce(f, secondBlock)
                val retained = if (retainSource) f.block() else firstBlock
                val retainedType = retained.type
                var attempts = 0
                val refusing = object : MaterialAdapter by assertNotNull(f.dismantleMaterials.getTypeOrNull(retained)) {
                    override fun breakNaturallyBlock(block: Block, triggerEffect: Boolean): Boolean {
                        assertSame(retained, block)
                        attempts++
                        return false
                    }
                    override fun createItemStack(amount: Int): org.bukkit.inventory.ItemStack =
                        error("A retained block must not create an item")
                }
                val materials = object : MaterialRegistry by f.dismantleMaterials {
                    override fun getTypeOrNull(block: Block): MaterialAdapter? =
                        if (block === retained) refusing.takeUnless { missing }
                        else f.dismantleMaterials.getTypeOrNull(block)
                }
                withMaterials(f, materials) { acid ->
                    assertEquals(ActionResult.SUCCESS, acid.activate(f.installer.player, f.block()))

                    assertFalse(source.isCurrent || first.isCurrent || second.isCurrent)
                    assertEquals(retainedType, retained.type)
                    assertEquals(retainSource, firstBlock.isEmpty)
                    assertTrue(secondBlock.isEmpty)
                    assertEquals(!retainSource, f.block().isEmpty)
                    assertEquals(if (missing) 0 else 1, attempts)
                    assertEquals(2, f.vanillaBlockChanges)
                    assertEquals((listOf(f.block(), firstBlock, secondBlock) - retained).map { it to true }, f.naturalBreaks)
                    val items = f.droppedItems.map { it.second.type }
                    assertFalse(Material.IRON_INGOT in items)
                    assertEquals(if (retainSource) 2 else 1, items.count { it == Material.COBBLESTONE })
                    assertEquals(if (retainSource) 0 else 1, items.count { it == Material.DIAMOND_BLOCK })
                    val drops = f.droppedItems.size
                    assertEquals(ActionResult.DENIED, acid.activate(f.installer.player, f.block()))
                    assertEquals(drops, f.droppedItems.size)
                    assertEquals(2, f.vanillaBlockChanges)
                }
            }
        }
    }

    @Test
    fun `higher tier reinforcement is removed even when its physical provider is missing`() = fixture(settings = null).use { f ->
        val targetBlock = f.block().getRelative(BlockFace.UP)
        val target = reinforce(f, targetBlock, Key("fornaxcitadel", "reinforced_heavy"))
        val materials = object : MaterialRegistry by f.dismantleMaterials {
            override fun getTypeOrNull(block: Block): MaterialAdapter? =
                if (block === targetBlock) null else f.dismantleMaterials.getTypeOrNull(block)
        }
        withMaterials(f, materials) { acid ->
            assertEquals(ActionResult.SUCCESS, acid.activate(f.installer.player, f.block()))
        }
        consumed(f)
        assertFalse(target.isCurrent)
        assertEquals(Material.STONE, targetBlock.type)
        assertEquals(listOf(f.block() to true), f.naturalBreaks)
        assertEquals(listOf(Material.GOLD_BLOCK), f.droppedItems.map { it.second.type })
    }

    @Test
    fun `acid never requests block item factories or reinforcement refunds`() = fixture(settings = null).use { f ->
        val target = f.block().getRelative(BlockFace.UP)
        reinforce(f, target)
        val materials = object : MaterialRegistry by f.dismantleMaterials {
            override fun getType(key: Key): MaterialAdapter? = error("Acid must not resolve reinforcement item adapters")
            override fun getTypeOrNull(block: Block): MaterialAdapter? = f.dismantleMaterials.getTypeOrNull(block)?.let {
                object : MaterialAdapter by it {
                    override fun createItemStack(amount: Int): org.bukkit.inventory.ItemStack = error("Native breaking owns drops")
                }
            }
        }
        withMaterials(f, materials) { acid ->
            assertEquals(ActionResult.SUCCESS, acid.activate(f.installer.player, f.block()))
        }
        consumed(f)
        assertTrue(target.isEmpty)
        assertEquals(listOf(f.block() to true, target to true), f.naturalBreaks)
        assertEquals(listOf(Material.GOLD_BLOCK, Material.COBBLESTONE), f.droppedItems.map { it.second.type })
    }

    @Test
    fun `gold accepts each of the six directions independently`() {
        for (face in faces) fixture().use { f ->
            val target = f.block().getRelative(face)
            val reinforcement = reinforce(f, target)
            assertEquals(ActionResult.SUCCESS, activate(f), face.name)
            assertFalse(reinforcement.isCurrent)
            assertTrue(target.isEmpty)
            assertTrue(f.block().isEmpty)
            assertEquals(2, f.vanillaBlockChanges)
        }
    }

    @Test
    fun `every pair of directions is available to diamond`() {
        for (first in faces.indices) for (second in first + 1 until faces.size) fixture(Material.DIAMOND_BLOCK).use { f ->
            val firstTarget = reinforce(f, f.block().getRelative(faces[first]))
            val secondTarget = reinforce(f, f.block().getRelative(faces[second]))
            assertEquals(ActionResult.SUCCESS, activate(f))
            assertFalse(firstTarget.isCurrent)
            assertFalse(secondTarget.isCurrent)
        }
    }

    @Test
    fun `limits and deterministic ordering leave remaining blocks and diagonals unchanged`() {
        for ((material, limit) in listOf(Material.GOLD_BLOCK to 1, Material.DIAMOND_BLOCK to 2, Material.NETHERITE_BLOCK to 6)) {
            repeat(2) {
                fixture(material).use { f ->
                    val neighbors = faces.map { f.block().getRelative(it) }
                    val handles = neighbors.map { reinforce(f, it) }
                    val diagonal = reinforce(f, f.block(2, 65, 2))
                    val info = assertIs<AcidResult.Information>(f.acidService!!.inspect(f.installer.player, f.block()))
                    assertEquals(6, info.availableTargets)
                    assertEquals(limit, info.selectedTargets)
                    assertTrue(f.calledEvents.isEmpty())
                    assertEquals(0, f.vanillaBlockChanges)
                    assertEquals(ActionResult.SUCCESS, activate(f))
                    assertEquals(List(6) { it >= limit }, handles.map { it.isCurrent })
                    assertTrue(diagonal.isCurrent)
                    assertEquals((listOf(f.block()) + neighbors.take(limit)).map { it to true }, f.naturalBreaks)
                }
            }
        }
    }

    @Test
    fun `higher tier and invulnerable targets take the first two slots while air is skipped`() = fixture(Material.DIAMOND_BLOCK).use { f ->
        val high = reinforce(f, f.block().getRelative(BlockFace.UP), Key("fornaxcitadel", "reinforced_heavy"))
        f.installer.permissions.add("fornaxcitadel.admin")
        val protected = reinforce(f, f.block().getRelative(BlockFace.NORTH), PaperCitadelTypes.INVULNERABLE)
        val air = f.block().getRelative(BlockFace.SOUTH)
        val stale = reinforce(f, air)
        f.material(Material.AIR, air.testPosition())
        val last = reinforce(f, f.block().getRelative(BlockFace.WEST))
        val info = assertIs<AcidResult.Information>(f.acidService!!.inspect(f.installer.player, f.block()))
        assertEquals(3, info.availableTargets)
        assertEquals(2, info.selectedTargets)
        assertEquals(ActionResult.SUCCESS, activate(f))
        assertFalse(high.isCurrent)
        assertFalse(protected.isCurrent)
        assertTrue(stale.isCurrent)
        assertTrue(last.isCurrent)
        assertEquals(listOf(f.position, high.position, protected.position), f.naturalBreaks.map { it.first.testPosition() })
    }

    @Test
    fun `activation veto preserves acid with or without a higher tier neighbor`() {
        for (high in listOf(false, true)) for (vetoed in listOf(false, true)) fixture().use { f ->
            val target = if (high) reinforce(f, f.block().getRelative(BlockFace.UP), Key("fornaxcitadel", "reinforced_heavy")) else null
            if (vetoed) f.vetoActivation()
            if (vetoed) {
                assertEquals(ActionResult.DENIED, activate(f))
                unchanged(f)
                assertTrue(f.droppedItems.isEmpty())
            } else {
                assertEquals(ActionResult.SUCCESS, activate(f))
                consumed(f)
                val expectedDrops = if (high) listOf(Material.GOLD_BLOCK, Material.COBBLESTONE) else listOf(Material.GOLD_BLOCK)
                assertEquals(expectedDrops, f.droppedItems.map { it.second.type })
            }
            assertTrue(f.calledEvents.isEmpty())
            if (target != null) assertEquals(vetoed, target.isCurrent)
        }
    }

    @Test
    fun `material and reinforcement are both required and disabled types preserve data`() {
        fixture().use { f ->
            f.material(Material.STONE)
            assertEquals(ActionResult.DENIED, activate(f))
            f.material(Material.GOLD_BLOCK)
            val own = assertNotNull(f.citadels.findProtecting(f.position))
            f.coreGameplay.remove.remove(own)
            assertEquals(ActionResult.DENIED, activate(f))
            assertEquals(Material.GOLD_BLOCK, f.block().type)
        }
        fixture(settings = AcidSettings(types = listOf(AcidType("off", Material.GOLD_BLOCK, 1, 2.0, false)))).use { f ->
            assertEquals(ActionResult.DENIED, activate(f))
            unchanged(f)
        }
    }

    @Test
    fun `only reinforcement owner can activate including administrators`() = fixture().use { f ->
        val target = reinforce(f, f.block().getRelative(BlockFace.UP))
        f.stranger.permissions.add("fornaxcitadel.admin")
        assertEquals(ActionResult.DENIED, f.acidService!!.activate(f.stranger.player, f.block()))
        unchanged(f)
        val acid = assertNotNull(f.citadels.findProtecting(f.position))
        acid.editComponent(CitadelOwner::class.java) { it.playerId = f.stranger.id }
        assertEquals(ActionResult.DENIED, activate(f))
        assertEquals(ActionResult.SUCCESS, f.acidService.activate(f.stranger.player, f.block()))
        consumed(f)
        assertFalse(target.isCurrent)
    }

    @Test
    fun `own and foreign targets are equally eligible`() {
        for (owner in listOf(false, true)) fixture().use { f ->
            val target = reinforce(f, f.block().getRelative(BlockFace.UP), player = if (owner) f.installer else f.stranger)
            assertEquals(ActionResult.SUCCESS, activate(f))
            assertFalse(target.isCurrent)
        }
    }

    @Test
    fun `maturation uses live profile and persisted start time`() =
        fixture(sourceType = PaperCitadelTypes.MATURING).use { f ->
            val acid = assertNotNull(f.citadels.findProtecting(f.position))
            val maturity = assertNotNull(acid.getComponent(Maturing::class.java))
            val target = f.block().getRelative(BlockFace.UP)
            reinforce(f, target)
            acid.editComponent(Maturing::class.java) { it.startedAtMillis = System.currentTimeMillis() - 900_000 }
            assertEquals(Duration.ofMinutes(10), f.coreGameplay.maturation.findDefinition(PaperCitadelTypes.MATURING)?.duration)
            assertFalse(f.coreGameplay.maturation.isMature(acid))
            assertEquals(ActionResult.DENIED, activate(f))
            unchanged(f)
            val incoming = f.coreGameplay.maturation.progress(acid)
            assertTrue(incoming in 0.74..0.76)
            f.manager.unloadChunk(f.worldId, 0, 0).join()
            f.manager.loadChunk(f.worldId, 0, 0).join()
            val restored = assertNotNull(f.citadels.findProtecting(f.position))
            assertEquals(maturity.startedAtMillis, restored.getComponent(Maturing::class.java)?.startedAtMillis)
            assertEquals(ActionResult.DENIED, activate(f))
            restored.editComponent(Maturing::class.java) { it.startedAtMillis = 0 }
            assertEquals(ActionResult.SUCCESS, activate(f))
            consumed(f)
            assertNull(f.citadels.findProtecting(target.testPosition()))
        }

    @Test
    fun `selected target becoming invulnerable is still destroyed in order`() =
        fixture(Material.DIAMOND_BLOCK).use { f ->
            val first = reinforce(f, f.block().getRelative(BlockFace.UP))
            val second = reinforce(f, f.block().getRelative(BlockFace.DOWN))
            val extra = reinforce(f, f.block().getRelative(BlockFace.NORTH))
            f.afterNaturalBreak = { block ->
                if (block === f.block()) {
                    first.editComponent(CitadelKind::class.java) { it.definitionKey = PaperCitadelTypes.INVULNERABLE }
                }
            }
            assertEquals(ActionResult.SUCCESS, activate(f))
            consumed(f)
            assertFalse(first.isCurrent)
            assertFalse(second.isCurrent)
            assertTrue(extra.isCurrent)
            assertEquals(listOf(f.position, first.position, second.position), f.naturalBreaks.map { it.first.testPosition() })
        }

    @Test
    fun `inspection and activation do not dispatch damage actions`() = fixture().use { f ->
        val target = reinforce(f, f.block().getRelative(BlockFace.UP))
        val validated = mutableListOf<DamageAction>()
        f.actions.registerValidator(object : ActionValidator<DamageAction> {
            override val actionClass = DamageAction::class.java
            override fun validate(action: DamageAction): ActionValidator.Result {
                validated.add(action)
                return ActionValidator.Result.Neutral
            }
        })

        val info = assertIs<AcidResult.Information>(f.acidService!!.inspect(f.installer.player, f.block()))
        assertEquals(1, info.selectedTargets)
        assertEquals(ActionResult.SUCCESS, activate(f))
        assertFalse(target.isCurrent)
        assertTrue(validated.isEmpty())
    }

    @Test
    fun `reinforcement replaced after selection is not destroyed and other selected targets continue`() = fixture(Material.DIAMOND_BLOCK).use { f ->
        val firstBlock = f.block().getRelative(BlockFace.UP)
        val first = reinforce(f, firstBlock)
        val second = reinforce(f, f.block().getRelative(BlockFace.DOWN))
        var replacement: CitadelHandle? = null
        f.afterNaturalBreak = { if (it === f.block()) {
            assertEquals(ActionResult.SUCCESS, f.coreGameplay.remove.remove(first))
            replacement = f.placeExact(firstBlock)
        } }

        assertEquals(ActionResult.SUCCESS, activate(f))
        consumed(f)
        assertTrue(assertNotNull(replacement).isCurrent)
        assertFalse(firstBlock.isEmpty)
        assertFalse(second.isCurrent)
        assertEquals(listOf(f.position, second.position), f.naturalBreaks.map { it.first.testPosition() })
    }

    @Test
    fun `invulnerable source and target both break naturally`() = fixture().use { f ->
        val source = assertNotNull(f.citadels.findProtecting(f.position))
        source.editComponent(CitadelKind::class.java) { it.definitionKey = PaperCitadelTypes.INVULNERABLE }
        val block = f.block().getRelative(BlockFace.UP)
        f.installer.permissions.add("fornaxcitadel.admin")
        val target = reinforce(f, block, PaperCitadelTypes.INVULNERABLE)
        assertEquals(ActionResult.SUCCESS, activate(f))
        consumed(f)
        assertFalse(target.isCurrent)
        assertEquals(listOf(f.block() to true, block to true), f.naturalBreaks)
        assertEquals(listOf(Material.GOLD_BLOCK, Material.COBBLESTONE), f.droppedItems.map { it.second.type })
    }

    @Test
    fun `repeat and nested activations cannot reuse the source`() = fixture().use { f ->
        val target = f.block().getRelative(BlockFace.UP)
        reinforce(f, target)
        f.beforeNaturalBreak = { assertEquals(ActionResult.DENIED, activate(f)) }
        assertEquals(ActionResult.SUCCESS, activate(f))
        val drops = f.droppedItems.size
        assertEquals(ActionResult.DENIED, activate(f))
        assertEquals(drops, f.droppedItems.size)
        assertEquals(2, f.vanillaBlockChanges)
    }

    @Test
    fun `destroying another acid never activates it`() = fixture().use { f ->
        val other = f.block().getRelative(BlockFace.UP)
        f.material(Material.NETHERITE_BLOCK, other.testPosition())
        reinforce(f, other)
        val distant = reinforce(f, f.block(1, 66, 2))
        assertEquals(ActionResult.SUCCESS, activate(f))
        assertTrue(distant.isCurrent)
        assertEquals(listOf(f.block() to true, other to true), f.naturalBreaks)
        assertTrue(f.calledEvents.isEmpty())
    }

    @Test
    fun `natural drops belong to the provider and never include reinforcement refunds`() {
        for (mode in listOf(GameMode.SURVIVAL, GameMode.CREATIVE)) fixture().use { f ->
            val target = f.block().getRelative(BlockFace.UP)
            reinforce(f, target)
            f.installer.gameMode = mode
            assertEquals(ActionResult.SUCCESS, activate(f))
            assertEquals(listOf(Material.GOLD_BLOCK, Material.COBBLESTONE), f.droppedItems.map { it.second.type })
            assertTrue(f.playerBreaks.isEmpty())
            assertEquals(listOf(f.block() to true, target to true), f.naturalBreaks)
        }
    }

    @Test
    fun `missing neighbor data aborts even when the first target already fills the limit`() = fixture().use { f ->
        val acidBlock = f.block(15, 64, 2)
        f.material(Material.GOLD_BLOCK, acidBlock.testPosition())
        reinforce(f, acidBlock)
        val target = reinforce(f, acidBlock.getRelative(BlockFace.UP))
        assertEquals(ActionResult.DENIED, f.acidService!!.activate(f.installer.player, acidBlock))
        assertTrue(target.isCurrent)
        assertEquals(0, f.vanillaBlockChanges)
        assertTrue(f.calledEvents.isEmpty())
        f.loadedWorldChunks.add(1 to 0) // World loaded but reinforcement storage absent is equally unknown.
        assertEquals(ActionResult.DENIED, f.acidService.activate(f.installer.player, acidBlock))
    }

    @Test
    fun `raising a selected target's tier while consuming the source leaves it selected`() = fixture().use { f ->
        val block = f.block().getRelative(BlockFace.UP)
        val target = reinforce(f, block)
        f.afterNaturalBreak = { if (it === f.block()) {
            target.editComponent(CitadelKind::class.java) { kind -> kind.definitionKey = Key("fornaxcitadel", "reinforced_heavy") }
        } }
        assertEquals(ActionResult.SUCCESS, activate(f))
        assertFalse(target.isCurrent)
        consumed(f)
        assertEquals(listOf(f.block() to true, block to true), f.naturalBreaks)
        assertEquals(listOf(Material.GOLD_BLOCK, Material.COBBLESTONE), f.droppedItems.map { it.second.type })
    }

    @Test
    fun `main thread requirement and unknown owner fail closed`() = fixture().use { f ->
        reinforce(f, f.block().getRelative(BlockFace.UP))
        f.mainThread = false
        assertEquals(ActionResult.DENIED, activate(f))
        f.mainThread = true
        val acid = assertNotNull(f.citadels.findProtecting(f.position))
        acid.editComponent(CitadelOwner::class.java) { it.playerId = java.util.UUID(0, 0) }
        assertEquals(ActionResult.DENIED, activate(f))
        unchanged(f)
    }

    @Test
    fun `only the activation is reported and its handler sees the final block and reinforcement state`() = fixture(Material.DIAMOND_BLOCK).use { f ->
        val blocks = listOf(f.block(), f.block().getRelative(BlockFace.UP), f.block().getRelative(BlockFace.DOWN))
        val source = assertNotNull(f.citadels.findProtecting(f.position))
        val handles = listOf(source) + blocks.drop(1).map { reinforce(f, it) }
        val notified = mutableListOf<Action>()
        var removedAtNotification = false
        f.observeActions { action ->
            notified.add(action)
            removedAtNotification = handles.none { it.isCurrent } && blocks.all { it.isEmpty }
        }
        assertEquals(ActionResult.SUCCESS, activate(f))
        assertIs<AcidAction>(notified.single())
        assertTrue(removedAtNotification)
    }

    @Test
    fun `custom natural provider owns its loot and receives one effect-enabled call`() = fixture().use { f ->
        val block = f.block().getRelative(BlockFace.UP)
        reinforce(f, block)
        var breaks = 0
        val adapter = object : MaterialAdapter by TestMaterialAdapter(Key("custom", "stone"), Material.PAPER, block) {
            override fun createItemStack(amount: Int): org.bukkit.inventory.ItemStack = error("Acid must not create custom block items")
            override fun breakNaturallyBlock(block: Block, triggerEffect: Boolean): Boolean {
                breaks++
                assertTrue(triggerEffect)
                assertSame(f.block().getRelative(BlockFace.UP), block)
                block.setType(Material.AIR, false)
                block.world.dropItemNaturally(block.location, TestItemStack(Material.PAPER, 2))
                return true
            }
        }
        f.materials.register("custom", TestMaterialRegistry(adapter))
        assertIs<AcidResult.Information>(f.acidService!!.inspect(f.installer.player, f.block()))
        assertEquals(0, breaks)
        assertEquals(ActionResult.SUCCESS, activate(f))
        assertEquals(1, breaks)
        assertEquals(2, f.droppedItems.single { it.second.type == Material.PAPER }.second.amount)
        assertEquals(2, f.droppedItems.size)
        assertEquals(listOf(f.block() to true), f.naturalBreaks)
    }

    @Test
    fun `new definitions apply to persisted reinforcements without rewriting maturation`() =
        fixture(settings = null, sourceType = PaperCitadelTypes.MATURING).use { f ->
            val original = assertNotNull(f.citadels.findProtecting(f.position))
            val startedAt = System.currentTimeMillis() - 900_000
            original.editComponent(Maturing::class.java) { it.startedAtMillis = startedAt }
            val targets = listOf(f.block().getRelative(BlockFace.UP), f.block().getRelative(BlockFace.DOWN))
            targets.forEach { reinforce(f, it) }
            f.manager.unloadChunk(f.worldId, 0, 0).join()
            f.manager.loadChunk(f.worldId, 0, 0).join()
            val settings = AcidSettings(types = listOf(AcidType("changed", Material.GOLD_BLOCK, 2, 1.0)))
            val service = AcidService(
                f.plugin, f.actionFacade, f.citadels, f.coreGameplay.maturationFacade,
                f.citadelTypes, f.dismantleMaterials, f.materialPlacement, AcidRegistry(settings)
            )
            service.enable()
            try {
                val info = assertIs<AcidResult.Information>(service.inspect(f.installer.player, f.block()))
                assertTrue(info.mature)
                assertEquals(2, info.selectedTargets)
                assertEquals("changed", info.type.id)
                assertEquals(startedAt, info.reinforcement.getComponent(Maturing::class.java)?.startedAtMillis)
                assertEquals(ActionResult.SUCCESS, service.activate(f.installer.player, f.block()))
                targets.forEach { assertNull(f.citadels.findProtecting(it.testPosition())) }
            } finally { service.disable() }
        }

    @Test
    fun `live base duration changes maturity of saved acid without rewriting placement time`() =
        fixture(sourceType = PaperCitadelTypes.MATURING).use { f ->
            val source = assertNotNull(f.citadels.findProtecting(f.position))
            val startedAt = System.currentTimeMillis() - 900_000
            source.editComponent(Maturing::class.java) { it.startedAtMillis = startedAt }
            val maturation = f.coreGameplay.maturation
            assertEquals(0.75, maturation.progress(source), 0.01)
            f.manager.unloadChunk(f.worldId, 0, 0).join()
            assertTrue(maturation.unregisterDefinition(PaperCitadelTypes.MATURING))
            maturation.registerDefinition(PaperCitadelTypes.MATURING,
                MaturationDefinition(Duration.ofMinutes(20), 8.0))
            f.manager.loadChunk(f.worldId, 0, 0).join()

            val restored = assertNotNull(f.citadels.findProtecting(f.position))
            assertEquals(0.375, maturation.progress(restored), 0.01)
            assertEquals(ActionResult.DENIED, activate(f))
            assertTrue(maturation.unregisterDefinition(PaperCitadelTypes.MATURING))
            maturation.registerDefinition(PaperCitadelTypes.MATURING,
                MaturationDefinition(Duration.ofMinutes(5), 2.0))
            assertTrue(assertIs<AcidResult.Information>(f.acidService!!.inspect(f.installer.player, f.block())).mature)
            assertEquals(startedAt, restored.getComponent(Maturing::class.java)?.startedAtMillis)
            unchanged(f)
        }

    @Test
    fun `instant reinforcement keeps placement time when its profile gains a duration`() = fixture().use { f ->
        val source = assertNotNull(f.citadels.findProtecting(f.position))
        val startedAt = assertNotNull(source.getComponent(Maturing::class.java)).startedAtMillis
        assertTrue(startedAt > 0)
        assertTrue(f.coreGameplay.maturation.isMature(source))
        f.manager.unloadChunk(f.worldId, 0, 0).join()
        assertTrue(f.coreGameplay.maturation.unregisterDefinition(PaperCitadelTypes.REINFORCED))
        f.coreGameplay.maturation.registerDefinition(PaperCitadelTypes.REINFORCED,
            MaturationDefinition(Duration.ofDays(1), 4.0))
        f.manager.loadChunk(f.worldId, 0, 0).join()
        val restored = assertNotNull(f.citadels.findProtecting(f.position))
        assertEquals(startedAt, restored.getComponent(Maturing::class.java)?.startedAtMillis)
        assertFalse(f.coreGameplay.maturation.isMature(restored))
        assertEquals(ActionResult.DENIED, activate(f))
        unchanged(f)
    }

    private fun fixture(material: Material = Material.GOLD_BLOCK, settings: AcidSettings? = AcidSettings(),
                        sourceType: Key = PaperCitadelTypes.REINFORCED) = PaperTestFixture(
        permissions = true, acidSettings = settings, citadelSettings = CitadelTypesSettings()
    ).apply {
        material(material)
        place(sourceType)
    }

    private fun reinforce(f: PaperTestFixture, block: Block, type: Key = PaperCitadelTypes.REINFORCED,
                          player: TestPlayer = f.installer): CitadelHandle {
        assertEquals(ActionResult.SUCCESS, f.actions.execute(PlaceAction(f.context(player), block.testPosition(), type)))
        return assertNotNull(f.citadels.findProtecting(block.testPosition()))
    }

    private fun PaperTestFixture.vetoActivation() {
        actions.registerValidator(object : ActionValidator<AcidAction> {
            override val actionClass = AcidAction::class.java
            override fun validate(action: AcidAction) = ActionValidator.Result.Rejected
        })
    }

    private fun PaperTestFixture.observeActions(record: (Action) -> Unit) {
        actionFacade.registerHandler(object : ActionHandler<Action> {
            override val actionClass = Action::class.java
            override fun handle(action: Action) = record(action)
        })
    }

    private fun withMaterials(f: PaperTestFixture, materials: MaterialRegistry, body: (AcidService) -> Unit) {
        check(f.acidService == null)
        val service = AcidService(
            f.plugin, f.actionFacade, f.citadels, f.coreGameplay.maturationFacade,
            f.citadelTypes, materials, f.materialPlacement, AcidRegistry(AcidSettings())
        )
        service.enable()
        try { body(service) } finally { service.disable() }
    }

    private fun activate(f: PaperTestFixture) = f.acidService!!.activate(f.installer.player, f.block())
    private fun unchanged(f: PaperTestFixture) {
        assertEquals(0, f.vanillaBlockChanges)
        assertFalse(f.block().isEmpty)
        assertNotNull(f.citadels.findProtecting(f.position))
    }
    private fun consumed(f: PaperTestFixture) {
        assertTrue(f.block().isEmpty)
        assertNull(f.citadels.findProtecting(f.position))
    }
    private val faces = listOf(BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST)
}
