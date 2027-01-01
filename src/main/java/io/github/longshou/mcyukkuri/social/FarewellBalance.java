package io.github.longshou.mcyukkuri.social;

import java.util.UUID;

/**
 * Pure weighing, ability, interruption, lead selection and conservation rules for farewell to a dead relative
 * (user 2026-12-30, 2027-01-01): clearing away, burying and leaving, simply leaving without burying, staying a while
 * in grief, or taking up life again are all natural ends driven by the numbers of the moment. No mode locks the young.
 * Zero Minecraft imports so every rule is unit-tested directly.
 */
public final class FarewellBalance {
    public enum Choice { NONE, CLEAR, BURY_AND_LEAVE, LEAVE, DRAW_NEAR }

    /** Minimum nutrition and energy required to keep doing farewell work or travel (eating and rest keep their right). */
    public static final float START_MIN_NUTRITION = 22f, ACT_MIN_NUTRITION = 18f;
    public static final float START_MIN_ENERGY = 18f, ACT_MIN_ENERGY = 12f;
    /** Minimum bond to feel moved by a relative's body at all. */
    public static final float MIN_BOND = 0.15f;
    /** Perceived home danger above which a body will not begin farewell work (safety keeps its right). */
    public static final float STOP_DANGER = 0.55f, BLOCK_DANGER = 0.75f;
    /** Number of real leaf/grass loads that finish the leaf heap (matches {@code yukkuri_props/leaf_grave.json} units 1..4). */
    public static final int LEAF_LOADS = 4;
    /** Horizontal distance (blocks) a cleared corpse is dragged away from its death spot. */
    public static final double CLEAR_DISTANCE = 6.0;
    /** How far from the place of the loss counts as gone (blocks). */
    public static final int LEAVE_DISTANCE = 24;
    /** Minimum score for an action (clear, bury, leave) or pull (draw near) to be offered. */
    public static final double MIN_CHOICE_SCORE = 0.35;
    public static final double MIN_DRAW_SCORE = 0.25;

    /**
     * All numbers a relative weighs when perceiving a dead kin's body or grave.
     *
     * @param bond            closeness to the dead (0..1)
     * @param energy          current energy (0..100)
     * @param nutrition       current nutrition (0..100)
     * @param actorScale      render scale of this body against a standard adult
     * @param bodyScale       render scale of the dead body/grave against a standard adult
     * @param healthRatio     0..1 current health fraction
     * @param weak            weak, dying, or badly hurt
     * @param selfControl     0..100
     * @param attachment      0..100
     * @param boldness        0..100
     * @param homeQuality     0..1 (sound warm den, stocked store, dry)
     * @param livingChildren  count of living dependent children staying with them
     * @param danger          0..1 perceived/home danger
     * @param smellExcess     felt smell intensity above this body's tolerance (0+)
     * @param griefLevel      0..1 active grief depth (PEAK=1, EASING=0.65, FADING=0.3, NONE=0.08)
     * @param aloneness       0..1 loneliness pressure (fear of being alone)
     * @param alone           true when a young body has no living adult relative nearby
     * @param hasNewborn      a newborn/egg that holds migration until bearable
     * @param deadlyCold      freezing outdoor cold that holds migration until bearable
     * @param hasLeavesOrGrass reachable leaves or grass nearby (or grave already started)
     * @param hasStick        reachable stick nearby (optional marker; missing stick does not stop burial)
     * @param canLeave        free wild body (pets/owned/house bodies cannot leave home permanently)
     */
    public record Inputs(
            float bond,
            float energy,
            float nutrition,
            double actorScale,
            double bodyScale,
            double healthRatio,
            boolean weak,
            int selfControl,
            int attachment,
            int boldness,
            float homeQuality,
            int livingChildren,
            float danger,
            double smellExcess,
            double griefLevel,
            double aloneness,
            boolean alone,
            boolean hasNewborn,
            boolean deadlyCold,
            boolean hasLeavesOrGrass,
            boolean hasStick,
            boolean canLeave
    ) {}

    public record Decision(Choice choice, double clearScore, double buryScore, double leaveScore,
                           double drawNearScore, boolean waitMigration) {}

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

    // ---- physical ability (no ban by age) ----------------------------------------------------------------------------------------

