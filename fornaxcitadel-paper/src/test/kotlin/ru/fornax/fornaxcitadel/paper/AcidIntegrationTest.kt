package ru.fornax.fornaxcitadel.paper

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.block.data.type.Chest
import org.bukkit.command.Command
import org.bukkit.command.CommandSender
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import ru.fornax.fornaxcitadel.core.citadel.Position
import ru.fornax.fornaxcitadel.core.facade.ReadableCitadelFacade
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result as Vote
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher.DispatchResult
import ru.fornax.fornaxcitadel.core.systems.dispatcher.NamedSource
import ru.fornax.fornaxcitadel.core.systems.dispatcher.SystemSource
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.acid.AcidAction
import ru.fornax.fornaxcitadel.modules.health.Maturing
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.paper.config.ConfigLang
import ru.fornax.fornaxcitadel.paper.event.CitadelActionExecutedEvent
import ru.fornax.fornaxcitadel.paper.material.MaterialAdapter
import ru.fornax.fornaxcitadel.paper.material.MaterialRegistry
import ru.fornax.fornaxcitadel.paper.modules.acid.*
import ru.fornax.fornaxcitadel.paper.modules.explosion.ExplosionPosition
import ru.fornax.fornaxcitadel.paper.modules.explosion.ExplosionSource
import ru.fornax.fornaxcitadel.paper.modules.placement.BlockListType
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes
import ru.fornax.fornaxcitadel.paper.modules.placement.PlacementSettings
import java.util.UUID
import kotlin.test.*

class AcidIntegrationTest {
    @Test
    fun `system and addon acid actions finish destruction synchronously and notify once`() {
        val addon = NamedSource(Key("addon", "trigger"), UUID(37L, 13L))
        for (context in listOf(SystemSource, addon)) fixture().use { f ->
            acid(f)
            val target = f.block(2, 64, 2)
            reinforce(f, target)
            val completed = f.completedActions()
            val activation = AcidAction(f.position)
            val veto = f.actions.rule(AcidAction::class.java) { _, _ -> Vote.DENY }
            assertFalse(f.actions.runAction(context, activation).isSuccess)
            assertTrue(completed.isEmpty())
            assertTrue(f.naturalBreaks.isEmpty())
            assertNotNull(f.citadels.findProtecting(f.position))
            assertNotNull(f.citadels.findProtecting(target.testPosition()))

            veto.close()
            assertTrue(f.actions.runAction(context, activation).isSuccess)
            assertSame(activation, completed.single())
            assertNull(f.citadels.findProtecting(f.position))
            assertNull(f.citadels.findProtecting(target.testPosition()))
            assertTrue(f.block().isEmpty && target.isEmpty)
        }
    }

    @Test
    fun `explosion source must be in the same world as the acid`() = fixture().use { f ->
        acid(f)
        val completed = f.completedActions()
        fun source(world: UUID) = ExplosionSource.Block(ExplosionPosition(world, 1.0, 64.0, 2.0), 4.0f, Material.TNT)
        val activation = AcidAction(f.position)
        assertFalse(f.actions.runAction(source(UUID(9L, 10L)), activation).isSuccess)
        assertNotNull(f.citadels.findProtecting(f.position))
        assertTrue(f.actions.runAction(source(f.worldId), activation).isSuccess)
        assertSame(activation, completed.single())
        assertNull(f.citadels.findProtecting(f.position))
    }

    @Test
    fun `acid world authorization uses the resolved reinforcement for custom placement rules`() = fixture().use { f ->
        acid(f)
        val anchor = assertNotNull(f.citadels.findProtecting(f.position))
        val clicked = f.position.copy(world = UUID(9L, 10L))
        val citadels = object : ReadableCitadelFacade by f.citadels {
            override fun findProtecting(position: Position) = anchor.takeIf { position == clicked }
        }
        val handler = AcidActionHandler(f.plugin.server, citadels, f.messages)
        val action = AcidAction(clicked)
        val explosion = ExplosionSource.Block(ExplosionPosition(clicked.world, 1.0, 64.0, 2.0), 4.0f, Material.TNT)
        assertEquals(Vote.DENY, handler.handle(explosion, action))
        assertEquals(Vote.GRANT, handler.handle(f.installer.player, action))
    }

