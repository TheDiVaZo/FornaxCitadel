package ru.fornax.fornaxcitadel.core.component

import ru.fornax.fornaxcitadel.core.storage.ImmutablePayload
import ru.fornax.fornaxcitadel.core.util.Key

/** A component's storage key and immutable, encoded contents. */
class SerializedComponent internal constructor(
    val key: Key,
    @get:JvmSynthetic internal val payloadData: ImmutablePayload
) {
    init {
        require(payloadData.size <= MAX_PAYLOAD_SIZE) {
            "Component data is too large: ${payloadData.size}"
        }
        // Key permits only non-NUL ASCII, so each character occupies one byte in writeUTF.
        require(key.namespace.length <= MAX_UTF_BYTES) {
            "Component namespace is too long: ${key.namespace.length} bytes"
        }
        require(key.key.length <= MAX_UTF_BYTES) {
            "Component key is too long: ${key.key.length} bytes"
        }
    }

    constructor(key: Key, payload: ByteArray) : this(key, ImmutablePayload.copyOf(payload))

    val payload: ByteArray get() = payloadData.copy()

    fun toByteArray(): ByteArray = payloadData.copy()

    internal companion object {
        const val MAX_PAYLOAD_SIZE = 16 * 1024 * 1024
        private const val MAX_UTF_BYTES = 65_535
    }
}
