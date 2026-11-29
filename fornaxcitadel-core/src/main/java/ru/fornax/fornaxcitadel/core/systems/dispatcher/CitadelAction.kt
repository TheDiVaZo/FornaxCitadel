package ru.fornax.fornaxcitadel.core.systems.dispatcher

import ru.fornax.fornaxcitadel.core.citadel.Position

interface CitadelAction: Action {
    val position: Position
}