    @Test
    fun `player action requires ownership and acid permission and can consume the source without damage permission`() = fixture().use { f ->
        acid(f)
        val completed = f.completedActions()
        assertFalse(f.actions.runAction(f.stranger.player, AcidAction(f.position)).isSuccess)
        val action = AcidAction(f.position)
        f.installer.permissions.remove("fornaxcitadel.acid")
        assertFalse(f.actions.runAction(f.installer.player, action).isSuccess)
        assertTrue(completed.isEmpty())
        assertFalse(f.block().isEmpty)

        f.installer.permissions.add("fornaxcitadel.acid")
        f.installer.permissions.remove("fornaxcitadel.damage")
        assertTrue(f.actions.runAction(f.installer.player, action).isSuccess)
        assertFalse(f.actions.runAction(f.installer.player, action).isSuccess)
        assertSame(action, completed.single())
        assertTrue(f.block().isEmpty)
    }

    @Test
    fun `acid permission is checked once during authorization`() = fixture().use { f ->
        acid(f)
        var permissionChecks = 0
        val player = paperProxy<Player>("acid owner") { method, args ->
            if (method.name == "hasPermission" && args.singleOrNull() == "fornaxcitadel.acid") permissionChecks++
            method.invoke(f.installer.player, *args)
        }

        assertTrue(f.actions.runAction(player, AcidAction(f.position)).isSuccess)
        assertEquals(1, permissionChecks)
    }

    @Test
    fun `direct player activation checks maturity only after authorization and reports each result once`() = fixture().use { f ->
        f.material(Material.GOLD_BLOCK)
        f.place(PaperCitadelTypes.MATURING)
        val source = assertNotNull(f.citadels.findProtecting(f.position))
        val action = AcidAction(f.position)
        val messages = f.messages
        val completed = f.completedActions()
        var maturityChecks = 0
        f.coreGameplay.maturation.registerMultiplier {
            maturityChecks++
            1.0
        }

        fun verify(player: TestPlayer, result: DispatchResult, key: String) {
            val previous = player.chatMessages.size
            assertEquals(result, f.actions.execute(Player::class.java, player.player, action))
            assertEquals(listOf(messages.render(key)), player.chatMessages.drop(previous))
        }

        verify(f.stranger, DispatchResult.Failed.DENY, "commands.acid.not-owner")
        assertEquals(0, maturityChecks)
        verify(f.installer, DispatchResult.Failed.EXECUTOR_FAILED, "commands.acid.immature")
        assertEquals(1, maturityChecks)
        assertTrue(completed.isEmpty())
        source.editComponent(Maturing::class.java) { it.startedAtMillis = 0L }
        verify(f.installer, DispatchResult.Ok, "commands.acid.activated")
        assertEquals(2, maturityChecks)
        assertSame(action, completed.single())
    }

    @Test
    fun `acid command denies unauthorized and immature activations and succeeds with no targets`() = fixture().use { f ->
        f.material(Material.GOLD_BLOCK)
        f.place(PaperCitadelTypes.MATURING)
        val source = assertNotNull(f.citadels.findProtecting(f.position))
        val completed = f.completedActions()
        val command = f.command(acid = f.acidService)
        val messages = f.messages
        fun activate(player: TestPlayer): Any? {
            player.target = f.block()
            val previous = player.chatMessages.size
            command.onCommand(player.player, TestCommand, "citadel", arrayOf("acid"))
            return player.chatMessages.drop(previous).single()
        }

        f.stranger.permissions.remove("fornaxcitadel.damage")
        f.installer.permissions.remove("fornaxcitadel.damage")
        assertEquals<Any?>(messages.render("commands.acid.not-owner"), activate(f.stranger))
        assertEquals<Any?>(messages.render("commands.acid.immature"), activate(f.installer))
        assertTrue(source.isCurrent)
        assertTrue(completed.isEmpty())
        source.editComponent(Maturing::class.java) { it.startedAtMillis = 0L }
        assertEquals<Any?>(messages.render("commands.acid.activated"), activate(f.installer))
        assertFalse(source.isCurrent)
        assertEquals(listOf(f.block() to true), f.naturalBreaks)
        assertIs<AcidAction>(completed.single())
    }

