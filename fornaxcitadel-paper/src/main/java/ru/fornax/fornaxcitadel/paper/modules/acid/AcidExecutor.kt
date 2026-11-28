package ru.fornax.fornaxcitadel.paper.modules.acid

import org.bukkit.entity.Player
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Executor
import ru.fornax.fornaxcitadel.modules.acid.AcidAction
import ru.fornax.fornaxcitadel.paper.config.PaperMessages

internal class AcidExecutor(
    private val service: AcidService,
    private val messages: PaperMessages
) : Executor<Any, AcidAction> {
    override fun execute(source: Any, action: AcidAction): Boolean {
        val failure = service.execute(action.position)
        if (source is Player) {
            val message = failure?.message ?: "activated"
            messages.sendActionFeedback(source, "commands.acid.$message")
        }
        return failure == null
    }
}
