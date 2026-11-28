package ru.fornax.fornaxcitadel.core.systems.dispatcher

interface EventPublisher<S> {
    fun publish(source: S, action: Action)
}