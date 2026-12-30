package io.github.longshou.mcyukkuri.mind;

/**
 * Single rule and table of target unease levels for every cause of unease (user 12-30, docs/features/behavior-and-mind.md 情绪链).
 * Pure arithmetic with no Minecraft types.
 *
 * <p>Every positive push (standing sampler pressure or acute shock) follows one rule:
 * {@code push × (1 − unease / level)}, adding nothing at or beyond {@code level}.
 * Non-emotional discomforts stay below the minimum breakdown threshold ({@link Sweetness#BREAK_LOW} = 88), so no amount of
 * hunger, stench, dirt, weather, wounds, blows, naming or questioning breaks a body on its own.
 * Only emotional blows (and, for the rarest clinging/timid few, a baby left alone for many days) reach the breaking band.
 */
public final class UneaseLevels {
    /** Ceiling on accumulated emotional loss load carried in {@link MindLife}. */
    public static final float MAX_LOSS_LOAD = 155f;
    /** Minimum ceiling for an immediate emotional blow shock so strong blows land cleanly in distress/breaking range. */
    public static final float LOSS_SHOCK_FLOOR = 105f;
    /** Fraction of a felt emotional blow applied immediately on top of its sustained {@code loss_grief} pressure. */
    public static final float LOSS_SHOCK_SHARE = .85f;
    /** Sustained {@code loss_grief} rate per minute as a share of effective target level (high enough to hold near target against base ease). */
    public static final float LOSS_RATE_SHARE = .25f;
    /** Mean decay time (ticks) of emotional loss load for a healthy adult alone (~2.8 game days). */
    public static final float LOSS_DECAY_TAU = 2.8f * 24_000f;
    /** Maximum helplessness multiplier applied to emotional blows (never applied to a healthy adult or for hunger/luck). */
    public static final float MAX_HELPLESSNESS = 1.65f;

    /** Trait and life-stage snapshot used to shift every target level continuously. */
    public record Traits(int selfControl, int boldness, int attachment, boolean baby, boolean juvenile, boolean adult) {}

    /** Context shaping how hard sustained grief presses and how fast it eases over days. */
    public record LossContext(float helplessness, boolean hasKinLeft, boolean hasYoungToCare, boolean hasNewCarer, boolean comforted) {}

    private UneaseLevels() {}

    /**
     * The one push rule for all causes: pushes {@code amount} toward {@code level}, losing force linearly as unease approaches
     * {@code level}, and adding nothing at or beyond {@code level}.
     */
    public static float push(float amount, float unease, float level) {
        if (amount <= 0f || level <= 0f || unease >= level) return 0f;
        return amount * (1f - Math.max(0f, unease) / level);
    }