    /** Whether this body is strong enough to drag a corpse of {@code bodyScale} across the ground. */
    public static boolean canDrag(double actorScale, double bodyScale, float energy, double healthRatio, boolean weak) {
        if (weak || actorScale <= 0 || bodyScale <= 0) return false;
        double pull = actorScale / bodyScale;
        double need = 0.66 + 0.14 * (1 - clamp01(energy / 100.0)) + 0.18 * (1 - clamp01(healthRatio));
        return pull >= need && actorScale >= 0.55;
    }

    /** Whether this body's mouth can carry enough leaf/grass to start or fill a grave heap of {@code bodyScale}. */
    public static boolean canCover(double actorScale, double bodyScale) {
        if (actorScale <= 0 || bodyScale <= 0) return false;
        return actorScale >= 0.58 && actorScale / bodyScale >= 0.62;
    }

    /** Whether a body is physically up to working or setting out now (eating, warmth, danger and night come first). */
    public static boolean canActNow(float nutrition, float energy, float danger, boolean night, boolean deadlyCold, boolean weak) {
        return !weak
                && !deadlyCold
                && !night
                && nutrition >= ACT_MIN_NUTRITION
                && energy >= ACT_MIN_ENERGY
                && danger < STOP_DANGER;
    }

    // ---- weighing all natural ends -----------------------------------------------------------------------------------------------

    public static Decision weigh(Inputs in) {
        if (in.weak()
                || in.bond() < MIN_BOND
                || in.nutrition() < ACT_MIN_NUTRITION
                || in.energy() < ACT_MIN_ENERGY
                || in.danger() >= BLOCK_DANGER) {
            return new Decision(Choice.NONE, 0, 0, 0, 0, false);
        }

        double bond = clamp01(in.bond());
        double ctrl = clamp01(in.selfControl() / 100.0);
        double attach = clamp01(in.attachment() / 100.0);
        double bold = clamp01(in.boldness() / 100.0);
        double home = clamp01(in.homeQuality());
        double danger = clamp01(in.danger());
        double smell = clamp01(in.smellExcess() / 1.5);
        double grief = clamp01(in.griefLevel());
        double aloneness = clamp01(in.aloneness());
        double hunger = clamp01((75.0 - in.nutrition()) / 60.0);
        double vigour = 0.5 * clamp01((in.nutrition() - 15.0) / 55.0) + 0.5 * clamp01((in.energy() - 15.0) / 55.0);
        boolean kids = in.livingChildren() > 0;
        boolean waitMove = in.hasNewborn() || in.deadlyCold();
        boolean fitToWork = in.nutrition() >= START_MIN_NUTRITION && in.energy() >= START_MIN_ENERGY;

        // Clearing away body & traces: favoured by composure, a good safe home worth keeping, vigour, and children in a safe den.
        double clear = 0.0;
        if (fitToWork && canDrag(in.actorScale(), in.bodyScale(), in.energy(), in.healthRatio(), in.weak())) {
            clear = 0.12
                    + 0.36 * ctrl
                    + 0.32 * home
                    + 0.18 * vigour
                    + (kids && danger < 0.4 ? 0.16 : 0.0)
                    + (waitMove ? 0.12 : 0.0)
                    - 0.14 * danger
                    - 0.10 * attach
                    - 0.15 * smell;
        }

        // Burying with leaves/grass + stick and leaving: favoured by deep bond, attachment, danger, poor home, and available leaves.
        double bury = 0.0;
        if (fitToWork && in.canLeave() && canCover(in.actorScale(), in.bodyScale())) {
            bury = 0.0
                    + 0.44 * bond
                    + 0.24 * attach
                    + 0.24 * (1.0 - home)
                    + 0.22 * danger
                    + (in.hasLeavesOrGrass() ? 0.18 : -0.45)
                    + (in.hasStick() ? 0.06 : 0.0)
                    + 0.06 * bold
                    + (kids && danger >= 0.4 ? 0.12 : 0.0)
                    - (waitMove ? 0.06 : 0.0)
                    - 0.12 * smell;
        }

        // Simply leaving without burying: favoured by poor home, smell, danger, boldness, lack of leaves, or being left alone with legs to walk.
        double leave = 0.0;
        if (in.canLeave() && !waitMove) {
            double mobility = clamp01((in.actorScale() - 0.25) / 0.45) * (0.4 + 0.6 * clamp01(in.healthRatio()));
            leave = 0.05
                    + 0.28 * (1.0 - home)
                    + 0.28 * smell
                    + 0.22 * danger
                    + 0.20 * bold
                    + (in.hasLeavesOrGrass() ? 0.0 : 0.18)
                    + 0.14 * (1.0 - bond)
                    + (in.alone() ? 0.24 * aloneness + 0.16 * hunger : 0.10 * (1.0 - attach))
                    - (kids && danger < 0.4 ? 0.25 : 0.0)
                    - 0.18 * grief * attach;
            // A tiny or badly hurt body cannot pull itself far; mobility scales the realistic wish to set out.
            leave *= mobility;
        }

        // Staying a while in grief near the body: pull of attachment, grief, and fear of being alone; fades with hunger, smell and time.
        double drawNear = 0.10
                + 0.28 * bond
                + 0.26 * attach
                + 0.28 * grief
                + (in.alone() ? 0.18 * (0.35 + 0.65 * aloneness) : 0.0)
                - 0.30 * smell
                - 0.28 * hunger
                - 0.25 * danger
                - 0.12 * ctrl;

        clear = Math.max(0.0, clear);
        bury = Math.max(0.0, bury);
        leave = Math.max(0.0, leave);
        drawNear = Math.max(0.0, drawNear);

        Choice choice = Choice.NONE;
        double topWeight = 0.0;
        if (bury >= MIN_CHOICE_SCORE) {
            double w = workWeight(bury);
            if (w > topWeight) { topWeight = w; choice = Choice.BURY_AND_LEAVE; }
        }
        if (clear >= MIN_CHOICE_SCORE) {
            double w = workWeight(clear);
            if (w > topWeight) { topWeight = w; choice = Choice.CLEAR; }
        }
        if (leave >= MIN_CHOICE_SCORE) {
            double w = leaveWeight(leave);
            if (w > topWeight) { topWeight = w; choice = Choice.LEAVE; }
        }
        if (drawNear >= MIN_DRAW_SCORE) {
            double w = drawNearWeight(drawNear);
            if (w > topWeight) { topWeight = w; choice = Choice.DRAW_NEAR; }
        }
        return new Decision(choice, clear, bury, leave, drawNear, choice == Choice.BURY_AND_LEAVE && waitMove);
    }

