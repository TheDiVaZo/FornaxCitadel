package ru.fornax.fornaxcitadel.core.serialization

import ru.fornax.fornaxcitadel.core.component.SerializedComponent
import ru.fornax.fornaxcitadel.core.component.Component
import ru.fornax.fornaxcitadel.core.component.ReadableComponent
import ru.fornax.fornaxcitadel.testing.ReadableTestValue
import ru.fornax.fornaxcitadel.core.component.TypeManager
import ru.fornax.fornaxcitadel.core.storage.ChunkCord
import ru.fornax.fornaxcitadel.core.storage.ChunkCordSnapshot
import ru.fornax.fornaxcitadel.core.storage.CitadelSnapshot
import ru.fornax.fornaxcitadel.core.storage.ImmutablePayload
import ru.fornax.fornaxcitadel.core.storage.OpaqueUpdateResult
import ru.fornax.fornaxcitadel.core.storage.WXZCord
import ru.fornax.fornaxcitadel.core.util.Key
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInput
import java.io.DataInputStream
import java.io.DataOutput
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ReadAndWriteAbleTest {

    @Test
    fun `failed component writes abort the snapshot and a retry preserves all components and positions`() {
        for (failure in listOf(IOException("write failed"), IllegalStateException("write failed"))) {
            val types = TypeManager()
            val intType = types.registerType(INT_KEY, IntComponent::class.java)
            val otherType = types.registerType(OTHER_KEY, OtherComponent::class.java)
            val chunk = ChunkCord(WXZCord(UUID.randomUUID(), 0, 0))
            val first = chunk.putCitadel(1, 20, 2)
            val second = chunk.putCitadel(3, 40, 4)
            val broken = IntComponent(42).apply { writeFailure = failure }
            chunk.putComponent(first, intType, broken)
            chunk.putComponent(first, otherType, OtherComponent())
            chunk.putOpaqueComponent(first, SerializedComponent(UNKNOWN_KEY, byteArrayOf(1, 2, 3)))
            chunk.putComponent(second, intType, IntComponent(99))
            val mapper = ChunkCordSnapshotMapper(types)

            val error = assertFailsWith<RuntimeException> { mapper.snapshot(chunk) }
            assertSame(failure, error.cause ?: error)
            assertSame(broken, chunk.getComponent(first, intType))

            broken.writeFailure = null
            val snapshot = ChunkCordSnapshot.fromByteArray(mapper.snapshot(chunk).toByteArray())

            val firstSnapshot = snapshot.citadels.single { it.packedPosition == first.packedPosition }
            assertEquals(setOf(INT_KEY, OTHER_KEY, UNKNOWN_KEY), firstSnapshot.components.map { it.key }.toSet())
            assertContentEquals(
                byteArrayOf(1, 2, 3),
                firstSnapshot.components.single { it.key == UNKNOWN_KEY }.payload
            )
            val restored = mapper.restore(snapshot)
            val restoredFirst = assertNotNull(restored.getCitadel(1, 20, 2))
            val restoredSecond = assertNotNull(restored.getCitadel(3, 40, 4))
            assertEquals(42, assertNotNull(restored.getComponent(restoredFirst, intType)).value)
            assertNotNull(restored.getComponent(restoredFirst, otherType))
            assertEquals(99, assertNotNull(restored.getComponent(restoredSecond, intType)).value)
        }
    }

    @Test
    fun `snapshot dto defensively copies collections and payload`() {
        val sourcePayload = byteArrayOf(1, 2, 3)
        val component = SerializedComponent(INT_KEY, sourcePayload)
        val sourceComponents = mutableListOf(component)
        val citadel = CitadelSnapshot(0, sourceComponents)
        val sourceCitadels = mutableListOf(citadel)
        val snapshot = ChunkCordSnapshot(
            WXZCord(UUID.randomUUID(), 1, -2),
            sourceCitadels
        )

        sourcePayload[0] = 9
        sourceComponents.clear()
        sourceCitadels.clear()
        val exposedPayload = component.payload
        exposedPayload[1] = 9

        assertEquals(1, snapshot.citadels.size)
        assertEquals(1, snapshot.citadels.single().components.size)
        assertContentEquals(byteArrayOf(1, 2, 3), component.payload)
        assertContentEquals(byteArrayOf(1, 2, 3), component.toByteArray())
    }

    @Test
    fun `capture reuses an immutable unresolved component`() {
        val sourcePayload = byteArrayOf(1, 2, 3)
        val opaque = SerializedComponent(UNKNOWN_KEY, sourcePayload)

        sourcePayload[0] = 9
        val exposedOpaquePayload = opaque.toByteArray()
        exposedOpaquePayload[1] = 9

        val chunk = ChunkCord(WXZCord(UUID.randomUUID(), 1, -2))
        chunk.putOpaqueComponent(chunk.putCitadel(0, 0, 0), opaque)
        val snapshot = ChunkCordSnapshotMapper(TypeManager()).snapshot(chunk).citadels.single().components.single()
        val exposedSnapshotPayload = snapshot.payload
        exposedSnapshotPayload[2] = 9

        assertSame(opaque, snapshot)
        assertContentEquals(byteArrayOf(1, 2, 3), opaque.toByteArray())
        assertContentEquals(byteArrayOf(1, 2, 3), snapshot.toByteArray())
    }

    @Test
    @Suppress("DEPRECATION")
    fun `legacy payload factory isolates the caller array`() {
        val source = byteArrayOf(1, 2, 3)
        val payload = ImmutablePayload.takeOwnership(source)

        source.fill(0)

        assertContentEquals(byteArrayOf(1, 2, 3), payload.copy())
    }

    @Test
    fun `snapshot streams may retain their buffers without changing the snapshots`() {
        val original = byteArrayOf(1, 2, 3)
        val component = SerializedComponent(UNKNOWN_KEY, original)
        val snapshot = ChunkCordSnapshot(
            WXZCord(UUID.randomUUID(), 1, -2),
            listOf(CitadelSnapshot(0, listOf(component)))
        )
        val bytes = ByteArrayOutputStream()
        val writer = DataOutputStream(bytes)
        lateinit var written: ByteArray
        snapshot.write(object : DataOutput by writer {
            override fun write(buffer: ByteArray) {
                writer.write(buffer)
                written = buffer
            }
        })
        written.fill(0)
        assertContentEquals(original, component.payload)
        assertContentEquals(snapshot.toByteArray(), bytes.toByteArray())

        val reader = DataInputStream(ByteArrayInputStream(bytes.toByteArray()))
        lateinit var read: ByteArray
        val decoded = ChunkCordSnapshot.read(object : DataInput by reader {
            override fun readFully(buffer: ByteArray) {
                reader.readFully(buffer)
                read = buffer
            }
        })
        read.fill(0)
        assertContentEquals(original, decoded.citadels.single().components.single().payload)
        assertContentEquals(snapshot.toByteArray(), decoded.toByteArray())
    }

    @Test
    fun `binary snapshot read canonicalizes equal component keys`() {
        val firstKey = Key("shared", "component")
        val secondKey = Key(
            String("shared".toCharArray()),
            String("component".toCharArray())
        )
        val snapshot = ChunkCordSnapshot(
            WXZCord(UUID.randomUUID(), 0, 0),
            listOf(
                CitadelSnapshot(
                    ChunkCord.packPosition(0, 0, 0),
                    listOf(SerializedComponent(firstKey, byteArrayOf(1)))
                ),
                CitadelSnapshot(
                    ChunkCord.packPosition(1, 0, 0),
                    listOf(SerializedComponent(secondKey, byteArrayOf(2)))
                )
            )
        )

        val decoded = ChunkCordSnapshot.fromByteArray(snapshot.toByteArray())
        val decodedFirstKey = decoded.citadels[0].components.single().key
        val decodedSecondKey = decoded.citadels[1].components.single().key

        assertSame(decodedFirstKey, decodedSecondKey)
    }

    @Test
    fun `snapshot dto serializes without type manager`() {
        val world = UUID.randomUUID()
        val packedPosition = ChunkCord.packPosition(15, 319, 0)
        val payload = byteArrayOf(4, 5, 6)
        val snapshot = ChunkCordSnapshot(
            WXZCord(world, -10, 23),
            listOf(
                CitadelSnapshot(
                    packedPosition,
                    listOf(SerializedComponent(INT_KEY, payload))
                )
            )
        )

        val decoded = ChunkCordSnapshot.fromByteArray(snapshot.toByteArray())
        val decodedCitadel = decoded.citadels.single()
        val decodedComponent = decodedCitadel.components.single()

        assertEquals(world, decoded.location.world)
        assertEquals(-10, decoded.location.x)
        assertEquals(23, decoded.location.z)
        assertEquals(packedPosition, decodedCitadel.packedPosition)
        assertEquals(INT_KEY, decodedComponent.key)
        assertContentEquals(payload, decodedComponent.payload)
    }

    @Test
    fun `serializes coordinates`() {
        val coordinates = WXZCord(UUID.randomUUID(), -12, 34)

        val decoded = ReadAndWriteAble.readWXZCord(
            ReadAndWriteAble.toByteArray(coordinates)
        )

        assertEquals(coordinates, decoded)
    }

    @Test
    fun `serializes chunk using stable keys across registration order`() {
        val world = UUID.randomUUID()
        val chunk = ChunkCord(WXZCord(world, -3, 7))
        val entity = chunk.putCitadel(0, -64, 15)
        val sourceTypes = TypeManager()
        val sourceOtherType = sourceTypes.registerType(OTHER_KEY, OtherComponent::class.java)
        val sourceIntType = sourceTypes.registerType(INT_KEY, IntComponent::class.java)

        chunk.putComponent(entity, sourceIntType, IntComponent(42))
        chunk.putComponent(entity, sourceOtherType, OtherComponent())

        val targetTypes = TypeManager()
        val targetIntType = targetTypes.registerType(INT_KEY, IntComponent::class.java)
        val targetOtherType = targetTypes.registerType(OTHER_KEY, OtherComponent::class.java)
        val data = ChunkCordSnapshotMapper(sourceTypes).snapshot(chunk).toByteArray()
        val decoded = ChunkCordSnapshotMapper(targetTypes).restore(
            ChunkCordSnapshot.fromByteArray(data)
        )
        val decodedEntity = assertNotNull(decoded.getCitadel(0, -64, 15))
        val decodedComponent = assertNotNull(decoded.getComponent(decodedEntity, targetIntType))

        assertEquals(world, decoded.location.world)
        assertEquals(-3, decoded.location.x)
        assertEquals(7, decoded.location.z)
        assertNotEquals(entity.id, decodedEntity.id)
        assertEquals(entity.packedPosition, decodedEntity.packedPosition)
        assertEquals(42, decodedComponent.value)
        assertNotNull(decoded.getComponent(decodedEntity, targetOtherType))
    }

    @Test
    fun `preserves unknown component until its type is registered again`() {
        val chunk = ChunkCord(WXZCord(UUID.randomUUID(), 4, -8))
        val entity = chunk.putCitadel(3, 12, 9)
        val sourceTypes = TypeManager()
        val sourceType = sourceTypes.registerType(INT_KEY, IntComponent::class.java)

        chunk.putComponent(entity, sourceType, IntComponent(73))

        val sourceData = ChunkCordSnapshotMapper(sourceTypes).snapshot(chunk).toByteArray()
        val unavailableTypes = TypeManager()
        val unavailableMapper = ChunkCordSnapshotMapper(unavailableTypes)
        val opaqueChunk = unavailableMapper.restore(ChunkCordSnapshot.fromByteArray(sourceData))
        val opaqueEntity = assertNotNull(opaqueChunk.getCitadel(3, 12, 9))

        assertFalse(opaqueChunk.isDirty)
        opaqueChunk.forEachComponent(opaqueEntity) { _, _ -> error("Unknown type was decoded") }
        assertNull(unavailableTypes.getType(INT_KEY))
        val firstExplicitType = unavailableTypes.registerType(OTHER_KEY, OtherComponent::class.java)
        assertEquals(0, firstExplicitType.id.toInt())

        val passthroughData = unavailableMapper.snapshot(opaqueChunk).toByteArray()
        assertContentEquals(sourceData, passthroughData)

        val restoredTypes = TypeManager()
        val restoredType = restoredTypes.registerType(INT_KEY, IntComponent::class.java)
        val restoredChunk = ChunkCordSnapshotMapper(restoredTypes).restore(
            ChunkCordSnapshot.fromByteArray(passthroughData)
        )
        val restoredEntity = assertNotNull(restoredChunk.getCitadel(3, 12, 9))
        val restoredComponent = assertNotNull(
            restoredChunk.getComponent(restoredEntity, restoredType)
        )

        assertEquals(73, restoredComponent.value)
        assertFalse(restoredChunk.isDirty)
    }

    @Test
    fun `removes opaque components with their owner or all owner components`() {
        val chunk = ChunkCord(WXZCord(UUID.randomUUID(), 1, 2))
        val sourceTypes = TypeManager()
        val sourceType = sourceTypes.registerType(INT_KEY, IntComponent::class.java)
        val retainedEntity = chunk.putCitadel(1, 20, 2)
        val removedEntity = chunk.putCitadel(4, 21, 5)

        chunk.putComponent(retainedEntity, sourceType, IntComponent(11))
        chunk.putComponent(removedEntity, sourceType, IntComponent(22))

        val unavailableTypes = TypeManager()
        val unavailableMapper = ChunkCordSnapshotMapper(unavailableTypes)
        val opaqueChunk = unavailableMapper.restore(
            ChunkCordSnapshot.fromByteArray(
                ChunkCordSnapshotMapper(sourceTypes).snapshot(chunk).toByteArray()
            )
        )
        val opaqueRetainedEntity = assertNotNull(opaqueChunk.getCitadel(1, 20, 2))
        assertEquals(listOf(INT_KEY, INT_KEY), opaqueChunk.captureOpaqueComponents().map { it.key })

        opaqueChunk.removeAllComponents(opaqueRetainedEntity)
        assertEquals(listOf(INT_KEY), opaqueChunk.captureOpaqueComponents().map { it.key })
        assertNotNull(opaqueChunk.removeCitadel(4, 21, 5))
        assertTrue(opaqueChunk.captureOpaqueComponents().isEmpty())

        val restoredTypes = TypeManager()
        val restoredType = restoredTypes.registerType(INT_KEY, IntComponent::class.java)
        val restoredChunk = ChunkCordSnapshotMapper(restoredTypes).restore(
            ChunkCordSnapshot.fromByteArray(
                unavailableMapper.snapshot(opaqueChunk).toByteArray()
            )
        )
        val restoredRetainedEntity = assertNotNull(restoredChunk.getCitadel(1, 20, 2))

        assertNull(restoredChunk.getComponent(restoredRetainedEntity, restoredType))
        assertNull(restoredChunk.getCitadel(4, 21, 5))
    }

    @Test
    fun `removeComponent also removes opaque data for its key`() {
        val sourceTypes = TypeManager()
        val sourceType = sourceTypes.registerType(INT_KEY, IntComponent::class.java)
        val chunk = ChunkCord(WXZCord(UUID.randomUUID(), 0, 0))
        val entity = chunk.putCitadel(2, 30, 4)
        chunk.putComponent(entity, sourceType, IntComponent(31))

        val targetTypes = TypeManager()
        val targetMapper = ChunkCordSnapshotMapper(targetTypes)
        val opaqueChunk = targetMapper.restore(
            ChunkCordSnapshot.fromByteArray(
                ChunkCordSnapshotMapper(sourceTypes).snapshot(chunk).toByteArray()
            )
        )
        val opaqueEntity = assertNotNull(opaqueChunk.getCitadel(2, 30, 4))
        val targetType = targetTypes.registerType(INT_KEY, IntComponent::class.java)

        assertNull(opaqueChunk.removeComponent(opaqueEntity, targetType))

        val restoredChunk = targetMapper.restore(
            ChunkCordSnapshot.fromByteArray(targetMapper.snapshot(opaqueChunk).toByteArray())
        )
        val restoredEntity = assertNotNull(restoredChunk.getCitadel(2, 30, 4))
        assertNull(restoredChunk.getComponent(restoredEntity, targetType))
    }

    @Test
    fun `registers and gets component types explicitly`() {
        val types = TypeManager()
        val registered = types.registerType(INT_KEY, IntComponent::class.java)

        assertSame(registered, types.registerType(INT_KEY, IntComponent::class.java))
        assertSame(registered, types.getType(INT_KEY))
        assertSame(registered, types.getType(IntComponent::class.java))
        assertFailsWith<IllegalArgumentException> {
            types.registerType(INT_KEY, OtherComponent::class.java)
        }
        assertFailsWith<IllegalArgumentException> {
            types.registerType(Key("test", "renamed-int"), IntComponent::class.java)
        }
    }

    @Test
    fun `truncated and oversized component payloads survive restoration with their neighbors`() {
        val location = WXZCord(UUID.randomUUID(), 0, 0)
        val packedPosition = ChunkCord.packPosition(0, 0, 0)
        val unknownPayload = byteArrayOf(9, 8, 7)
        val types = TypeManager()
        val intType = types.registerType(INT_KEY, IntComponent::class.java)
        val otherType = types.registerType(OTHER_KEY, OtherComponent::class.java)
        for (payload in listOf(byteArrayOf(1, 2), byteArrayOf(1, 2, 3, 4, 5))) {
            val corrupted = ArrayList<CorruptedComponentPayload>()
            val mapper = ChunkCordSnapshotMapper(types, corrupted::add)
            val components = listOf(
                SerializedComponent(INT_KEY, payload),
                SerializedComponent(OTHER_KEY, byteArrayOf()),
                SerializedComponent(UNKNOWN_KEY, unknownPayload)
            )
            val snapshot = ChunkCordSnapshot(location, listOf(CitadelSnapshot(packedPosition, components)))

            val restored = mapper.restore(snapshot)
            val entity = assertNotNull(restored.getCitadel(0, 0, 0))

            assertFalse(restored.isDirty)
            assertNull(restored.getComponent(entity, intType))
            assertNotNull(restored.getComponent(entity, otherType))
            val saved = mapper.snapshot(restored).citadels.single().components.associateBy { it.key }
            assertEquals(setOf(INT_KEY, OTHER_KEY, UNKNOWN_KEY), saved.keys)
            assertContentEquals(payload, saved.getValue(INT_KEY).payload)
            assertContentEquals(unknownPayload, saved.getValue(UNKNOWN_KEY).payload)
            val diagnostic = corrupted.single()
            assertEquals(location, diagnostic.location)
            assertEquals(packedPosition, diagnostic.packedPosition)
            assertEquals(INT_KEY, diagnostic.key)
            assertTrue(diagnostic.cause is IOException)
        }
    }

    @Test
    fun `a failing reader and diagnostic leave the bytes available to a compatible reader`() {
        val types = TypeManager()
        val type = types.registerType(INT_KEY, CorruptibleComponent::class.java)
        val corrupted = ArrayList<CorruptedComponentPayload>()
        val mapper = ChunkCordSnapshotMapper(types) {
            corrupted.add(it)
            throw IllegalStateException("diagnostic failed")
        }
        val payload = IntComponent(-17).toByteArray()
        val snapshot = ChunkCordSnapshot(
            WXZCord(UUID.randomUUID(), 0, 0),
            listOf(
                CitadelSnapshot(
                    ChunkCord.packPosition(0, 0, 0),
                    listOf(SerializedComponent(INT_KEY, payload))
                )
            )
        )

        val restored = mapper.restore(snapshot)
        val entity = assertNotNull(restored.getCitadel(0, 0, 0))

        assertNull(restored.getComponent(entity, type))
        assertFalse(restored.isDirty)
        assertTrue(corrupted.single().cause is IllegalArgumentException)
        val saved = mapper.snapshot(restored)
        val retained = saved.citadels.single().components.single()
        assertEquals(INT_KEY, retained.key)
        assertContentEquals(payload, retained.payload)

        val compatibleTypes = TypeManager()
        val compatibleType = compatibleTypes.registerType(INT_KEY, IntComponent::class.java)
        val compatibleMapper = ChunkCordSnapshotMapper(compatibleTypes)
        val recovered = compatibleMapper.restore(ChunkCordSnapshot.fromByteArray(saved.toByteArray()))
        val recoveredEntity = assertNotNull(recovered.getCitadel(0, 0, 0))
        assertEquals(-17, assertNotNull(recovered.getComponent(recoveredEntity, compatibleType)).value)
    }

    @Test
    fun `opaque update restores readable components and retains unresolved payloads`() {
        val world = UUID.randomUUID()
        val packedPosition = ChunkCord.packPosition(4, 50, 6)
        val unreadablePayload = byteArrayOf(1, 2)
        val unknownPayload = byteArrayOf(4, 3, 2, 1)
        val snapshot = ChunkCordSnapshot(
            WXZCord(world, 7, -9),
            listOf(
                CitadelSnapshot(
                    packedPosition,
                    listOf(
                        SerializedComponent(INT_KEY, IntComponent(73).toByteArray()),
                        SerializedComponent(CORRUPT_KEY, unreadablePayload),
                        SerializedComponent(UNKNOWN_KEY, unknownPayload)
                    )
                )
            )
        )
        val types = TypeManager()
        val corrupted = ArrayList<CorruptedComponentPayload>()
        val mapper = ChunkCordSnapshotMapper(types, corrupted::add)
        val chunk = mapper.restore(snapshot)
        val entity = assertNotNull(chunk.getCitadel(4, 50, 6))

        assertEquals(
            setOf(INT_KEY, CORRUPT_KEY, UNKNOWN_KEY),
            chunk.captureOpaqueComponents().map { it.key }.toSet()
        )

        val intType = types.registerType(INT_KEY, IntComponent::class.java)
        types.registerType(CORRUPT_KEY, CorruptibleComponent::class.java)
        val candidates = mapper.captureOpaqueComponents(chunk)
        val resolutions = mapper.decodeOpaqueComponents(candidates)

        val result = mapper.applyOpaqueComponents(chunk, resolutions)

        assertTrue(chunk.isDirty)
        assertEquals(OpaqueUpdateResult(restored = 1, unresolved = 2), result)
        assertSame(entity, chunk.getCitadel(4, 50, 6))
        assertEquals(73, assertNotNull(chunk.getComponent(entity, intType)).value)
        assertEquals(setOf(CORRUPT_KEY, UNKNOWN_KEY), chunk.captureOpaqueComponents().map { it.key }.toSet())
        assertEquals(CORRUPT_KEY, corrupted.single().key)

        val saved = mapper.snapshot(chunk).citadels.single().components.associateBy { it.key }
        assertEquals(setOf(INT_KEY, CORRUPT_KEY, UNKNOWN_KEY), saved.keys)
        assertContentEquals(unreadablePayload, saved.getValue(CORRUPT_KEY).payload)
        assertContentEquals(unknownPayload, saved.getValue(UNKNOWN_KEY).payload)
    }

    @Test
    fun `opaque update skips readable and unreadable candidates changed before apply`() {
        val packedPosition = ChunkCord.packPosition(2, 30, 4)
        val types = TypeManager()
        val corrupted = ArrayList<CorruptedComponentPayload>()
        val mapper = ChunkCordSnapshotMapper(types, corrupted::add)
        val chunk = mapper.restore(
            ChunkCordSnapshot(
                WXZCord(UUID.randomUUID(), 0, 0),
                listOf(
                    CitadelSnapshot(
                        packedPosition,
                        listOf(
                            SerializedComponent(INT_KEY, IntComponent(31).toByteArray()),
                            SerializedComponent(CORRUPT_KEY, byteArrayOf(1, 2))
                        )
                    )
                )
            )
        )
        val entity = assertNotNull(chunk.getCitadel(2, 30, 4))
        val candidates = mapper.captureOpaqueComponents(chunk)
        val intType = types.registerType(INT_KEY, IntComponent::class.java)
        val corruptType = types.registerType(CORRUPT_KEY, CorruptibleComponent::class.java)
        val resolutions = mapper.decodeOpaqueComponents(candidates)

        val original = candidates.single { it.key == INT_KEY }.component
        assertNull(chunk.removeComponent(entity, intType))
        chunk.putOpaqueComponent(entity, original)
        val replacement = CorruptibleComponent(41)
        chunk.putComponent(entity, corruptType, replacement)
        chunk.resetDirty()

        assertEquals(
            OpaqueUpdateResult(skipped = 2),
            mapper.applyOpaqueComponents(chunk, resolutions)
        )
        assertFalse(chunk.isDirty)
        assertSame(original, chunk.captureOpaqueComponents().single().component)
        assertNull(chunk.getComponent(entity, intType))
        assertSame(replacement, chunk.getComponent(entity, corruptType))
        assertTrue(corrupted.isEmpty())
    }

    @Test
    fun `infrastructure failure rejects the entire opaque batch before any changes`() {
        val snapshot = ChunkCordSnapshot(
            WXZCord(UUID.randomUUID(), 0, 0),
            listOf(
                CitadelSnapshot(
                    ChunkCord.packPosition(2, 30, 4),
                    listOf(
                        SerializedComponent(INT_KEY, IntComponent(31).toByteArray()),
                        SerializedComponent(CORRUPT_KEY, byteArrayOf(1, 2)),
                        SerializedComponent(INFRASTRUCTURE_KEY, byteArrayOf())
                    )
                )
            )
        )
        val types = TypeManager()
        val corrupted = ArrayList<CorruptedComponentPayload>()
        val mapper = ChunkCordSnapshotMapper(types, corrupted::add)
        val chunk = mapper.restore(snapshot)
        val entity = assertNotNull(chunk.getCitadel(2, 30, 4))
        val intType = types.registerType(INT_KEY, IntComponent::class.java)
        types.registerType(CORRUPT_KEY, CorruptibleComponent::class.java)
        types.registerType(INFRASTRUCTURE_KEY, RequiredArgumentComponent::class.java)
        val resolutions = mapper.decodeOpaqueComponents(mapper.captureOpaqueComponents(chunk))

        assertFailsWith<IOException> { mapper.applyOpaqueComponents(chunk, resolutions) }

        assertFalse(chunk.isDirty)
        assertNull(chunk.getComponent(entity, intType))
        assertTrue(corrupted.isEmpty())
        assertContentEquals(snapshot.toByteArray(), mapper.snapshot(chunk).toByteArray())
    }

    @Test
    fun `component construction failure still aborts chunk restoration`() {
        val types = TypeManager()
        types.registerType(INFRASTRUCTURE_KEY, RequiredArgumentComponent::class.java)
        val snapshot = ChunkCordSnapshot(
            WXZCord(UUID.randomUUID(), 0, 0),
            listOf(
                CitadelSnapshot(
                    ChunkCord.packPosition(0, 0, 0),
                    listOf(SerializedComponent(INFRASTRUCTURE_KEY, byteArrayOf()))
                )
            )
        )

        assertFailsWith<IOException> {
            ChunkCordSnapshotMapper(types).restore(snapshot)
        }
    }

    @Test
    fun `does not serialize runtime citadel ids`() {
        val chunk = ChunkCord(WXZCord(UUID.randomUUID(), -5, 6))
        val sourceEntity = chunk.putCitadel(6, 70, 8)
        val mapper = ChunkCordSnapshotMapper(TypeManager())
        val snapshot = ChunkCordSnapshot.fromByteArray(mapper.snapshot(chunk).toByteArray())

        val firstEntity = assertNotNull(mapper.restore(snapshot).getCitadel(6, 70, 8))
        val secondEntity = assertNotNull(mapper.restore(snapshot).getCitadel(6, 70, 8))

        assertNotEquals(sourceEntity.id, firstEntity.id)
        assertNotEquals(firstEntity.id, secondEntity.id)
        assertEquals(sourceEntity.packedPosition, firstEntity.packedPosition)
        assertEquals(firstEntity.packedPosition, secondEntity.packedPosition)
    }

    @Test
    fun `reads and writes original v1 bytes with a component payload`() {
        val bytes = (
            "4643584300000001" +                   // FCXC, version 1
            "00112233445566778899aabbccddeeff" +   // world UUID
            "fffffffe00000003" +                   // chunk (-2, 3)
            "000000010000012300000001" +           // one citadel at 0x123, one component
            "0004746573740003696e74" +             // UTF keys "test", "int"
            "0000000401020304"                     // payload size and bytes
        ).hexToByteArray()
        val snapshot = ChunkCordSnapshot.fromByteArray(bytes)
        assertEquals(WXZCord(UUID.fromString("00112233-4455-6677-8899-aabbccddeeff"), -2, 3), snapshot.location)
        val citadel = snapshot.citadels.single()
        assertEquals(0x123, citadel.packedPosition)
        val component = citadel.components.single()
        assertEquals(INT_KEY, component.key)
        assertContentEquals(byteArrayOf(1, 2, 3, 4), component.payload)
        assertContentEquals(bytes, snapshot.toByteArray())
    }

    @Test
    fun `version one record contains position but no runtime id`() {
        val chunk = ChunkCord(WXZCord(UUID.randomUUID(), 2, -4))
        val entity = chunk.putCitadel(6, 70, 8)

        val data = ChunkCordSnapshotMapper(TypeManager()).snapshot(chunk).toByteArray()
        val buffer = ByteBuffer.wrap(data)

        assertEquals(1, buffer.getInt(CHUNK_VERSION_OFFSET))
        assertEquals(SINGLE_EMPTY_CITADEL_SIZE, data.size)
        assertEquals(entity.packedPosition, buffer.getInt(FIRST_CITADEL_POSITION_OFFSET))
        assertEquals(0, buffer.getInt(FIRST_COMPONENT_COUNT_OFFSET))
    }

    @Test
    fun `serializes packed positions at both world corners`() {
        val chunk = ChunkCord(WXZCord(UUID.randomUUID(), 0, 0))
        chunk.putCitadel(0, -64, 0)
        chunk.putCitadel(15, 319, 15)
        val mapper = ChunkCordSnapshotMapper(TypeManager())

        val decoded = mapper.restore(
            ChunkCordSnapshot.fromByteArray(mapper.snapshot(chunk).toByteArray())
        )

        assertNotNull(decoded.getCitadel(0, -64, 0))
        assertNotNull(decoded.getCitadel(15, 319, 15))
        assertEquals(2, decoded.size)
    }

    @Test
    fun `rejects invalid packed position in serialized chunk`() {
        val chunk = ChunkCord(WXZCord(UUID.randomUUID(), 0, 0))
        chunk.putCitadel(0, -64, 0)
        val snapshot = ChunkCordSnapshotMapper(TypeManager()).snapshot(chunk)

        for (invalidPosition in listOf(-1, ChunkCord.POSITION_COUNT)) {
            val invalidData = snapshot.toByteArray().copyOf()
            ByteBuffer.wrap(invalidData).putInt(
                FIRST_CITADEL_POSITION_OFFSET,
                invalidPosition
            )

            assertFailsWith<IOException> {
                ChunkCordSnapshot.fromByteArray(invalidData)
            }
        }
    }

    private class IntComponent(
        override var value: Int = 0
    ) : Component<ReadableTestValue>(), ReadableTestValue {
        override val readable: ReadableTestValue get() = this
        var writeFailure: Exception? = null

        override fun write(output: DataOutput) {
            output.writeInt(value)
            writeFailure?.let { throw it }
        }

        override fun read(input: DataInput) {
            value = input.readInt()
        }
    }

    private class OtherComponent : Component<ReadableComponent>(), ReadableComponent {
        override val readable: ReadableComponent get() = this
        override fun write(output: DataOutput) = Unit

        override fun read(input: DataInput) = Unit
    }

    private class CorruptibleComponent(
        override var value: Int = 0
    ) : Component<ReadableTestValue>(), ReadableTestValue {
        override val readable: ReadableTestValue get() = this
        override fun write(output: DataOutput) {
            output.writeInt(value)
        }

        override fun read(input: DataInput) {
            value = input.readInt()
            require(value >= 0) { "Unsupported negative value" }
        }
    }

    private class RequiredArgumentComponent(
        private val value: Int
    ) : Component<ReadableComponent>(), ReadableComponent {
        override val readable: ReadableComponent get() = this
        override fun write(output: DataOutput) {
            output.writeInt(value)
        }

        override fun read(input: DataInput) {
            input.readInt()
        }
    }

    private companion object {
        const val CHUNK_VERSION_OFFSET = 4
        const val FIRST_CITADEL_POSITION_OFFSET = 36
        const val FIRST_COMPONENT_COUNT_OFFSET = 40
        const val SINGLE_EMPTY_CITADEL_SIZE = 44
        val INT_KEY = Key("test", "int")
        val OTHER_KEY = Key("test", "other")
        val CORRUPT_KEY = Key("test", "corrupt")
        val INFRASTRUCTURE_KEY = Key("test", "infrastructure")
        val UNKNOWN_KEY = Key("test", "unknown")
    }
}
