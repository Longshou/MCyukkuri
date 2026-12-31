package io.github.longshou.mcyukkuri.social;

import java.util.UUID;

/**
 * Pure weighing, interruption, lead selection and conservation rules for farewell to a dead relative
 * (user 2026-12-30: clear away body and traces sadly, or cover with leaves/grass, stand a stick and move away).
 * Zero Minecraft imports so every rule is unit-tested directly.
 */
public final class FarewellBalance {
    public enum Choice { NONE, CLEAR, BURY_AND_LEAVE }

    /** Minimum nutrition and energy required to start or keep doing farewell work (eating and rest keep their right). */
    public static final float START_MIN_NUTRITION = 22f, ACT_MIN_NUTRITION = 18f;
    public static final float START_MIN_ENERGY = 18f, ACT_MIN_ENERGY = 12f;
    /** Minimum bond to feel moved to clear or bury a relative's body. */
    public static final float MIN_BOND = 0.15f;
    /** Perceived home danger above which a body will not begin farewell work (safety keeps its right). */
    public static final float STOP_DANGER = 0.55f, BLOCK_DANGER = 0.75f;
    /** Number of real leaf/grass loads that finish the leaf heap (matches {@code yukkuri_props/leaf_grave.json} units 1..4). */
    public static final int LEAF_LOADS = 4;
    /** Horizontal distance (blocks) a cleared corpse is dragged away from its death spot. */
    public static final double CLEAR_DISTANCE = 6.0;
    /** Minimum choice score for either farewell act to beat doing nothing. */
    public static final double MIN_CHOICE_SCORE = 0.35;

    /**
     * All numbers a near relative weighs after its first grief.
     *
     * @param bond            closeness to the dead (0..1)
     * @param energy          current energy (0..100)
     * @param nutrition       current nutrition (0..100)
     * @param adult           true for adults; juveniles can only join an active leaf burial
     * @param baby            true for babies (cannot act on a corpse)
     * @param weak            weak, dying, or badly hurt
     * @param selfControl     0..100
     * @param attachment      0..100
     * @param boldness        0..100
     * @param homeQuality     0..1 (sound warm den, stocked store, dry)
     * @param livingChildren  count of living dependent children staying with them
     * @param danger          0..1 perceived/home danger
     * @param hasNewborn      a newborn/egg that holds migration until bearable
     * @param deadlyCold      freezing outdoor cold that holds migration until bearable
     * @param hasLeavesOrGrass reachable leaves or grass nearby (or grave already started)
     * @param hasStick        reachable stick nearby (optional marker; missing stick does not stop burial)
     * @param canLeave        free wild household (pets/owned/house bodies cannot migrate away)
     */
    public record Inputs(
            float bond,
            float energy,
            float nutrition,
            boolean adult,
            boolean baby,
            boolean weak,
            int selfControl,
            int attachment,
            int boldness,
            float homeQuality,
            int livingChildren,
            float danger,
            boolean hasNewborn,
            boolean deadlyCold,
            boolean hasLeavesOrGrass,
            boolean hasStick,
            boolean canLeave
    ) {}

    public record Decision(Choice choice, double clearScore, double buryScore, boolean waitMigration) {}

    // ---- where the clips put things, in heights of the body that plays them (lore/grave_acts.py) ---------------------------------

    /** A standard adult is 9.6 model units high; this is that in blocks at render scale 1. */
    public static final double BODY_HEIGHT = 9.6 / 16.0;
    /** The heap's middle before her: where {@code grave_lay} throws to, and the one stand both stick clips share. */
    public static final double LAY_AHEAD = 2.02, STICK_AHEAD = 2.44;
    /** The child's leaf falls short, and the stain the tongue reaches. */
    public static final double SMALL_LAY_AHEAD = 1.5, WIPE_AHEAD = 0.79;

    /**
     * World offset (x, z) of a point the clip places {@code side} toward model +X and {@code ahead} before a body facing
     * {@code yaw} degrees: the same turn the renderer gives the model (180 - yaw about +Y, the face toward model -Z).
     */
    public static double[] clipOffset(double side, double ahead, double yaw) {
        double turn = Math.toRadians(180 - yaw), cos = Math.cos(turn), sin = Math.sin(turn);
        return new double[] {side * cos - ahead * sin, -side * sin - ahead * cos};
    }