    // ---- mapping to the chooser's 0..100 drive scale (nothing locked) ------------------------------------------------------------

    /** Weight for purposeful farewell work (bury, clear corpse, wipe stain): strong enough to run when fed, yields to urgent needs. */
    public static double workWeight(double score) {
        return Math.clamp(22.0 + 44.0 * Math.max(0.0, score), 0.0, 68.0);
    }

    /** Weight for leaving without burying: competes directly with hunger, smell, rest, loneliness and the pull to stay. */
    public static double leaveWeight(double score) {
        return Math.clamp(20.0 + 42.0 * Math.max(0.0, score), 0.0, 62.0);
    }

    /**
     * Weight for the dead body's pull: beats idle wandering when fed and grieving, yields to meals, drinking, sleep,
     * warmth, urgent grazing and stronger company/danger wants. Never locks anyone.
     */
    public static double drawNearWeight(double score) {
        return Math.clamp(18.0 + 36.0 * Math.max(0.0, score), 0.0, 50.0);
    }

    /** Short quiet visit duration near a dead relative before the lull ends and the body may wander off or eat (ticks). */
    public static int drawVisitTicks(int attachment, double griefLevel) {
        double a = clamp01(attachment / 100.0);
        double g = clamp01(griefLevel);
        return (int) Math.round(60 + 100 * a * (0.4 + 0.6 * g));
    }

    /** Natural pause before the pull draws it back again; grows as grief fades, attachment drops, or smell rises. */
    public static int drawCooldownTicks(int attachment, double griefLevel, double smellExcess) {
        double a = clamp01(attachment / 100.0);
        double g = clamp01(griefLevel);
        double s = clamp01(smellExcess / 1.5);
        return (int) Math.round(180 + 420 * (1.0 - g) + 160 * (1.0 - a) + 200 * s);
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
     * Deterministic leadership score among collaborating relatives who can work the grave: one leads, the rest help.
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
