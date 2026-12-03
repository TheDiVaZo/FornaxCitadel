package ru.fornax.fornaxcitadel.core.systems.dispatcher

/**
 * Evaluates an access rule without changing the target or its runtime settings.
 * A handler that returns [Result.DENY] reports its reason to the source when it supports feedback.
 */
fun interface ActionHandler<in S : Any, in A : Action> {
    fun handle(source: S, action: A): Result

    enum class Result {
        GRANT, // Есть основание разрешить
        DENY, // Запретить действие
        ABSTAIN // Оставляет разрешение другим
    }
}
