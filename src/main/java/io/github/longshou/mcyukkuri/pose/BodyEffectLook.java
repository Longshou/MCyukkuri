package io.github.longshou.mcyukkuri.pose;

import io.github.longshou.mcyukkuri.motor.geom.Vec;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** World-independent look of an emitted body effect. The caller supplies collision and support. */
public final class BodyEffectLook {
    public static final int AIR_TICKS = 12;
    public static final double FLOOR_LIFT = .004;

    public enum Kind {
        FILLING("textures/effects/leak_splat.png", 600, 100),
        PUDDLE("textures/effects/leak_puddle.png", 1200, 600);

        public final String texture;
        public final int lifetime;
        private final int fadeTicks;

        Kind(String texture, int lifetime, int fadeTicks) {
            this.texture = texture;
            this.lifetime = lifetime;
            this.fadeTicks = fadeTicks;
        }

        public int alpha(long age) { return Math.round(255 * Math.clamp((lifetime - age) / (float) fadeTicks, 0, 1)); }
    }

    public record Shard(Vec velocity, float size) {}

    public static boolean isSqueezeVomit(String reason) {
        return reason != null && (reason.equals("squeeze_vomit") || reason.equals("squeeze_death_vomit"));
    }

    public static int airTicks(String reason) {
        return isSqueezeVomit(reason) ? 28 : AIR_TICKS;
    }

    public static float maxTraceSize(String reason) {
        return isSqueezeVomit(reason) ? 1.15f : 0.6f;
    }

    public static List<Shard> shards(int sourceId, long tick, String reason, float amount, float scale,
                                     Vec direction, int capacity) {
        boolean squeezeDeath = "squeeze_death_vomit".equals(reason);
        boolean squeezeVomit = isSqueezeVomit(reason);
        boolean healthLoss = reason.equals("hit") || reason.equals("leak") || reason.equals("crumb");
        float small = healthLoss ? .05f : .5f, medium = healthLoss ? .2f : 2f;
        int tier = amount <= small ? 0 : amount <= medium ? 1 : 2;
        if (reason.contains("vomit")) tier = Math.max(tier, 1);
        int count = squeezeDeath ? 14 : squeezeVomit ? 9 : new int[]{1, 3, 5}[tier];
        float base = Math.max(.12f, new float[]{.25f, .4f, .6f}[tier] * Math.min(2, scale));
        var random = new Random(31L * sourceId + tick + reason.hashCode() + Float.floatToIntBits(amount));
        var forward = lengthSquared(direction) < 1e-6 ? new Vec(0, 0, 1) : normal(direction);
        var shards = new ArrayList<Shard>();
        for (int i = 0; i < count && i < capacity; i++) {
            if (squeezeVomit) {
                var horiz = normal(new Vec(forward.x(), 0, forward.z()));
                if (lengthSquared(horiz) < 1e-4) horiz = new Vec(0, 0, 1);
                var right = new Vec(-horiz.z(), 0, horiz.x());
                if (scale < 0.45f) {
                    // Baby lumps stay <= 1/5th of her body and spill gently down over the hand edge (never into the eye).
                    double spread = (random.nextDouble() - .5) * (squeezeDeath ? 0.032 : 0.020);
                    double spd = (squeezeDeath ? 0.032 : 0.016) + random.nextDouble() * 0.016;
                    double vy = -0.008 - random.nextDouble() * 0.022;
                    var velocity = horiz.scale(spd).add(right.scale(spread)).add(new Vec(0, vy, 0));
                    float maxSz = scale * 0.16f;
                    float sz = Math.min(maxSz, Math.max(0.018f, scale * 0.13f * (0.78f + 0.40f * random.nextFloat())));
                    shards.add(new Shard(velocity, sz));
                    continue;
                }
                double spread = (random.nextDouble() - .5) * (squeezeDeath ? 0.095 : 0.06);
                double spd = (squeezeDeath ? 0.095 : 0.072) + random.nextDouble() * (squeezeDeath ? 0.085 : 0.058);
                double vy = (squeezeDeath ? 0.028 : 0.012) - random.nextDouble() * 0.036;
                var velocity = horiz.scale(spd).add(right.scale(spread)).add(new Vec(0, vy, 0));
                float sz = Math.max(squeezeDeath ? 0.19f : 0.14f,
                        (squeezeDeath ? 0.30f : 0.22f) * Math.max(0.65f, Math.min(1.5f, scale)))
                        * (0.78f + 0.55f * random.nextFloat());
                shards.add(new Shard(velocity, sz));
                continue;
            }
            if ("leak".equals(reason) && scale < 0.45f) {
                // Baby cleft-leak beads stay <= 1/5th of her body and ooze gently down instead of shooting into the eye.
                var horiz = normal(new Vec(forward.x(), 0, forward.z()));
                if (lengthSquared(horiz) < 1e-4) horiz = new Vec(0, 0, 1);
                var right = new Vec(-horiz.z(), 0, horiz.x());
                double spread = (random.nextDouble() - .5) * 0.018;
                double spd = 0.008 + random.nextDouble() * 0.012;
                double vy = -0.012 - random.nextDouble() * 0.020;
                var velocity = horiz.scale(spd).add(right.scale(spread)).add(new Vec(0, vy, 0));
                float maxSz = scale * 0.14f;
                float sz = Math.min(maxSz, Math.max(0.018f, scale * 0.11f * (0.78f + 0.35f * random.nextFloat())));
                shards.add(new Shard(velocity, sz));
                continue;
            }
            var lateral = normal(new Vec(random.nextDouble() - .5, 0, random.nextDouble() - .5))
                    .scale(.025 + .025 * random.nextDouble());
            var velocity = forward.scale(.045 + .025 * tier + .025 * random.nextDouble())
                    .add(lateral).add(new Vec(0, .035 + .018 * random.nextDouble(), 0));
            float sz = Math.max("leak".equals(reason) ? 0.11f : 0.05f, base / count * (1.4f + random.nextFloat()));
            shards.add(new Shard(velocity, sz));
        }
        return shards;
    }

    public static Vec nextVelocity(Vec velocity) { return velocity.add(new Vec(0, -.012, 0)).scale(.92); }
    public static Vec nextVelocity(Vec velocity, boolean vomit) {
        return vomit ? velocity.add(new Vec(0, -.016, 0)).scale(.94) : nextVelocity(velocity);
    }
    public static boolean touches(Vec a, Vec b) { return lengthSquared(a.sub(b)) < .16; }
    public static float traceSize(float size) { return Math.clamp(size, .12f, .6f); }
    public static float traceSize(float size, float maxSize) { return Math.clamp(size, .12f, Math.max(.6f, maxSize)); }
    public static float mergedSize(float previous, float size) { return Math.min(.6f, previous + size); }
    public static float mergedSize(float previous, float size, float maxSize) { return Math.min(Math.max(.6f, maxSize), previous + size); }
    public static float halfX(float size) { return size * .5f; }
    public static float halfZ(float size) { return size * .34f; }

    public static float rimX(int i) { return (float) Math.cos(i * Math.PI / 6) * radius(i); }
    public static float rimZ(int i) { return (float) Math.sin(i * Math.PI / 6) * radius(i); }
    private static float radius(int i) { return i % 3 == 0 ? .84f : 1; }

    private static double lengthSquared(Vec v) { return v.x()*v.x() + v.y()*v.y() + v.z()*v.z(); }
    private static Vec normal(Vec v) {
        double length = Math.sqrt(lengthSquared(v));
        return length < 1e-4 ? Vec.ZERO : new Vec(v.x() / length, v.y() / length, v.z() / length);
    }

    private BodyEffectLook() {}
}
