package ru.fornax.fornaxcitadel.paper.modules.placeholder

import net.kyori.adventure.text.Component
import ru.fornax.fornaxcitadel.core.util.Key
import java.util.logging.Logger
import java.util.regex.Pattern

/** Replaces tokens from the original template once and inserts their values as plain text. */
class PlaceholderParser(internal val service: CitadelPlaceholderService?) {
    @JvmOverloads
    fun parse(text: String, context: PlaceholderContext? = null): String =
        withResolver(context, emptyMap(), service?.typeNameRegistry?.snapshot(), null) { resolve ->
            PLACEHOLDER.replace(text) { resolve(it.groupValues[1]) ?: it.value }
        }

    @JvmOverloads
    fun parse(template: Component, context: PlaceholderContext? = null): Component =
        parse(template, context, emptyMap())

    internal fun parse(
        template: Component, context: PlaceholderContext?, parameters: Map<String, String>,
        typeNames: Map<Key, String>? = service?.typeNameRegistry?.snapshot(), messageKey: String? = null,
        renderLiteral: ((String) -> String)? = null
    ): Component = withResolver(context, parameters, typeNames, messageKey) { resolve ->
        template.replaceText { config ->
            if (renderLiteral == null) {
                config.match(PLACEHOLDER.toPattern()).replacement { match, _ ->
                    Component.text(resolve(match.group(1)) ?: match.group())
                }
            } else {
                config.match(TEXT_CONTENT).replacement { match, _ ->
                    Component.text(renderText(match.group(), renderLiteral, resolve))
                }
            }
        }
    }

    private inline fun <T> withResolver(
        context: PlaceholderContext?, parameters: Map<String, String>, typeNames: Map<Key, String>?,
        messageKey: String?, render: ((String) -> String?) -> T
    ): T {
        val unresolved = linkedSetOf<String>()
        val result = render { name ->
            val value = parameters[name] ?: CitadelPlaceholderService.resolve(name, context, service, typeNames)
            if (value == null) unresolved.add(name)
            value
        }
        if (unresolved.isNotEmpty()) {
            val source = messageKey?.let { "lang.yml message $it" } ?: "standalone template"
            logger.warning("Unresolved placeholders in $source: ${unresolved.joinToString { "{$it}" }}")
        }
        return result
    }

    // Only text from the template is eligible for external substitution.
    private fun renderText(text: String, renderLiteral: (String) -> String, resolve: (String) -> String?): String {
        val matcher = PLACEHOLDER.toPattern().matcher(text)
        if (!matcher.find()) return renderLiteral(text)
        return buildString(text.length) {
            var start = 0
            do {
                if (start < matcher.start()) append(renderLiteral(text.substring(start, matcher.start())))
                append(resolve(matcher.group(1)) ?: matcher.group())
                start = matcher.end()
            } while (matcher.find())
            if (start < text.length) append(renderLiteral(text.substring(start)))
        }
    }

    companion object {
        private val logger = Logger.getLogger("FornaxCitadel")
        private val TEXT_CONTENT = Pattern.compile(".+", Pattern.DOTALL)
        internal val PLACEHOLDER = Regex("""\{([a-zA-Z0-9_:./-]+)\}""")
    }
}

/** A formatted lang.yml entry with its placeholder check performed at catalog load time. */
internal class MessageTemplate(val component: Component, source: String) {
    val hasPlaceholders: Boolean
    val needsContext: Boolean

    init {
        val tokens = PlaceholderParser.PLACEHOLDER.findAll(source).iterator()
        hasPlaceholders = tokens.hasNext()
        needsContext = tokens.asSequence().any { CitadelPlaceholderService.needsContext(it.groupValues[1]) }
    }
}
