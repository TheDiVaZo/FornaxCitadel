package ru.fornax.fornaxcitadel.core.storage

import ru.fornax.fornaxcitadel.core.component.OpaqueComponent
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

class ComponentSnapshotLimitsTest {
    @Test
    fun `maximum payload and key parts fit the component format`() {
        val maxPart = "a".repeat(65_535)
        val payloadSize = 16 * 1024 * 1024
        val snapshot = ComponentSnapshot(Key(maxPart, maxPart), ByteArray(payloadSize))
        DataOutputStream(OutputStream.nullOutputStream()).use { output ->
            ComponentSerializer.write(snapshot, output)
            assertEquals(2 * (2 + maxPart.length) + Int.SIZE_BYTES + payloadSize, output.size())
        }
    }

    @Test
    fun `both key parts are bounded by the writeUTF length`() {
        val tooLong = "a".repeat(65_536)
        for (key in listOf(Key(tooLong, "value"), Key("namespace", tooLong))) {
            assertFailsWith<IllegalArgumentException> { ComponentSnapshot(key, byteArrayOf()) }
        }
    }

    @Test
    fun `oversized opaque component cannot become a snapshot`() {
        val component = OpaqueComponent(Key("test", "opaque"), ByteArray(16 * 1024 * 1024 + 1))
        assertFailsWith<IllegalArgumentException> { ComponentSerializer.encode(component) }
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
