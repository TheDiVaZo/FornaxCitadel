package ru.fornax.fornaxcitadel.paper.modules.placeholder

import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.paper.config.PaperMessages

class TypeNameRegistry(private val messages: PaperMessages) {
    fun typeName(key: Key): String? = messages.typeName(key)
}
