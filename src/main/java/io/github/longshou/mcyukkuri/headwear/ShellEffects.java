package io.github.longshou.mcyukkuri.headwear;

import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Shared hollow, chalky shell sound and shell-coloured chip particles ({@code broken.py}: SKIN, CHALK, NACRE)
 * for both worn shells and loose shell items lying on the ground.
 */
public final class ShellEffects {
    private static final DustParticleOptions[] DUST = {
            dust(ShellLife.COLOR_SKIN, 0.72f),
            dust(ShellLife.COLOR_CHALK, 0.72f),
            dust(ShellLife.COLOR_NACRE, 0.68f)
    };
    private static final DustParticleOptions[] SHATTER_DUST = {
            dust(ShellLife.COLOR_SKIN, 0.95f),
            dust(ShellLife.COLOR_CHALK, 0.95f),
            dust(ShellLife.COLOR_NACRE, 0.90f)
    };
    private static final BlockParticleOption CALCITE_CHIP = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.CALCITE.defaultBlockState());

    private ShellEffects() {}

    private static DustParticleOptions dust(int rgb, float size) {
        return new DustParticleOptions(new Vector3f((rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f, (rgb & 255) / 255f), size);
    }

    /** Hollow chalky knock and flying chips at the point a blow meets the shell. */
    public static void knock(ServerLevel level, Vec3 at, Vec3 normal, float amount, float scale, RandomSource random) {
        float volume = ShellLife.hitVolume(amount);
        float pitch = ShellLife.hitPitch(amount, scale, random.nextFloat());
        level.playSound(null, at.x, at.y, at.z, SoundEvents.BONE_BLOCK_HIT, SoundSource.NEUTRAL, volume, pitch);
        if (amount >= 3f) {
            level.playSound(null, at.x, at.y, at.z, SoundEvents.TURTLE_EGG_CRACK, SoundSource.NEUTRAL, volume * 0.55f, pitch * 1.05f);
        }
        int chips = ShellLife.chipCount(amount);
        Vec3 n = normal == null || normal.lengthSqr() < 1e-6 ? new Vec3(0, 1, 0) : normal.normalize();
        Vec3 origin = at.add(n.scale(0.05));
        for (int i = 0; i < chips; i++) {
            var p = DUST[i % DUST.length];
            double ox = (random.nextDouble() - 0.5) * 0.14;
            double oy = (random.nextDouble() - 0.5) * 0.14;
            double oz = (random.nextDouble() - 0.5) * 0.14;
            level.sendParticles(p, origin.x + ox, origin.y + oy, origin.z + oz, 1, n.x * 0.08, n.y * 0.08 + 0.04, n.z * 0.08, 0.06);
        }
        int solid = Math.max(2, chips / 2);
        level.sendParticles(CALCITE_CHIP, origin.x, origin.y, origin.z, solid, 0.08, 0.08, 0.08, 0.12);
    }

    /** Crisp crack heard when the shell crosses into a worse break grade (0->1, 1->2, 2->3). */
    public static void crack(ServerLevel level, Vec3 at, RandomSource random) {
        level.playSound(null, at.x, at.y, at.z, SoundEvents.TURTLE_EGG_CRACK, SoundSource.NEUTRAL,
                0.85f, 0.92f + random.nextFloat() * 0.18f);
    }

    /** Final shatter burst in the shell's colours and hollow breaking sound; no shards remain. */
    public static void shatter(ServerLevel level, Vec3 at, float scale, RandomSource random) {
        float pitch = 0.88f + random.nextFloat() * 0.14f;
        level.playSound(null, at.x, at.y, at.z, SoundEvents.BONE_BLOCK_BREAK, SoundSource.NEUTRAL, 1.25f, pitch);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.TURTLE_EGG_BREAK, SoundSource.NEUTRAL, 1.0f, pitch * 0.95f);
        int count = ShellLife.shatterCount(scale);
        double spread = 0.22 * Math.clamp(scale, 0.45f, 1.4f);
        for (int i = 0; i < count; i++) {
            var p = SHATTER_DUST[i % SHATTER_DUST.length];
            double ox = (random.nextDouble() - 0.5) * spread * 2;
            double oy = (random.nextDouble() - 0.2) * spread * 1.5;
            double oz = (random.nextDouble() - 0.5) * spread * 2;
            level.sendParticles(p, at.x + ox, at.y + oy, at.z + oz, 1, ox * 0.4, 0.12, oz * 0.4, 0.12);
        }
        level.sendParticles(CALCITE_CHIP, at.x, at.y + 0.12 * scale, at.z, 12, spread * 0.8, spread * 0.6, spread * 0.8, 0.18);
    }
}
