package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.geom.ContactStand;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;

/**
 * Shared physical boundary for a parent passing food directly from its mouth to a child's mouth.
 *
 * <p>The values are deliberately common-side values rather than model coordinates: the server owns
 * the transfer decision while the client uses the same target and progress to lean the two mouth
 * anchors together. A serving never becomes a projectile.</p>
 */
public final class FamilyFeedingContact {
    /** Number of uninterrupted mouth-contact ticks required before ownership may change. */
    public static final int REQUIRED_CONTACT_TICKS = 20;
    /** Extra clearance beyond two body radii while their mouths meet. */
    public static final double MOUTH_CLEARANCE = ContactStand.MOUTH_CLEARANCE;
    /** Maximum difference between the two rendered head-height envelopes. */
    public static final double MAX_MOUTH_HEIGHT_DELTA = .50;
    /** Both faces must point substantially toward the other before food can change hands. */
    public static final double MIN_FACING_DOT = .70;

    private FamilyFeedingContact() {}

    public static boolean atCanopyRim(YukkuriView caregiver, YukkuriView child) {
        return caregiver.getVariant().isPredator()
                && child.level().getBlockState(child.blockPosition()).is(ModBlocks.PREDATOR_NEST.get())
                && !(caregiver.level().getBlockState(caregiver.blockPosition()).is(ModBlocks.PREDATOR_NEST.get())
                        && Math.abs(caregiver.getY() - child.getY()) <= SurfaceApproach.ARRIVAL);
    }

    static double rimSpacing(YukkuriView caregiver, YukkuriView child) {
        return CanopyMeeting.spacing(caregiver.getBbWidth(),child.getBbWidth(),SurfaceApproach.BODY_CLEARANCE);
    }

    /** Horizontal body-envelope distance at which the client should close the two mouth anchors. */
    public static double mouthDistance(YukkuriView caregiver, YukkuriView child) {
        return (caregiver.getBbWidth() + child.getBbWidth()) * .5 + MOUTH_CLEARANCE;
    }

    /** A tiny shell tolerance prevents a numerical pose overlap, while never accepting coincident body centres. */
    public static double minimumMouthDistance(YukkuriView caregiver, YukkuriView child) {
        return Math.max(.02, (caregiver.getBbWidth() + child.getBbWidth()) * .5 - MOUTH_CLEARANCE);
    }

    /** Contact spacing; approachSpot also checks the square body footprints and the actual floor. */
    public static double standingDistance(YukkuriEntity caregiver, YukkuriEntity child) {
        return ContactStand.feeding(caregiver.getBbWidth(), child.getBbWidth());
    }

    /** Supported stand beside the child, or null when no candidate is reachable; contact is checked separately. */
    public static Vec3 approachSpot(YukkuriEntity caregiver, YukkuriEntity child) {
        double heightSlack = Math.abs(caregiver.getBbHeight() - child.getBbHeight()) * .5;
        // The mouths meet over a band of distances: the nominal stand first, then the farthest the reach admits, for a young
        // standing on a rim whose near side leaves no sole room at the nominal distance.
        for (double distance : new double[]{standingDistance(caregiver, child), mouthDistance(caregiver, child) - SurfaceApproach.ARRIVAL}) {
            var stand = SurfaceApproach.beside(caregiver, child, distance,
                    MAX_MOUTH_HEIGHT_DELTA + heightSlack, Double.POSITIVE_INFINITY,
                    at -> standFits(caregiver, at, child, child.position()));
            if (stand != null) return stand;
        }
        return null;
    }

