package io.github.longshou.mcyukkuri.client.capture;

/** Pure geometry helpers for demo capture framing (no Minecraft imports, tested directly via JUnit). */
public final class CaptureCameraMath {
    public record Vec3d(double x, double y, double z) {
        public Vec3d add(double dx, double dy, double dz) { return new Vec3d(x + dx, y + dy, z + dz); }
        public double horizDist(Vec3d o) { return Math.hypot(x - o.x, z - o.z); }
        public double dist(Vec3d o) { return Math.sqrt((x - o.x) * (x - o.x) + (y - o.y) * (y - o.y) + (z - o.z) * (z - o.z)); }
    }

    public record PairPlan(Vec3d aim, Vec3d[] candidates) {}

    private CaptureCameraMath() {}

    /** Unit forward direction on the XZ plane for Minecraft yaw in degrees (0 = +Z, 90 = -X). */
    public static Vec3d forward(double yawDeg) {
        double r = Math.toRadians(yawDeg);
        return new Vec3d(-Math.sin(r), 0.0, Math.cos(r));
    }

    /**
     * Frame {@code actor} and {@code partner} together from the side where their faces are most visible.
     * When {@code partnerIsPlayer} is true, the framing weights the yukkuri so its face stays large and legible.
     * Candidate spots are returned in preference order: best face-visible broadside first, then 3/4 shifts,
     * raised angles (clearing ground corpses / tall grass), the opposite side, and slightly pulled-back options.
     */
    public static PairPlan pairCandidates(
            Vec3d actorPos, double actorHeight, double actorYawDeg,
            Vec3d partnerPos, double partnerHeight, double partnerYawDeg,
            boolean partnerIsPlayer) {
        double dx = partnerPos.x - actorPos.x;
        double dz = partnerPos.z - actorPos.z;
        double sep = Math.hypot(dx, dz);
        Vec3d fA = forward(actorYawDeg);
        Vec3d fB = forward(partnerYawDeg);

        // Weight aim tightly toward the acting yukkuri when talking to a player or when the counterpart is far away.
        double weightB = partnerIsPlayer ? 0.22 : (sep > 4.5 ? 0.18 : 0.44);
        double aimX = actorPos.x + dx * weightB;
        double aimZ = actorPos.z + dz * weightB;
        double aimY = partnerIsPlayer
                ? actorPos.y + actorHeight * 0.58
                : Math.max(actorPos.y + actorHeight * 0.56, partnerPos.y + partnerHeight * 0.48);
        Vec3d aim = new Vec3d(aimX, aimY, aimZ);

        double dirX, dirZ;
        if (sep < 0.25) {
            dirX = fA.x;
            dirZ = fA.z;
        } else {
            dirX = dx / sep;
            dirZ = dz / sep;
        }
        double n1x = -dirZ, n1z = dirX;
        double n2x = dirZ, n2z = -dirX;

        // Pick the broadside toward which the visible face(s) turn. For a player counterpart, actor's face dominates.
        double score1 = partnerIsPlayer
                ? (n1x * fA.x + n1z * fA.z) * 2.0 + (n1x * fB.x + n1z * fB.z) * 0.15
                : (n1x * fA.x + n1z * fA.z) + (n1x * fB.x + n1z * fB.z);
        double score2 = partnerIsPlayer
                ? (n2x * fA.x + n2z * fA.z) * 2.0 + (n2x * fB.x + n2z * fB.z) * 0.15
                : (n2x * fA.x + n2z * fA.z) + (n2x * fB.x + n2z * fB.z);

        double sideX = score1 >= score2 ? n1x : n2x;
        double sideZ = score1 >= score2 ? n1z : n2z;
        double oppX = -sideX, oppZ = -sideZ;

        double dist;
        double baseShiftDeg;
        if (partnerIsPlayer) {
            // Stand on a 3/4 arc IN FRONT of the yukkuri's face (shifted toward the player side) so the face is never side/back.
            dist = clamp(1.90 + 0.30 * Math.min(sep, 3.0), 2.0, 2.85);
            baseShiftDeg = 48.0;
        } else if (sep > 4.5) {
            // Separated/long-range counterpart: stay near actor looking 3/4 into its face instead of pulling far back.
            dist = clamp(2.05 + 0.10 * Math.min(sep, 12.0), 2.2, 3.25);
            baseShiftDeg = 32.0;
        } else {
            dist = clamp(1.95 + 0.65 * sep, 2.2, 4.9);
            // If both bodies face almost orthogonally to the broadside (e.g. chase/flee profile), lean forward along their facing.
            double forwardLean = (fA.x + fB.x) * dirX + (fA.z + fB.z) * dirZ;
            baseShiftDeg = Math.abs(forwardLean) > 0.7 ? Math.copySign(24.0, forwardLean) : 0.0;
        }
        double up = clamp(0.38 + 0.08 * dist, 0.48, 1.15);

        double[][] specs;
        if (partnerIsPlayer) {
            // Anchor candidate 0 around actor's actual facing vector rotated ~32 deg sideways (shows full face + player context).
            double faceDirDotSide = fA.x * sideX + fA.z * sideZ;
            double faceSideSign = faceDirDotSide >= 0 ? 1.0 : -1.0;
            double playerYawSide = Math.atan2(dirZ, dirX);
            double faceYaw = Math.atan2(fA.z, fA.x);
            // Try 3/4 front angles from actor's face toward player first, then symmetric front angles, then broadside/raised.
            double[] offsetsDeg = {35.0, -35.0, 18.0, -18.0, 58.0, -58.0, 75.0, -75.0};
            Vec3d[] out = new Vec3d[offsetsDeg.length + 5];
            int k = 0;
            for (double offDeg : offsetsDeg) {
                double ang = faceYaw + Math.toRadians(offDeg * faceSideSign);
                double ox = Math.cos(ang), oz = Math.sin(ang);
                out[k++] = new Vec3d(aimX + ox * dist, aimY + up, aimZ + oz * dist);
            }
            out[k++] = new Vec3d(aimX + Math.cos(faceYaw) * (dist * 0.9), aimY + up + 0.45, aimZ + Math.sin(faceYaw) * (dist * 0.9));
            out[k++] = new Vec3d(aimX + sideX * dist, aimY + up + 0.2, aimZ + sideZ * dist);
            out[k++] = new Vec3d(aimX + oppX * dist, aimY + up + 0.2, aimZ + oppZ * dist);
            out[k++] = new Vec3d(aimX + Math.cos(playerYawSide) * 2.0 + sideX * 1.4, aimY + up + 0.65, aimZ + Math.sin(playerYawSide) * 2.0 + sideZ * 1.4);
            out[k] = new Vec3d(aimX + Math.cos(faceYaw) * (dist * 0.75), aimY + up + 0.95, aimZ + Math.sin(faceYaw) * (dist * 0.75));
            return new PairPlan(aim, out);
        }

        specs = new double[][] {
                // {useOpp (0/1), angleDeg from broadside along dir, distScale, extraUp}
                {0, baseShiftDeg, 1.0, 0.0},
                {0, baseShiftDeg + 20.0, 1.0, 0.08},
                {0, baseShiftDeg - 20.0, 1.0, 0.08},
                {0, baseShiftDeg, 1.0, 0.45},
                {1, baseShiftDeg, 1.0, 0.0},
                {1, baseShiftDeg + 20.0, 1.0, 0.08},
                {1, baseShiftDeg - 20.0, 1.0, 0.08},
                {0, baseShiftDeg + 42.0, 1.15, 0.18},
                {0, baseShiftDeg - 42.0, 1.15, 0.18},
                {1, baseShiftDeg, 1.0, 0.45},
                {0, 0.0, 1.25, 0.75},
                {1, 0.0, 1.25, 0.75},
                {0, 0.0, 0.75, 0.95},
        };
        Vec3d[] out = new Vec3d[specs.length];
        for (int i = 0; i < specs.length; i++) {
            double sx = specs[i][0] == 0 ? sideX : oppX;
            double sz = specs[i][0] == 0 ? sideZ : oppZ;
            double rad = Math.toRadians(specs[i][1]);
            double c = Math.cos(rad), s = Math.sin(rad);
            double ox = sx * c + dirX * s;
            double oz = sz * c + dirZ * s;
            double d = dist * specs[i][2];
            out[i] = new Vec3d(aimX + ox * d, aimY + up + specs[i][3], aimZ + oz * d);
        }
        return new PairPlan(aim, out);
    }

