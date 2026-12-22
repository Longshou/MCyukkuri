package io.github.longshou.mcyukkuri.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;

/** Faint, half-transparent note drifting softly upward on the listener's side of a wall (Option B). */
public final class MuffledNoteParticle extends TextureSheetParticle {
    private static final float START_ALPHA = 0.34f;

    private MuffledNoteParticle(ClientLevel level, double x, double y, double z, SpriteSet sprites) {
        super(level, x, y, z, 0, 0, 0);
        this.xd = 0;
        this.yd = 0.026;
        this.zd = 0;
        this.quadSize = 0.13f;
        this.lifetime = 32 + this.random.nextInt(15);
        this.hasPhysics = false;
        this.rCol = 0.72f;
        this.gCol = 0.76f;
        this.bCol = 0.80f;
        this.alpha = START_ALPHA;
        this.pickSprite(sprites);
    }

    @Override
    public void tick() {
        super.tick();
        float life = (float) this.age / (float) Math.max(1, this.lifetime);
        this.alpha = START_ALPHA * (1.0f - life);
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    public static final class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public Provider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                       double xd, double yd, double zd) {
            return new MuffledNoteParticle(level, x, y, z, sprites);
        }
    }
}
