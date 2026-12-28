package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyLife.Stage;
import io.github.longshou.mcyukkuri.family.FamilyTetherMath;
import io.github.longshou.mcyukkuri.status.Identity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Project travel distances. Contact, hearing and attack reach deliberately keep their own rules. */
public final class TravelRange {
    private TravelRange() {}
    public static final int SCALE = 2;
    public static final int PATH_RANGE = 64;
    public static final int BABY_RADIUS = 3;

    /** Singing and exercise start only this near the home: about half the adult stroll (20), so the song carries to the nest. */
    public static final int LEISURE_RADIUS = 10;
    /** How far a parent still hears a cold cry or finds its own young for a cover or a garbage-search cap: three baby radii. */
    public static final int NURSE_RADIUS = 3 * BABY_RADIUS;
    /**
     * A parent of unweaned young strolls this far from the nearest one at most (loosely attached, 0) or this near at least
     * (clingy, 100), shifted by attachment in {@link #nurseRadius}: every stroll re-anchors on that young, so the usual gap stays
     * inside the flight gather reach ({@code family.ParentCarry.FLIGHT_GATHER_RANGE} = 6); the young's own wander can widen it
     * until the next stroll.
     */
    public static final int NURSE_RADIUS_LOW = 2, NURSE_RADIUS_HIGH = 4;

    /** Whether a new leisure session may start here: no home means unrestricted (homeless and migrating ones are excluded elsewhere). */
    public static boolean nearHomeForLeisure(YukkuriEntity animal) {
        BlockPos home = animal.life().homeStand();
        return home == null || animal.distanceToSqr(Vec3.atBottomCenterOf(home)) <= LEISURE_RADIUS * LEISURE_RADIUS;
    }

    public static int search(YukkuriEntity animal, int previous) {
        return animal.family().stage() == Stage.BABY && !animal.family().emergencyForaging() ? Math.min(previous, BABY_RADIUS) : previous * SCALE;
    }

    /** A shivering or freezing baby widens its warmth search to {@link #NURSE_RADIUS} so an uncovered home cannot trap it in the cold. */
    public static int warmthSearch(YukkuriEntity animal, int previous, boolean urgentCold) {
        return animal.family().stage() == Stage.BABY && urgentCold ? NURSE_RADIUS : search(animal, previous);
    }

    public static int stroll(YukkuriEntity animal) {
        return animal.family().stage() == Stage.BABY ? babyRadius(animal)
                : (int)Math.round(20 * animal.life().personality().exploreMultiplier());
    }

    /** Smooth baby wander/search radius growing with age, body size, mobility/vitality and temper (replaces the flat 3-block switch). */
    public static int babyRadius(YukkuriEntity animal) {
        var family = animal.family();
        var traits = animal.life().personality().temperament();
        double m = FamilyTetherMath.maturity(family.age(), family.scale(), family.adultScale());
        double maxHealth = Math.max(1.0, animal.getMaxHealth());
        return FamilyTetherMath.band(m, traits.curious(), traits.timid(), traits.attached(),
                animal.life().energy(), animal.getHealth() / maxHealth, animal.crawler()).farBlocks();
    }

    /** How far an adult may stroll from its nearest unweaned young or near-term mate ({@code FamilyLife.strollAnchor}), shifted
     *  between {@link #NURSE_RADIUS_HIGH} (loose) and {@link #NURSE_RADIUS_LOW} (clingy) by attachment. */
    public static int nurseRadius(YukkuriEntity animal) {
        double attachment = animal.life().personality().attachment() / 100.0;
        return (int) Math.round(NURSE_RADIUS_HIGH - (NURSE_RADIUS_HIGH - NURSE_RADIUS_LOW) * attachment);
    }

    /** Shop stock (identity STOCK) plans no route through a doorway: it stays in its pen while a staff member holds the door open. */
    public static boolean staysBehindDoors(YukkuriEntity animal) { return animal.status().identity() == Identity.STOCK; }

    public static boolean keepBabyHome(YukkuriEntity animal) {
        return animal.family().stage() == Stage.BABY && !animal.family().emergencyForaging()
                && !animal.life().temperature().seekingUrgentWarmth() && animal.life().homeStand() != null
                && babyDestination(animal,animal.blockPosition()) && !animal.family().familyTravelling() && !BehaviorContinuity.emergency(animal)
                && !animal.isPassenger();
    }
    /** A home limits voluntary baby errands, never escape, carrying or the family's march. */
    public static boolean babyDestination(YukkuriEntity animal, BlockPos destination) {
        return babyDestination(animal, destination, babyRadius(animal));
    }

    /** Whether a way ends in its own bed. Such a way may leave the baby's range: a den's mouth can lie farther from the bed than that. */
    public static boolean toBed(YukkuriEntity animal, Vec3 destination) {
        BlockPos home = animal.life().homeStand();
        return home != null && BlockPos.containing(destination).distSqr(home) <= 2;
    }

    /** A visible refuge can draw a homeless baby farther than it would wander in search. */
    public static boolean babyDestination(YukkuriEntity animal, BlockPos destination, int openRange) {
        if (animal.family().stage() != Stage.BABY || animal.family().emergencyForaging()) return true;
        BlockPos home = animal.life().homeStand();
        if (home == null) return animal.distanceToSqr(Vec3.atBottomCenterOf(destination)) <= openRange * openRange;
        var shelter = animal.habitat().shelter();
        int r = babyRadius(animal);
        return shelter != null && shelter.contains(destination) || destination.distSqr(home) <= r * r;
    }
}
