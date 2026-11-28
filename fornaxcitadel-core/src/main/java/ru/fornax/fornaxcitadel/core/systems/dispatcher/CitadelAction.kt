package ru.fornax.fornaxcitadel.core.systems.dispatcher

import ru.fornax.fornaxcitadel.core.citadel.CitadelPosition

interface CitadelAction: Action {
    val position: CitadelPosition
}