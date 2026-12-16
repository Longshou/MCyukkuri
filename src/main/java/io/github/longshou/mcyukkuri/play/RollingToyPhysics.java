package io.github.longshou.mcyukkuri.play;

/**
 * Pure rolling-toy kinematics and contact math: inertia, ground-surface rolling drag (using vanilla block friction where it differs),
 * wall stops, body separation and ball-to-ball bumps. No Minecraft imports, so pure unit tests cover every branch directly.
 */
public final class RollingToyPhysics {
    public static final double GRAVITY = 0.06;
    public static final double AIR_DRAG = 0.98;
    public static final double WATER_DRAG = 0.80;
    public static final double STOP_SPEED = 0.008;
    public static final double MAX_SPEED = 0.45;
    /** Allows crossing a dirt_path / grass_block seam (1/16) or carpet while still stopping squarely against slabs, steps and blocks. */
    public static final float MAX_UP_STEP = 0.125f;

    /** The round, ball-like toys that physically roll. */
    public enum ToyKind {
        YARN_BALL("yarn_ball", 0.40, 1.0, 1.0),
        GLASS_MARBLE("glass_marble", 0.27, 1.08, 0.85);

        private final String id;
        private final double diameter;
        private final double pushFactor;
        private final double hardDragFactor;

        ToyKind(String id, double diameter, double pushFactor, double hardDragFactor) {
            this.id = id;
            this.diameter = diameter;
            this.pushFactor = pushFactor;
            this.hardDragFactor = hardDragFactor;
        }

        public String id() { return id; }
        public double diameter() { return diameter; }
        public double radius() { return diameter * 0.5; }
        public double pushFactor() { return pushFactor; }
        public double hardDragFactor() { return hardDragFactor; }

        public static ToyKind byId(String path) {
            return GLASS_MARBLE.id.equals(path) ? GLASS_MARBLE : YARN_BALL;
        }
    }

    /** Broad surface class for ground blocks whose vanilla sliding friction is the flat default 0.6. */
    public enum SurfaceKind { ICE, HARD, SLIME, GRASS, SOFT }

    public record Vec2(double x, double z) {
        public static final Vec2 ZERO = new Vec2(0, 0);
        public double length() { return Math.hypot(x, z); }
    }

    /** Result of a horizontal circle-vs-AABB contact with a body: outward normal, penetration depth and stopped/grazed velocity. */
    public record BodyContact(double nx, double nz, double penetration, double vx, double vz, boolean impacted) {}

    /** Result of a horizontal sphere-vs-sphere contact between two rolling toys. */
    public record BallCollision(double sepX, double sepZ, double ax, double az, double bx, double bz) {}

    private RollingToyPhysics() {}

    /**
     * One server tick of horizontal rolling deceleration on the ground.
     * Ice-class blocks use vanilla {@code getFriction} directly; smooth hard blocks, turf and loose/soft surfaces differ in
     * rolling resistance while respecting vanilla {@code speedFactor} (soul sand, honey).
     */
    public static double stepGroundSpeed(double speed, float vanillaFriction, float speedFactor,
                                         SurfaceKind surface, ToyKind kind) {
        if (speed <= STOP_SPEED) return 0;
        double retention;
        double drag;
        if (vanillaFriction >= 0.90f || surface == SurfaceKind.ICE) {
            double f = Math.max(0.90, vanillaFriction);
            retention = Math.clamp(0.985 + (f - 0.98) * 0.5, 0.96, 0.992);
            drag = (f > 0.985 ? 0.00075 : 0.0010) * kind.hardDragFactor();
        } else if (surface == SurfaceKind.SOFT || speedFactor < 0.95f) {
            retention = 0.84 * Math.clamp(speedFactor, 0.5, 1.0);
            drag = 0.0090;
        } else if (surface == SurfaceKind.GRASS) {
            retention = 0.90;
            drag = 0.0055;
        } else if (surface == SurfaceKind.SLIME || vanillaFriction >= 0.75f) {
            retention = 0.87;
            drag = 0.0070;
        } else {
            retention = 0.945;
            drag = 0.0030 * kind.hardDragFactor();
        }
        double next = speed * retention - drag;
        return next <= STOP_SPEED ? 0 : next;
    }

    /** Scales a horizontal velocity vector to its post-friction ground speed. */
    public static Vec2 applyGroundFriction(double vx, double vz, float vanillaFriction, float speedFactor,
                                           SurfaceKind surface, ToyKind kind) {
        double speed = Math.hypot(vx, vz);
        double next = stepGroundSpeed(speed, vanillaFriction, speedFactor, surface, kind);
        if (next <= 0 || speed <= 1e-9) return Vec2.ZERO;
        double s = next / speed;
        return new Vec2(vx * s, vz * s);
    }

    /** Push speed imparted by a yukkuri's body push, derived from its live {@code BodyAbility} walk speed, species might and size. */
    public static double yukkuriPushSpeed(double walkSpeed, double might, double scale, ToyKind kind) {
        double raw = walkSpeed * (1.8 + 0.6 * might) * Math.clamp(scale, 0.55, 1.25) * kind.pushFactor();
        return Math.clamp(raw, 0.13, 0.34);
    }

    /** Push speed imparted when a player walks into the toy. */
    public static double playerBumpSpeed(double playerHorizSpeed, ToyKind kind) {
        double raw = Math.max(0.18, playerHorizSpeed * 1.35) * kind.pushFactor();
        return Math.clamp(raw, 0.16, 0.42);
    }

