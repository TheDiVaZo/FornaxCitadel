package ru.fornax.fornaxcitadel.paper.modules.dismantle

import org.bukkit.entity.Player
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Executor
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction
import ru.fornax.fornaxcitadel.paper.config.PaperMessages

internal class DismantleExecutor(
    private val service: PaperDismantleService,
    private val messages: PaperMessages
) : Executor<Player, DismantleAction> {
    override fun execute(source: Player, action: DismantleAction): Boolean {
        val removed = service.dismantle(action)
        messages.sendActionFeedback(source, if (removed) "commands.dismantle.success" else "commands.dismantle.denied")
        return removed
    }
}
