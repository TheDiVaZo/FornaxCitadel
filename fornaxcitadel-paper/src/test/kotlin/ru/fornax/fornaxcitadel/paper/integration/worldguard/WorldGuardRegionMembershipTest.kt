package ru.fornax.fornaxcitadel.paper.integration.worldguard

import com.sk89q.worldedit.math.BlockVector3
import com.sk89q.worldguard.domains.Association
import com.sk89q.worldguard.protection.RegionResultSet
import com.sk89q.worldguard.protection.association.RegionAssociable
import com.sk89q.worldguard.protection.flags.Flags
import com.sk89q.worldguard.protection.flags.StateFlag
import com.sk89q.worldguard.protection.regions.GlobalProtectedRegion
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion
import com.sk89q.worldguard.protection.regions.ProtectedRegion
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import kotlin.test.Test
import kotlin.test.assertEquals

class WorldGuardRegionMembershipTest {
    private val reinforce = StateFlag("citadel-reinforce", true)
    private val player = RegionAssociable { regions ->
        if (regions.any { it.isMember("alex") }) Association.MEMBER else Association.NON_MEMBER
    }

    @Test
    fun `overlapping claims require membership in every controlling region`() {
        val town = claim("town").apply { members.addPlayer("alex") }
        val plot = claim("plot")
        val regions = setOf(town, plot)
        assertEquals(Result.DENY, evaluate(regions))
        town.priority = 1
        assertEquals(Result.GRANT, evaluate(regions))
        plot.priority = 2
        assertEquals(Result.DENY, evaluate(regions))
        plot.setFlag(Flags.PASSTHROUGH, StateFlag.State.ALLOW)
        assertEquals(Result.GRANT, evaluate(regions))
    }

    @Test
    fun `child inherits membership and the placement flag with a local override`() {
        val town = claim("town").apply {
            members.addPlayer("alex")
            setFlag(reinforce, StateFlag.State.DENY)
        }
        val plot = claim("plot").apply { parent = town }
        val regions = setOf(town, plot)
        assertEquals(Result.GRANT, evaluate(regions))
        assertEquals(Result.DENY, evaluate(regions, placing = true))
        plot.setFlag(reinforce, StateFlag.State.ALLOW)
        assertEquals(Result.GRANT, evaluate(regions, placing = true))
    }

    @Test
    fun `global flag applies in wilderness and private global membership controls management`() {
        val global = GlobalProtectedRegion(ProtectedRegion.GLOBAL_REGION)
        global.setFlag(reinforce, StateFlag.State.DENY)
        assertEquals(Result.DENY, evaluate(emptySet(), global, placing = true))
        assertEquals(Result.ABSTAIN, evaluate(emptySet(), global))
        global.owners.addPlayer("other")
        assertEquals(Result.DENY, evaluate(emptySet(), global))
        global.members.addPlayer("alex")
        assertEquals(Result.GRANT, evaluate(emptySet(), global))
        assertEquals(Result.DENY, evaluate(emptySet(), global, placing = true))
    }

    @Test
    fun `passthrough allows a flag zone without delegating management`() {
        val zone = claim("arena").apply {
            members.addPlayer("alex")
            setFlag(Flags.PASSTHROUGH, StateFlag.State.ALLOW)
            setFlag(reinforce, StateFlag.State.DENY)
        }
        assertEquals(Result.ABSTAIN, evaluate(setOf(zone)))
        assertEquals(Result.DENY, evaluate(setOf(zone), placing = true))
    }

    private fun claim(name: String) = ProtectedCuboidRegion(name, BlockVector3.ZERO, BlockVector3.ONE)

    private fun evaluate(regions: Set<ProtectedRegion>, global: ProtectedRegion? = null, placing: Boolean = false) =
        validateWorldGuardRegions(placing, player, RegionResultSet(regions, global), global, reinforce)
}
