package ru.fornax.fornaxcitadel.core.storage

import ru.fornax.fornaxcitadel.core.serialization.ReadAndWriteAble
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInput
import java.io.DataInputStream
import java.io.DataOutput
import java.io.DataOutputStream
import java.io.IOException

class ImmutablePayload private constructor(
    private val data: ByteArray
) {
    val size: Int
        get() = data.size

    fun copy(): ByteArray = data.copyOf()

    internal fun hasSameBytes(other: ImmutablePayload): Boolean = data.contentEquals(other.data)

    @Throws(IOException::class)
    fun writeTo(output: DataOutput) {
        // A caller-supplied output can retain the array passed to write().
        output.write(if (output is SnapshotByteArrayOutput) data else data.copyOf())
    }

    @Throws(IOException::class)
    fun readInto(value: ReadAndWriteAble) {
        value.safeRead(data)
    }

    companion object {
        fun copyOf(data: ByteArray): ImmutablePayload {
            return ImmutablePayload(data.copyOf())
        }

        @Deprecated("Use copyOf", ReplaceWith("ImmutablePayload.copyOf(data)"))
        fun takeOwnership(data: ByteArray): ImmutablePayload {
            return copyOf(data)
        }

        @JvmSynthetic
        internal fun encode(value: ReadAndWriteAble): ImmutablePayload {
            return ImmutablePayload(value.toByteArray())
        }

        @JvmSynthetic
        internal fun readFrom(input: DataInput, size: Int): ImmutablePayload {
            val data = ByteArray(size)
            input.readFully(data)
            // Only our final, memory-backed input cannot retain its destination.
            return if (input is SnapshotByteArrayInput) ImmutablePayload(data) else copyOf(data)
        }
    }
}

internal class SnapshotByteArrayInput(bytes: ByteArray) : DataInputStream(ByteArrayInputStream(bytes))

internal class SnapshotByteArrayOutput private constructor(
    private val bytes: ByteArrayOutputStream
) : DataOutputStream(bytes) {
    constructor() : this(ByteArrayOutputStream())

    fun toByteArray(): ByteArray = bytes.toByteArray()
}
