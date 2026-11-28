package ru.fornax.fornaxcitadel.core.systems.dispatcher

/** Receives a completed action synchronously after its executor reports success. */
fun interface EventPublisher<in S : Any> {
    fun publish(source: S, action: Action)
}