    /**
     * Target unease level (0..100+, shifted by self-control, boldness and attachment) that {@code cause} pushes toward.
     * Every non-emotional cause stays strictly below {@link Sweetness#BREAK_LOW} (88); only a baby's prolonged loneliness
     * reaches past it for the most clinging, timid and impulsive few.
     */
    public static float level(String cause, Traits t) {
        if (cause == null || cause.isEmpty()) return capped(58f, 6f, 4f, t);
        float sc = Sweetness.ramp(t.selfControl(), 0, 100);
        float bold = Sweetness.ramp(t.boldness(), 0, 100);
        float att = Sweetness.ramp(t.attachment(), 0, 100);
        return switch (cause) {
            // Smells and dirt: uneasy, low (~30-48).
            case "waste", "waste_meal", "soiled_swaddle", "puddle_step", "junk_headwear", "stale_filling" ->
                    capped(40f, 6f, 4f, sc, bold);
            case "stench", "foul_filling" -> capped(46f, 8f, 4f, sc, bold);
            case "corpse" -> capped(48f, 8f, 4f, sc, bold);

            // Weather, shelter and everyday discomforts (~30-54).
            case "homeless" -> capped(40f, 6f, 4f, sc, bold);
            case "crowded", "away_from_home", "hair_cut", "heavy_levy", "migrate_news", "migrate_object",
                 "unfair_ration", "leader_news", "rain", "soaked" -> capped(44f, 6f, 4f, sc, bold);
            case "cold" -> capped(46f, 6f, 4f, sc, bold);
            case "spicy", "bitter", "flour_withdrawal", "rule_broken", "trampoline_height" -> capped(48f, 6f, 4f, sc, bold);
            case "thunder" -> capped(54f, 6f, 6f, sc, bold);

            // Mild social friction and bullying (~48-64).
            case "scorned", "bullied", "bullied_hatless", "drive_off_attempt", "unrecognized",
                 "settlement_submit", "contest_puff", "contest_attack", "monster", "shunned", "famine" ->
                    capped(60f, 8f, 4f, sc, bold);
            case "settlement_hurt" -> capped(64f, 8f, 4f, sc, bold);

            // Missing accessory and lost treasures (~46-76).
            case "accessory_frayed", "accessory_torn", "accessory_mending" -> capped(58f, 8f, 4f, sc, bold);
            case "no_accessory", "accessory_shattered", "accessory_gone", "lost_accessory",
                 "treasure_taken", "treasure_stolen", "treasure_missed" ->
                    Math.min(Sweetness.BREAK_LOW - 6f, 72f - 8f * sc - 4f * bold + 4f * att);

            // Hunger, wounds, sickness, pain, fear, blows, naming and questioning: weepy to anguished, never the break.
            case "hungry" -> capped(66f, 8f, 4f, sc, bold);
            case "afraid", "threat" -> capped(72f, 8f, 4f, sc, bold);
            case "sickness" -> capped(74f, 8f, 4f, sc, bold);
            case "malnutrition" -> capped(76f, 8f, 4f, sc, bold);
            case "health_loss", "panic", "sole_burned", "cannibal_guilt" -> capped(78f, 8f, 4f, sc, bold);
            case "injury" -> capped(80f, 8f, 4f, sc, bold);
            case "starving" -> capped(84f, 8f, 4f, sc, bold);
            case "wounded", "insulted", "question", "forced_greet", "pet" -> capped(82f, 8f, 4f, sc, bold);
            case "renamed" -> Math.min(Sweetness.BREAK_LOW - 4f, 78f - 8f * sc - 4f * bold + 4f * att);
            case "missing_child" -> Math.min(Sweetness.BREAK_LOW - 4f, 76f - 8f * sc - 4f * bold + 4f * att);
            case "restrained", "predator_pinned", "predator_held" -> capped(84f, 8f, 4f, sc, bold);

            // Separation & loneliness (replaces scattered lostParentCeiling, separateNestCeiling and 3-5 day break rate).
            case "separate_nest" -> t.baby()
                    ? Math.min(Sweetness.BREAK_LOW - 16f, 60f - 8f * sc - 4f * bold + 4f * att)
                    : t.adult() ? 0f : Math.min(Sweetness.BREAK_LOW - 24f, 48f - 6f * sc - 4f * bold + 4f * att);
            case "lost_parent" -> t.baby()
                    ? Math.min(Sweetness.BREAK_LOW - 10f, 70f - 8f * sc - 6f * bold + 8f * att)
                    : t.adult() ? 0f : Math.min(Sweetness.BREAK_LOW - 20f, 56f - 6f * sc - 6f * bold + 6f * att);
            case "lonely" -> lonelyLevel(t);

            default -> capped(58f, 6f, 4f, sc, bold);
        };
    }

    private static float capped(float base, float scSpan, float boldSpan, Traits t) {
        return capped(base, scSpan, boldSpan, Sweetness.ramp(t.selfControl(), 0, 100), Sweetness.ramp(t.boldness(), 0, 100));
    }

    private static float capped(float base, float scSpan, float boldSpan, float sc, float bold) {
        return Math.min(Sweetness.BREAK_LOW - 2f, Math.max(20f, base - scSpan * sc - boldSpan * bold));
    }

    /** Loneliness target level: 0 for adults, ~50-65 equilibrium for juveniles, ~65-85+ for babies (rare clinging/timid few pass B). */
    public static float lonelyLevel(Traits t) {
        if (t.adult()) return 0f;
        float sc = Sweetness.ramp(t.selfControl(), 0, 100);
        float bold = Sweetness.ramp(t.boldness(), 0, 100);
        float att = Sweetness.ramp(t.attachment(), 0, 100);
        if (t.baby()) {
            float need = .50f * att + .35f * (1f - bold) + .15f * (1f - sc);
            return 62f + 74f * (float) Math.pow(need, 1.55);
        }
        return Math.min(Sweetness.BREAK_LOW - 8f, 66f - 8f * sc - 6f * bold + 12f * att);
    }

