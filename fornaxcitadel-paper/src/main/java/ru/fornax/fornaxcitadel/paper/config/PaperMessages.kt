package ru.fornax.fornaxcitadel.paper.config

import ru.fornax.fornaxcitadel.paper.modules.placeholder.MessageTemplate

/** Holds the templates and delivery channels for the current language. */
class PaperMessages internal constructor(internal var entries: Map<String, Entry>) {
    internal class Entry(val template: MessageTemplate, val channel: Channel? = null)

    internal enum class Channel { ACTION_BAR, CHAT, NONE }
}