    @Test
    fun `unbreakable and non-item materials retain physical blocks but lose acid and target reinforcements`() {
        for (material in listOf(Material.BEDROCK, Material.END_PORTAL)) for (retainSource in listOf(false, true)) {
            val settings = if (retainSource) AcidSettings(
                types = listOf(AcidType("retained", material, 1, 1.0))
            ) else AcidSettings()
            fixture(settings).use { f ->
                if (retainSource) {
                    reinforce(f, f.block())
                    f.material(material)
                } else acid(f)
                val source = assertNotNull(f.citadels.findProtecting(f.position))
                val target = f.block(2, 64, 2)
                reinforce(f, target)
                val reinforcement = assertNotNull(f.citadels.findProtecting(target.testPosition()))
                if (!retainSource) f.material(material, target.testPosition())

                assertTrue(activate(f).isSuccess)

                assertFalse(source.isCurrent || reinforcement.isCurrent)
                assertEquals(material, (if (retainSource) f.block() else target).type)
                assertTrue((if (retainSource) target else f.block()).isEmpty)
                assertEquals(1, f.vanillaBlockChanges)
                assertTrue(f.calledEvents.all { it is CitadelActionExecutedEvent })
                val items = f.droppedItems.map { it.second.type }
                assertFalse(Material.IRON_INGOT in items)
                assertEquals(1, items.count { it == if (retainSource) Material.COBBLESTONE else Material.GOLD_BLOCK })
                assertFalse(material in items)
                assertEquals(1, items.size)
            }
        }
    }

    @Test
    fun `non-container inventory holders keep their contents`() = fixture().use { f ->
        acid(f)
        val target = f.block(2, 64, 2)
        f.material(Material.CHISELED_BOOKSHELF, target.testPosition())
        reinforce(f, target)
        f.inventories[Triple(target.x, target.y, target.z)] = arrayOf(TestItemStack(Material.BOOK, 1))
        assertTrue(activate(f).isSuccess)
        assertNull(f.citadels.findProtecting(target.testPosition()))
        assertEquals(listOf(Material.GOLD_BLOCK, Material.BOOK, Material.CHISELED_BOOKSHELF), f.droppedItems.map { it.second.type })
    }

    @Test
    fun `acid consumes a door or bed only when neither reinforcement exceeds its level`() {
        val iron = PaperCitadelTypes.REINFORCED
        val stronger = PaperCitadelTypes.MATURING
        val partTypes = listOf(iron to iron, iron to stronger, stronger to iron)
        for (door in listOf(false, true)) for ((firstType, secondType) in partTypes) fixture().use { f ->
            acid(f)
            val (first, second) = if (door) f.door(2, 64, 2) else f.bed(2, 64, 2)
            val firstCitadel = f.placeExact(first, firstType)
            val secondCitadel = f.placeExact(second, secondType)
            val eligible = firstType == iron && secondType == iron
            val info = assertIs<AcidResult.Information>(f.acidService!!.inspect(f.installer.player, f.block()))
            assertEquals(if (eligible) 1 else 0, info.availableTargets)
            assertEquals(info.availableTargets, info.selectedTargets)

            assertTrue(activate(f).isSuccess)

            assertTrue(f.block().isEmpty)
            assertEquals(!eligible, firstCitadel.isCurrent)
            assertEquals(!eligible, secondCitadel.isCurrent)
            assertEquals(eligible, first.isEmpty)
            assertEquals(eligible, second.isEmpty)
            assertEquals(if (eligible) listOf(f.block() to true, first to true) else listOf(f.block() to true), f.naturalBreaks)
            assertEquals(if (eligible) 1 else 0,
                f.droppedItems.count { it.second.type == if (door) Material.OAK_DOOR else Material.RED_BED })
            assertTrue(f.calledEvents.all { it is CitadelActionExecutedEvent })
        }
    }