    /** True when a third living body stands in front of the lens close enough to clutter or photobomb the sightline. */
    public static boolean crowdsSightline(Vec3d from, Vec3d to, Vec3d otherCenter, double otherRadius) {
        double vx = to.x - from.x, vy = to.y - from.y, vz = to.z - from.z;
        double lenSq = vx * vx + vy * vy + vz * vz;
        if (lenSq < 1e-6) return false;
        double t = ((otherCenter.x - from.x) * vx + (otherCenter.y - from.y) * vy + (otherCenter.z - from.z) * vz) / lenSq;
        if (t <= -0.05 || t >= 1.05) return false;
        double ct = clamp(t, 0.0, 1.0);
        double qx = from.x + vx * ct, qy = from.y + vy * ct, qz = from.z + vz * ct;
        double lateral = Math.sqrt(sq(otherCenter.x - qx) + sq(otherCenter.y - qy) + sq(otherCenter.z - qz));
        if (lateral < otherRadius + 0.65) return true;
        // A passer-by standing directly beside/in front of the lens cone (close to camera) gets distracting even slightly off-axis.
        double distLens = from.dist(otherCenter);
        return t > 0.0 && t < 0.6 && distLens < 1.8 + otherRadius && lateral < otherRadius + 1.05;
    }

    private static double sq(double v) { return v * v; }
    private static double clamp(double v, double lo, double hi) { return v < lo ? lo : (v > hi ? hi : v); }
}
