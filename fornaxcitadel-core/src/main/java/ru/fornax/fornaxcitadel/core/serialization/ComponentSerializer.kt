package ru.fornax.fornaxcitadel.core.serialization

import ru.fornax.fornaxcitadel.core.component.Component
import ru.fornax.fornaxcitadel.core.component.ComponentType
import ru.fornax.fornaxcitadel.core.component.SerializedComponent
import ru.fornax.fornaxcitadel.core.storage.ImmutablePayload
import ru.fornax.fornaxcitadel.core.util.InvalidKeyException
import ru.fornax.fornaxcitadel.core.util.Key
import java.io.DataInput
import java.io.DataOutput
import java.io.IOException

sealed interface ComponentDecodeResult {
    data class Decoded(
        val type: ComponentType<out Component<*>>,
        val component: Component<*>
    ) : ComponentDecodeResult

    data object Unknown : ComponentDecodeResult

    data class Corrupted(
        val cause: Throwable
    ) : ComponentDecodeResult

    data class InfrastructureFailure(
        val cause: Throwable
    ) : ComponentDecodeResult
}

object ComponentSerializer {
    fun encode(
        type: ComponentType<*>,
        component: Component<*>
    ): SerializedComponent {
        if (!type.componentClass.isInstance(component)) {
            throw IllegalArgumentException(
                "Component ${component.javaClass.name} does not match type ${type.componentClass.name}"
            )
        }
        return SerializedComponent(type.key, ImmutablePayload.encode(component))
    }

    @Throws(IOException::class)
    fun write(component: SerializedComponent, output: DataOutput) {
        output.writeUTF(component.key.namespace)
        output.writeUTF(component.key.key)
        output.writeInt(component.payloadData.size)
        component.payloadData.writeTo(output)
    }

    @Throws(IOException::class)
    fun read(input: DataInput): SerializedComponent {
        return read(input) { it }
    }

    @Throws(IOException::class)
    internal fun read(
        input: DataInput,
        canonicalizeKey: (Key) -> Key
    ): SerializedComponent {
        val namespace = input.readUTF()
        val value = input.readUTF()
        val parsedKey = try {
            Key(namespace, value)
        } catch (exception: InvalidKeyException) {
            throw IOException("Invalid component key $namespace:${value}", exception)
        }
        val key = canonicalizeKey(parsedKey)
        val dataSize = input.readInt()
        return SerializedComponent(key, readData(input, dataSize))
    }

    @Throws(IOException::class)
    fun <T : Component<*>> decode(
        component: SerializedComponent,
        type: ComponentType<T>
    ): T {
        if (component.key != type.key) {
            throw IOException("Component key ${component.key} does not match type ${type.key}")
        }

        return decode(component.payloadData, type)
    }

    @Throws(IOException::class)
    fun <T : Component<*>> decode(
        payload: ImmutablePayload,
        type: ComponentType<T>
    ): T {
        val value = createComponent(type)
        payload.readInto(value)
        return value
    }

    fun decodeSafely(
        component: SerializedComponent,
        type: ComponentType<out Component<*>>?
    ): ComponentDecodeResult {
        if (type == null) return ComponentDecodeResult.Unknown

        if (component.key != type.key) {
            return ComponentDecodeResult.InfrastructureFailure(
                IOException(
                    "Component key ${component.key} does not match type ${type.key}"
                )
            )
        }

        val value = try {
            createUntypedComponent(type)
        } catch (exception: IOException) {
            return ComponentDecodeResult.InfrastructureFailure(exception)
        } catch (exception: LinkageError) {
            return ComponentDecodeResult.InfrastructureFailure(exception)
        }

        return try {
            component.payloadData.readInto(value)
            ComponentDecodeResult.Decoded(type, value)
        } catch (exception: IOException) {
            ComponentDecodeResult.Corrupted(exception)
        } catch (exception: RuntimeException) {
            ComponentDecodeResult.Corrupted(exception)
        } catch (exception: LinkageError) {
            ComponentDecodeResult.InfrastructureFailure(exception)
        }
    }

    @Suppress("UNCHECKED_CAST")
    @Throws(IOException::class)
    private fun createUntypedComponent(
        type: ComponentType<out Component<*>>
    ): Component<*> {
        return createComponent(type as ComponentType<Component<*>>)
    }

    @Throws(IOException::class)
    private fun <T : Component<*>> createComponent(type: ComponentType<T>): T {
        try {
            val constructor = type.componentClass.getDeclaredConstructor()
            if (!constructor.canAccess(null)) {
                constructor.trySetAccessible()
            }
            return constructor.newInstance()
        } catch (exception: ReflectiveOperationException) {
            throw IOException("Cannot create component ${type.key}", exception)
        } catch (exception: SecurityException) {
            throw IOException("Cannot create component ${type.key}", exception)
        } catch (exception: RuntimeException) {
            throw IOException("Cannot create component ${type.key}", exception)
        }
    }

    @Throws(IOException::class)
    private fun readData(input: DataInput, size: Int): ImmutablePayload {
        if (size !in 0..SerializedComponent.MAX_PAYLOAD_SIZE) {
            throw IOException("Invalid component data size: $size")
        }

        return ImmutablePayload.readFrom(input, size)
    }
}
