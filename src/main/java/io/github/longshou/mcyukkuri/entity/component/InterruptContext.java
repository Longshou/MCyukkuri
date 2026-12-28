package io.github.longshou.mcyukkuri.entity.component;

import io.github.longshou.mcyukkuri.family.RemainsStem;
import java.util.List;
import java.util.Objects;
import net.minecraft.world.damagesource.DamageSource;

/** Death flags are captured before family.died clears the pregnancy. {@code noRemains}: the body leaves no corpse (BodyLife#died). No persistence or damage math. */
public record InterruptContext(Interrupt reason, DamageSource source,
        boolean stemDepletion, boolean sukkiriExhaustion, List<RemainsStem> stems, boolean noRemains) {
    public InterruptContext {
        Objects.requireNonNull(reason);
        stems = stems == null ? List.of() : List.copyOf(stems);
        if (reason == Interrupt.HURT || reason == Interrupt.DEATH) Objects.requireNonNull(source);
    }

    public static InterruptContext of(Interrupt reason) {
        return new InterruptContext(reason, null, false, false, List.of(), false);
    }
    public static InterruptContext hurt(DamageSource source) {
        return new InterruptContext(Interrupt.HURT, source, false, false, List.of(), false);
    }
    public static InterruptContext death(DamageSource source, boolean stemDepletion, boolean sukkiriExhaustion) {
        return death(source, stemDepletion, sukkiriExhaustion, List.of());
    }
    public static InterruptContext death(DamageSource source, boolean stemDepletion, boolean sukkiriExhaustion, List<RemainsStem> stems) {
        return death(source, stemDepletion, sukkiriExhaustion, stems, false);
    }
    public static InterruptContext death(DamageSource source, boolean stemDepletion, boolean sukkiriExhaustion, List<RemainsStem> stems, boolean noRemains) {
        return new InterruptContext(Interrupt.DEATH, source, stemDepletion, sukkiriExhaustion, stems, noRemains);
    }
}
