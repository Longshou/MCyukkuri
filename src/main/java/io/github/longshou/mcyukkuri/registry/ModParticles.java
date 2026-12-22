package io.github.longshou.mcyukkuri.registry;

import io.github.longshou.mcyukkuri.MCYukkuri;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Mod particle types (currently just the faint muffled-singing note derived from vanilla {@code note}). */
public final class ModParticles {
    public static final DeferredRegister<ParticleType<?>> PARTICLE_TYPES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, MCYukkuri.MOD_ID);
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> MUFFLED_NOTE =
            PARTICLE_TYPES.register("muffled_note", () -> new SimpleParticleType(false));

    private ModParticles() {}
}
