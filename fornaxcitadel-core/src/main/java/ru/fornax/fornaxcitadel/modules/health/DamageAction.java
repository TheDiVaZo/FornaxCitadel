package ru.fornax.fornaxcitadel.modules.health;

import org.jetbrains.annotations.NotNull;
import ru.fornax.fornaxcitadel.core.citadel.CitadelPosition;
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction;
import ru.fornax.fornaxcitadel.core.util.Key;

import java.util.Objects;
import java.util.UUID;

/** Carries the input damage. HealthService applies the common modifiers once for ordinary hits. */
public final class DamageAction implements CitadelAction {
    public static final Key KEY = Key.key("health:damage");

    /**
     * DESTROY requests immediate removal of the authorized target, independently of its health.
     * Both modes accept finite, non-negative damage amounts.
     */
    public enum Mode { DAMAGE, DESTROY }

    private final CitadelPosition position;
    private final double damage;
    private final Mode mode;

    public DamageAction(@NotNull CitadelPosition position, double damage) {
        this(position, damage, Mode.DAMAGE);
    }

    public DamageAction(@NotNull CitadelPosition position,
                        double damage, @NotNull Mode mode) {
        this.position = Objects.requireNonNull(position, "position");
        if (!Double.isFinite(damage) || damage < 0.0) {
            throw new IllegalArgumentException("Damage must be finite and non-negative: " + damage);
        }
        this.damage = damage;
        this.mode = Objects.requireNonNull(mode, "mode");
    }

    public DamageAction(@NotNull UUID citadelW, int citadelX, int citadelY, int citadelZ, double damage) {
        this(new CitadelPosition(citadelW, citadelX, citadelY, citadelZ), damage);
    }

    @Override
    public @NotNull Key getKey() {
        return KEY;
    }

    @Override
    public @NotNull CitadelPosition getPosition() {
        return position;
    }

    public double getDamage() {
        return damage;
    }

    @NotNull
    public Mode getMode() {
        return mode;
    }
}
