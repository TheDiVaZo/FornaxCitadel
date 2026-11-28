package ru.fornax.fornaxcitadel.core.systems.dispatcher

fun interface Executor<S, A : Action> {
    fun execute(source: S, action: A): Boolean
}