    /** Push speed imparted when a player punches / kicks the toy. */
    public static double playerKickSpeed(ToyKind kind) {
        return Math.clamp(0.32 * kind.pushFactor(), 0.28, 0.42);
    }

    /** Caps a horizontal velocity vector to {@link #MAX_SPEED}. */
    public static Vec2 clampSpeed(double vx, double vz) {
        double speed = Math.hypot(vx, vz);
        if (speed <= MAX_SPEED) return new Vec2(vx, vz);
        double s = MAX_SPEED / speed;
        return new Vec2(vx * s, vz * s);
    }

    /** Sub-step count so even a small marble cannot tunnel through thin panes, fences or bodies. */
    public static int substeps(double vx, double vz, double radius) {
        double speed = Math.hypot(vx, vz);
        double limit = Math.max(0.05, radius * 0.6);
        return Math.max(1, (int) Math.ceil(speed / limit));
    }

    /** Stops the blocked axis cleanly against a wall; an oblique graze loses momentum instead of bouncing wildly. */
    public static Vec2 resolveWallHit(double vx, double vz, boolean blockedX, boolean blockedZ) {
        double nx = blockedX ? 0 : vx;
        double nz = blockedZ ? 0 : vz;
        if (blockedX && !blockedZ) nz *= 0.65;
        if (blockedZ && !blockedX) nx *= 0.65;
        return Math.hypot(nx, nz) <= STOP_SPEED ? Vec2.ZERO : new Vec2(nx, nz);
    }

    /**
     * Horizontal circle-vs-AABB contact between a rolling toy at {@code (bx, bz)} (radius {@code br}) and a body's XZ box.
     * Returns null when separated; otherwise returns the outward separation normal, overlap depth, and velocity with any
     * into-body component removed so the toy never passes through the body.
     */
    public static BodyContact bodyContact(double bx, double bz, double br, double vx, double vz,
                                          double minX, double maxX, double minZ, double maxZ) {
        double cx = Math.clamp(bx, minX, maxX);
        double cz = Math.clamp(bz, minZ, maxZ);
        double dx = bx - cx;
        double dz = bz - cz;
        double dist = Math.hypot(dx, dz);
        if (dist >= br) return null;
        double nx, nz, pen;
        if (dist > 1e-6) {
            nx = dx / dist;
            nz = dz / dist;
            pen = br - dist;
        } else {
            double toMinX = bx - minX;
            double toMaxX = maxX - bx;
            double toMinZ = bz - minZ;
            double toMaxZ = maxZ - bz;
            double best = Math.min(Math.min(toMinX, toMaxX), Math.min(toMinZ, toMaxZ));
            if (best == toMinX) { nx = -1; nz = 0; }
            else if (best == toMaxX) { nx = 1; nz = 0; }
            else if (best == toMinZ) { nx = 0; nz = -1; }
            else { nx = 0; nz = 1; }
            pen = best + br;
        }
        double inward = vx * nx + vz * nz;
        double outVx = vx;
        double outVz = vz;
        boolean impacted = inward < -STOP_SPEED;
        if (inward < 0) {
            outVx = (vx - inward * nx) * 0.45;
            outVz = (vz - inward * nz) * 0.45;
            if (Math.hypot(outVx, outVz) <= STOP_SPEED) {
                outVx = 0;
                outVz = 0;
            }
        }
        return new BodyContact(nx, nz, pen, outVx, outVz, impacted);
    }

    /** Horizontal direction pushed away from a body, blended with the body's movement when it walks into the toy. */
    public static Vec2 pushDirection(double awayX, double awayZ, double moveX, double moveZ) {
        double awayLen = Math.hypot(awayX, awayZ);
        double ax = awayLen > 1e-6 ? awayX / awayLen : 0;
        double az = awayLen > 1e-6 ? awayZ / awayLen : 0;
        double moveLen = Math.hypot(moveX, moveZ);
        if (moveLen > 0.01) {
            double mx = moveX / moveLen;
            double mz = moveZ / moveLen;
            if (awayLen <= 1e-6) return new Vec2(mx, mz);
            if (mx * ax + mz * az > -0.2) {
                double bx = ax * 0.65 + mx * 0.35;
                double bz = az * 0.65 + mz * 0.35;
                double bl = Math.hypot(bx, bz);
                if (bl > 1e-6) return new Vec2(bx / bl, bz / bl);
            }
        }
        return awayLen > 1e-6 ? new Vec2(ax, az) : new Vec2(1, 0);
    }

    /** Elastic collision between two rolling toys in XZ; returns null when separated. */
    public static BallCollision collideBalls(double ax, double az, double ar, double avx, double avz,
                                             double bx, double bz, double br, double bvx, double bvz) {
        double dx = bx - ax;
        double dz = bz - az;
        double dist = Math.hypot(dx, dz);
        double minDist = ar + br;
        if (dist >= minDist) return null;
        double nx = dist > 1e-6 ? dx / dist : 1;
        double nz = dist > 1e-6 ? dz / dist : 0;
        double halfSep = (minDist - dist + 0.01) * 0.5;
        double relN = (bvx - avx) * nx + (bvz - avz) * nz;
        if (relN >= 0) {
            return new BallCollision(nx * halfSep, nz * halfSep, avx, avz, bvx, bvz);
        }
        double impulse = -0.85 * relN;
        Vec2 va = clampSpeed(avx - impulse * nx, avz - impulse * nz);
        Vec2 vb = clampSpeed(bvx + impulse * nx, bvz + impulse * nz);
        return new BallCollision(nx * halfSep, nz * halfSep, va.x(), va.z(), vb.x(), vb.z());
    }
}
