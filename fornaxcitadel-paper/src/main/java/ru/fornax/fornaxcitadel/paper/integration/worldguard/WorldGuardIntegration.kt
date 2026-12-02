package ru.fornax.fornaxcitadel.paper.integration.worldguard

import com.sk89q.worldguard.WorldGuard
import com.sk89q.worldguard.protection.flags.RegionGroup
import com.sk89q.worldguard.protection.flags.StateFlag
import org.bukkit.entity.Player
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.paper.FornaxCitadelAPI
import ru.fornax.fornaxcitadel.paper.config.PaperMessages
import ru.fornax.fornaxcitadel.paper.modules.placeholder.denialContext

internal object WorldGuardIntegration {
    private const val FLAG_NAME = "citadel-reinforce"
    private lateinit var reinforceFlag: StateFlag

    /** WorldGuard locks its flag registry before FornaxCitadel's onEnable. */
    fun registerFlag() {
        val registry = WorldGuard.getInstance().flagRegistry
        val existing = registry[FLAG_NAME]
        reinforceFlag = if (existing == null) {
            StateFlag(FLAG_NAME, true).also(registry::register)
        } else {
            check(existing is StateFlag && existing.default == StateFlag.State.ALLOW &&
                existing.regionGroupFlag?.default == RegionGroup.ALL) {
                "WorldGuard flag '$FLAG_NAME' already exists with an incompatible type or default"
            }
            existing
        }
    }

    fun register(api: FornaxCitadelAPI, messages: PaperMessages) {
        register(api.action, messages, WorldGuardActionValidator(reinforceFlag, api.citadel), api.citadel)
    }

    fun register(actions: ActionFacade, messages: PaperMessages, validator: ActionHandler<Player, CitadelAction>, citadels: CitadelFacade) {
        actions.registerHandler(Player::class.java, Key("paper", "worldguard"), CitadelAction::class.java) { player, action ->
            val result = validator.handle(player, action)
            if (result == Result.DENY) messages.reportActionDenial(player, action) {
                messages.placeholders?.denialContext(action, citadels)
            }
            result
        }
    }
}