    /** Before committing either body to a meeting, test the mouth height and sight from the resolved stands. */
    static boolean standFits(YukkuriEntity caregiver, Vec3 parentFeet, YukkuriEntity child, Vec3 childFeet) {
        double distance = parentFeet.subtract(childFeet).horizontalDistance();
        if (distance < minimumMouthDistance(caregiver, child) || distance > mouthDistance(caregiver, child)) return false;
        double parentMouth = parentFeet.y + caregiver.getBbHeight() * .5;
        double childMouth = childFeet.y + child.getBbHeight() * .5;
        if (Math.abs(parentMouth - childMouth) > MAX_MOUTH_HEIGHT_DELTA) return false;
        Vec3 eyes = parentFeet.add(0, caregiver.getEyeHeight(), 0);
        Vec3 childEyes = childFeet.add(0, child.getEyeHeight(), 0);
        return caregiver.level().clip(new ClipContext(eyes, childEyes, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, caregiver)).getType() == HitResult.Type.MISS;
    }

    /** Point both heads at one another before testing the shared physical envelope. */
    public static void faceEachOther(YukkuriEntity caregiver, YukkuriEntity child) {
        caregiver.getLookControl().setLookAt(child, 30, 30);
        child.getLookControl().setLookAt(caregiver, 30, 30);
        face(caregiver, yawTo(caregiver, child));
        face(child, yawTo(child, caregiver));
    }

    /**
     * Actual service contact: same live world, clear sight, compatible head heights, non-overlapping
     * body envelopes, and both faces directed at the other. Callers still own relationship and safety checks.
     */
    public static boolean mouthsMeet(YukkuriEntity caregiver, YukkuriEntity child) {
        return visibleMouthsMeet(caregiver,child);
    }

    /** Transfer and presentation share synchronized geometry and the two native sight checks. */
    public static boolean visibleMouthsMeet(YukkuriView caregiver, YukkuriView child) {
        return mouthsApart(caregiver, child) == null;
    }

    /** The first meeting test the pair fails (a constant key for logs), or null when the mouths meet; the one geometry {@link #visibleMouthsMeet} uses. */
    public static String mouthsApart(YukkuriView caregiver, YukkuriView child) {
        if (caregiver == child || !caregiver.isAlive() || !child.isAlive() || caregiver.level() != child.level()) return "not_a_pair";
        if (!caregiver.hasSightTo(child) || !child.hasSightTo(caregiver)) return "no_sight";
        Vec3 towardChild = child.position().subtract(caregiver.position()).multiply(1, 0, 1);
        double horizontal = towardChild.length();
        if (horizontal < minimumMouthDistance(caregiver, child)) return "too_close";
        if (horizontal > mouthDistance(caregiver, child)) return "too_far";
        double caregiverMouth = caregiver.getY() + caregiver.getBbHeight() * .5;
        double childMouth = child.getY() + child.getBbHeight() * .5;
        if (Math.abs(caregiverMouth - childMouth) > MAX_MOUTH_HEIGHT_DELTA) return "mouth_height";
        Vec3 unit = towardChild.scale(1 / horizontal);
        if (atCanopyRim(caregiver,child) && (Math.abs(caregiver.getY()-child.blockPosition().getY())>SurfaceApproach.ARRIVAL
                || !CanopyMeeting.withinReach(horizontal,rimSpacing(caregiver,child),SurfaceApproach.ARRIVAL,
                Vec3.directionFromRotation(0,caregiver.bodyYaw()).dot(unit),
                Vec3.directionFromRotation(0,child.bodyYaw()).dot(unit.scale(-1))))) return "canopy_rim";
        if (horizontalForward(caregiver).dot(unit) < MIN_FACING_DOT) return "caregiver_not_facing";
        if (horizontalForward(child).dot(unit.scale(-1)) < MIN_FACING_DOT) return "child_not_facing";
        return null;
    }

    /** The same low rear anchor is used by the server outlet and the client's contact target. */
    public static Vec3 rearPoint(YukkuriView child) {
        return child.position().subtract(Vec3.directionFromRotation(0, child.getYRot())
                .scale(child.getBbWidth() * .55)).add(0, .04, 0);
    }

    /** Rear care requires aligned, separated bodies and an unobstructed tongue path, also inside hats. */
    public static boolean rearContact(YukkuriEntity caregiver, YukkuriEntity child) {
        return rearRefusal(caregiver, child) == null;
    }

