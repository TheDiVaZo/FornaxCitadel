package ru.fornax.fornaxcitadel.modules.health

import ru.fornax.fornaxcitadel.core.facade.ReadableHandle

/**
 * Transforms authorized damage on the owning game thread, in registration order.
 * Do not mutate gameplay state, permissions, or live definition settings, including through
 * captured references, other handles, or services. Do not retain the live citadel or its components.
 * Return finite, non-negative damage. Modifier registration changes keep the service's snapshot semantics.
 * HealthService compares the final damage with the strength available at the target's age.
 * HealthService.currentHealth returns saved HP, or maximum HP before the first damaging hit.
 */
fun interface DamageModifier {
    fun getDamage(source: Any, citadel: ReadableHandle, currentDamage: Double): Double
}
