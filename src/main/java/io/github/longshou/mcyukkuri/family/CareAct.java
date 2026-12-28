package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.ExpressionClips;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.ToiletContact;
import io.github.longshou.mcyukkuri.motor.Braid;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import net.minecraft.world.phys.Vec3;

/**
 * One way in which a parent does something to its young, both bodies on one clock from the tick they touch. The clips are authored in pairs
 * (lore/care_acts.py); how far a body goes to the other is measured as they are drawn (pose/SkinGap). Which way a parent takes follows its own
 * numbers and body, a little differently every time: a patient one licks slowly, a bold one lifts it, a clever one with a braid uses the braid.
 */
public enum CareAct {
    LICK_LONG("rear_lick_long", "rear_licked_long"), LICK_HOIST("rear_lick_hoist", "rear_licked_hoist"), LICK_BRAID("rear_lick_braid", "rear_licked_braid"),
    TUCK("rear_tuck", "rear_tucked"),
    FEED_PRESS("mouth_feed_press", "mouth_fed_press"), FEED_PECK("mouth_feed_peck", "mouth_fed_peck"), FEED_PAT("mouth_feed_pat", "mouth_fed_pat"),
    RUB("cheek_rub", "cheek_rub"),
    RUB_SIDE("snuggle_left", "snuggle_right");

    /** What is done to the young: to its rear, with the tongue or the closed lips, or face to face. */
    public enum Work {
        LICK(CareApproach.Kind.REAR), TUCK(CareApproach.Kind.REAR), MEAL(CareApproach.Kind.FEED), RUB(CareApproach.Kind.FEED);
        final CareApproach.Kind kind;
        Work(CareApproach.Kind kind) { this.kind = kind; }
        CareApproach.Kind kindFor(YukkuriEntity child) {
            return this == RUB && !isNewborn(child) ? CareApproach.Kind.RUB_SIDE : kind;
        }
    }

    /** What the young plays once it has let go of what it held. */
    private static final String RELIEVED = "rear_relieved";
    /** The braid is laid for a newborn; from this share of the parent's size on it is too big for it. */
    private static final double BRAID_SIZE = .22;
    /** How far back a braid that reaches round the young needs her (blocks at her own size). */
    private static final double STEP_BACK = .3;
    private final String giver, receiver;

    CareAct(String giver, String receiver) { this.giver = giver; this.receiver = receiver; }

    /** What she plays: in her hat boat the version that leaves her braid over the brim; a mirrored side nuzzle swaps left/right. */
    String giver(YukkuriEntity parent) { return giver(parent, false); }
    String giver(YukkuriEntity parent, boolean mirrored) {
        String base = mirrored ? receiver : giver;
        String aboard = "boat_" + base;
        return parent.isPassenger() && ExpressionClips.hasClip(parent.assetId(), aboard) ? aboard : base;
    }
    int length() { return ClipMarkers.of(giver).length(); }

    /** The tick at which what the act is for is done: the licked young lets go, the last of the food is through; the end of one without such a tick. */
    int done() {
        var clip = ClipMarkers.of(giver);
        return clip.ticks("done", clip.ticks("pass", clip.length()));
    }

    /** The young's clip at this tick of the act and the tick it began at; null while it lets go, which is the straining clip's own. */
    record Turn(String clip, int from) {}
    Turn receiver(int tick) { return receiver(tick, false); }
    Turn receiver(int tick, boolean mirrored) {
        boolean licked = this == LICK_LONG || this == LICK_HOIST || this == LICK_BRAID;
        int let = done() + ToiletContact.RELEASE_TICKS;
        return !licked || tick < done() ? new Turn(mirrored ? giver : receiver, 0) : tick < let ? null : new Turn(RELIEVED, let);
    }

    private static boolean isNewborn(YukkuriEntity child) {
        return child.family().stage() == FamilyLife.Stage.BABY && child.childhood().isNewborn();
    }

    /** The way this parent does it now. */
    static CareAct choose(YukkuriEntity parent, YukkuriEntity child, Work work) {
        var p = parent.life().personality();
        double size = child.growthScale() * child.getScale() / (parent.growthScale() * parent.getScale());
        boolean ground = !parent.isPassenger(), braid = ground && size <= BRAID_SIZE && Braid.use(parent) == Braid.Use.FREE;
        return switch (work) {
            case LICK -> pick(parent, new CareAct[]{LICK_LONG, LICK_HOIST, LICK_BRAID}, CareTaste.licks(p.selfControl(), p.friendliness(), p.boldness(), p.intelligence(), size,
                    braid && ClipMarkers.tipped(parent.assetId(), LICK_BRAID.giver)));
            case TUCK -> TUCK;
            case RUB -> isNewborn(child) ? RUB : RUB_SIDE;
            // Over the rim of a nest she can only keep her mouth on its mouth.
            case MEAL -> FamilyFeedingContact.atCanopyRim(parent, child) ? FEED_PRESS
                    : pick(parent, new CareAct[]{FEED_PRESS, FEED_PECK, FEED_PAT}, CareTaste.meals(p.attachment(), p.friendliness(), p.boldness(), p.selfControl(),
                    braid && ClipMarkers.tipped(parent.assetId(), FEED_PAT.giver) && roomBehind(parent, child)));
        };
    }

    private static CareAct pick(YukkuriEntity parent, CareAct[] ways, double[] likes) {
        double sum = 0;
        for (double like : likes) sum += like;
        double at = parent.getRandom().nextDouble() * sum;
        for (int i = 0; i < ways.length; i++) if (likes[i] > 0 && (at -= likes[i]) <= 0) return ways[i];
        return ways[0];
    }

    private static boolean roomBehind(YukkuriEntity parent, YukkuriEntity child) {
        Vec3 away = parent.position().subtract(child.position()).multiply(1, 0, 1).normalize().scale(STEP_BACK * parent.growthScale() * parent.getScale());
        return SurfaceApproach.supported(parent, parent.position().add(away)) && parent.level().noBlockCollision(parent, parent.getBoundingBox().move(away));
    }
}