    @Test
    fun `one compound provider call owns both parts and may refuse without preserving the reinforcement`() {
        for (door in listOf(false, true)) for (refuse in listOf(false, true)) fixture(settings = null).use { f ->
            acid(f)
            val (first, second) = if (door) f.door(2, 64, 2) else f.bed(2, 64, 2)
            reinforce(f, first)
            val target = assertNotNull(f.citadels.findProtecting(first.testPosition()))
            var attempts = 0
            val delegate = assertNotNull(f.dismantleMaterials.getTypeOrNull(first))
            val adapter = object : MaterialAdapter by delegate {
                override fun breakNaturallyBlock(block: Block, triggerEffect: Boolean): Boolean {
                    attempts++
                    assertSame(first, block)
                    assertTrue(triggerEffect)
                    return !refuse && delegate.breakNaturallyBlock(block, triggerEffect)
                }
                override fun createItemStack(amount: Int): org.bukkit.inventory.ItemStack = error("The compound provider owns loot")
            }
            val materials = object : MaterialRegistry by f.dismantleMaterials {
                override fun getTypeOrNull(block: Block): MaterialAdapter? =
                    if (block === first) adapter else f.dismantleMaterials.getTypeOrNull(block)
            }

            withAcidService(f, materials) { actions, _ ->
                assertTrue(actions.runAction(f.installer.player, AcidAction(f.position)).isSuccess)
            }

            assertEquals(1, attempts)
            assertFalse(target.isCurrent)
            assertEquals(!refuse, first.isEmpty)
            assertEquals(!refuse, second.isEmpty)
            assertEquals(if (refuse) listOf(f.block() to true) else listOf(f.block() to true, first to true), f.naturalBreaks)
            assertEquals(if (refuse) 0 else 1,
                f.droppedItems.count { it.second.type == if (door) Material.OAK_DOOR else Material.RED_BED })
            assertFalse(f.droppedItems.any { it.second.type == Material.IRON_INGOT })
        }
    }

    @Test
    fun `linked unloaded chunk prevents mutation even for a directly loaded target`() =
        fixture().use { f ->
            val source = f.block(14, 64, 2)
            acid(f, source)
            f.loadChunk(1, 0)
            val (foot, head) = f.bed(15, 64, 2)
            reinforce(f, foot)
            f.manager.unloadChunk(f.worldId, 1, 0).join()
            f.loadedWorldChunks.remove(1 to 0)
            assertFalse(f.actions.runAction(f.installer.player, AcidAction(source.testPosition())).isSuccess)
            assertEquals(0, f.vanillaBlockChanges)
            assertFalse(head.isEmpty)
            assertTrue(f.calledEvents.all { it is CitadelActionExecutedEvent })
        }

    @Test
    fun `double chest keeps the other half and returns only local contents once`() =
        fixture().use { f ->
            acid(f)
            val (left, right) = f.doubleChest(2, 64, 2)
            reinforce(f, left)
            f.inventories[Triple(left.x, left.y, left.z)] = arrayOf(TestItemStack(Material.EMERALD, 7))
            f.inventories[Triple(right.x, right.y, right.z)] = arrayOf(TestItemStack(Material.DIAMOND, 9))
            assertTrue(activate(f).isSuccess)
            assertTrue(left.isEmpty)
            assertEquals(Material.CHEST, right.type)
            assertEquals(Chest.Type.SINGLE, (right.blockData as Chest).type)
            assertEquals(9, f.inventories[Triple(right.x, right.y, right.z)]!!.single()!!.amount)
            assertEquals(7, f.droppedItems.single { it.second.type == Material.EMERALD }.second.amount)
            assertEquals(1, f.droppedItems.count { it.second.type == Material.CHEST })
            assertFalse(f.droppedItems.any { it.second.type == Material.DIAMOND })
        }

