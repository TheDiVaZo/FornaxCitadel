package ru.fornax.fornaxcitadel.core.systems.dispatcher

interface ActionHandler<S, A: Action> {
    fun handle(source: S, action: A): Result

    enum class Result {
        GRANT, // Есть основание разрешить
        DENY, // Запретить действие
        ABSTAIN // Оставляет разрешение другим
    }
}