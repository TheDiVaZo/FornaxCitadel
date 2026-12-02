package ru.fornax.fornaxcitadel.modules.health;

import kotlin.Unit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.fornax.fornaxcitadel.core.citadel.CitadelKind;
import ru.fornax.fornaxcitadel.core.citadel.ReadableCitadelKind;
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade;
import ru.fornax.fornaxcitadel.core.facade.CitadelHandle;
import ru.fornax.fornaxcitadel.core.facade.ReadableHandle;
import ru.fornax.fornaxcitadel.core.systems.dispatcher.SystemSource;
import ru.fornax.fornaxcitadel.core.util.Key;

import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Applies authorized, modified damage on the owning game thread. Use currentHealth for read-only HP queries.
 * The dispatcher publishes the action event after successful execution.
 */
public final class HealthService {
    public enum DamageResult { DAMAGED, REMOVED, FAILED }

    private final CitadelFacade citadels;
    private final MaturationService maturation;
    private final Map<Key, HealthDefinition> definitions = new HashMap<>();
    private List<DamageModifier> modifiers = List.of();

    public HealthService(@NotNull CitadelFacade citadels, @NotNull MaturationService maturation) {
        this.citadels = Objects.requireNonNull(citadels, "citadels");
        this.maturation = Objects.requireNonNull(maturation, "maturation");
    }

    /** Replaces live settings without changing saved HP or marking any chunks dirty. */
    public void registerDefinition(@NotNull Key key, @NotNull HealthDefinition definition) {
        definitions.put(Objects.requireNonNull(key, "key"), Objects.requireNonNull(definition, "definition"));
    }

    @Nullable
    public HealthDefinition findDefinition(@NotNull Key key) { return definitions.get(key); }

    public boolean unregisterDefinition(@NotNull Key key) { return definitions.remove(key) != null; }

    public boolean isInvulnerable(@NotNull Key key) {
        HealthDefinition definition = findDefinition(key);
        return definition != null && definition.getInvulnerable();
    }

    public boolean isInvulnerable(@NotNull ReadableHandle citadel) {
        HealthDefinition definition = definitionOf(citadel);
        return definition != null && definition.getInvulnerable();
    }

    @Nullable
    public Double maxHealth(@NotNull ReadableHandle citadel) {
        HealthDefinition definition = definitionOf(citadel);
        return definition == null ? null : definition.getMaxHealth();
    }

    /**
     * Returns saved HP, or the current maximum when Health has not been created yet.
     * Does not create a component, clamp saved HP or dirty storage. Unavailable/foreign handles return null.
     */
    @Nullable
    public Double currentHealth(@NotNull ReadableHandle citadel) {
        if (!citadels.isCurrent(citadel)) return null;
        ReadableHealth component = citadel.getComponent(Health.class);
        if (component != null) return component.getHealth();
        return maxHealth(citadel);
    }

    /**
     * Appends a read-only modifier. Duplicate instances are ignored.
     * A damage calculation uses the registration snapshot from its start.
     */
    public void registerModifier(@NotNull DamageModifier modifier) {
        addModifier(modifier, modifiers.size());
    }

    /** Places a modifier ahead of previously registered damage rules. */
    public void registerFirstModifier(@NotNull DamageModifier modifier) {
        addModifier(modifier, 0);
    }

    private void addModifier(DamageModifier modifier, int index) {
        Objects.requireNonNull(modifier, "modifier");
        for (DamageModifier existing : modifiers) {
            if (existing == modifier) return;
        }
        List<DamageModifier> updated = new ArrayList<>(modifiers);
        updated.add(index, modifier);
        modifiers = List.copyOf(updated);
    }

    /**
     * Removes only the supplied instance, returning false if it is not registered.
     * Calculations already in progress retain their original chain; later calculations see the removal.
     * Registering the instance again appends it to the end of the chain.
     */
    public boolean unregisterModifier(@NotNull DamageModifier modifier) {
        Objects.requireNonNull(modifier, "modifier");
        for (int i = 0; i < modifiers.size(); i++) {
            if (modifiers.get(i) == modifier) {
                List<DamageModifier> updated = new ArrayList<>(modifiers);
                updated.remove(i);
                modifiers = List.copyOf(updated);
                return true;
            }
        }
        return false;
    }

    /**
     * Applies already-authorized damage with the system source, including all common modifiers.
     * External requests must pass through the action pipeline.
     */
    public boolean damage(@NotNull CitadelHandle citadel, double damage) {
        return damage(citadel, damage, SystemSource.INSTANCE);
    }

