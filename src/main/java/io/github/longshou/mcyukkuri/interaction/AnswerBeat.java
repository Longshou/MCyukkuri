package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.social.OwnerFear;

/**
 * What a pet shows at once for a wheel click or gentle hand contact: the "I heard you" beat of an accepted verbal click,
 * the answer of a refusal that comes from its own state, the praised beat (E02), and the rub reaction beat (E01). Pure
 * choice by the pet's own numbers and {@code "warm"} damping fatigue; {@link WheelAnswers} and {@link OperationLife} read
 * the pet and show the beat. {@code event} is the dialogue event of the designed line, {@code interim} an existing event
 * spoken until that event has lines.
 */
public record AnswerBeat(String face, String variant, String event, String interim, FaceRules.Tier tier,
                         YukkuriAction clip, int clipTicks) {
    /** Face-only beat without a dedicated reaction clip. */
    public AnswerBeat(String face, String variant, String event, String interim, FaceRules.Tier tier) {
        this(face, variant, event, interim, tier, null, 0);
    }

    /** The numbers that split the beats: dread of the owner (0-1), traits (0-100), individual seed, and drowsy/needy state. */
    public record Stats(double dread, int obedience, int selfControl, int boldness, int attachment,
                        int friendliness, long seed, boolean drowsy, boolean needy) {
        /** Convenience constructor with neutral friendliness and zero seed (for tests and callers that do not shift ranges). */
        public Stats(double dread, int obedience, int selfControl, int boldness, int attachment, boolean drowsy, boolean needy) {
            this(dread, obedience, selfControl, boldness, attachment, 50, 0L, drowsy, needy);
        }
    }

    /** Context of a rub ({@code CareAction.RUB}, E01): {@code "warm"} bucket fatigue before this rub, crouch approach, melt eligibility, worn beauty hat, occupied mouth, mood unease (0-100), and long-absence reunion flag. */
    public record RubContext(float fBefore, boolean crouching, boolean canMelt, boolean beautyHat, boolean mouthFull,
                             float unease, boolean longAbsence) {
        public RubContext(float fBefore, boolean crouching, boolean canMelt, boolean beautyHat, boolean mouthFull) {
            this(fBefore, crouching, canMelt, beautyHat, mouthFull, 0f, false);
        }
    }

    /**
     * Chosen reaction of a stroke (E01): an optional short pre-warning beat (flinch, frown or light shy nuzzle) followed
     * by the main bounded clip, face and existing dialogue event.
     */
    public record RubBeat(
            String branch,
            YukkuriAction warnClip, String warnFace, int warnTicks,
            YukkuriAction clip, String face, int clipTicks,
            String line,
            boolean warmLift,
            boolean melted,
            boolean grantsJoy) {
        public boolean hasWarning() { return warnTicks > 0 && warnClip != null; }

        /** How the body takes the hand itself: pushes into it (up to 1), lets it be, or draws off from it (down to -1). */
        public float welcome() {
            return switch (branch) {
                case "trust_melt", "trust_melt_hat" -> 1;
                case "trust_warm" -> .9f;
                case "trust_nuzzle" -> .75f;
                case "mild_warm" -> .6f;
                case "mild_gentle" -> .4f;
                case "sleepy_ease" -> .45f;
                case "fear_warm" -> .2f;
                case "cold_polite" -> .1f;
                case "fear_extreme_ease" -> -.3f;
                case "cold_enough" -> -.4f;
                case "fear_crouch_peek" -> -.45f;
                case "fear_flinch" -> -.75f;
                case "fear_extreme_stiff" -> -1;
                default -> throw new IllegalStateException("No welcome for " + branch);
            };
        }
    }

    /** Clicks this close together (ticks) are one run: each further one shows a more visible beat (never more stats). */
    public static final int RUN_WINDOW = 60;
    /** Obedience below this pushes back at an invite it does not want; at or above it declines politely. */
    private static final int DEFIANT_OBEDIENCE = 40, PLIABLE_OBEDIENCE = 50;
    /** Self-control from which a disobedient pet declines coolly instead of puffing its cheeks. */
    private static final int COOL_SELF_CONTROL = 50;
    /** Boldness or attachment from which a pet looks up at its owner's voice. */
    private static final int LOOKS_UP = 55;

    // E01 & E02 overlapping range endpoints (design pet-interactions-r2.md §0.2 & §1.1).
    public static final double DREAD_LO = 0.10, DREAD_HI = 0.16;
    public static final double EXTREME_DREAD_LO = 0.55, EXTREME_DREAD_HI = 0.65;
    public static final double FEAR_WARM_LO = 0.26, FEAR_WARM_HI = 0.36;
    public static final double TRUST_ATT_LO = 48.0, TRUST_ATT_HI = 60.0;
    public static final double TRUST_WARM_LO = 0.12, TRUST_WARM_HI = 0.22;
    public static final double TRUST_MELT_LO = 0.36, TRUST_MELT_HI = 0.46;
    public static final double COLD_ATT_LO = 36.0, COLD_ATT_HI = 48.0;
    public static final double COLD_BOLD_LO = 55.0, COLD_BOLD_HI = 68.0;
    public static final double COLD_ENOUGH_LO = 0.28, COLD_ENOUGH_HI = 0.38;
    public static final double PRAISE_BOLD_LO = 55.0, PRAISE_BOLD_HI = 66.0;
    public static final double PRAISE_ATT_LO = 44.0, PRAISE_ATT_HI = 56.0;
    public static final double PRAISE_HIDE_LO = 55.0, PRAISE_HIDE_HI = 68.0;
    public static final double PRAISE_DEEP_LO = 0.28, PRAISE_DEEP_HI = 0.36;

    // Deterministic domain salts for individual range offsets (no shared random stream).
    private static final int DOMAIN_RUB_DREAD = 101;
    private static final int DOMAIN_RUB_EXTREME_DREAD = 102;
    private static final int DOMAIN_RUB_FEAR_WARM = 103;
    private static final int DOMAIN_RUB_TRUST_ATT = 104;
    private static final int DOMAIN_RUB_TRUST_WARM = 105;
    private static final int DOMAIN_RUB_TRUST_MELT = 106;
    private static final int DOMAIN_RUB_COLD_ATT = 107;
    private static final int DOMAIN_RUB_COLD_BOLD = 108;
    private static final int DOMAIN_RUB_COLD_ENOUGH = 109;
    private static final int DOMAIN_PRAISE_DREAD = 201;
    private static final int DOMAIN_PRAISE_BOLD = 202;
    private static final int DOMAIN_PRAISE_ATT = 203;
    private static final int DOMAIN_PRAISE_DEEP = 204;
    private static final int DOMAIN_PRAISE_HIDE = 205;

    /** Deterministic individual offset in {@code [-1, 1]} for one range domain (never touches any RNG). */
    static double domainOffset(long seed, int domainSalt) {
        long z = seed ^ (domainSalt * 0x9E3779B97F4A7C15L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z = z ^ (z >>> 31);
        double u = (z >>> 11) * (1.0 / (1L << 53));
        return u * 2.0 - 1.0;
    }

    /**
     * Per-individual cutoff guaranteed inside {@code [lo, hi]}: center shifted within half-width by half individual hash
     * offset and half auxiliary personality shift in {@code [-1, 1]}. Values below {@code lo} always take the low side;
     * values at or above {@code hi} always take the high side.
     */
    public static double shiftedCut(double lo, double hi, long seed, int domainSalt, double auxShift) {
        double center = (lo + hi) * 0.5;
        double half = (hi - lo) * 0.5;
        double shift = Math.clamp(0.5 * domainOffset(seed, domainSalt) + 0.5 * Math.clamp(auxShift, -1.0, 1.0), -1.0, 1.0);
        return Math.clamp(center + half * shift, lo, hi);
    }

    private static double dreadAux(int boldness, int selfControl) {
        return ((boldness - 50) + (selfControl - 50)) / 100.0;
    }

    private static double attAux(int friendliness) {
        return -(friendliness - 50) / 50.0;
    }

    private static double boldAux(int selfControl) {
        return (selfControl - 50) / 50.0;
    }

    private static double warmAux(int friendliness, int attachment) {
        return -((friendliness - 50) + (attachment - 50)) / 100.0;
    }

    private static double enoughAux(int selfControl, int boldness) {
        return ((selfControl - 50) - (boldness - 50)) / 100.0;
    }

    private static double fearWarmAux(double dread, int boldness) {
        return Math.clamp((dread - 0.35) / 0.30, -1.0, 1.0) * 0.5 - (boldness - 50) / 100.0;
    }

    /** Open-mouth smiling face falls back to {@code closed_smile} when the pet holds something in its mouth. */
    public static String closedIfMouthFull(String face, boolean mouthFull) {
        return mouthFull && "flushed_smile".equals(face) ? "closed_smile" : face;
    }

    /** The beat for an accepted verbal click; {@code harsh} for a scold or a stern question, {@code escalated} from the second click of a run. */
    public static AnswerBeat ack(Stats s, boolean harsh, boolean escalated) {
        // Always a notice: the answer that follows the click must be able to replace it.
        var tier = FaceRules.Tier.SHORT;
        if (s.dread() >= OwnerFear.SHRINK_DREAD) return new AnswerBeat(escalated ? "teary_frown" : "surprise", "stiffen", "", "", tier);
        if (s.drowsy()) return new AnswerBeat(escalated ? "waking" : "sleepy", "half_wake", "", "", tier);
        if (s.boldness() >= LOOKS_UP || s.attachment() >= LOOKS_UP) {
            if (harsh) return new AnswerBeat(escalated ? "confused_small" : "thinking", "look_up", "", "", tier);
            return new AnswerBeat(escalated ? "happy" : "open_smile", "perk_up", "", "", tier);
        }
        return new AnswerBeat(escalated ? "confused_small" : harsh ? "surprise" : "neutral", "attend", "", "", tier);
    }

    /** The answer to a refusal from the pet's own state ({@code fear}, {@code panic}, {@code occupied}, {@code leisure}); {@code invite} for sing, exercise, lie down, show rump. */
    public static AnswerBeat refusal(String reason, boolean invite, Stats s, boolean escalated) {
        var tier = escalated ? FaceRules.Tier.MEDIUM : FaceRules.Tier.SHORT;
        String event = invite ? "invite_refuse" : reason.equals("fear") ? "afraid" : "busy";
        String interim = invite ? (reason.equals("fear") ? "afraid" : reason.equals("leisure") ? "refuse" : "busy") : event;
        if (reason.equals("panic")) {
            // Asked while bolting: no answer and never defiance, only a start the owner can see.
            boolean pleads = s.dread() >= OwnerFear.PLEAD_DREAD || s.obedience() >= PLIABLE_OBEDIENCE;
            return new AnswerBeat(pleads ? "teary_frown" : "surprise", pleads ? "tremble_apology" : "flinch", "afraid", "afraid",
                    FaceRules.Tier.MEDIUM);
        }
        if (reason.equals("fear")) {
            if (s.dread() >= OwnerFear.PLEAD_DREAD || s.obedience() >= PLIABLE_OBEDIENCE)
                return new AnswerBeat("teary_frown", "tremble_apology", event, interim, tier);
            if (s.boldness() >= 60 && s.dread() < OwnerFear.SHRINK_DREAD) return new AnswerBeat("puff_open", "defiant", event, interim, tier);
            return new AnswerBeat("surprise", "flinch", event, interim, tier);
        }
        if (s.drowsy()) return new AnswerBeat(escalated ? "waking" : "sleepy", "slow_turn", event, interim, tier);
        if (s.needy() && !reason.equals("leisure")) return new AnswerBeat("teary", "needy", event, interim, tier);
        if (invite || reason.equals("leisure")) {
            if (s.obedience() >= DEFIANT_OBEDIENCE) return new AnswerBeat("closed_smile", "polite_decline", event, interim, tier);
            if (s.selfControl() >= COOL_SELF_CONTROL) return new AnswerBeat("hmph", "cool_decline", event, interim, tier);
            return new AnswerBeat("puff_open", "pushback", event, interim, tier);
        }
        return new AnswerBeat("surprise", "busy", event, interim, tier);
    }

    /** Plain praise at fresh {@code "warm"} fatigue (convenience overload). */
    public static AnswerBeat praised(Stats s) {
        return praised(s, 0f, false);
    }

    /** Whether {@code fBefore} reaches this individual's repeated-praise deepening range (E02). */
    public static boolean praiseDeepened(Stats s, float fBefore) {
        return fBefore >= shiftedCut(PRAISE_DEEP_LO, PRAISE_DEEP_HI, s.seed(), DOMAIN_PRAISE_DEEP, attAux(s.friendliness()));
    }

    /**
     * Plain praise that lands (E02): range-shifted split into {@code relieved} (bow), {@code proud} (puff proud), {@code aloof} (turns its eyes away and pouts),
     * {@code glad} (joy hop), and {@code shy} (shy smile), deepening on short-term repeats ({@code "warm"} bucket
     * {@code fBefore} in {@code 0.28..0.36}). Single bounded beat, returning cleanly to idle.
     */
    public static AnswerBeat praised(Stats s, float fBefore, boolean mouthFull) {
        double dreadCut = shiftedCut(DREAD_LO, DREAD_HI, s.seed(), DOMAIN_PRAISE_DREAD, dreadAux(s.boldness(), s.selfControl()));
        double boldCut = shiftedCut(PRAISE_BOLD_LO, PRAISE_BOLD_HI, s.seed(), DOMAIN_PRAISE_BOLD, boldAux(s.selfControl()));
        double attCut = shiftedCut(PRAISE_ATT_LO, PRAISE_ATT_HI, s.seed(), DOMAIN_PRAISE_ATT, attAux(s.friendliness()));
        boolean deep = praiseDeepened(s, fBefore);

        if (s.dread() >= dreadCut) {
            return new AnswerBeat("teary_smile", "relieved", "pet_praised", "caregiver", FaceRules.Tier.MEDIUM,
                    YukkuriAction.BOW, deep ? 52 : 30);
        }
        if (s.boldness() >= boldCut && s.attachment() < attCut) {
            // The self-controlled among the standoffish will not own to being pleased, until praise upon praise gets the better of it.
            if (s.selfControl() >= shiftedCut(PRAISE_HIDE_LO, PRAISE_HIDE_HI, s.seed(), DOMAIN_PRAISE_HIDE, -attAux(s.friendliness())))
                return new AnswerBeat(deep ? closedIfMouthFull("flushed_smile", mouthFull) : "pleased_aside", "aloof", "pet_praised", "caregiver",
                        FaceRules.Tier.MEDIUM, YukkuriAction.SHY, deep ? 60 : 40);
            return new AnswerBeat(deep ? "sparkle" : "smug", "proud", "pet_praised", "caregiver", FaceRules.Tier.MEDIUM,
                    YukkuriAction.PROUD, deep ? 60 : 40);
        }
        if (s.attachment() >= attCut) {
            return new AnswerBeat(deep ? "sparkle" : "happy", "glad", "pet_praised", "caregiver", FaceRules.Tier.MEDIUM,
                    YukkuriAction.JOY_HOP, deep ? 60 : 40);
        }
        String face = deep ? closedIfMouthFull("flushed_smile", mouthFull) : "closed_smile";
        return new AnswerBeat(face, "shy", "pet_praised", "caregiver", FaceRules.Tier.MEDIUM,
                YukkuriAction.SHY, deep ? 60 : 40);
    }

    /**
     * Stroke reaction (E01): split by owner dread, attachment, boldness and {@code "warm"} bucket {@code fBefore} using
     * per-individual shifted ranges. Uses only existing catalogued line events and bounded clips.
     */
    public static RubBeat rub(Stats s, RubContext c) {
        double stress = Math.clamp((c.unease() - 35.0) / 40.0, 0.0, 1.0);
        double dreadCut = shiftedCut(DREAD_LO, DREAD_HI, s.seed(), DOMAIN_RUB_DREAD,
                dreadAux(s.boldness(), s.selfControl()) - 0.35 * stress);
        if (s.dread() >= dreadCut) {
            double extremeCut = shiftedCut(EXTREME_DREAD_LO, EXTREME_DREAD_HI, s.seed(), DOMAIN_RUB_EXTREME_DREAD,
                    dreadAux(s.boldness(), s.selfControl()) - 0.35 * stress);
            double fearWarmCut = shiftedCut(FEAR_WARM_LO, FEAR_WARM_HI, s.seed(), DOMAIN_RUB_FEAR_WARM, fearWarmAux(s.dread(), s.boldness()));
            if (s.dread() >= extremeCut) {
                if (c.fBefore() >= fearWarmCut) {
                    return new RubBeat("fear_extreme_ease", YukkuriAction.STARTLE, "surprise", 10,
                            YukkuriAction.SHY, "shy_peek", 30, "soothe_teary_smile", false, false, false);
                }
                return new RubBeat("fear_extreme_stiff", YukkuriAction.STARTLE, "surprise", 10,
                        YukkuriAction.TREMBLE, "teary_frown", 30, "afraid", false, false, false);
            }
            if (c.fBefore() >= fearWarmCut) {
                return new RubBeat("fear_warm", null, "", 0,
                        YukkuriAction.BOW, "teary_smile", 36, "soothe_teary_smile", false, false, false);
            }
            if (c.crouching()) {
                return new RubBeat("fear_crouch_peek", YukkuriAction.STARTLE, "surprise", 10,
                        YukkuriAction.SHY, "shy_peek", 30, "soothe_teary_smile", false, false, false);
            }
            return new RubBeat("fear_flinch", YukkuriAction.STARTLE, "surprise", 10,
                    YukkuriAction.SHY, "teary_frown", 30, "gentle_owner_flinch", false, false, false);
        }

        double trustAttCut = shiftedCut(TRUST_ATT_LO, TRUST_ATT_HI, s.seed(), DOMAIN_RUB_TRUST_ATT, attAux(s.friendliness()));
        double trustWarmCut = shiftedCut(TRUST_WARM_LO, TRUST_WARM_HI, s.seed(), DOMAIN_RUB_TRUST_WARM,
                warmAux(s.friendliness(), s.attachment()) + 0.35 * stress - (c.longAbsence() ? 0.55 : 0.0));
        double coldAttCut = shiftedCut(COLD_ATT_LO, COLD_ATT_HI, s.seed(), DOMAIN_RUB_COLD_ATT, attAux(s.friendliness()));
        double coldBoldCut = shiftedCut(COLD_BOLD_LO, COLD_BOLD_HI, s.seed(), DOMAIN_RUB_COLD_BOLD,
                boldAux(s.selfControl()));
        if (s.attachment() < coldAttCut && s.boldness() >= coldBoldCut) {
            double enoughCut = shiftedCut(COLD_ENOUGH_LO, COLD_ENOUGH_HI, s.seed(), DOMAIN_RUB_COLD_ENOUGH,
                    enoughAux(s.selfControl(), s.boldness()) + (s.obedience() - 50) / 100.0 - 0.35 * stress);
            if (c.fBefore() >= enoughCut) {
                return new RubBeat("cold_enough", YukkuriAction.SHY, "pursed", 16,
                        YukkuriAction.SHY, "hmph", 36, "rub_enough", false, false, false);
            }
        }

        if (s.drowsy()) {
            boolean warm = s.attachment() >= trustAttCut && (c.fBefore() >= trustWarmCut || c.longAbsence());
            return new RubBeat("sleepy_ease", null, "", 0,
                    YukkuriAction.SWAY, warm ? "closed_smile" : "sleepy", 36,
                    warm ? "nuzzle_done" : "gentle", warm, false, false);
        }

        if (s.attachment() >= trustAttCut) {
            double trustMeltCut = shiftedCut(TRUST_MELT_LO, TRUST_MELT_HI, s.seed(), DOMAIN_RUB_TRUST_MELT,
                    warmAux(s.friendliness(), s.attachment()) + 0.35 * stress);
            if (c.fBefore() >= trustMeltCut && c.canMelt()) {
                return new RubBeat(c.beautyHat() ? "trust_melt_hat" : "trust_melt", null, "", 0,
                        YukkuriAction.SUNBATHE, c.beautyHat() ? "smug" : "satisfied", 70, "gentle", true, true, true);
            }
            if (c.fBefore() >= trustWarmCut || c.longAbsence()) {
                return new RubBeat("trust_warm", YukkuriAction.SHY, "closed_smile", 16,
                        YukkuriAction.MEAL_CONTENT, closedIfMouthFull("flushed_smile", c.mouthFull()), 60, "nuzzle_done", true, false, true);
            }
            return new RubBeat("trust_nuzzle", null, "", 0,
                    YukkuriAction.NUZZLE, closedIfMouthFull("flushed_smile", c.mouthFull()), 40, "gentle", false, false, true);
        }

        if (s.attachment() < coldAttCut && s.boldness() >= coldBoldCut) {
            return new RubBeat("cold_polite", null, "", 0,
                    YukkuriAction.BOW, "closed_smile", 28, "caregiver", false, false, true);
        }

        if (c.fBefore() >= trustWarmCut) {
            return new RubBeat("mild_warm", YukkuriAction.SHY, "closed_smile", 16,
                    YukkuriAction.NUZZLE, closedIfMouthFull("flushed_smile", c.mouthFull()), 40, "nuzzle_done", false, false, true);
        }
        return new RubBeat("mild_gentle", null, "", 0,
                YukkuriAction.NUZZLE, "closed_smile", 40, "gentle", false, false, true);
    }

    /** Whether a click this many ticks after the last one of the run continues it. */
    public static boolean continuesRun(long sinceLast) { return sinceLast >= 0 && sinceLast <= RUN_WINDOW; }
}
