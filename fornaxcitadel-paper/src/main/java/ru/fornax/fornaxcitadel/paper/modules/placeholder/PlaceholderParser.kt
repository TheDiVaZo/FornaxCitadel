package ru.fornax.fornaxcitadel.paper.modules.placeholder

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextReplacementConfig
import java.util.logging.Logger

/** Replaces braced names in a single pass, leaving unresolved placeholders in the text. */
class PlaceholderParser(internal val service: CitadelPlaceholderService?) {
    @JvmOverloads
    fun parse(text: String, context: PlaceholderContext? = null): String =
        substitute(context, emptyMap(), service?.typeNameRegistry, null) { resolve ->
            PLACEHOLDER.replace(text) { match -> resolve(match.groupValues[1]) ?: match.value }
        }

    @JvmOverloads
    fun parse(template: Component, context: PlaceholderContext? = null): Component =
        parse(template, context, emptyMap())

    internal fun parse(
        template: Component, context: PlaceholderContext?, parameters: Map<String, String>,
        typeNameRegistry: TypeNameRegistry? = service?.typeNameRegistry, messageKey: String? = null
    ): Component = substitute(context, parameters, typeNameRegistry, messageKey) { resolve ->
        template.replaceText(TextReplacementConfig.builder()
            .match(PLACEHOLDER.toPattern())
            .replacement { match, original ->
                resolve(match.group(1))?.let(Component::text) ?: original
            }
            .build())
    }

    private inline fun <T> substitute(
        context: PlaceholderContext?, parameters: Map<String, String>, typeNameRegistry: TypeNameRegistry?,
        messageKey: String?, render: ((String) -> String?) -> T
    ): T {
        val unresolved = linkedSetOf<String>()
        val result = render { name ->
            val value = parameters[name] ?: CitadelPlaceholderService.resolve(name, context, service, typeNameRegistry)
            if (value == null) unresolved.add(name)
            value
        }
        if (unresolved.isNotEmpty()) {
            val source = messageKey?.let { "lang.yml message $it" } ?: "standalone template"
            logger.warning("Unresolved placeholders in $source: ${unresolved.joinToString { "{$it}" }}")
        }
        return result
    }

    companion object {
        private val logger = Logger.getLogger("FornaxCitadel")
        private val PLACEHOLDER = Regex("""\{([a-zA-Z0-9_:./-]+)\}""")

        internal fun names(text: String): Sequence<String> = PLACEHOLDER.findAll(text).map { it.groupValues[1] }
    }
}

/** A formatted lang.yml entry with its placeholder check performed at catalog load time. */
internal class MessageTemplate(val component: Component, source: String) {
    val hasPlaceholders: Boolean
    val needsContext: Boolean

    init {
        val names = PlaceholderParser.names(source).toSet()
        hasPlaceholders = names.isNotEmpty()
        needsContext = names.any { CitadelPlaceholderService.needsContext(it) }
    }
}