    /** Why the rear care contact does not hold now (with the reading that failed), or null when it holds. */
    public static String rearRefusal(YukkuriEntity caregiver, YukkuriEntity child) {
        // The infertile bean form's high mouth cannot reach this low care anchor; never award an invisible lick.
        if (caregiver.subspecies().congenital() == SubspeciesLife.Congenital.BEAN_BODY) return "bean_body";
        if (caregiver == child || !caregiver.isAlive() || !child.isAlive() || caregiver.level() != child.level()) return "not_both_alive";
        if (!caregiver.hasLineOfSight(child) || !child.hasLineOfSight(caregiver)) return "no_line_of_sight";
        Vec3 delta = child.position().subtract(caregiver.position()).multiply(1, 0, 1);
        double distance = delta.length();
        double dy = Math.abs(caregiver.getY() - child.getY());
        if (distance < minimumMouthDistance(caregiver, child) || distance > mouthDistance(caregiver, child) || dy > .18)
            return String.format(java.util.Locale.ROOT, "distance=%.3f range=%.3f..%.3f dy=%.3f", distance, minimumMouthDistance(caregiver, child),
                    mouthDistance(caregiver, child), dy);
        Vec3 toward = delta.scale(1 / distance);
        double parentDot = horizontalForward(caregiver).dot(toward), childDot = Vec3.directionFromRotation(0, child.getYRot()).dot(toward);
        if (parentDot < .97 || childDot < .97)
            return String.format(java.util.Locale.ROOT, "facing parent_dot=%.3f child_dot=%.3f", parentDot, childDot);
        Vec3 rear = rearPoint(child);
        // The parent's authored low lean ends at this mouth envelope. Trace the remaining tongue path.
        Vec3 mouth = caregiver.position().add(toward.scale(caregiver.getBbWidth() * .46))
                .add(0, .04 + caregiver.getBbHeight() * .10, 0);
        return caregiver.level().clip(new ClipContext(mouth, rear,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                caregiver)).getType() == HitResult.Type.MISS ? null : "tongue_path_blocked";
    }

    /** Keep the caregiver collision context when the client checks the visible tongue path. */
    public static boolean visibleRearContact(YukkuriView caregiver, YukkuriView child) {
        if (caregiver.congenitalForm() == SubspeciesLife.Congenital.BEAN_BODY) return false;
        if (caregiver == child || !caregiver.isAlive() || !child.isAlive() || caregiver.level() != child.level()
                || !caregiver.hasSightTo(child) || !child.hasSightTo(caregiver)) return false;
        Vec3 delta = child.position().subtract(caregiver.position()).multiply(1, 0, 1);
        double distance = delta.length();
        if (distance < minimumMouthDistance(caregiver, child) || distance > mouthDistance(caregiver, child)
                || Math.abs(caregiver.getY() - child.getY()) > .18) return false;
        Vec3 toward = delta.scale(1 / distance);
        if (horizontalForward(caregiver).dot(toward) < .97
                || Vec3.directionFromRotation(0, child.getYRot()).dot(toward) < .97) return false;
        Vec3 rear = rearPoint(child);
        Vec3 mouth = caregiver.position().add(toward.scale(caregiver.getBbWidth() * .46))
                .add(0, .04 + caregiver.getBbHeight() * .10, 0);
        return caregiver.clearColliderPath(mouth, rear);
    }

    private static Vec3 horizontalForward(YukkuriView entity) {
        return Vec3.directionFromRotation(0, entity.getYHeadRot()).multiply(1, 0, 1).normalize();
    }

    private static float yawTo(YukkuriEntity from, YukkuriEntity to) {
        Vec3 delta = to.position().subtract(from.position());
        return (float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90);
    }

    private static void face(YukkuriEntity entity, float yaw) {
        SurfaceApproach.face(entity, yaw);
    }
}
