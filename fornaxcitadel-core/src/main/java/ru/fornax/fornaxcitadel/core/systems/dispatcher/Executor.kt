package ru.fornax.fornaxcitadel.core.systems.dispatcher

/**
 * Executes an authorized action against the current state and reports its outcome to the source
 * when it supports feedback. Return true after committing the action so the dispatcher can publish it.
 */
fun interface Executor<in S : Any, in A : Action> {
    fun execute(source: S, action: A): Boolean
}