    /** Effective loneliness rate per minute after grace (ramps over 2.5 days for babies so long-lost few reach their high level). */
    public static float lonelyRate(Traits t, int aloneTicks, int grace, float ageWeight) {
        if (t.adult() || ageWeight <= 0f || aloneTicks <= grace) return 0f;
        if (t.baby()) {
            float daysAlone = Math.clamp((aloneTicks - grace) / 24_000f, 0f, 2.5f) / 2.5f;
            return (4.0f + 10.0f * daysAlone) * ageWeight;
        }
        return 6.0f * ageWeight;
    }

    /**
     * Helplessness multiplier when a body believes its carer is gone and cannot live on its own (baby, crippled, blind, or held fast).
     * Never triggered by hunger or bad luck, and a healthy adult is always {@code 1.0}.
     */
    public static float helplessness(boolean baby, boolean crippled, boolean blind, boolean heldFast, boolean carerGone) {
        if (!carerGone || (!baby && !crippled && !blind && !heldFast)) return 1f;
        float h = 1f;
        if (baby) h += .38f;
        if (crippled) h += .32f;
        if (blind) h += .28f;
        if (heldFast) h += .32f;
        return Math.clamp(h, 1f, MAX_HELPLESSNESS);
    }

    /**
     * Raw magnitude of an emotional blow before {@link Sweetness.Channel#LOSS} repeat damping and numbness:
     * {@code bond × attachment-shifted character factor × livingBy × helplessness × torture}.
     */
    public static float emotionalBlow(float bond, int attachment, int selfControl, int boldness,
                                      float livingBy, float helplessness, float torture) {
        float b = Math.clamp(bond, 0f, 1f);
        if (b <= 0f) return 0f;
        float att = Sweetness.ramp(attachment, 0, 100);
        float sc = Sweetness.ramp(selfControl, 0, 100);
        float bold = Sweetness.ramp(boldness, 0, 100);
        float charFactor = Math.max(.2f, .56f + .80f * att - .34f * sc - .08f * bold);
        return 106f * b * charFactor * Math.max(.5f, livingBy) * Math.clamp(helplessness, 1f, MAX_HELPLESSNESS) * Math.max(1f, torture);
    }

    /** Target level of sustained {@code loss_grief} pressure: reduced when kin remain, young need care, or a new carer/comfort holds it. */
    public static float lossLevel(float lossLoad, LossContext ctx) {
        if (lossLoad <= 0f) return 0f;
        float mult = 1f;
        if (ctx.hasNewCarer()) {
            mult *= .65f;
        } else {
            if (ctx.hasYoungToCare()) mult *= .65f;
            if (ctx.hasKinLeft()) mult *= .86f;
        }
        if (ctx.comforted()) mult *= .90f;
        return lossLoad * mult;
    }

    /** Sustained {@code loss_grief} push rate per minute toward {@code effectiveLevel}. */
    public static float lossRate(float effectiveLevel) {
        return Math.max(0f, effectiveLevel * LOSS_RATE_SHARE);
    }

    /** Exponentially decays {@code lossLoad} over {@code ticks}: helplessness slows recovery; kin, young, new carer and comfort speed it. */
    public static float decayLossLoad(float lossLoad, int ticks, LossContext ctx) {
        if (lossLoad <= 0.5f || ticks <= 0) return 0f;
        float ease = 1f / Math.clamp(ctx.helplessness(), 1f, MAX_HELPLESSNESS);
        if (ctx.hasNewCarer()) {
            ease *= 3.5f;
        } else {
            if (ctx.hasYoungToCare()) ease *= 2.0f;
            if (ctx.hasKinLeft()) ease *= 1.4f;
        }
        if (ctx.comforted()) ease *= 2.0f;
        float next = lossLoad * (float) Math.exp(-(double) ticks * ease / LOSS_DECAY_TAU);
        return next <= 0.5f ? 0f : next;
    }
}
