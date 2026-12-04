package ru.fornax.fornaxcitadel.core.storage

import ru.fornax.fornaxcitadel.core.component.SerializedComponent
import ru.fornax.fornaxcitadel.core.serialization.ComponentSerializer
import ru.fornax.fornaxcitadel.core.util.Key
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SerializedComponentLimitsTest {
    @Test
    fun `maximum payload and key parts fit the component format`() {
        val maxPart = "a".repeat(65_535)
        val payloadSize = 16 * 1024 * 1024
        val snapshot = SerializedComponent(Key(maxPart, maxPart), ByteArray(payloadSize))
        DataOutputStream(OutputStream.nullOutputStream()).use { output ->
            ComponentSerializer.write(snapshot, output)
            assertEquals(2 * (2 + maxPart.length) + Int.SIZE_BYTES + payloadSize, output.size())
        }
    }

    @Test
    fun `both key parts are bounded by the writeUTF length`() {
        val tooLong = "a".repeat(65_536)
        for (key in listOf(Key(tooLong, "value"), Key("namespace", tooLong))) {
            assertFailsWith<IllegalArgumentException> { SerializedComponent(key, byteArrayOf()) }
        }
    }

    @Test
    fun `constructor rejects an oversized payload`() {
        assertFailsWith<IllegalArgumentException> {
            SerializedComponent(Key("test", "opaque"), ByteArray(16 * 1024 * 1024 + 1))
        }
    }

    @Test
    fun `wire reader rejects out-of-range sizes before reading the payload`() {
        for (invalidSize in listOf(-1, 16 * 1024 * 1024 + 1)) {
            val bytes = ByteArrayOutputStream()
            DataOutputStream(bytes).use { output ->
                output.writeUTF("test")
                output.writeUTF("opaque")
                output.writeInt(invalidSize)
                output.writeByte(42)
            }
            DataInputStream(bytes.toByteArray().inputStream()).use { input ->
                assertFailsWith<IOException> { ComponentSerializer.read(input) }
                assertEquals(42, input.readUnsignedByte())
            }
        }
    }
}