    /**
     * Whether she tosses the grave stick up onto the heap instead of planting it beside: the quick and strong toss, the patient,
     * the tired, the clumsy and the small go the long careful way. {@code roll} (0..1) only decides the ones in between.
     *
     * @param patient      temperament, 0..1
     * @param energy       0..100
     * @param boldness     0..100
     * @param intelligence 0..100, low is clumsy
     * @param size         render scale against a standard adult
     */
    public static boolean tossesStick(double patient, float energy, int boldness, int intelligence, double size, double roll) {
        double urge = 0.60 * (1 - clamp01(patient))
                + 0.25 * Math.clamp((energy - 55) / 30.0, -1.0, 1.0)
                + 0.15 * clamp01(boldness / 100.0)
                - 0.35 * clamp01((50 - intelligence) / 35.0)
                - 1.6 * Math.max(0, 0.95 - size);
        return urge + 0.2 * (roll - 0.5) > 0.50;
    }

    /** The clips put a tossed stick at a height fitted to a heap of her own size; on a much bigger or smaller one it would hang or vanish. */
    public static boolean tossFits(double heapScale, double size) {
        return Math.abs(heapScale - size) <= 0.25 * size;
    }

    public static Decision weigh(Inputs in) {
        if (!in.adult() || in.baby() || in.weak()
                || in.bond() < MIN_BOND
                || in.nutrition() < START_MIN_NUTRITION
                || in.energy() < START_MIN_ENERGY
                || in.danger() >= BLOCK_DANGER) {
            return new Decision(Choice.NONE, 0, 0, false);
        }

        double bond = clamp01(in.bond());
        double ctrl = clamp01(in.selfControl() / 100.0);
        double attach = clamp01(in.attachment() / 100.0);
        double bold = clamp01(in.boldness() / 100.0);
        double home = clamp01(in.homeQuality());
        double danger = clamp01(in.danger());
        double vigour = 0.5 * clamp01((in.nutrition() - 15.0) / 55.0) + 0.5 * clamp01((in.energy() - 15.0) / 55.0);
        boolean kids = in.livingChildren() > 0;
        boolean waitMove = in.hasNewborn() || in.deadlyCold();

        // Clearing away body & traces: favoured by composure, a good safe home worth keeping, vigour, and children in a safe den.
        double clear = 0.12
                + 0.36 * ctrl
                + 0.32 * home
                + 0.18 * vigour
                + (kids && danger < 0.4 ? 0.16 : 0.0)
                + (waitMove ? 0.12 : 0.0)
                - 0.14 * danger
                - 0.10 * attach;

        // Burying with leaves/grass + stick and leaving: favoured by deep bond, attachment, danger, poor home, and available leaves.
        double bury = 0.0
                + 0.44 * bond
                + 0.24 * attach
                + 0.24 * (1.0 - home)
                + 0.22 * danger
                + (in.hasLeavesOrGrass() ? 0.18 : -0.45)
                + (in.hasStick() ? 0.06 : 0.0)
                + 0.06 * bold
                + (kids && danger >= 0.4 ? 0.12 : 0.0)
                - (waitMove ? 0.06 : 0.0);

        if (!in.canLeave()) {
            // Pets/house/owned individuals cannot migrate away: only clear sadly or leave it to their keeper.
            bury = 0.0;
        }

        if (Math.max(clear, bury) < MIN_CHOICE_SCORE) {
            return new Decision(Choice.NONE, clear, bury, false);
        }
        // When bond is strong and leaving is allowed, ties break gently toward a proper leaf grave and departure.
        if (bury > clear || (in.canLeave() && bond >= 0.65 && Math.abs(bury - clear) <= 0.06)) {
            return new Decision(Choice.BURY_AND_LEAVE, clear, bury, waitMove);
        }
        return new Decision(Choice.CLEAR, clear, bury, false);
    }

    /** True while an actor may keep performing a farewell step; eating, warmth, danger and night break it off cleanly. */
    public static boolean canActNow(float nutrition, float energy, float danger, boolean night, boolean deadlyCold,
                                    boolean weak, boolean baby) {
        return !weak && !baby
                && !deadlyCold
                && !night
                && nutrition >= ACT_MIN_NUTRITION
                && energy >= ACT_MIN_ENERGY
                && danger < STOP_DANGER;
    }

    /**
     * True when a juvenile (child, not baby) may bring one clumsy leaf to a heap a grown relative is burying. A young one
     * never buries or drags a body by itself (user 2027-01-01).
     */
    public static boolean childCanHelp(boolean juvenile, boolean baby, boolean grownBurying, boolean weak, float nutrition,
                                       float energy, float danger) {
        return juvenile && !baby && grownBurying && !weak && nutrition >= ACT_MIN_NUTRITION && energy >= ACT_MIN_ENERGY
                && danger < STOP_DANGER;
    }