    /** Calculates all modifiers before editing health; calculation failures leave storage untouched. */
    public boolean damage(@NotNull CitadelHandle citadel, double damage, @NotNull Object source) {
        return damageResult(citadel, damage, source) != DamageResult.FAILED;
    }

    private DamageResult damageResult(@NotNull CitadelHandle citadel, double damage, @NotNull Object source) {
        Objects.requireNonNull(citadel, "citadel");
        Objects.requireNonNull(source, "source");
        if (!Double.isFinite(damage) || damage < 0.0) {
            throw new IllegalArgumentException("Damage must be finite and non-negative: " + damage);
        }
        if (!citadels.isCurrent(citadel)) return DamageResult.FAILED;
        HealthDefinition definition = definitionOf(citadel);
        if (definition != null && definition.getInvulnerable()) return DamageResult.FAILED;
        ReadableHealth component = citadel.getComponent(Health.class);
        Double maximum = definition == null ? null : definition.getMaxHealth();
        Double initialHealth = component == null ? maximum : Double.valueOf(component.getHealth());
        if (initialHealth != null) requireValidHealth(initialHealth);

        double modifiedDamage = damage;
        List<DamageModifier> currentModifiers = modifiers;
        for (DamageModifier modifier : currentModifiers) {
            modifiedDamage = modifier.getDamage(source, citadel, modifiedDamage);
            if (!Double.isFinite(modifiedDamage) || modifiedDamage < 0.0) {
                throw new IllegalStateException("Damage modifier " + modifier.getClass().getName()
                        + " returned invalid damage: " + modifiedDamage);
            }
        }
        // An authorized hit also removes a reinforcement with no health or configured maximum.
        if (initialHealth == null || initialHealth == 0.0) {
            return removeCitadel(citadel);
        }
        if (modifiedDamage == 0.0) return DamageResult.FAILED;
        double storedHealth = maximum == null ? initialHealth : Math.min(initialHealth, maximum);
        double availableHealth = storedHealth;
        if (maximum != null) {
            availableHealth = availableHealth(storedHealth, maximum, maturation.progress(citadel));
        }
        // An immature target can break early. Surviving hits spend only the damage actually dealt.
        double remainingHealth = modifiedDamage >= availableHealth ? 0.0 : storedHealth - modifiedDamage;
        if (remainingHealth == initialHealth) return DamageResult.FAILED;
        if (component == null) {
            if (remainingHealth == 0.0) return removeCitadel(citadel);
            citadel.putComponent(Health.class, new Health(remainingHealth));
            return DamageResult.DAMAGED;
        }
        boolean edited = citadel.editComponent(Health.class, health -> {
            health.setHealth(remainingHealth);
            return Unit.INSTANCE;
        });
        if (!edited) return DamageResult.FAILED;
        if (remainingHealth == 0.0) {
            return removeCitadel(citadel);
        }
        return DamageResult.DAMAGED;
    }

    /** HP that can withstand a hit at this stage of linear maturation, after prior damage. */
    public static double availableHealth(double storedHealth, double maximum, double progress) {
        double current = Math.min(storedHealth, maximum);
        if (progress >= 1.0) return current;
        return Math.max(0.0, maximum * progress - (maximum - current));
    }

    /** Applies an authorized action to its current, loaded target on the owning thread. */
    public boolean onDamage(@NotNull Object source, @NotNull DamageAction action) {
        return applyDamage(source, action) != DamageResult.FAILED;
    }

    @NotNull
    public DamageResult applyDamage(@NotNull Object source, @NotNull DamageAction action) {
        CitadelHandle citadel = citadels.findAvailableProtecting(action.getPosition());
        if (citadel == null) return DamageResult.FAILED;
        if (action.getMode() == DamageAction.Mode.DESTROY) {
            return removeCitadel(citadel);
        }
        return damageResult(citadel, action.getDamage(), source);
    }

    private DamageResult removeCitadel(CitadelHandle citadel) {
        return citadels.removeCitadel(citadel) ? DamageResult.REMOVED : DamageResult.FAILED;
    }

    @Nullable
    private HealthDefinition definitionOf(ReadableHandle citadel) {
        ReadableCitadelKind kind = citadel.getComponent(CitadelKind.class);
        return kind == null ? null : findDefinition(kind.getDefinitionKey());
    }

    private static void requireValidHealth(double health) {
        if (!Double.isFinite(health) || health < 0.0) {
            throw new IllegalStateException("Health must be finite and non-negative");
        }
    }
}
