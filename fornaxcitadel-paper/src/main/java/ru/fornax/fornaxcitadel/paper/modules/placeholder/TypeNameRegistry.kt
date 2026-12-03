package ru.fornax.fornaxcitadel.paper.modules.placeholder

import org.bukkit.configuration.ConfigurationSection
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.paper.config.readLocalMapping

class TypeNameRegistry internal constructor(@Volatile private var names: Map<Key, String>) {
    fun typeName(key: Key): String? = names[key]

    internal fun snapshot(): Map<Key, String> = names

    internal fun replaceWith(names: Map<Key, String>) {
        this.names = names
    }

    companion object {
        fun read(config: ConfigurationSection): Map<Key, String> {
            val entries = config.get("citadel-types", null) ?: return emptyMap()
            return buildMap {
                for ((id, name) in readLocalMapping(entries, "citadel-types")) {
                    val key = requireNotNull(definitionKey(id)) { "Invalid citadel-types ID: $id" }
                    require(name is String) { "citadel-types.$id must be a string" }
                    require(put(key, name) == null) { "Duplicate citadel-types ID: $key" }
                }
            }
        }
    }
}

internal fun definitionKey(id: String): Key? {
    val separator = id.indexOf(':')
    val namespace = if (separator < 0) "fornaxcitadel" else id.substring(0, separator)
    val value = id.substring(separator + 1)
    if (namespace.isEmpty() || value.isEmpty() || !Key.parseableNamespace(namespace) || !Key.parseableValue(value))
        return null
    return Key(namespace, value)
}