    @Test
    fun `missing and refusing container providers preserve inventories and double chest links`() {
        for (chest in listOf(false, true)) for (missing in listOf(false, true)) {
            fixture(settings = null).use { f ->
                acid(f)
                val (target, partner) = if (chest) f.doubleChest(2, 64, 2) else {
                    val block = f.block(2, 64, 2)
                    f.material(Material.CHISELED_BOOKSHELF, block.testPosition())
                    block to null
                }
                reinforce(f, target)
                val reinforcement = assertNotNull(f.citadels.findProtecting(target.testPosition()))
                val targetKey = Triple(target.x, target.y, target.z)
                val contents = TestItemStack(Material.EMERALD, 7)
                f.inventories[targetKey] = arrayOf(contents)
                val partnerKey = partner?.let { Triple(it.x, it.y, it.z) }
                if (partnerKey != null) f.inventories[partnerKey] = arrayOf(TestItemStack(Material.DIAMOND, 9))
                val initialData = target.blockData.asString
                val initialPartnerData = partner?.blockData?.asString
                var attempts = 0
                val refusing = object : MaterialAdapter by assertNotNull(f.dismantleMaterials.getTypeOrNull(target)) {
                    override fun breakNaturallyBlock(block: Block, triggerEffect: Boolean): Boolean {
                        assertSame(target, block)
                        attempts++
                        return false
                    }
                    override fun createItemStack(amount: Int): org.bukkit.inventory.ItemStack =
                        error("A retained container must not produce its block item")
                }
                val materials = object : MaterialRegistry by f.dismantleMaterials {
                    override fun getTypeOrNull(block: Block): MaterialAdapter? =
                        if (block === target) refusing.takeUnless { missing }
                        else f.dismantleMaterials.getTypeOrNull(block)
                }

                withAcidService(f, materials) { actions, _ ->
                    assertTrue(actions.runAction(f.installer.player, AcidAction(f.position)).isSuccess)
                }

                assertFalse(reinforcement.isCurrent)
                assertEquals(if (missing) 0 else 1, attempts)
                assertEquals(initialData, target.blockData.asString)
                assertEquals(initialPartnerData, partner?.blockData?.asString)
                assertSame(contents, f.inventories[targetKey]!!.single())
                assertEquals(7, contents.amount)
                if (partnerKey != null) assertEquals(9, f.inventories[partnerKey]!!.single()!!.amount)
                assertEquals(listOf(Material.GOLD_BLOCK), f.droppedItems.map { it.second.type })
                assertTrue(f.calledEvents.all { it is CitadelActionExecutedEvent })
                assertEquals(1, f.vanillaBlockChanges)
            }
        }
    }

    @Test
    fun `a chest source and its selected partner are destroyed sequentially with separate inventories`() =
        fixture(AcidSettings(types = listOf(AcidType("chest", Material.CHEST, 1, 1.0)))).use { f ->
            // Reinforce separately before joining, as with independent existing chest records.
            reinforce(f, f.block(1, 64, 2))
            reinforce(f, f.block(2, 64, 2))
            val (source, target) = f.doubleChest(1, 64, 2)
            f.inventories[Triple(source.x, source.y, source.z)] = arrayOf(TestItemStack(Material.EMERALD, 7))
            f.inventories[Triple(target.x, target.y, target.z)] = arrayOf(TestItemStack(Material.DIAMOND, 9))
            f.beforeNaturalBreak = { if (it === target) {
                assertTrue(source.isEmpty)
                assertEquals(Chest.Type.SINGLE, (target.blockData as Chest).type)
            } }

            assertTrue(f.actions.runAction(f.installer.player, AcidAction(source.testPosition())).isSuccess)
            assertTrue(source.isEmpty && target.isEmpty)
            val items = f.droppedItems.map { it.second }
            assertEquals(7, items.single { it.type == Material.EMERALD }.amount)
            assertEquals(9, items.single { it.type == Material.DIAMOND }.amount)
            assertEquals(2, items.count { it.type == Material.CHEST })
            assertFalse(items.any { it.type == Material.IRON_INGOT })
        }