    /** Size against a standard adult near which a young one can set out on its own: growth is continuous, so no age limit. */
    public static final double LEAVE_SIZE = 0.45;
    /** How far from the place of the loss counts as gone (blocks). */
    public static final int LEAVE_DISTANCE = 24;

    /**
     * Whether a young one with nobody left can leave the place by itself (user 2027-01-01: otherwise it stays by the body
     * and waits). Its size has to be enough for its nerve, its wounds and how fed and rested it is; under the floor of food
     * or rest it cannot start at all.
     *
     * @param size   render scale against a standard adult
     * @param health 0..1
     */
    public static boolean canLeaveAlone(double size, float nutrition, float energy, int boldness, double health, boolean weak) {
        if (weak || nutrition < ACT_MIN_NUTRITION || energy < ACT_MIN_ENERGY) return false;
        double vigour = 0.5 * clamp01((nutrition - 15.0) / 55.0) + 0.5 * clamp01((energy - 15.0) / 55.0);
        double need = LEAVE_SIZE - 0.10 * (boldness - 50) / 50.0 + 0.20 * (1 - clamp01(health)) + 0.08 * (1 - vigour);
        return size >= need;
    }

    /**
     * Strong migration push added to {@code MigrationBalance} when a relative was buried at this site.
     * Deep bonds and high attachment push well past the ordinary migration threshold on their own.
     */
    public static float griefMigrationBonus(float bond, int attachment) {
        double b = clamp01(bond);
        double a = clamp01(attachment / 100.0);
        return (float) (1.15 + 0.65 * b + 0.30 * a);
    }

    /** Whether a grief-driven migration may depart now; deadly cold or a newborn holds it until bearable. */
    public static boolean migrationMayDepart(boolean deadlyCold, boolean hasNewborn) {
        return !deadlyCold && !hasNewborn;
    }

    /**
     * Deterministic leadership score among collaborating adult relatives: one leads, the rest help.
     * Partners and group leaders lead first, then parents, then higher bond and composure.
     */
    public static double leadScore(float bond, int selfControl, int boldness, boolean isGroupLeader,
                                   boolean isPartner, boolean isParent) {
        return (isPartner ? 1.2 : 0.0)
                + (isGroupLeader ? 0.9 : 0.0)
                + (isParent ? 0.6 : 0.0)
                + 0.5 * clamp01(bond)
                + 0.25 * clamp01(selfControl / 100.0)
                + 0.15 * clamp01(boldness / 100.0);
    }

    /** Tie-break two candidates deterministically so exactly one leads even with equal scores. */
    public static boolean leadsOver(double myScore, UUID myId, double otherScore, UUID otherId) {
        if (Math.abs(myScore - otherScore) > 1e-6) return myScore > otherScore;
        return myId.compareTo(otherId) < 0;
    }

    /** Leaf loads still needed before a heap is complete (never negative). */
    public static int remainingLeafLoads(int currentLoads) {
        return Math.max(0, LEAF_LOADS - Math.max(0, currentLoads));
    }

    /**
     * Conservation helper for the stain wipe clip: marks {@code lick} and {@code lick_again} each remove one third,
     * and {@code clean} removes the rest so the trace reaches 0 cleanly.
     */
    public static int nextWipeStage(int currentStage, boolean hitLick, boolean hitLickAgain, boolean hitClean) {
        if (hitClean) return 3;
        if (hitLickAgain) return Math.max(currentStage, 2);
        if (hitLick) return Math.max(currentStage, 1);
        return currentStage;
    }

    /** Remaining visual fraction of a ground stain after {@code wipeStage} (0 = full, 1 = 2/3, 2 = 1/3, 3 = gone). */
    public static float stainFraction(int wipeStage) {
        return switch (Math.clamp(wipeStage, 0, 3)) {
            case 0 -> 1.0f;
            case 1 -> 2f / 3f;
            case 2 -> 1f / 3f;
            default -> 0.0f;
        };
    }

    /** Total real material items required to finish a leaf grave (4 leaves/grass + 1 optional stick). */
    public static int expectedMaterials(int leafLoads, boolean hasStick) {
        return Math.clamp(leafLoads, 0, LEAF_LOADS) + (hasStick ? 1 : 0);
    }

    private static double clamp01(double v) { return Math.clamp(v, 0.0, 1.0); }

    private FarewellBalance() {}
}