    @Test
    fun `a selected chunk becoming unavailable skips its target after source consumption`() = fixture().use { f ->
        f.loadChunk(1, 0)
        val source = f.block(15, 64, 2)
        f.material(Material.DIAMOND_BLOCK, source.testPosition())
        reinforce(f, source)
        val first = source.getRelative(org.bukkit.block.BlockFace.UP)
        val last = source.getRelative(org.bukkit.block.BlockFace.EAST)
        reinforce(f, first)
        reinforce(f, last)
        f.afterNaturalBreak = { if (it === first) {
            f.manager.unloadChunk(f.worldId, 1, 0).join()
            f.loadedWorldChunks.remove(1 to 0)
        } }

        assertTrue(f.actions.runAction(f.installer.player, AcidAction(source.testPosition())).isSuccess)
        assertTrue(source.isEmpty && first.isEmpty)
        assertFalse(last.isEmpty)
        f.loadChunk(1, 0)
        assertNotNull(f.citadels.findProtecting(last.testPosition()))
    }

    @Test
    fun `native destruction owns current container contents without service duplication`() {
        for (mutate in listOf(false, true)) fixture().use { f ->
            acid(f)
            val target = f.block(2, 64, 2)
            f.material(Material.CHISELED_BOOKSHELF, target.testPosition())
            reinforce(f, target)
            val key = Triple(target.x, target.y, target.z)
            f.inventories[key] = arrayOf(TestItemStack(Material.BOOK, 7))
            if (mutate) f.beforeNaturalBreak = { if (it === target) f.inventories[key] = arrayOf(TestItemStack(Material.BOOK, 8)) }

            assertTrue(activate(f).isSuccess)

            assertEquals(if (mutate) 8 else 7, f.droppedItems.single { it.second.type == Material.BOOK }.second.amount)
            assertEquals(1, f.droppedItems.count { it.second.type == Material.CHISELED_BOOKSHELF })
            assertEquals(3, f.droppedItems.size)
            assertTrue(f.inventories[key]!!.all { it == null })
            assertEquals(listOf(f.block() to true, target to true), f.naturalBreaks)
            assertTrue(f.calledEvents.all { it is CitadelActionExecutedEvent })
        }
    }

    @Test
    fun `activating a multipart source through its other half consumes the anchor once`() {
        for (material in listOf(Material.OAK_DOOR, Material.RED_BED))
            fixture(AcidSettings(types = listOf(AcidType("multipart", material, 1, 1.0)))).use { f ->
                val (first, second) = if (material == Material.OAK_DOOR) f.door() else f.bed(1, 64, 2)
                reinforce(f, second)
                val source = assertNotNull(f.citadels.findProtecting(first.testPosition()))
                val anchor = if (first.testPosition() == source.position) first else second
                val clicked = if (anchor === first) second else first
                val target = anchor.getRelative(org.bukkit.block.BlockFace.NORTH)
                reinforce(f, target)
                val completed = f.completedActions()

                assertTrue(f.actions.runAction(f.installer.player, AcidAction(clicked.testPosition())).isSuccess)

                assertEquals(clicked.testPosition(), assertIs<AcidAction>(completed.single()).position)
                assertFalse(source.isCurrent)
                assertTrue(first.isEmpty && second.isEmpty)
                assertEquals(listOf(anchor to true, target to true), f.naturalBreaks)
                assertEquals(1, f.droppedItems.count { it.second.type == material })
                assertTrue(f.calledEvents.all { it is CitadelActionExecutedEvent })
            }
    }

    @Test
    fun `a second independent reinforcement on a source part prevents activation`() {
        for (door in listOf(false, true)) {
            val material = if (door) Material.OAK_DOOR else Material.RED_BED
            fixture(AcidSettings(types = listOf(AcidType("multipart", material, 1, 1.0)))).use { f ->
                val (first, second) = if (door) f.door() else f.bed(1, 64, 2)
                val firstCitadel = f.placeExact(first)
                val secondCitadel = f.placeExact(second)

                assertFalse(f.actions.runAction(f.installer.player, AcidAction(first.testPosition())).isSuccess)

                assertTrue(firstCitadel.isCurrent && secondCitadel.isCurrent)
                assertFalse(first.isEmpty || second.isEmpty)
                assertTrue(f.naturalBreaks.isEmpty())
                assertTrue(f.droppedItems.isEmpty())
            }
        }
    }

    @Test
    fun `info completion permissions usage and activation share the root command`() =
        PaperTestFixture(acidSettings = AcidSettings()).use { f ->
            acid(f)
            val target = f.block(2, 64, 2)
            reinforce(f, target)
            reinforce(f, f.block(0, 64, 2))
            val stronger = f.block(1, 65, 2)
            val strongerCitadel = f.placeExact(stronger, PaperCitadelTypes.MATURING)
            f.installer.target = f.block()
            f.installer.permissions.clear()
            f.installer.permissions.add("fornaxcitadel.info")
            val language = ConfigLang.read(YamlConfiguration().apply {
                loadFromString("""
                    commands:
                      acid:
                        mature: ready
                        info: |-
                          {type} ({material}) / {owner} / {tier} / {type_key}
                          {status} x{multiplier}
                          available={available_targets} selected={selected_targets} max={max_targets}
                """.trimIndent())
            })
            val command = f.command(language = language, acid = f.acidService)
            val completed = f.completedActions()
            var activationAttempts = 0
            var veto = true
            f.actions.rule(AcidAction::class.java) { source, _ ->
                activationAttempts++
                if (veto) {
                    f.messages.sendCommand(source as org.bukkit.entity.Player, "commands.acid.denied")
                    Vote.DENY
                } else Vote.ABSTAIN
            }
            assertEquals(listOf("acid"), command.onTabComplete(f.installer.player, TestCommand, "citadel", arrayOf("ac")))
            assertEquals(listOf("info"), command.onTabComplete(f.installer.player, TestCommand, "citadel", arrayOf("acid", "")))
            command.onCommand(f.installer.player, TestCommand, "citadel", arrayOf("acid", "info"))
            val messages = f.installer.chatMessages.filterIsInstance<Component>().map(PlainTextComponentSerializer.plainText()::serialize)
            assertEquals("gold (GOLD_BLOCK) / installer / 2 / fornaxcitadel:reinforced\nready x2.0\navailable=2 selected=1 max=1", messages.single())
            assertEquals(0, activationAttempts)
            assertTrue(completed.isEmpty())
            assertEquals(0, f.vanillaBlockChanges)
            assertTrue(f.calledEvents.all { it is CitadelActionExecutedEvent })
            command.onCommand(f.installer.player, TestCommand, "citadel", arrayOf("acid"))
            assertEquals<Any?>(f.messages.render("commands.no-permission"), f.installer.chatMessages.last())
            assertEquals(0, f.vanillaBlockChanges)
            f.installer.permissions.add("fornaxcitadel.acid")
            command.onCommand(f.installer.player, TestCommand, "citadel", arrayOf("acid", "north"))
            assertEquals<Any?>(f.messages.render("commands.usage.acid"), f.installer.chatMessages.last())
            command.onCommand(f.installer.player, TestCommand, "citadel", arrayOf("acid"))
            assertTrue(activationAttempts > 0)
            assertEquals<Any?>(f.messages.render("commands.acid.denied"), f.installer.chatMessages.last())
            assertTrue(completed.isEmpty())
            assertFalse(f.block().isEmpty)

            veto = false
            command.onCommand(f.installer.player, TestCommand, "citadel", arrayOf("acid"))
            val activation = assertIs<AcidAction>(completed.single())
            val event = f.calledEvents.filterIsInstance<CitadelActionExecutedEvent>().single { it.action === activation }
            assertSame(f.installer.player, event.source)
            assertEquals<Any?>(f.messages.render("commands.acid.activated"), f.installer.chatMessages.last())
            assertTrue(f.block().isEmpty)
            assertNull(f.citadels.findProtecting(target.testPosition()))
            assertTrue(strongerCitadel.isCurrent)
            assertFalse(stronger.isEmpty)
        }

    private fun PaperTestFixture.completedActions(): List<Action> {
        val completed = mutableListOf<Action>()
        onExecuted(Action::class.java) { _, action ->
            completed.add(action)
        }
        return completed
    }

    @Test
    fun `configured ray distance and unloaded rays never force chunk loading`() =
        PaperTestFixture(acidSettings = AcidSettings(maxDistance = 2)).use { f ->
            val far = f.block(1, 64, 6)
            acid(f, far)
            f.installer.target = far
            val command = f.command(acid = f.acidService)
            val messages = f.messages
            val previous = f.installer.chatMessages.size
            assertNull(f.acidService!!.findTarget(f.installer.player))
            command.onCommand(f.installer.player, TestCommand, "citadel", arrayOf("acid"))
            assertEquals(listOf(messages.render("commands.acid.not-found")), f.installer.chatMessages.drop(previous))
            f.installer.location = org.bukkit.Location(f.world, 15.5, 64.5, 2.5)
            f.installer.target = f.block(17, 64, 2)
            assertFailsWith<ru.fornax.fornaxcitadel.core.resolver.CitadelResolutionUnavailableException> {
                f.acidService.findTarget(f.installer.player)
            }
            command.onCommand(f.installer.player, TestCommand, "citadel", arrayOf("acid"))
            assertEquals(listOf(messages.render("commands.acid.not-found"), messages.render("commands.acid.chunk-unavailable")),
                f.installer.chatMessages.drop(previous))
        }

    @Test
    fun `acid ray preserves absent bounds and rejects either unavailable chunk before looking up blocks`() =
        PaperTestFixture(load = false, acidSettings = AcidSettings()).use { f ->
            val service = assertNotNull(f.acidService)
            val initialLookups = f.blockLookups
            assertFailsWith<ru.fornax.fornaxcitadel.core.resolver.CitadelResolutionUnavailableException> {
                service.findTarget(f.installer.player)
            }
            assertEquals(initialLookups, f.blockLookups)

            f.loadChunk(0, 0)
            f.worldChunkLoaded = false
            assertFailsWith<ru.fornax.fornaxcitadel.core.resolver.CitadelResolutionUnavailableException> {
                service.findTarget(f.installer.player)
            }
            assertEquals(initialLookups, f.blockLookups)
            f.worldChunkLoaded = true

            for (location in listOf(
                org.bukkit.Location(f.world, 0.5, -65.5, 0.5),
                org.bukkit.Location(f.world, 0.5, 320.5, 0.5),
                org.bukkit.Location(f.world, (Short.MAX_VALUE.toInt() + 1) * 16.0, 64.5, 0.5)
            )) {
                f.installer.location = location
                assertNull(service.findTarget(f.installer.player))
            }
            assertEquals(initialLookups, f.blockLookups)
        }

    private fun acid(f: PaperTestFixture, block: Block = f.block()) {
        f.material(Material.GOLD_BLOCK, block.testPosition())
        reinforce(f, block)
    }
    private fun reinforce(f: PaperTestFixture, block: Block) {
        val type = PaperCitadelTypes.REINFORCED
        assertTrue(f.actions.runAction(f.installer.player, PlaceAction(block.testPosition(), type)).isSuccess)
    }

    private fun activate(f: PaperTestFixture) = f.actions.runAction(f.installer.player, AcidAction(f.position))
    private fun fixture(settings: AcidSettings? = AcidSettings()) = PaperTestFixture(placementSettings = PlacementSettings(BlockListType.BLACKLIST, emptySet()), acidSettings = settings)
    private object TestCommand : Command("citadel") {
        override fun execute(sender: CommandSender, commandLabel: String, args: Array<out String>) = error("unused")
    }
}
