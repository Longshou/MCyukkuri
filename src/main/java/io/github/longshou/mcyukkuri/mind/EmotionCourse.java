package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.body.RemainsRot;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.event.HomeClaim;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.FamilyTableau;
import io.github.longshou.mcyukkuri.family.KinComfort;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.WaterDistress;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.mind.GriefVow.Lost;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.Sight;
import io.github.longshou.mcyukkuri.pet.PetAftermath;
import io.github.longshou.mcyukkuri.pet.PetBedtime;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.Departure;
import io.github.longshou.mcyukkuri.social.Provocation;
import io.github.longshou.mcyukkuri.social.RumpDance;
import io.github.longshou.mcyukkuri.social.RumpDancer;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.PunishmentReaction;
import io.github.longshou.mcyukkuri.status.ThreatReaction;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.ObjIntConsumer;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Moments;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * The course of one strong feeling after the moment that set it off (docs/FEATURES.md 情绪过渡). The trigger's own reaction is
 * the onset (the bereaved stare, the flight, the puff); then a peak, an easing and a fading stage, each visible in face, idle
 * pose, pace, speech, appetite and what the individual still feels like doing. Its length is a range from the strength of the
 * cause, shifted by the individual's values; kin who nuzzle it and a night's sleep carry it through sooner. One course at a
 * time: a stronger kind replaces a weaker one, and a fading course gives way to any new one.
 * <p>Shared entries: {@link #mourn} (a death or a loss of kin), {@link #wronged} (something taken by force: anger or sorrow by
 * character), {@link #frightened} (the course that starts with a real danger), {@link #disciplined} (its owner's scold, slight, blow or
 * punished penance; {@link #soothed} and {@link #forgiven} lead it back up its recovery ladder), {@link #begin} for the rest.
 */
public final class EmotionCourse {
    public enum Kind { GRIEF, TERROR, RAGE, JOY, PARTING }

    /** What its owner did to it (the usual strength of the aftermath); a blow's own strength comes from the hurt ({@link #blow}). */
    public enum Discipline {
        SCOLD(.35f), SLIGHT(.3f), BLOW(.5f), ORNAMENT(.7f), PENANCE(.4f);
        public final float power;
        Discipline(float power) { this.power = power; }
        /** A flick (half a heart, .5) is the lighter blow, a strike (1.5) the heavier: .5 to .8. */
        public static float blow(float loss) { return .5f + .3f * Math.clamp((loss - .5f) / 1f, 0f, 1f); }
    }

    /** A kindness from the owner during an aftermath: a stroke and praise show their own step, a treat shows it in the meal's face. */
    public enum Kindness {
        RUB(true), PRAISE(true), TREAT(false);
        final boolean shows;
        Kindness(boolean shows) { this.shows = shows; }
    }
    /**
     * Mourning depth band from closeness (0-1) with per-individual overlapping transition ranges (AGENTS 区间而非阈值):
     * cold/brief overlaps across [0.17, 0.27] (0.22 +- 0.05) and brief/deep overlaps across [0.44, 0.56] (0.50 +- 0.06).
     * Pure (no Minecraft types), shared by {@link EmotionCourse} and {@code YukkuriEntity#bereave}.
     */
    public enum GriefBand {
        COLD, BRIEF, DEEP;

        static final float COLD_MID = .22f, COLD_HALF = .05f;
        static final float DEEP_MID = .50f, DEEP_HALF = .06f;

        /** Deterministic per-individual jitter in [-1, 1] so dying, bereave, course and reload agree for the same pair. */
        public static float jitter(UUID observer, UUID lost) {
            long h = (observer == null ? 0L : observer.getMostSignificantBits() ^ observer.getLeastSignificantBits())
                    ^ (lost == null ? 0x9e3779b97f4a7c15L : Long.rotateLeft(lost.getMostSignificantBits() ^ lost.getLeastSignificantBits(), 17));
            h ^= h >>> 30;
            h *= 0xbf58476d1ce4e5b9L;
            h ^= h >>> 27;
            h *= 0x94d049bb133111ebL;
            h ^= h >>> 31;
            return ((h >>> 40) / (float) ((1L << 24) - 1)) * 2f - 1f;
        }

        /** Classifies closeness (0-1) with jitter in [-1, 1] into COLD, BRIEF or DEEP. */
        public static GriefBand classify(float closeness, float jitter) {
            float c = Math.clamp(closeness, 0f, 1f);
            float j = Math.clamp(jitter, -1f, 1f);
            if (c + j * COLD_HALF < COLD_MID) return COLD;
            if (c + j * DEEP_HALF < DEEP_MID) return BRIEF;
            return DEEP;
        }

        /** Base ticks of a brief sadness (strength below the deep band): about 20-45 s (450-820 ticks), longer toward the deep edge. Deep grief keeps the full-course length. */
        public static float briefLength(float strength) {
            return 360f + 640f * bandRamp(Math.clamp(strength, 0f, 1f), .20f, .50f);
        }

        private static float bandRamp(float x, float a, float b) { return Math.clamp((x - a) / (b - a), 0f, 1f); }
    }

    public enum Stage {
        NONE, ONSET, PEAK, EASING, FADING;

        static Stage at(int elapsed, int length) { return at(elapsed, length, false); }

        static Stage at(int elapsed, int length, boolean shallow) {
            if (shallow) return elapsed < ONSET_TICKS + (int) Math.ceil(EASING_END * (length - ONSET_TICKS)) ? EASING : FADING;
            if (elapsed < ONSET_TICKS) return ONSET;
            float fraction = (elapsed - ONSET_TICKS) / (float)(length - ONSET_TICKS);
            return fraction < PEAK_END ? PEAK : fraction < EASING_END ? EASING : FADING;
        }

        Stage presentation() { return this == ONSET ? PEAK : this; }

        /** The mood pull of a course of {@code strength} at {@code elapsed} of {@code length} ticks: full through onset and peak, then
         *  tapering evenly to nothing at its end ({@link EmotionCourse#pull}). */
        static float pull(float strength, int elapsed, int length) {
            if (elapsed < ONSET_TICKS) return strength;
            float fraction = (elapsed - ONSET_TICKS) / (float) Math.max(1, length - ONSET_TICKS);
            return fraction < PEAK_END ? strength : strength * Math.clamp((1 - fraction) / (1 - PEAK_END), 0f, 1f);
        }

        /** Only the ebb of an untargeted scare can yield early to an actual family separation. */
        boolean yieldsToSeverance(Kind kind, EmotionEvent origin, UUID about, boolean danger) {
            return this == EASING && kind == Kind.TERROR && (origin == null || origin == EmotionEvent.CAPSIZED)
                    && about == null && !danger;
        }

        /** On safe footing the peak can show its wary look. The clock, words and later easing still follow the individual. */
        String capsizeLook(float lean, float strength, UUID about, boolean danger) {
            boolean wary = this == PEAK && strength <= FIRM_FRIGHT && about == null && !danger;
            return CourseFaces.face(Kind.TERROR, this, wary ? CourseFaces.BOLD : lean);
        }

        /** Whether an existing emotion course blocks a new pet aftermath (toilet/picky/tease-miss). */
        boolean blocksPetAftermath(Kind kind, boolean disciplined, int beat) {
            return kind != null && this != FADING && (!disciplined || beat > 0 || kind == Kind.TERROR);
        }

        /** Pure course length math (ticks), kept on Stage so pure-Java tests never load EmotionCourse's entity imports. */
        static float length(Kind kind, float strength, boolean shallow, int attachmentPct, int selfControlPct,
                            int boldnessPct, int friendlinessPct, float unease, boolean dependants) {
            float attachment = attachmentPct / 100f, self = selfControlPct / 100f, bold = boldnessPct / 100f, friendly = friendlinessPct / 100f;
            float worry = Math.clamp((unease - 35f) / (80f - 35f), 0f, 1f);
            return switch (kind) {
                case GRIEF -> (shallow ? GriefBand.briefLength(strength) : 1200f + (4400f - 1200f) * strength)
                        * FaceRules.recovery(attachmentPct, selfControlPct, unease) * (dependants ? .7f : 1);
                case TERROR -> (400f + (1800f - 400f) * strength) * (1.35f - .7f * bold) * (1.2f - .4f * self) * (1 + .4f * worry);
                case RAGE -> (400f + (1400f - 400f) * strength) * (1.4f - .8f * self) * (1.2f - .4f * friendly);
                case JOY -> (400f + (2400f - 400f) * strength) * (.7f + .6f * friendly) * (1 - .4f * worry);
                case PARTING -> (600f + (2400f - 600f) * strength) * (.7f + .6f * attachment);
            };
        }

        static double easingWant(float courseStrength, double timid, boolean rage) {
            double lean = rage ? 1 - Math.clamp(timid, 0, 1) : Math.clamp(timid, 0, 1);
            return rage ? 16 + 12 * Math.clamp(courseStrength, 0f, 1f) + 6 * lean
                    : 6 + 6 * Math.clamp(courseStrength, 0f, 1f) + 4 * lean;
        }
    }
    /** The opening beat of the clock. The peak look can show as soon as the trigger reaction ends. */
    static final int ONSET_TICKS = 100;
    /** The fright any threat that is not a predator starts or a flight from it gives: firm, short of the full one (1) of a predator. */
    public static final float FIRM_FRIGHT = .6f;
    static final float PEAK_END = .25f;
    private static final float EASING_END = .65f;
    /** One easing-joy dance reaction: two 2.4 s loops of the dance (inside the medium face hold); the line comes round again for the next. */
    private static final int DANCE_REACTION_TICKS = 96;

    private final YukkuriEntity entity;
    private Kind kind;
    private float strength;
    private int length, elapsed;
    /** Course ticks its own young's embrace has saved this body since it was loaded (read for the session's before and after; not saved). */
    private int kinEased;
    /** Discipline beats taken since it was loaded: a comfort session compares it, so a new one breaks the embrace (not saved). */
    private int scoldings;
    /** Whom or what it is about, and where it happened; both optional. */
    private UUID about;
    private BlockPos where;
    /** The event whose cause set this course off (null: a direct entry such as a death), so that cause alone can resolve it. */
    private EmotionEvent origin;
    /** A discipline aftermath only: the scolds in a row (1-3), the rung of {@link CourseFaces#LADDER} it shows, and since when. */
    private int beat, rung;
    private long rungSince;
    private long contrastAt = Long.MIN_VALUE / 2;
    /** Mild pet aftermath (F16 chain 7: toilet accident or picky food refusal) and its relief leg-hug return (transient). */
    private PetAftermath.Kind aftermathKind;
    private boolean aftermathWithdrawn, aftermathSulk;
    private UUID legHugOwner;
    private int legHugTicks;
    private final LineClock lineClock = new LineClock();
    /** Ticks to the next micro-beat of a long stage (counted only by the course goal while it stands still), the last one shown and the stage it counts in (none saved: read again after a load). */
    private int beatClock = BEAT_FIRST;
    private String lastBeat = "";
    private Stage beatStage;
    private final RecallClock recallClock = new RecallClock();
    private boolean running;
    /** The stage whose body behaviour the single course goal is executing now: holds the face across the easing handoff. */
    private Stage runningStage;
    private String publishedActivity;
    private Stage publishedStage;
    private GriefFocus griefFocus;
    /** Whether anyone was in sight at the last read of {@link #hasAudience} (not saved: read again within a second). */
    private boolean audience, lookedForAbout;
    private long audienceRead = Long.MIN_VALUE / 2;
    private static final int AUDIENCE_TICKS = 20;
    private static final int BEAT_FIRST = 60, BEAT_RETRY = 30;

    /** Pure salience, displacement and same-kind renewal rules for competing emotion courses (#2, #3). */
    static final class Precedence {
        static final float HYSTERESIS = .05f, FADING_FLOOR = .15f;

        static float weight(Kind kind) {
            return switch (kind) {
                case TERROR -> 1.25f;
                case PARTING -> 1.15f;
                case GRIEF, RAGE -> 1.00f;
                case JOY -> .75f;
            };
        }

        static float salience(Kind kind, float strength, int elapsed, int length) {
            return Stage.pull(strength, elapsed, length) * weight(kind);
        }

        static boolean protectedOrigin(EmotionEvent origin, int beat) {
            return origin == EmotionEvent.KIN_LOST || origin == EmotionEvent.DISCIPLINED && beat > 0;
        }

        static boolean replacesSameKind(float curStrength, EmotionEvent curOrigin, int curBeat, float inPower, EmotionEvent inOrigin, int inBeat) {
            if (protectedOrigin(curOrigin, curBeat) && !protectedOrigin(inOrigin, inBeat)) return false;
            return inPower >= curStrength;
        }

        static boolean overtakes(Kind curKind, float curStrength, int curElapsed, int curLength, boolean curFading,
                                 Kind inKind, float inPower) {
            if (curKind == null || curKind == inKind) return true;
            if (curFading) return inPower >= FADING_FLOOR;
            float curSal = salience(curKind, curStrength, curElapsed, curLength);
            float inSal = salience(inKind, inPower, 0, 300);
            if (inKind == Kind.TERROR && inPower >= FIRM_FRIGHT && curKind != Kind.TERROR) return inSal > curSal;
            return inSal > curSal + HYSTERESIS;
        }

        record FightPlan(boolean endActive, boolean stashGrief) {}

        static FightPlan fightBack(Kind curKind, boolean disciplined, boolean otherAbout) {
            if (curKind == Kind.GRIEF) return new FightPlan(true, true);
            if (curKind == Kind.TERROR && (!disciplined || otherAbout)) return new FightPlan(true, false);
            return new FightPlan(false, false);
        }

        static boolean canRebalance(Kind curKind, float curStrength, int curElapsed, int curLength, boolean curFading,
                                    boolean fighting, Kind candKind, float candPower, boolean candFading) {
            if (curKind == Kind.RAGE && fighting) return false;
            if (curKind == null) return true;
            if (candFading) return false;
            return overtakes(curKind, curStrength, curElapsed, curLength, curFading, candKind, candPower);
        }

        private Precedence() {}
    }

    /** A displaced course held alongside the foreground slot so it ages naturally and resumes once the stronger feeling ebbs. */
    private static final class Slot {
        final Kind kind;
        float strength;
        int length, elapsed;
        UUID about;
        BlockPos where;
        EmotionEvent origin;
        int beat, rung;
        long rungSince;
        PetAftermath.Kind aftermathKind;
        boolean aftermathWithdrawn, aftermathSulk;
        int lineTicks, recallTicks;
        boolean firstLineSaid;
        boolean approachConsidered, recalled;

        Slot(Kind kind) { this.kind = kind; }

        float salience() { return Precedence.salience(kind, strength, elapsed, length); }
        boolean fading(UUID owner) {
            boolean shallow = kind == Kind.GRIEF && origin == EmotionEvent.KIN_LOST && !disciplined()
                    && GriefBand.classify(strength, GriefBand.jitter(owner, about)) != GriefBand.DEEP;
            return Stage.at(elapsed, length, shallow) == Stage.FADING;
        }
        boolean disciplined() { return origin == EmotionEvent.DISCIPLINED; }
        boolean unscolded() { return aftermathKind != null && beat == 0; }
    }

    /** Displaced non-foreground courses keyed by kind (at most 5 slots total; active foreground lives in the fields below). */
    private final Slot[] displaced = new Slot[Kind.values().length];

    EmotionCourse(YukkuriEntity entity) { this.entity = entity; }

    // ---- reads -------------------------------------------------------------------------------------------------------------------
    public Kind kind() { return kind; }
    /** Shallow grief (brief sadness band): runs only EASING -> FADING (MOURN_LISTLESS, no peak cry/MOURN goal, shorter course). */
    private boolean shallowGrief() {
        return kind == Kind.GRIEF && !disciplined() && !dying() && !hurt()
                && origin == EmotionEvent.KIN_LOST
                && GriefBand.classify(strength, GriefBand.jitter(entity.getUUID(), about)) != GriefBand.DEEP;
    }
    public Stage stage() { return kind == null ? Stage.NONE : Stage.at(elapsed, length, shallowGrief()); }
    public UUID about() { return about; }
    /** How far its grief about exactly this one has come ({@link Stage#NONE} when it grieves about anyone else or not at all). */
    public Stage griefStageFor(UUID lost) { return kind == Kind.GRIEF && lost.equals(about) ? stage() : Stage.NONE; }
    /** How hard the running course hits, 0-1 (the discipline's own power, deepened by each further scold). */
    public float strength() { return strength; }
    /** The whole length of the running course in ticks (0 when none runs). */
    public int courseLength() { return length; }
    public int easedByKin() { return kinEased; }
    public int scoldings() { return scoldings; }
    public BlockPos where() { return where; }
    /** The slot this body is walking to round the one it mourns (family tableau), or null. */
    public Vec3 tableauStand() { return griefFocus == null ? null : griefFocus.stand; }
    /** Grief that still holds it back from ordinary living (home search, habitat work): not the grief carried over a severed tie. */
    public boolean mourning() { return grieving() && !carried() && !dying() && !hurt(); }
    /**
     * The nutrition below which the peak of grief gives way to feeding itself (ordinary urgent line is 30): closer loss and higher attachment
     * hold lower, yet never down to zero — even devoted adults leave before starving death (6), and young leave sooner (10).
     */
    static final class GriefHold {
        static float breakLine(float closeness, int attachment, boolean adult) {
            float devotion = Math.clamp((attachment - 20) / 45f, 0f, 1f);
            float floor = adult ? 6f : 10f;
            float raw = URGENT_NUTRITION * Math.clamp(1 - closeness * (65f + 35f * devotion) / 100f, 0f, 1f);
            return Math.max(floor, raw);
        }

        static boolean kinCallBreaks(long elapsed, boolean bereaving, boolean hearsLivingKinCall) {
            return elapsed >= 200 && !bereaving && hearsLivingKinCall;
        }
    }
    private static final float URGENT_NUTRITION = 30;

    /**
     * Whether the hunger, hurt, or a living kin's call (after initial shock) ends the peak of its grief.
     * How close the lost one was is the strength the course began with (a mate or own young 1).
     */
    private boolean peakGivesWay() {
        var life = entity.life();
        if (entity.body().healthRatio() < .5f) return true;
        if (GriefHold.kinCallBreaks(elapsed, entity.bereaving(), entity.family().hearsLivingKinCall())) return true;
        return life.nutrition() < URGENT_NUTRITION
                && life.nutrition() < GriefHold.breakLine(strength, life.personality().attachment(), entity.family().adult());
    }
    /**
     * The mourner was called away from the body (it guarded it against an eater): its walk back to the body's side is planned again, so it
     * stands beside it again; the cold stay where they are (family tableau). Not a new course and not a new visit: nothing restarts.
     */
    public void returnToLoss() {
        if (kind == Kind.GRIEF && griefFocus != null && stage() != Stage.FADING) { griefFocus.peakSeen = false; griefFocus.recalled = true; }
    }

    /** The grief of kin still dying in its sight: it may walk to the dying one, and nothing of its ordinary living is held back yet. */
    private boolean dying() { return origin == EmotionEvent.KIN_DYING; }
    /**
     * A wrong with no one and nothing to mourn (driven off, shunned, bullied, courtship refusal, scolded by its owner): only its face,
     * voice and pace stay low; it still goes about its living.
     */
    private boolean hurt() {
        return kind == Kind.GRIEF && (about == null && (origin == EmotionEvent.SOCIAL_HURT || origin == EmotionEvent.REJECTED) || disciplined());
    }
    /** The aftermath of its owner's discipline (any stage): the recovery ladder paints its face. */
    public boolean disciplined() { return kind != null && origin == EmotionEvent.DISCIPLINED; }
    /** Unscolded pet aftermath (picky refusal, toilet accident, tease miss): mild sulk until an owner scold escalates it (#11). */
    private boolean unscolded() { return disciplined() && aftermathKind != null && beat == 0; }
    /** Whether the contrast startle (ashamed or dazed, see {@link CourseFaces#contrast}) was shown since {@code tick}: a betrayal then adds only its line. */
    public boolean contrastSince(long tick) { return contrastAt >= tick; }
    /** Still cowed by its owner's discipline: the aftermath has not reached its fading tail (tearful meals, the nest time-out). */
    public boolean chastened() { return disciplined() && !unscolded() && stage() != Stage.FADING; }
    /**
     * Low over what its owner's hand did and not yet through the worst of it: a discipline aftermath, or the grief of its accessory lost (taken, shattered or burned)
     * (F 6.2.10 受罚后: scold, ornament lost, sent to the nest). What its own young comes to comfort ({@link KinComfort}).
     */
    public boolean cowed() { return kind != null && stage() != Stage.FADING && (disciplined() && !unscolded() || origin == EmotionEvent.ACCESSORY_LOST); }
    private boolean grieving() { return kind == Kind.GRIEF && stage() != Stage.FADING && stage() != Stage.NONE; }
    /** Grief still at its onset or peak: too stricken to go and plead or to start anything of its own. */
    public boolean stricken() { return kind == Kind.GRIEF && (stage() == Stage.ONSET || stage() == Stage.PEAK); }
    /** Whether the grief peak goal holds the body during bereavement (false when hunger/injury already gives way). */
    public boolean holdsBereavement() { return stricken() && !carried() && !dying() && !hurt() && !disciplined() && !peakGivesWay(); }
    public String describe() {
        if (kind == null) return "none";
        return kind.name().toLowerCase(Locale.ROOT) + " stage=" + stage().name().toLowerCase(Locale.ROOT) + " strength="
                + Math.round(strength * 100) / 100f + " elapsed=" + elapsed + "/" + length + " about=" + about
                + (disciplined() ? " beat=" + beat + " rung=" + CourseFaces.LADDER.get(rung) : "");
    }

    /** Ticks until the aftermath reaches its fading tail (0 when it is not a cowed discipline course): how long a time-out in the nest lasts. */
    public int untilFading() { return chastened() ? fadingStart() - elapsed : 0; }

    /** Low spirits keep it from starting songs, games, group play and chatting: grief and fright until they ease, anger at its height. */
    public boolean subdued() {
        Stage s = stage();
        return kind != null && switch (kind) {
            case GRIEF, TERROR -> s == Stage.ONSET || s == Stage.PEAK || s == Stage.EASING;
            case RAGE -> s == Stage.ONSET || s == Stage.PEAK;
            case JOY, PARTING -> false;
        };
    }

    /** Nutrition points taken off the "wants a meal" line: grief and fright spoil the appetite, most at the peak. */
    public float appetiteLoss() {
        if (kind == null) return 0;
        Stage s = stage();
        return switch (kind) {
            case GRIEF -> s == Stage.ONSET || s == Stage.PEAK ? 35 : s == Stage.EASING ? 15 : 0;
            case TERROR -> s == Stage.ONSET || s == Stage.PEAK ? 25 : 0;
            default -> 0;
        };
    }

    /**
     * Extra ticks a cowed pet chews an ordinary meal (0-40), read once when the meal starts: more after a harsher discipline and
     * at its peak, half of it while easing, none once the aftermath is only a fading tail.
     */
    public int chewDrag() {
        if (!chastened()) return 0;
        float stageFactor = stage() == Stage.EASING ? .5f : 1f;
        return Math.round((10 + 30 * strength) * stageFactor);
    }

    /** Walk and hop pace factor (motor/BodyAbility temperament): a mourner or a scolded pet drags itself along; the rest keep their pace. */
    public double pace() {
        if (kind != Kind.GRIEF && !disciplined()) return 1;
        return switch (stage()) {
            case ONSET, PEAK -> .7;
            case EASING -> .82;
            case FADING -> .93;
            case NONE -> 1;
        };
    }

    /** The face it wears over ordinary behaviour, or null; meals keep their chewing faces, its own goal its presentation row. */
    public String face() {
        // A cowed pet eats with wet eyes instead of the chewing faces (F 6.1 余波里吃普通粮).
        if (entity.life().mealTicks() > 0) return chastened() && rung <= 2 ? CourseFaces.LADDER.get(Math.max(rung, 1)) : null;
        if (kind == null || running && goalStage() != null && kind != Kind.RAGE && !disciplined()) return null;
        if (entity.life().isSleeping()) return grieving() && stage() != Stage.ONSET ? "teary_sleep" : null;
        return stageFace();
    }
    /** The face the feeling holds it in whatever the body is doing (a meal, its own goal's row): the face gate remembers it. Null: no course. */
    public String moodFace() { return kind == null ? null : stageFace(); }
    /** A weak, untargeted fright (a lost puff bout, a startle): no cause for tears, so its behaviour rows are the dry ones. */
    private boolean weakFright() {
        return origin != EmotionEvent.CAPSIZED && kind == Kind.TERROR && strength <= FIRM_FRIGHT && about == null && !underThreat()
                && !entity.fighting();
    }

    private String personalFace(Stage s) {
        // A weak, untargeted fright (a lost puff bout, a startle) peaks wary, not in full horror: its own onset keeps the
        // character's onset look, its peak is only afraid and its easing stays dry.
        if (s != Stage.NONE && s != Stage.FADING && weakFright()) return CourseFaces.weakFright(s, lean());
        if (origin != EmotionEvent.CAPSIZED || s != Stage.PEAK) return CourseFaces.face(kind, s, shallowGrief() ? 0f : lean());
        var water = entity.waterDistress();
        boolean struggling = water.active() && water.startled() && water.phase() != WaterDistress.Phase.RECOVER;
        return s.capsizeLook(lean(), strength, about, underThreat() || entity.fighting() || struggling);
    }

    /** The stage whose face shows now: until the executor switches from peak to easing, the running peak stage holds. */
    private Stage shownStage() {
        Stage s = stage();
        return running && runningStage == Stage.PEAK && s == Stage.EASING ? Stage.PEAK : s;
    }

    private String stageFace() {
        Stage s = shownStage();
        // A picky sulk before any scold keeps a pouting pursed face; a discipline aftermath shows its ladder rung.
        if (disciplined()) {
            if (aftermathSulk && beat == 0 && s != Stage.FADING && rung <= 1) return "pursed";
            return s != Stage.FADING || rung >= 2 ? CourseFaces.LADDER.get(rung) : CourseFaces.face(Kind.GRIEF, Stage.FADING, 0);
        }
        // Alone, anger has nobody to be shown to: the lowered brow of a sulk, not the glare of a display.
        if (kind == Kind.RAGE && (s == Stage.ONSET || s == Stage.PEAK) && !hasAudience()) return loweredBrow();
        return personalFace(s);
    }

    /** A light wound can draw the brow down while the body is still sitting out its anger, through easing and fading. */
    public String angryAcheFace() {
        return kind == Kind.RAGE ? loweredBrow() : null;
    }

    /** Ticks until this course stops being a subdued state (its fading tail); 0 when nothing subdues the body. */
    public int subduedLeft() {
        return subdued() ? Math.max(0, fadingStart() - elapsed) : 0;
    }

    private static String loweredBrow() { return CourseFaces.face(Kind.RAGE, Stage.EASING, 0); }

    /** Seeing someone is enough to glare. An addressed interaction issues a puff and takes its answer. */
    private boolean hasAudience() {
        long now = entity.level().getGameTime();
        if (now - audienceRead >= AUDIENCE_TICKS) {
            audienceRead = now;
            audience = false;
            for (var other : entity.level().getEntitiesOfClass(LivingEntity.class, entity.getBoundingBox().inflate(Sight.range(100, true)),
                    o -> o != entity && o.isAlive() && (o instanceof YukkuriEntity || o instanceof Player || o instanceof HumanNpc)))
                if (Senses.sees(entity, other)) { audience = true; break; }
        }
        return audience;
    }

    /**
     * The one a lingering anger has still to puff at (M1), or null: at its peak a bold or proud body that sees whoever it is angry at
     * close by, awake, no predator, and its own owner only for a pet that would. Once puffed, the anger glares and sulks.
     */
    private LivingEntity puffTarget() {
        if (kind != Kind.RAGE || stage() != Stage.PEAK || lineClock.firstLineSaid || about == null || disciplined()) return null;
        var t = entity.life().personality().temperament();
        if (!t.is(Gate.BOLDISH) && !t.is(Gate.PROTESTS_EXILE)) return null;
        if (entity.component(YukkuriComponents.MOUTH).isStashedFull() || entity.body().condition().needsPainExpression()) return null;
        if (entity.pet().ownedBy(about) && !entity.pet().puffsAtOwner()) return null;
        if (!(((ServerLevel)entity.level()).getEntity(about) instanceof LivingEntity other) || !other.isAlive() || other.isSpectator()
                || entity.distanceToSqr(other) > 144) return null;
        if (other instanceof YukkuriEntity peer && (peer.profile().dangerToYukkuri() || peer.life().isSleeping())) return null;
        return Senses.sees(entity, other) ? other : null;
    }

    /** Turns to the one it is angry at and puffs once; a yukkuri answers as it answers any puff ({@link Provocation#puffAt}). */
    private void puff(LivingEntity target) {
        if (!calm() || entity.faceHeld()) return;
        face(entity, target.position());
        // The words are half of the puff: she glares on until her mouth is free and it is her turn, then both come at once.
        if (yawError(entity, target.position()) > 15 || entity.hasDelayedLine() || entity.nextSpeech(2, target) > entity.level().getGameTime()
                || !Performances.play(entity, "anger.territory_puff", Facts.of("fume").to(target).priority(2))) return;
        lineClock.firstLineSaid = true;
        GameplayLog.event(entity, "emotion", "course puff target={}", target.getUUID());
        Provocation.puffAt(entity, target);
    }

    /** The reading of the individual's own character for this kind's mood (FaceRules.lean), which picks between a stage's looks. */
    private float lean() { return lean(kind); }
    private float lean(Kind of) {
        var p = entity.life().personality();
        var mood = switch (of) {
            case GRIEF, PARTING -> FaceRules.Mood.SAD;
            case TERROR -> FaceRules.Mood.FEAR;
            case RAGE -> FaceRules.Mood.ANGRY;
            case JOY -> FaceRules.Mood.JOY;
        };
        return FaceRules.lean(mood, p.attachment(), p.selfControl(), p.boldness(), p.friendliness());
    }

    /** How this individual's sorrow shows when kin die in its sight or it waits for kin it lost: restrained, tearful or openly crying. */
    public String sorrowFace() { return CourseFaces.sorrow(lean(Kind.GRIEF)); }

    /**
     * The face of the running behaviour row, changed to the individual's own where the row paints the stage's usual fright (the shaken
     * rows are authored once for everyone): a bold one is startled and wary where a timid one is teary. The row's own authored face
     * never holds over the course: each stage (onset, peak, easing, fading) paints its face as the course advances (rule T2).
     */
    public String personal(String behavior, String rowFace) {
        if (kind != Kind.TERROR || !Behaviors.SHAKEN.equals(behavior) && !Behaviors.SHAKEN_WARY.equals(behavior)
                && !Behaviors.SHAKEN_WEAK.equals(behavior) && !Behaviors.SHAKEN_WARY_WEAK.equals(behavior)) return rowFace;
        String stageFace = personalFace(shownStage());
        return stageFace == null ? rowFace : stageFace;
    }

    /**
     * The one pull this course gives the mood (mind/MindMood, design §5): its strength in full through its onset and peak, tapering
     * evenly to nothing at its end, so a course that fades lets the mood climb back by itself. 0 when none runs.
     */
    public float pull() { return kind == null ? 0 : Stage.pull(strength, elapsed, length); }

    /** The feeling of the running course for the mood: sad for a grief or a parting, fear, anger or joy; null when none runs. */
    public String family() {
        return kind == null ? null : switch (kind) {
            case GRIEF, PARTING -> "sad";
            case TERROR -> "fear";
            case RAGE -> "anger";
            case JOY -> "joy";
        };
    }

    /** The course is in its last stage: its face yields to what the body is doing and is shown only where nothing else paints one. */
    public boolean fading() { return kind != null && stage() == Stage.FADING; }

    /** The pose it falls into when it has nothing else to do, or null. */
    public YukkuriAction idle() {
        if (entity.kinWitness().holdingStand()) return null;
        Stage s = shownStage().presentation();
        if (kind == null || s == Stage.FADING) return null;
        if (aftermathSulk && beat == 0) return YukkuriAction.SULK;
        boolean peak = s == Stage.PEAK;
        return switch (kind) {
            case GRIEF -> YukkuriAction.DROOP;
            case TERROR -> peak ? YukkuriAction.COWER : YukkuriAction.LOOK_AROUND;
            case RAGE -> entity.habitat().respondingToRaid() ? YukkuriAction.STAND_GROUND : YukkuriAction.SULK;
            case JOY -> peak ? joyDances() ? YukkuriAction.RUMP_DANCE : YukkuriAction.SWAY : null;
            case PARTING -> null;
        };
    }

    /** A strong joy moves an eager, free body to shake its rump where the rest sway: the more eager, the smaller the joy that does it. */
    private boolean joyDances() { return RumpDance.joyDances(RumpDancer.eagerness(entity), strength) && RumpDancer.may(entity); }

    /** The behaviour shown while its own goal runs. */
    public String activity() {
        Stage s = shownStage();
        if (kind == null || disciplined() || legHugTicks > 0 || !running || goalStage() == null || s == Stage.ONSET && entity.hasReaction()) return null;
        boolean peak = s.presentation() == Stage.PEAK;
        return switch (kind) {
            case GRIEF -> peak ? Behaviors.MOURN : entity.hasReaction() ? null : Behaviors.MOURN_LISTLESS;
            case TERROR -> weakFright() ? peak ? Behaviors.SHAKEN_WEAK : Behaviors.SHAKEN_WARY_WEAK
                    : peak ? Behaviors.SHAKEN : Behaviors.SHAKEN_WARY;
            case RAGE -> null; // The idle sulk leaves directed threats to the interaction that owns them.
            case JOY -> null;
            case PARTING -> partedFromAbout() ? Behaviors.PARTING_GAZE : null;
        };
    }

    /** Whether the one this parting is about is truly gone: absent, far (>= 8 blocks), or out of sight. */
    private boolean partedFromAbout() { return partedFromAbout(8); }

    private boolean partedFromAbout(int distance) {
        if (about == null || !(entity.level() instanceof ServerLevel level)) return true;
        if (!(level.getEntity(about) instanceof YukkuriEntity other) || !other.isAlive()) return true;
        return entity.distanceToSqr(other) >= (double) distance * distance || !entity.hasLineOfSight(other);
    }

    /** Observes the selected presentation row after the arbiter publishes it. */
    public void observeActivity(String behavior) {
        Stage stage = stage();
        if (stage == publishedStage && Objects.equals(behavior, publishedActivity)) return;
        publishedStage = stage;
        publishedActivity = behavior;
        if (behavior == null) return;
        String phase = stage.name().toLowerCase(Locale.ROOT);
        GameplayLog.limited(entity, "emotion", "goal_" + phase + "_" + behavior, ONSET_TICKS,
                "course goal behavior kind={} stage={} behavior={}", () -> new Object[]{kind.name().toLowerCase(Locale.ROOT), phase, behavior});
    }

    /** Ordinary errands give way over the attached range. The length of that peak already grows with attachment. */
    public boolean prefersPartingGaze() {
        Stage stage = stage();
        return kind == Kind.PARTING && (stage == Stage.PEAK || stage == Stage.ONSET && !entity.hasReaction())
                && entity.life().personality().temperament().is(Gate.ATTACHED);
    }

    /**
     * Grief for kin it was cut off from (the severed tie is in the pedigree) is carried while it lives on: face, pace, lines and droop show
     * it, but it neither holds the body where it stands ({@link #goalStage}) nor counts as {@link #mourning} for home search and habitat
     * work, so the severed one goes on to live as a stray. Grief about anyone whose tie is not severed (a death or a loss) still pins it.
     */
    private boolean carried() {
        return kind == Kind.GRIEF && about != null && FamilyData.get((ServerLevel)entity.level()).severed(entity.getUUID(), about);
    }

    /** Its own fright holds the body (the peak stage, above errands and comforting): it shakes where it stands. */
    public boolean shaking() { return kind == Kind.TERROR && goalStage() == Stage.PEAK; }
    /** A fright stronger than the firm one any threat gives ({@link #FIRM_FRIGHT}: a predator's full one) at its onset or peak: real terror. */
    public boolean terrified() {
        var s = stage();
        return kind == Kind.TERROR && strength > FIRM_FRIGHT && (s == Stage.ONSET || s == Stage.PEAK);
    }

    /** Whether a pet aftermath withdrawal still holds the body (only through onset and peak; easing lives on with its face). */
    private boolean holdsAftermath() {
        return aftermathWithdrawn && kind != null && (stage() == Stage.ONSET || stage() == Stage.PEAK);
    }

    /** The stage whose body behaviour this course wants to execute now, or null when it owns no goal. */
    Stage goalStage() {
        // Pet aftermath withdrawal (peak only) and post-relief leg-hug share the easing stage (yields to meals, commands and urgent needs).
        if (legHugTicks > 0 || holdsAftermath()) return Stage.EASING;
        // A scolded pet keeps going about its living (its owner's commands included): the aftermath owns no goal, only face, pace and spirits.
        if (kind == null || carried() || dying() || hurt() || disciplined()) return null;
        Stage s = stage().presentation();
        return switch (kind) {
            case GRIEF -> s == Stage.PEAK || s == Stage.EASING ? s : null;
            // After the trembling peak a frightened body lives on normally: only its easing face, look-around idle, subdued play and person keeping-off stay.
            case TERROR -> s == Stage.PEAK ? s : null;
            case RAGE -> s == Stage.PEAK ? Stage.EASING : null;
            case PARTING -> s == Stage.PEAK ? Stage.PEAK : null;
            case JOY -> null;
        };
    }

    // ---- entries -----------------------------------------------------------------------------------------------------------------
    /**
     * Grief for a lost one (death, a lost newborn, a found body, a keeper gone): how close it was decides the strength and band
     * (cold survivors start no course; brief survivors get a short easing-only sadness; deep bonds keep the full course).
     * Shared entry for every death and loss path. {@code lost} and {@code where} may be null when unknown.
     */
    public boolean mourn(UUID lost, BlockPos at) {
        float c = closeness(lost);
        if (GriefBand.classify(c, GriefBand.jitter(entity.getUUID(), lost)) == GriefBand.COLD) return false;
        return start(Kind.GRIEF, c, lost, at, EmotionEvent.KIN_LOST);
    }

    /** Something taken or spoiled by another: a bold or quick-tempered one fumes, a meek or self-controlled one is hurt and sad. */
    public boolean wronged(UUID by, float power) { return wronged(by, power, entity.blockPosition(), null); }

    /** A keepsake or treasure taken from it: getting it back resolves the course. */
    public boolean robbed(UUID by, float power) { return wronged(by, power, entity.blockPosition(), EmotionEvent.TREASURE_STOLEN); }

    /** Anger at a thief it stands up to: {@link #resolve} ends it once the thief is gone and something is left of its own. */
    public boolean standsUpTo(UUID thief, BlockPos at) { return start(Kind.RAGE, .5f, thief, at, EmotionEvent.TREASURE_STOLEN); }

    /** Brief sadness when a courtship proposal is turned away: low face and slower pace without mourning or blocking ordinary life. */
    public boolean courtshipRefused(float power) {
        return start(Kind.GRIEF, Math.clamp(power, .15f, .5f), null, entity.blockPosition(), EmotionEvent.REJECTED);
    }

    public boolean wronged(UUID by, float power, BlockPos at) { return wronged(by, power, at, null); }

    /** {@code source}: the event whose cause the wrong is, so getting that thing back can {@link #resolve} it. */
    public boolean wronged(UUID by, float power, BlockPos at, EmotionEvent source) {
        boolean fumes = wrongedKind() == Kind.RAGE;
        return start(wrongedKind(), fumes ? power : power * .5f, by, at, source);
    }

    /** The kind {@link #wronged} will begin for this temperament, so a caller's onset face matches the course that follows. */
    public Kind wrongedKind() {
        return Ousting.fumes(entity.life().personality().temperament()) ? Kind.RAGE : Kind.GRIEF;
    }

    /** The face a course of {@code kind} opens with (its onset and peak). */
    public static String onsetFace(Kind kind) { return CourseFaces.onset(kind); }

    private boolean underThreat() {
        return entity.isPanicking() || entity.status().reactions().threat().stage() != ThreatReaction.Stage.NONE
                || entity.isOnFire();
    }

    /** The relative has really gone. An ebbing scare gives way without playing its relief over the farewell. */
    public void parted(UUID relative, BlockPos at) {
        if (stage().yieldsToSeverance(kind, origin, about, underThreat() || entity.waterDistress().active())) {
            GameplayLog.event(entity, "emotion", "course ended kind=terror overtaken=parting relative={}", relative);
            clear();
        }
        begin(Kind.PARTING, .5f, relative, at);
    }

    /**
     * Anger answering a blow the body stands up to (HD-04): the choice to stand has already weighed the fright against its nerve, so a
     * fright still running gives way and the face goes with the act. A body whose nerve breaks turns the other way ({@link #frightened}).
     */
    public boolean fightBack(UUID by) { return fightBack(by, EmotionEvent.WOUND_DISTRESS.course.power()); }
    public boolean fightBack(UUID by, float power) {
        var plan = Precedence.fightBack(kind, disciplined(), by != null && !by.equals(about));
        Slot grief = plan.stashGrief() ? snapshotActive() : null;
        if (plan.endActive()) {
            GameplayLog.event(entity, "emotion", "course {} kind={} overtaken=fight about={}",
                    grief != null ? "stashed" : "ended", kind.name().toLowerCase(Locale.ROOT), about);
            clearActiveFields();
        }
        boolean angry = begin(Kind.RAGE, power, by, entity.blockPosition());
        // Put grief back after begin() so a scolding's grief does not block the anger.
        if (grief != null) {
            if (angry) displaced[Kind.GRIEF.ordinal()] = grief;
            else if (kind == null) loadActive(grief);
        }
        return angry;
    }

    /** Afraid of exactly this one: whatever it was doing to them, its nerve is gone. */
    public boolean fears(UUID other) { return kind == Kind.TERROR && stage() != Stage.FADING && other.equals(about); }

    /** Angry with exactly this one: its anger covers what it fears of them. */
    public boolean ragesAt(UUID other) { return kind == Kind.RAGE && stage() != Stage.FADING && other.equals(about); }

    /**
     * It has made sure that the one it was frightened of is gone: a peak fright eases (never skipping straight to fading relief),
     * and an easing fright goes over into its tail. Returns true only when it reached fading.
     */
    public boolean outlived(UUID danger) {
        if (kind != Kind.TERROR || !danger.equals(about) || disciplined() || stage() == Stage.FADING) return false;
        if (stage() == Stage.EASING) {
            GameplayLog.event(entity, "emotion", "course outlived kind=terror about={} elapsed={}->{}/{}", danger, elapsed, fadingStart(), length);
            elapsed = fadingStart();
            lineClock.stageChanged();
            return true;
        }
        int to = easingStart();
        GameplayLog.event(entity, "emotion", "course outlived kind=terror about={} stage={} elapsed={}->{}/{}",
                danger, stage().name().toLowerCase(Locale.ROOT), elapsed, to, length);
        elapsed = to;
        lineClock.stageChanged();
        return false;
    }

    /** Being thrown starts the fright before impact. Its cause stays with the course through recovery and reload. */
    public void capsized(float power) {
        start(Kind.TERROR, power, null, entity.blockPosition(), EmotionEvent.CAPSIZED);
    }

    /** A real danger starts the course immediately; panic owns the presentation of the flight. */
    public void frightened(float power) {
        LivingEntity threat = entity.getLastHurtByMob();
        if (begin(Kind.TERROR, power, threat == null ? null : threat.getUUID(), entity.blockPosition())
                && (PunishmentReaction.isHuman(threat) || threat instanceof YukkuriEntity peer && peer.profile().dangerToYukkuri()))
            entity.life().personality().experienced(Trait.BOLDNESS, -1, "terrified");
    }

    /**
     * Turning to flight from {@code threat} (HD-04): whatever the body was, a fighting anger gives way to fright and the face follows
     * it. A fright already running is left as it is (its onset may be this same blow); a flight from a predator is the full fright, any other threat a firm one.
     */
    public void fledFrom(LivingEntity threat) {
        boolean predator = threat instanceof YukkuriEntity peer && peer.profile().dangerToYukkuri();
        fledFrom(threat == null ? null : threat.getUUID(), predator);
    }
    public void fledFrom(UUID threat, boolean predator) {
        // A predator flight is always the full fright and costs boldness, as before; any other flight only starts one.
        if (!predator && (kind == Kind.TERROR && stage() != Stage.FADING || entity.newbornStage())) return;
        // TERROR outranks RAGE in begin(), so a running anger ends here and the face follows the fright.
        if (begin(Kind.TERROR, predator ? 1 : FIRM_FRIGHT, threat, entity.blockPosition()) && predator)
            entity.life().personality().experienced(Trait.BOLDNESS, -1, "terrified");
    }

    /**
     * Its owner's scold, slight, blow or punished penance (F 6.1, 6.2.1, 6.2.2). The first one opens an aftermath of sorrow, or of fright
     * for a pet that shrinks ({@link Chastening#shrink}: timidity and dread of the owner); each further one while it is still cowed
     * deepens the same course instead of starting it again: the second scold breaks down crying behind its braids, the third and later
     * ones are the flattened sob, a blow after a scold bursts into a wail. Scolded out of a happy moment (a joy, or the top of its
     * ladder) it first stands startled, blank or ashamed by its wits, then the tears come. A penance the owner is still answering is
     * left to the penance, whose verdict calls this; a stronger feeling of its own (a grief, a defiant anger) is left to run.
     */
    public void disciplined(LivingEntity by, Discipline act, float power) {
        if (entity.level().isClientSide || !entity.isAlive() || entity.body().dying() || entity.profile().dangerToYukkuri()
                || !entity.pet().ownedBy(by.getUUID()) || act != Discipline.PENANCE && entity.pet().conscience().taking(by)) return;
        Stage now = stage();
        boolean cowed = chastened();
        boolean contrast = !cowed && now != Stage.FADING && kind == Kind.JOY || disciplined() && rung >= 3;
        // The fright this same blow or slight just raised (its onset, about nobody else) is this aftermath's own beginning.
        boolean ownFright = kind == Kind.TERROR && elapsed == 0 && !disciplined() && (about == null || about.equals(by.getUUID()));
        if (kind != null && now != Stage.FADING && !cowed && !contrast && !ownFright && !disciplined()) {
            GameplayLog.event(entity, "course", "disciplined kept={} act={} by={}", kind.name().toLowerCase(Locale.ROOT), act, by.getUUID());
            return;
        }
        var p = entity.life().personality();
        double dread = SocialDisposition.ownerDread(entity, by.getUUID());
        boolean shrinks = Chastening.shrinks(p.boldness(), dread);
        boolean blow = act == Discipline.BLOW;
        boolean ornament = act == Discipline.ORNAMENT;
        int next = cowed ? Math.min(3, beat + 1) : 1;
        Kind feeling = cowed ? kind : shrinks ? Kind.TERROR : Kind.GRIEF;
        // The onset shown now: the penance has its own, so has a first blow (its struck stance), a taken ornament (fear.accessory_lost), and a scold that woke it its waking.
        String face = null, step = String.valueOf(next);
        // The beat's own words replace the scold's generic answer said this same tick (they rank above it); a slight keeps its own
        // startled cry, and the wail of a blow replaces the struck cry of the same blow.
        String line = "";
        boolean scold = act == Discipline.SCOLD;
        YukkuriAction clip = null;
        if (contrast && !ornament) {
            boolean understands = Chastening.understands(p.intelligence());
            face = CourseFaces.contrast(understands); clip = YukkuriAction.STARTLE; step = "contrast";
            if (scold) line = understands ? "scold_contrast_ashamed" : "scold_contrast_dazed";
            GameplayLog.event(entity, "course", "contrast startle face={} understood={} intelligence={} from={}", face, understands,
                    p.intelligence(), kind == Kind.JOY ? "joy" : CourseFaces.LADDER.get(rung));
        } else if (blow && cowed) {
            face = CourseFaces.CRY_OUT; clip = YukkuriAction.BEG; step = "cry_out";
            line = "flick_cry_out";
        } else if (!blow && !ornament && act != Discipline.PENANCE) {
            face = CourseFaces.scolded(next, shrinks);
            clip = next == 1 ? shrinks ? YukkuriAction.DROOP : YukkuriAction.BRACE : next == 2 ? YukkuriAction.HIDE_FACE : YukkuriAction.COWER;
            if (scold) line = next == 1 ? shrinks ? "scold_shrink" : "scold_endure" : next == 2 ? "scold_break" : "scold_crushed";
        }
        int entry = contrast && !ornament || act == Discipline.PENANCE ? 1 : Chastening.entry(next, blow || ornament, shrinks, lean(Kind.GRIEF));
        int before = rung, prevElapsed = elapsed, prevLength = length;
        if (!start(feeling, cowed ? Chastening.escalate(strength, power) : power, by.getUUID(), entity.blockPosition(), EmotionEvent.DISCIPLINED)) return;
        // Taking an ornament during a running aftermath carries on from the stage she is in instead of restarting at onset.
        if (ornament && cowed) {
            length = Math.max(length, prevLength);
            if (prevElapsed >= ONSET_TICKS && prevLength > ONSET_TICKS) {
                double frac = (prevElapsed - ONSET_TICKS) / (double) (prevLength - ONSET_TICKS);
                elapsed = (int) Math.clamp(ONSET_TICKS + Math.round(frac * (length - ONSET_TICKS)), prevElapsed, length - 1);
            } else {
                elapsed = Math.min(prevElapsed, length - 1);
            }
        }
        beat = next;
        scoldings++;
        rung = cowed ? Math.min(before, entry) : entry;
        rungSince = entity.level().getGameTime();
        if (face != null && !entity.life().justWoken()) {
            entity.forceReaction(clip, face, line, FaceRules.Tier.MEDIUM, by);
            if (contrast) contrastAt = entity.level().getGameTime();
        }
        GameplayLog.event(entity, "course", "disciplined beat={} act={} face={} kind={} stage={} rung={} strength={} length={} elapsed={} shrink={} dread={} by={}",
                step, act, face == null ? "none" : face, kind.name().toLowerCase(Locale.ROOT), stage().name().toLowerCase(Locale.ROOT),
                CourseFaces.LADDER.get(rung), Math.round(strength * 100) / 100f, length, elapsed,
                Math.round(Chastening.shrink(p.boldness(), dread) * 100) / 100f, Math.round(dread * 100) / 100.0, by.getUUID());
        // A nearby young that sees its parent cowed notices on the next tick instead of waiting out a blind scan (mirrors GriefLife.noticeDying).
        for (var young : entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(10),
                y -> y != entity && y.isAlive() && !y.family().adult() && Bonds.parentOf(entity, y) && Senses.sees(y, entity))) {
            young.woundComfort().noticeNow();
        }
    }

    /**
     * A fright that outlasts the danger itself (F 6.2.4: a young gripped hard before its parent's eyes, then let go): a fright course
     * about {@code by} for the young and for its parent alike. On an owner's own pet it is the owner's aftermath (its recovery ladder from
     * the bottom rung, so a stroke or praise leads it back up); an aftermath of that owner already running on it turns into this fright,
     * one course at a time. A deeper feeling of its own (a mourning) is left to run. Returns the kind it now feels, or null.
     */
    public Kind aftershock(LivingEntity by, float power) {
        if (entity.level().isClientSide || !entity.isAlive() || entity.body().dying()) return kind;
        boolean owned = entity.pet().ownedBy(by.getUUID());
        if (disciplined()) {
            GameplayLog.event(entity, "emotion", "course ended kind={} length={} about={} by=aftershock", kind.name().toLowerCase(Locale.ROOT), length, about);
            clear();
        }
        boolean begun = start(Kind.TERROR, power, by.getUUID(), entity.blockPosition(), owned ? EmotionEvent.DISCIPLINED : null);
        if (begun && owned) { beat = 0; rung = 0; rungSince = entity.level().getGameTime(); }
        GameplayLog.event(entity, "course", "aftershock kind={} begun={} strength={} length={} owned={} by={}",
                kind == null ? "none" : kind.name().toLowerCase(Locale.ROOT), begun, Math.round(power * 100) / 100f, length, owned, by.getUUID());
        return kind;
    }

    /** Ticks until the course eases past its peak (0 when it already has, or none runs): how long a fright keeps it pressed down. */
    public int untilEased() { return kind == null ? 0 : Math.max(0, easingStart() - elapsed); }

    /**
     * Forgiven after owning up (a penance's pardon): a short, cautious tail of a teary little smile instead of joy at once (F 6.1 原谅后的余韵);
     * the more it dreads its owner the longer it lasts. A stronger feeling of its own is left to run.
     */
    public void forgiven(LivingEntity by) {
        if (entity.level().isClientSide || !entity.isAlive() || !entity.pet().ownedBy(by.getUUID())) return;
        if (kind != null && !disciplined() && stage() != Stage.FADING) return;
        double dread = SocialDisposition.ownerDread(entity, by.getUUID());
        Kind feeling = disciplined() ? kind : Chastening.shrinks(entity.life().personality().boldness(), dread) ? Kind.TERROR : Kind.GRIEF;
        if (!start(feeling, .2f, by.getUUID(), entity.blockPosition(), EmotionEvent.DISCIPLINED)) return;
        float tail = Chastening.tail(dread, recovery());
        length = Math.clamp(Math.round(ONSET_TICKS + tail / (1 - EASING_END)), 300, 24000);
        elapsed = fadingStart();
        beat = 0;
        rung = 2;
        rungSince = entity.level().getGameTime();
        GameplayLog.event(entity, "course", "forgiven tail={} kind={} rung={} dread={} by={}", length - elapsed,
                kind.name().toLowerCase(Locale.ROOT), CourseFaces.LADDER.get(rung), Math.round(dread * 100) / 100.0, by.getUUID());
    }

    /**
     * Shared pet aftermath entry (F16 chain 7: toilet accident or picky food refusal). Uses the mainline GRIEF/DISCIPLINED
     * recovery ladder so a subsequent scold flows straight into tearful chewing and a rub or owner cleanup relieves it.
     */
    public boolean petAftermath(PetAftermath.Kind cause, BlockPos at) {
        if (entity.level().isClientSide || !entity.isAlive() || entity.body().dying() || entity.profile().dangerToYukkuri()
                || cause == null || !entity.pet().isPet() || entity.pet().owner() == null) return false;
        if (stage().blocksPetAftermath(kind, disciplined(), beat)) return false;
        var p = entity.life().personality();
        var assessment = PetAftermath.assess(cause, new PetAftermath.Subject(
                p.selfControl(), p.attachment(), p.friendliness(), p.boldness(), entity.getUUID().getLeastSignificantBits()));
        UUID owner = entity.pet().owner();
        BlockPos originPos = at == null ? entity.blockPosition() : at;
        if (!start(Kind.GRIEF, assessment.power(), owner, originPos, EmotionEvent.DISCIPLINED)) return false;
        length = Math.clamp(assessment.lengthTicks(), 300, 24000);
        beat = 0;
        rung = assessment.startRung();
        rungSince = entity.level().getGameTime();
        aftermathKind = cause;
        aftermathWithdrawn = assessment.withdraws();
        aftermathSulk = assessment.sulk();
        legHugOwner = null;
        legHugTicks = 0;
        if (assessment.sulk()) {
            entity.showReaction(YukkuriAction.SULK, "pursed", "", Math.max(24, YukkuriAction.SULK.durationTicks()), FaceRules.Tier.SHORT);
        } else if (assessment.withdraws()) {
            entity.showReaction(YukkuriAction.SHY, "teary", "", Math.max(24, YukkuriAction.SHY.durationTicks()), FaceRules.Tier.SHORT);
        } else if (cause == PetAftermath.Kind.TEASE_MISS) {
            entity.showReaction(YukkuriAction.DROOP, "teary", "", Math.max(24, YukkuriAction.DROOP.durationTicks()), FaceRules.Tier.SHORT);
        }
        GameplayLog.event(entity, "aftermath",
                "kind={} course={} withdrawn={} shameless={} sulk={} power={} length={} rung={} at={}",
                cause.id(), kind.name(), aftermathWithdrawn, assessment.shameless(), aftermathSulk,
                Math.round(assessment.power() * 100) / 100f, length, CourseFaces.LADDER.get(rung), originPos);
        return true;
    }

    /**
     * Owner relief of a toilet/picky aftermath (wet-cloth cleanup perceived by sight or sound, or gentle stroke/praise):
     * ends withdrawal and sends the pet back toward its owner for a brief leg-hug nuzzle.
     */
    public boolean relieveAftermath(Player owner, String trigger, BlockPos at) {
        if (entity.level().isClientSide || !entity.isAlive() || owner == null || !entity.pet().owned(owner) || aftermathKind == null)
            return false;
        if ("cleanup".equals(trigger)) {
            BlockPos site = at == null ? owner.blockPosition() : at;
            if (aftermathKind != PetAftermath.Kind.TOILET || entity.distanceToSqr(owner) > 64.0
                    || Senses.perceives(entity, site, Cue.OWNER_ATTENDS) == null)
                return false;
        }
        var wasKind = aftermathKind;
        boolean wasWithdrawn = aftermathWithdrawn;
        aftermathKind = null;
        aftermathWithdrawn = false;
        aftermathSulk = false;
        if ("cleanup".equals(trigger) && disciplined() && beat == 0) {
            rung = Math.max(rung, 2);
            rungSince = entity.level().getGameTime();
            elapsed = Math.max(elapsed, fadingStart());
            lineClock.stageChanged();
        }
        legHugOwner = owner.getUUID();
        legHugTicks = 180;
        GameplayLog.event(entity, "aftermath",
                "relieved kind={} by={} was_withdrawn={} withdrawn=false leg_hug=pending owner={}",
                wasKind.id(), trigger, wasWithdrawn, owner.getUUID());
        return true;
    }

    public boolean aftermathWithdrawn() { return aftermathWithdrawn; }
    public boolean teaseMiss() { return aftermathKind == PetAftermath.Kind.TEASE_MISS; }
    public void clearTeaseMiss() { if (aftermathKind == PetAftermath.Kind.TEASE_MISS) aftermathKind = null; }

    /**
     * Waking rested from a real sleep dissipates lingering negative emotion courses substantially (F16 chain 11).
     */
    public boolean easedBySleep(int sleepTicks) {
        if (entity.level().isClientSide || kind == null || kind == Kind.JOY || kind == Kind.PARTING) return false;
        int advance = PetBedtime.sleepEaseAdvance(elapsed, length, sleepTicks, recovery());
        if (advance <= 0) return false;
        int before = elapsed;
        elapsed = Math.min(length, elapsed + advance);
        if (disciplined() && (stage() == Stage.FADING || elapsed >= length)) {
            rung = Math.max(rung, 3);
            rungSince = entity.level().getGameTime();
            aftermathKind = null;
            aftermathWithdrawn = false;
            aftermathSulk = false;
        }
        lineClock.stageChanged();
        boolean finished = elapsed >= length;
        GameplayLog.event(entity, "petting", "course eased kind={} before={}/{} after={}/{} sleep_ticks={} finished={}",
                kind.name().toLowerCase(Locale.ROOT), before, length, elapsed, length, sleepTicks, finished);
        if (finished) finish();
        return true;
    }

    /**
     * A stroke, praise or a treat during the aftermath: one rung up the recovery ladder at most, and only once the rung it is on has
     * shown for its minimum (FaceRules-style recovery: the clinging, impulsive and uneasy hold longer). The first kindness in the low
     * meets a dazed pause before the tears thin; the top rung ends the course. Returns the face it now shows, or null when no aftermath
     * takes the kindness.
     */
    public String soothed(Kindness how) {
        if (entity.level().isClientSide || !disciplined()) return null;
        if (aftermathKind != null && (how == Kindness.RUB || how == Kindness.PRAISE)) {
            Player owner = about == null ? null : entity.level().getPlayerByUUID(about);
            if (owner != null) relieveAftermath(owner, how.name().toLowerCase(Locale.ROOT), owner.blockPosition());
            else { aftermathKind = null; aftermathWithdrawn = false; aftermathSulk = false; }
        }
        long now = entity.level().getGameTime();
        boolean teaseTreat = how == Kindness.TREAT && aftermathKind == PetAftermath.Kind.TEASE_MISS;
        int min = teaseTreat ? 0 : Chastening.hold(recovery());
        int next = Chastening.step(rung, now - rungSince, min);
        String from = CourseFaces.LADDER.get(rung);
        if (next == rung) {
            GameplayLog.limited(entity, "course", "soothe_held", 40, "soothe held rung={} held={} min={} by={}",
                    () -> new Object[]{from, now - rungSince, min, how});
            if (how.shows) entity.showReaction(from, "", FaceRules.Tier.SHORT);
            return from;
        }
        String to = CourseFaces.LADDER.get(next);
        GameplayLog.event(entity, "course", "face_step from={} to={} by={} held={} min={} kind={}", from, to, how, now - rungSince, min,
                kind.name().toLowerCase(Locale.ROOT));
        rung = next;
        rungSince = now;
        int at = next == 1 ? easingStart() : fadingStart();
        if (elapsed < at) { elapsed = at; lineClock.stageChanged(); }
        if (how.shows) {
            YukkuriAction clip = switch (next) {
                case 1, 2 -> YukkuriAction.SHY;
                case 3 -> YukkuriAction.NUZZLE;
                case 4 -> YukkuriAction.GREET;
                default -> YukkuriAction.JOY_HOP;
            };
            // The first kindness in the low: a dazed pause where it stands; the side tears show once it has passed. Each rung says its
            // own small word (the greeting rung only shows it); the top one says it is all better.
            String line = switch (next) {
                case 2 -> "soothe_teary_smile";
                case 3 -> "soothe_nuzzle";
                case 4 -> "";
                default -> "soothe_recovered";
            };
            Entity listener = about == null ? null : entity.level().getPlayerByUUID(about);
            if (next == 1) entity.forceReaction(CourseFaces.DAZED, "soothe_dazed", FaceRules.Tier.MEDIUM, listener);
            else entity.forceReaction(clip, to, line, FaceRules.Tier.MEDIUM, listener);
        }
        if (next == CourseFaces.LADDER.size() - 1) {
            GameplayLog.event(entity, "emotion", "course ended kind={} length={} about={} by=kindness", kind.name().toLowerCase(Locale.ROOT), length, about);
            clear();
        }
        return to;
    }

    /**
     * Its own young has held it a while (the kin embrace): the tears of the aftermath give way to the small teary smile and do not come
     * back, however long the rest of it still runs.
     */
    public void heldByKin() {
        if (!disciplined() || rung >= 2) return;
        long now = entity.level().getGameTime();
        GameplayLog.event(entity, "course", "face_step from={} to={} by=kin held={} min=0 kind={}", CourseFaces.LADDER.get(rung),
                CourseFaces.LADDER.get(2), now - rungSince, kind.name().toLowerCase(Locale.ROOT));
        rung = 2;
        rungSince = now;
    }

    /** {@link FaceRules#recovery} of this individual now. */
    private float recovery() {
        var p = entity.life().personality();
        return FaceRules.recovery(p.attachment(), p.selfControl(), entity.mind().unease());
    }

    /** Start a course of {@code next} at strength 0-1. The stronger and nearer feeling leads; displaced ones return once it ebbs. */
    public boolean begin(Kind next, float power, UUID cause, BlockPos at) { return start(next, power, cause, at, null); }

    /** The course an event sets off ({@link EmotionEvent#course}); its kind may be the temperament's own ({@link #wronged}). */
    boolean begin(EmotionEvent event, UUID actor) { return begin(event, actor, 1f); }

    boolean begin(EmotionEvent event, UUID actor, float scale) {
        // Its owner's own hand taking the ornament during the aftermath is part of it (the ORNAMENT beat), not a new grief. Losing it
        // any other way (fire, breaking, another body's mouth) is still mourned.
        if (event == EmotionEvent.ACCESSORY_LOST && actor != null && chastened() && entity.pet().ownedBy(actor)) return false;
        var course = event.course;
        Kind next = course.kind() == null ? wrongedKind() : course.kind();
        float power = (course.kind() == null && next == Kind.GRIEF ? course.power() * .5f : course.power()) * Math.clamp(scale, 0f, 1f);
        return start(next, power, actor, entity.blockPosition(), event);
    }

    /**
     * A resolved cause ends its course early (foreground or displaced): the grief of a lost accessory when it is worn again, the longing
     * of a pet whose owner is back. Only the course whose own origin matches {@code cause} is touched (finding a hat never ends mourning).
     */
    public boolean resolve(EmotionEvent cause) {
        boolean resolved = false;
        if (kind != null && origin == cause && stage() != Stage.FADING) {
            int to = fadingStart();
            GameplayLog.event(entity, "emotion", "course resolved kind={} cause={} stage={} elapsed={}->{}/{}",
                    kind.name().toLowerCase(Locale.ROOT), cause.name().toLowerCase(Locale.ROOT), stage().name().toLowerCase(Locale.ROOT), elapsed, to, length);
            elapsed = to;
            lineClock.stageChanged();
            recallClock.schedule(0);
            resolved = true;
        }
        for (Slot slot : displaced) {
            if (slot != null && slot.origin == cause && !slot.fading(entity.getUUID())) {
                int to = ONSET_TICKS + (int) Math.ceil(EASING_END * (slot.length - ONSET_TICKS));
                slot.elapsed = to;
                slot.lineTicks = Math.min(slot.lineTicks, 40);
                slot.recallTicks = 0;
                resolved = true;
            }
        }
        if (resolved) rebalance();
        return resolved;
    }

    /** Kin is dying in its sight: grief starts as far as it loved, free to walk to the dying one; cold survivors start none; the death renews it into the full course. */
    /** Whether this body is cold toward {@code dying} (grief band COLD): it shows no sorrow at the death or the dying. */
    public boolean coldTo(UUID dying) {
        return GriefBand.classify(closeness(dying), GriefBand.jitter(entity.getUUID(), dying)) == GriefBand.COLD;
    }

    public boolean dyingKin(UUID dying) {
        float c = closeness(dying);
        if (coldTo(dying)) return false;
        return start(Kind.GRIEF, c * .5f, null, null, EmotionEvent.KIN_DYING);
    }

    private boolean disciplinedBlocks(Kind next, UUID cause, EmotionEvent source) {
        if (source == EmotionEvent.DISCIPLINED) return false;
        if (disciplined() && !unscolded()) {
            if (next == Kind.JOY) return true;
            if (stage() != Stage.FADING && cause != null && cause.equals(about)) return true;
        }
        for (Slot slot : displaced) {
            if (slot != null && slot.disciplined() && !slot.unscolded()) {
                if (next == Kind.JOY) return true;
                if (!slot.fading(entity.getUUID()) && cause != null && cause.equals(slot.about)) return true;
            }
        }
        return false;
    }

    private Slot snapshotActive() {
        if (kind == null) return null;
        var s = new Slot(kind);
        s.strength = strength; s.length = length; s.elapsed = elapsed;
        s.about = about; s.where = where; s.origin = origin;
        s.beat = beat; s.rung = rung; s.rungSince = rungSince;
        s.aftermathKind = aftermathKind; s.aftermathWithdrawn = aftermathWithdrawn; s.aftermathSulk = aftermathSulk;
        s.lineTicks = lineClock.ticks; s.firstLineSaid = lineClock.firstLineSaid;
        s.recallTicks = recallClock.ticks;
        if (griefFocus != null) { s.approachConsidered = griefFocus.peakSeen; s.recalled = griefFocus.recalled; }
        return s;
    }

    private void loadActive(Slot s) {
        kind = s.kind; strength = s.strength; length = s.length; elapsed = s.elapsed;
        about = s.about; where = s.where; origin = s.origin;
        beat = s.beat; rung = s.rung; rungSince = s.rungSince;
        aftermathKind = s.aftermathKind; aftermathWithdrawn = s.aftermathWithdrawn; aftermathSulk = s.aftermathSulk;
        lineClock.ticks = s.lineTicks; lineClock.firstLineSaid = s.firstLineSaid;
        recallClock.ticks = s.recallTicks;
        griefFocus = s.kind == Kind.GRIEF ? new GriefFocus(s.approachConsidered) : null;
        if (griefFocus != null) griefFocus.recalled = s.recalled;
        beatClock = ONSET_TICKS + BEAT_FIRST; lastBeat = ""; beatStage = null;
        publishedStage = null; publishedActivity = null;
        lookedForAbout = false;
    }

    private void stashActive() {
        if (kind == null) return;
        displaced[kind.ordinal()] = snapshotActive();
    }

    private void clearActiveFields() {
        kind = null; strength = 0; length = elapsed = 0; about = null; where = null; origin = null;
        griefFocus = null;
        beat = rung = 0; rungSince = 0;
        aftermathKind = null; aftermathWithdrawn = false; aftermathSulk = false;
        publishedStage = null; publishedActivity = null;
        lookedForAbout = false;
    }

    private boolean promoteDisplaced() {
        int best = bestDisplaced();
        if (best < 0) return false;
        Slot next = displaced[best];
        displaced[best] = null;
        loadActive(next);
        GameplayLog.event(entity, "emotion", "course resumed kind={} strength={} elapsed={}/{} about={}",
                kind.name().toLowerCase(Locale.ROOT), Math.round(strength * 100) / 100f, elapsed, length, about);
        return true;
    }

    private int bestDisplaced() {
        int best = -1;
        float bestSal = -1f;
        for (int i = 0; i < displaced.length; i++) {
            Slot s = displaced[i];
            if (s == null) continue;
            float sal = s.salience();
            if (best < 0 || sal > bestSal) { best = i; bestSal = sal; }
        }
        return best;
    }

    private void rebalance() {
        int best = bestDisplaced();
        if (best < 0) return;
        Slot cand = displaced[best];
        if (Precedence.canRebalance(kind, strength, elapsed, length, stage() == Stage.FADING, entity.fighting(),
                cand.kind, Stage.pull(cand.strength, cand.elapsed, cand.length), cand.fading(entity.getUUID()))) {
            stashActive();
            displaced[best] = null;
            loadActive(cand);
        }
    }

    private boolean hasDisplacedNegative() {
        for (Slot s : displaced) if (s != null && s.kind != Kind.JOY) return true;
        return false;
    }

    private boolean start(Kind next, float power, UUID cause, BlockPos at, EmotionEvent source) {
        if (entity.level().isClientSide || !entity.isAlive() || next == null || power <= 0 || entity.profile().dangerToYukkuri()) return false;
        if (disciplinedBlocks(next, cause, source)) return false;
        power = Math.min(1, power);
        var p = entity.life().personality();
        boolean inBackground = kind != null && next != kind && displaced[next.ordinal()] != null;
        if (inBackground) {
            Slot bg = displaced[next.ordinal()];
            int inBeat = source == EmotionEvent.DISCIPLINED ? Math.max(1, bg.beat) : 0;
            if (!bg.fading(entity.getUUID()) && !Precedence.replacesSameKind(bg.strength, bg.origin, bg.beat, power, source, inBeat)) {
                return true;
            }
        }
        boolean renewal = next == kind && stage() != Stage.FADING;
        if (renewal) {
            int inBeat = source == EmotionEvent.DISCIPLINED ? Math.max(1, beat) : 0;
            if (!Precedence.replacesSameKind(strength, origin, beat, power, source, inBeat)) {
                // Lesser same-kind event never resets elapsed or wipes origin/about/griefFocus/firstLineSaid (#3).
                float rem = Stage.pull(strength, elapsed, length);
                if (power >= .5f * rem) {
                    boolean shallow = origin == EmotionEvent.KIN_LOST && shallowGrief();
                    float span = length(next, power, shallow, p, entity.mind().unease(), hasDependants());
                    length = Math.clamp(Math.max(length, elapsed + Math.round(span * .25f)), 300, 24000);
                }
                return true;
            }
        }
        boolean takesLead = kind == null || next == kind
                || Precedence.overtakes(kind, strength, elapsed, length, stage() == Stage.FADING, next, power);
        boolean shallow = source == EmotionEvent.KIN_LOST
                && GriefBand.classify(power, GriefBand.jitter(entity.getUUID(), cause != null || about == null ? cause : about)) != GriefBand.DEEP;
        float span = source == EmotionEvent.DISCIPLINED ? Chastening.length(power, recovery())
                : length(next, power, shallow, p, entity.mind().unease(), hasDependants());
        if (next != Kind.PARTING) span *= .9f + .2f * entity.getRandom().nextFloat();
        int duration = Math.clamp(Math.round(span), 300, 24000);
        if (!takesLead) {
            // Remember the weaker displaced course so it can resume if the stronger feeling ebbs quickly.
            // Skip half-initialized discipline requests: their beat and rung are filled only after start() returns true.
            if (source != EmotionEvent.DISCIPLINED) {
                Slot slot = new Slot(next);
                slot.strength = power; slot.length = duration; slot.elapsed = 0;
                slot.about = cause; slot.where = at; slot.origin = source;
                slot.lineTicks = ONSET_TICKS + 40;
                displaced[next.ordinal()] = slot;
            }
            return false;
        }
        boolean sameIdentity = renewal && source == origin && Objects.equals(cause != null ? cause : about, about);
        if (kind != null && next != kind) stashActive();
        if (renewal) { power = Math.max(strength, power); duration = Math.max(duration, length - elapsed); }
        else if (displaced[next.ordinal()] != null) displaced[next.ordinal()] = null;
        kind = next; strength = power; length = duration; elapsed = 0; origin = source;
        if (next == Kind.TERROR) {
            entity.dailyLife().stop();
            entity.drive().urgent();
        }
        if (source != EmotionEvent.DISCIPLINED) { beat = rung = 0; rungSince = 0; aftermathKind = null; aftermathWithdrawn = false; aftermathSulk = false; }
        // A renewal that brings no target of its own (a social hurt, kin still dying, a fright with no source) keeps what the course mourns.
        if (cause != null || about == null) { about = cause; where = at; }
        if (!sameIdentity) griefFocus = kind == Kind.GRIEF ? new GriefFocus(false) : null;
        else if (kind == Kind.GRIEF && griefFocus == null) griefFocus = new GriefFocus(false);
        if (!sameIdentity) lineClock.begin(next, renewal);
        if (!renewal) { beatClock = ONSET_TICKS + BEAT_FIRST; lastBeat = ""; beatStage = null; lookedForAbout = false; }
        recallClock.schedule(0);
        String feeling = kind.name().toLowerCase(Locale.ROOT);
        int suppressed = renewal ? GameplayLog.admit(entity, "emotion", "renew_" + feeling, ONSET_TICKS) : 0;
        if (suppressed < 0) return true;
        float loggedStrength = Math.round(power * 100) / 100f;
        if (renewal) GameplayLog.limitedEvent(entity, "emotion", suppressed,
                "course renewed kind={} strength={} length={} about={} at={}", feeling, loggedStrength, length, about, where);
        else GameplayLog.event(entity, "emotion", "course begun kind={} strength={} length={} about={} at={} attachment={} selfControl={} boldness={} unease={}",
                feeling, loggedStrength, length, about, where, p.attachment(), p.selfControl(), p.boldness(), Math.round(entity.mind().unease()));
        return true;
    }

    /**
     * Ticks of a whole course (user 12-26: visible held reactions match player patience; slow life stays unshortened).
     * Grief: 1-3.7 min by closeness (deep mate/child peak ~40-60 s of stillness), longer for the attached and uneasy, shorter for
     * the self-controlled and a parent with young. Fright: 20 s-1.5 min (~1 min total and ~15 s peak trembling for an ordinary blow),
     * longer for the timid. Anger: 20-70 s (~11-16 s peak sulk), longer for the quick-tempered. Joy: 20 s-2 min. Parting: 30 s-2 min.
     */
    private static float length(Kind kind, float strength, boolean shallow, YukkuriPersonality p, float unease, boolean dependants) {
        return Stage.length(kind, strength, shallow, p.attachment(), p.selfControl(), p.boldness(), p.friendliness(), unease, dependants);
    }

    /** Closeness to the lost one (0-1), resolving its recorded partner copy when present (the one rule is {@link Bonds#closeness}). */
    private float closeness(UUID lost) {
        UUID lostPartner = null;
        if (lost != null && entity.level() instanceof ServerLevel server) {
            var person = FamilyData.get(server).person(lost);
            if (person != null) lostPartner = person.partner();
        }
        return Bonds.closeness(entity, lost, lostPartner);
    }

    private boolean hasDependants() {
        var data = FamilyData.get((ServerLevel)entity.level());
        for (var id : data.children(entity.getUUID()))
            if (entity.level() instanceof ServerLevel level && level.getEntity(id) instanceof YukkuriEntity child && child.isAlive()
                    && child.childhood().shouldStayWithParents()) return true;
        return false;
    }

    // ---- clock -------------------------------------------------------------------------------------------------------------------
    /**
     * Every server tick from MindLife. Comfort from kin runs the course three times as fast, sleep twice; held by its own young
     * ({@code kinWarmth} above 0: how close the pair is) the course runs faster still, up to {@link KinComfort#rate}.
     */
    void tick(boolean comforted, float kinWarmth) {
        if (legHugTicks > 0 && --legHugTicks == 0) legHugOwner = null;
        int rate = comforted ? kinWarmth > 0 ? KinComfort.rate(kinWarmth) : 3 : entity.life().isSleeping() ? 2 : 1;
        for (int i = 0; i < displaced.length; i++) {
            Slot s = displaced[i];
            if (s == null) continue;
            s.elapsed += rate;
            if (s.elapsed >= s.length) displaced[i] = null;
        }
        if (kind == null) { promoteDisplaced(); return; }
        Stage before = stage();
        if (kinWarmth > 0) kinEased += rate - 1;
        elapsed += rate;
        if (elapsed >= length) { finish(); return; }
        Stage now = stage();
        if (now != before) {
            GameplayLog.event(entity, "emotion", "course stage kind={} stage={} elapsed={}/{} comforted={}",
                    kind.name().toLowerCase(Locale.ROOT), now.name().toLowerCase(Locale.ROOT), elapsed, length, comforted);
            lineClock.stageChanged();
            if (now == Stage.FADING) recallClock.schedule((length - elapsed) / 2);
            // Left to itself the wail thins to side tears once the peak has passed: one rung, the same as a kindness would give.
            if (disciplined() && now == Stage.EASING && rung == 0) {
                GameplayLog.event(entity, "course", "face_step from={} to={} by=time held={} min=0 kind={}", CourseFaces.LADDER.get(0),
                        CourseFaces.LADDER.get(1), entity.level().getGameTime() - rungSince, kind.name().toLowerCase(Locale.ROOT));
                rung = 1;
                rungSince = entity.level().getGameTime();
            }
        }
        // When the foreground feeling has ebbed below a still-strong displaced feeling, the displaced one comes back.
        rebalance();
        if (lineClock.due(kind, now)) {
            if (voice(now)) lineClock.scheduleNext(kind, now, interval(now));
            else lineClock.waitForCalm();
        }
        if (now == Stage.FADING && kind == Kind.GRIEF && !disciplined() && !shallowGrief() && !hurt() && recallClock.due() && !recall()) recallClock.schedule(60);
    }

    /** Whether the running course keeps its body in a goal of its own that can show a beat: fright, grief, anger or a parting at a long stage. */
    private boolean beatsKind(Stage stage) {
        return (kind == Kind.TERROR || kind == Kind.GRIEF || kind == Kind.RAGE || kind == Kind.PARTING)
                && (stage == Stage.PEAK || stage == Stage.EASING) && !disciplined();
    }

    /**
     * Called by the course goal on the ticks it stands still (its own tick path; it walks home, to the remains or on a stroll
     * elsewhere): counts down to the next micro-beat of a long stage, so the held pose is not one frozen frame.
     */
    private void stationaryBeat() {
        Stage stage = stage();
        if (!beatsKind(stage)) return;
        if (stage != beatStage) { beatStage = stage; beatClock = Math.min(beatClock, BEAT_FIRST); }
        if (--beatClock > 0) return;
        beatClock = peakBeat(stage) ? PeakBeats.interval(entity.life().personality().selfControl(), entity.getRandom().nextFloat()) : BEAT_RETRY;
    }

    /** Whether the beats of this course may show tears (PERFORMANCE_RULES E1): real terror, a deep grief of an attached body, a real parting. */
    private boolean tearsAllowed() {
        int attachment = entity.life().personality().attachment();
        return PeakBeats.tearsAllowed(kind, origin, strength, shallowGrief(), attachment);
    }

    /**
     * One micro-beat inside a long stage: a flinch, a peek, a press tighter, a shiver or a welling of tears (fright); a shiver, a hidden
     * face, a look round or a sigh (grief, parting); a glare or a turn away (anger); from the existing rows, chosen by the
     * individual's own character ({@link PeakBeats}); dry where the feeling is mild. Waits for a calm body; true once shown.
     */
    private boolean peakBeat(Stage stage) {
        if (!calm() || entity.body().condition().needsPainExpression()) return false;
        var p = entity.life().personality();
        float lean = lean();
        boolean tears = tearsAllowed();
        boolean audience = kind == Kind.RAGE && hasAudience();
        String beat = PeakBeats.pick(kind, stage == Stage.PEAK, tears, audience, lean, p.selfControl(), lastBeat, entity.getRandom().nextFloat());
        var facts = Facts.of("").band(PeakBeats.band(kind, beat, tears, lean));
        String semantic = switch (kind) { case TERROR -> "fear.peak_beat"; case RAGE -> "anger.peak_beat"; default -> "sad.peak_beat"; };
        boolean shown = switch (kind) {
            case TERROR -> Performances.play(entity, "fear.peak_beat", facts);
            case RAGE -> Performances.play(entity, "anger.peak_beat", facts);
            default -> Performances.play(entity, "sad.peak_beat", facts);
        };
        if (!shown) return false;
        lastBeat = beat;
        GameplayLog.event(entity, "emotion", "course beat kind={} stage={} beat={} band={} face={} clip={} lean={} tears={}",
                kind.name().toLowerCase(Locale.ROOT), stage.name().toLowerCase(Locale.ROOT), beat, facts.band(),
                Moments.face(Moments.performanceRow(semantic, facts), 0f, ""), Performances.clip(semantic, facts), Math.round(lean * 100) / 100f, tears);
        return true;
    }

    /** The micro-beats of a long stage and how the individual's numbers choose them. Pure (no entity types), so a unit test can load it. */
    static final class PeakBeats {
        private PeakBeats() {}

        static final String[] FEAR = {"flinch", "peek", "press", "shiver", "well"}, SAD = {"shiver", "well", "look", "sigh"},
                ANGER = {"glare", "sulk"};

        static boolean tearsAllowed(Kind kind, EmotionEvent origin, float strength, boolean shallow, int attachment) {
            return switch (kind) {
                case TERROR -> strength > FIRM_FRIGHT;
                case GRIEF -> attachment >= 35 && (origin == EmotionEvent.KIN_LOST && !shallow
                        || origin == EmotionEvent.KIN_DYING || origin == EmotionEvent.SEPARATED);
                case PARTING -> attachment >= 50;
                default -> false;
            };
        }

        /** Ticks to the next beat: 70 to 130 by self-control (the controlled stay still longer), plus 0 to 70 of chance. */
        static int interval(int selfControl, float roll) { return 70 + Math.round(.6f * selfControl) + Math.round(70 * roll); }

        static String[] names(Kind kind) { return kind == Kind.TERROR ? FEAR : kind == Kind.RAGE ? ANGER : SAD; }

        /**
         * The beat weights from the character ({@code lean}: fear by timidity, sadness by attachment and weak self-control, anger by a short
         * temper; 0-1): a twitchy (low self-control) body flinches, a timid one presses tighter and wells up, a bolder one peeks to see
         * whether it has gone; a short-tempered one glares, and one with nobody to show it to tends to turn away. Tears ({@code tears}) are only
         * for real terror, deep grief and a real parting: elsewhere the beats are dry. At the easing only the gentle beats remain. The
         * beat shown last is not repeated.
         */
        static String pick(Kind kind, boolean peak, boolean tears, boolean audience, float lean, int selfControl, String last, float roll) {
            float steady = selfControl / 100f;
            String[] names = names(kind);
            float[] weight = new float[names.length];
            for (int i = 0; i < names.length; i++) {
                weight[i] = names[i].equals(last) ? 0 : switch (kind) {
                    case TERROR -> switch (names[i]) {
                        case "flinch" -> peak ? .4f + .6f * (1 - steady) : 0;
                        case "peek" -> .25f + (1 - lean);
                        case "press" -> peak ? 1.1f * lean : 0;
                        case "shiver" -> .5f;
                        default -> tears ? .1f + 1.4f * lean * (1 - steady) : 0;
                    };
                    case RAGE -> names[i].equals("glare") ? (audience ? .4f + .9f * lean : .2f) : (audience ? .2f : 1f);
                    default -> switch (names[i]) {
                        case "shiver" -> tears ? .5f : 0;
                        case "well" -> tears ? .2f + 1.2f * lean : 0;
                        case "look" -> .3f + .6f * (1 - lean);
                        default -> tears ? 0 : .6f;
                    };
                };
            }
            float total = 0;
            for (float w : weight) total += w;
            if (total <= 0) return names[names.length - 1];
            float at = Math.clamp(roll, 0f, .999f) * total;
            for (int i = 0; i < names.length; i++) {
                at -= weight[i];
                if (at < 0 && weight[i] > 0) return names[i];
            }
            return names[names.length - 1];
        }

        /** The selector band of a beat: the timid flinch and peek in their own look (horrified, teary) only in real terror; dry looks and shivers otherwise. */
        static String band(Kind kind, String beat, boolean tears, float lean) {
            return switch (kind) {
                case TERROR -> switch (beat) {
                    case "flinch" -> tears && lean >= CourseFaces.STRONG ? "flinch_timid" : "flinch";
                    case "peek" -> tears && lean >= CourseFaces.LINGERING ? "peek_timid" : "peek";
                    case "shiver" -> tears ? "shiver" : "shiver_dry";
                    default -> beat;
                };
                case RAGE -> beat;
                default -> beat.equals("look") && !tears ? "look_dry" : beat;
            };
        }
    }

    private int interval(Stage stage) {
        int base = switch (stage) { case PEAK -> 300; case EASING -> 600; default -> 100000; };
        return base + entity.getRandom().nextInt(base * 2 / 3 + 1);
    }

    private int easingStart() { return ONSET_TICKS + (int)Math.ceil(PEAK_END * (length - ONSET_TICKS)); }
    private int fadingStart() { return ONSET_TICKS + (int)Math.ceil(EASING_END * (length - ONSET_TICKS)); }

    private boolean calm() {
        return !entity.hasReaction() && !entity.life().isSleeping() && !entity.isPanicking() && entity.life().mealTicks() == 0
                && entity.level().getGameTime() >= entity.speechEnd() && !entity.hasDelayedLine() && !entity.body().dying();
    }

    /** A stage's own line: sobs at the peak of grief, a sigh of missing later; the shaking, the huff and the glow likewise. */
    private boolean voice(Stage stage) {
        // An aftermath of discipline sobs at its peak and sniffles as it eases, on the face of the rung it is on; fading, it is quiet.
        if (disciplined()) {
            // Unscolded picky/toilet/tease-miss aftermath stays quiet; from the small teary smile up it sobs no more.
            if (unscolded() || rung >= 2 || stage != Stage.PEAK && stage != Stage.EASING) return true;
            if (!calm() || entity.woundComfort().embraceClip() != null) return false; // held by its young it does not sob over the embrace
            return entity.showReaction(stageFace(), stage == Stage.PEAK ? "chastened_sob" : "chastened_sniff", FaceRules.Tier.MEDIUM);
        }
        if (stage != Stage.PEAK && (stage != Stage.EASING || kind == Kind.PARTING)) return true;
        if (kind == Kind.PARTING && !partedFromAbout(16)) return false;
        if (!calm()) return false;
        boolean peak = stage == Stage.PEAK;
        // The first easing line can become a vow. It waits for its own moment: not mumbled over a mouthful, not given up for one.
        if (kind == Kind.GRIEF && !shallowGrief() && !peak && !lineClock.firstLineSaid && about != null) {
            var data = FamilyData.get((ServerLevel)entity.level());
            var person = data.person(about);
            // Social hurt and exile also use GRIEF. A vow addresses a confirmed death.
            if (person != null && person.status == FamilyData.Status.DEAD) {
                var lost = Bonds.lostRelation(entity, about, null);
                var t = entity.life().personality().temperament();
                String event = GriefVow.event(lost, t.is(Gate.SELFISH), hasDependants());
                if (event != null) return !entity.component(YukkuriComponents.MOUTH).isStashedFull()
                        && vow(event, lost, GriefVow.style(t.is(Gate.ATTACHED), t.is(Gate.STOIC), t.is(Gate.BOLD)));
            }
        }
        // Alone it sulks wordlessly; while it still has a puff to give, the huff waits for that.
        if (kind == Kind.RAGE && !hasAudience()) return true;
        if (running && puffTarget() != null) return false;
        // Grief for a thing (a lost ornament) or a non-bereavement slight has no lost companion to sob for: only the face shows it.
        // Cold-specific mourning wording only runs when the mourner itself feels cold.
        String event = switch (kind) {
            case GRIEF -> origin != EmotionEvent.KIN_LOST || about == null ? "" : peak ? (entity.life().temperature().cold() ? "mourn_sob_cold" : "mourn_sob") : "mourn_miss";
            case TERROR -> terrorWords(peak);
            case RAGE -> "fume";
            case JOY -> peak ? "glow" : "glow_hum";
            case PARTING -> "parting_gaze";
        };
        // The easing joy of a dancer hums its line through the dance itself; the line is the same, only the clip differs.
        if (kind == Kind.JOY && !peak && joyDances())
            return Performances.play(entity, "joy.worry_to_joy", Facts.of(event));
        // Acute physical pain (wound/weak crawl) or active cover-hiding outranks the terror aftermath line so shaken_after
        // never paints over a pain face (G1) or stomps cover_hide's hushed peek cycle with horrified.
        if (kind == Kind.TERROR && (entity.body().condition().needsPainExpression() || Behaviors.COVER_HIDE.equals(entity.getBehaviorId()))) return false;
        if (kind == Kind.TERROR && !peak && event.equals("shaken_check") && !lookedForAbout) {
            lookedForAbout = true;
            lookForAbout();
            return false;
        }
        // No line to say: the course's own face already shows; a face-only hold would calm to a milder face and bounce back (G2/T2).
        if (event.isEmpty()) return true;
        // A line a running hold turned away was not said: it asks again when the body is calm, instead of spending its clock.
        // Later lines of a feeling keep the single settled tone of the feeling and its cause (never a second reckoning);
        // in terror aftermath a bold non-slave still bluffs it off ("proud") instead of being flattened to timid by TERROR's own subdued state.
        Entity target = aboutEntity();
        String tone = kind == Kind.TERROR && !entity.settlement().society().slave()
                && entity.life().personality().temperament().is(Gate.BOLD)
                ? "proud" : Performances.tone(entity, target);
        return entity.showReactionTone(event.equals("mourn_sob") || event.equals("mourn_sob_cold") ? "cry" : stageFace(), event,
                FaceRules.Tier.MEDIUM, target, tone);
    }

    /**
     * "Has it gone?" asks after a threat it no longer perceives; fear of one's own mold, burn or wound has none, so only the shaking is
     * spoken. About a person the body asks when it really looks round for them ({@link io.github.longshou.mcyukkuri.social.PersonGoal}).
     */
    private String terrorWords(boolean peak) {
        if (peak) return "shaken_after";
        return about == null || aboutPerson() || perceivesAbout() || underThreat() ? "" : "shaken_check";
    }
    private Entity aboutEntity() { return about == null ? null : ((ServerLevel) entity.level()).getEntity(about); }
    private boolean aboutPerson() { return PunishmentReaction.isHuman(aboutEntity()) || entity.person().knows(about); }
    private boolean perceivesAbout() {
        if (about == null) return false;
        var rem = entity.status().reactions().threat().remembered();
        if (rem != null && about.equals(rem.id())) return true;
        var other = aboutEntity();
        return other != null && other.isAlive()
                && (Senses.sees(entity, other) || Senses.hears(entity, Senses.soundPoint(other), null, Cue.OWNER_STEP));
    }
    private void lookForAbout() {
        if (where != null) entity.getLookControl().setLookAt(where.getX() + .5, where.getY() + 1, where.getZ() + .5, 30, 30);
        else {
            double ang = Math.toRadians(entity.getYRot() + 140);
            entity.getLookControl().setLookAt(entity.getX() - Math.sin(ang) * 4, entity.getEyeY(), entity.getZ() + Math.cos(ang) * 4, 30, 30);
        }
    }

    /** The mood line is already picked through {@link Performances#tone}; no separate terrorStyle() reckoning remains. */

    private boolean aboutDead() {
        if (about == null) return false;
        var person = FamilyData.get((ServerLevel)entity.level()).person(about);
        return person != null && person.status == FamilyData.Status.DEAD;
    }

    /** Whether the vow is said now. One that waits for its turn counts when it is said, so it is not asked for a second time. */
    private boolean vow(String event, Lost lost, String style) {
        Performances.play(entity, "bittersweet.grief_vow", Facts.of(""));
        entity.speakCueThen(event, style, () -> {
            lineClock.scheduleNext(Kind.GRIEF, Stage.EASING, interval(Stage.EASING));
            GameplayLog.event(entity, "emotion", "grief vow event={} style={} lost={} spoken=true", event, style, lost);
        });
        return lineClock.firstLineSaid;
    }

    /** Midway through a fading grief it remembers once: looks around, teary, and says so. */
    private boolean recall() {
        if (!calm()) return false;
        return Performances.play(entity, "sad.grief_recall", Facts.of(about == null ? "" : "mourn_recall"));
    }

    private void finish() {
        // "That little one will be fine" is said by a parent about its own child; a child or sibling parting stays quiet.
        boolean ownChild = kind == Kind.PARTING && about != null
                && FamilyData.get((ServerLevel)entity.level()).children(entity.getUUID()).contains(about);
        // The cautious tail after a pardon (beat 0: no scold since) closes with a small relieved word; an aftermath that faded by itself is quiet.
        String closing = disciplined() ? beat == 0 && !unscolded() ? "forgiven_tail" : null : switch (kind) {
            // The closing vow carries a lost one's share forward: only a deep grief over a confirmed death earns it.
            case GRIEF -> aboutDead() && !shallowGrief() ? "mourn_over" : null;
            case TERROR -> about == null || aboutPerson() || !lookedForAbout || perceivesAbout() || underThreat() ? null : "shaken_over";
            case PARTING -> ownChild && partedFromAbout(16) ? "parting_over" : null;
            default -> null;
        };
        boolean resumedNegative = hasDisplacedNegative();
        boolean tail = !resumedNegative && (closing != null || disciplined() && !unscolded() || CourseFaces.face(kind, Stage.FADING, 0) != null);
        // The fright of a wound that has not healed ends in the ache it leaves, not in a relieved smile (T5): derive from live body state (#7).
        boolean aching = !resumedNegative && (kind == Kind.TERROR || origin != null && origin.channel == Sweetness.Channel.PAIN)
                && (entity.body().condition().needsPainExpression() || entity.getHealth() < entity.getMaxHealth());
        GameplayLog.event(entity, "emotion", "course ended kind={} length={} about={} tail={}", kind.name().toLowerCase(Locale.ROOT), length, about,
                resumedNegative ? "resumed" : !tail ? "none" : aching ? "ache" : "settled");
        var ended = kind;
        clear();
        // A course whose last stage paints a face ends on one step only when it has a closing meaning (the closing vow, the ache of a
        // wound, a closing word): a timer alone earns no relieved smile, and a displaced negative course resuming skips any relief smile.
        if (tail && calm()) {
            if (closing != null && ended == Kind.GRIEF)
                Performances.play(entity, "bittersweet.grief_closing", Facts.of(closing));
            else if (aching) Performances.play(entity, "sad.wound_ache", Facts.of(""));
            else if (closing != null) Performances.play(entity, "joy.mood_turn", Facts.of(closing).band("closing"));
        }
    }

    private void clear() {
        clearActiveFields();
        promoteDisplaced();
    }

    // ---- save --------------------------------------------------------------------------------------------------------------------
    static final class LineClock {
        private int ticks;
        /** The one line of a joy's peak, or the first of an easing grief, has been said; an anger has given its one puff. */
        boolean firstLineSaid;

        void begin(Kind kind, boolean renewal) {
            if (kind == Kind.JOY && renewal) return;
            ticks = ONSET_TICKS + 40;
            firstLineSaid = kind == Kind.RAGE && renewal && firstLineSaid;
        }

        void stageChanged() { ticks = Math.min(ticks, 40); }

        boolean due(Kind kind, Stage stage) {
            return !(kind == Kind.JOY && stage == Stage.PEAK && firstLineSaid) && --ticks <= 0;
        }

        void scheduleNext(Kind kind, Stage stage, int delay) {
            ticks = delay;
            if (kind == Kind.JOY && stage == Stage.PEAK || kind == Kind.GRIEF && stage == Stage.EASING) firstLineSaid = true;
        }

        void waitForCalm() { ticks = 40; }

        void save(ObjIntConsumer<String> putInt) {
            putInt.accept("LineClock", ticks);
            if (firstLineSaid) putInt.accept("FirstLineSaid", 1);
        }

        void load(ToIntFunction<String> getInt, boolean hasLineClock) {
            ticks = hasLineClock ? getInt.applyAsInt("LineClock") : 200;
            firstLineSaid = getInt.applyAsInt("FirstLineSaid") != 0;
        }
    }

    static final class RecallClock {
        private int ticks;

        void schedule(int delay) { ticks = delay; }
        boolean due() { return ticks > 0 && --ticks == 0; }
        void save(ObjIntConsumer<String> putInt) { putInt.accept("RecallClock", ticks); }
        void load(ToIntFunction<String> getInt) { ticks = getInt.applyAsInt("RecallClock"); }
    }

    private static CompoundTag saveSlot(Slot s) {
        var tag = new CompoundTag();
        tag.putString("Kind", s.kind.name()); tag.putFloat("Strength", s.strength); tag.putInt("Length", s.length); tag.putInt("Elapsed", s.elapsed);
        tag.putInt("LineClock", s.lineTicks);
        if (s.firstLineSaid) tag.putInt("FirstLineSaid", 1);
        tag.putInt("RecallClock", s.recallTicks);
        if (s.kind == Kind.GRIEF) { tag.putBoolean("ApproachConsidered", s.approachConsidered); tag.putBoolean("Recalled", s.recalled); }
        if (s.about != null) tag.putUUID("About", s.about);
        if (s.where != null) tag.putLong("Where", s.where.asLong());
        if (s.origin != null) tag.putString("Origin", s.origin.name());
        if (s.disciplined()) { tag.putInt("Beat", s.beat); tag.putInt("Rung", s.rung); tag.putLong("RungSince", s.rungSince); }
        if (s.aftermathKind != null) {
            tag.putString("Aftermath", s.aftermathKind.name());
            if (s.aftermathWithdrawn) tag.putBoolean("AftermathWithdrawn", true);
            if (s.aftermathSulk) tag.putBoolean("AftermathSulk", true);
        }
        return tag;
    }

    private static Slot loadSlot(CompoundTag tag) {
        Kind k;
        try { k = Kind.valueOf(tag.getString("Kind")); } catch (IllegalArgumentException ex) { return null; }
        var s = new Slot(k);
        s.strength = Math.clamp(tag.getFloat("Strength"), 0f, 1f);
        s.length = Math.clamp(tag.getInt("Length"), 300, 24000);
        s.elapsed = Math.clamp(tag.getInt("Elapsed"), 0, s.length);
        s.about = tag.hasUUID("About") ? tag.getUUID("About") : null;
        s.where = tag.contains("Where") ? BlockPos.of(tag.getLong("Where")) : null;
        s.origin = tag.contains("Origin") ? EmotionEvent.valueOf(tag.getString("Origin")) : null;
        s.beat = tag.getInt("Beat");
        s.rung = Math.clamp(tag.getInt("Rung"), 0, CourseFaces.LADDER.size() - 2);
        s.rungSince = tag.getLong("RungSince");
        if (tag.contains("Aftermath")) {
            try { s.aftermathKind = PetAftermath.Kind.valueOf(tag.getString("Aftermath")); } catch (IllegalArgumentException ignored) {}
            s.aftermathWithdrawn = tag.getBoolean("AftermathWithdrawn");
            s.aftermathSulk = tag.getBoolean("AftermathSulk");
        }
        s.approachConsidered = tag.contains("ApproachConsidered") ? tag.getBoolean("ApproachConsidered") : Stage.at(s.elapsed, s.length) != Stage.ONSET;
        s.recalled = tag.getBoolean("Recalled");
        s.lineTicks = tag.contains("LineClock") ? tag.getInt("LineClock") : 200;
        s.firstLineSaid = tag.getInt("FirstLineSaid") != 0;
        s.recallTicks = tag.getInt("RecallClock");
        return s;
    }

    void save(CompoundTag mind) {
        if (kind != null) mind.put("Feeling", saveSlot(snapshotActive()));
        ListTag list = new ListTag();
        for (Slot s : displaced) if (s != null) list.add(saveSlot(s));
        if (!list.isEmpty()) mind.put("DisplacedFeelings", list);
    }
    void load(CompoundTag mind) {
        java.util.Arrays.fill(displaced, null);
        clearActiveFields();
        running = false;
        legHugOwner = null; legHugTicks = 0;
        if (mind.contains("Feeling")) {
            Slot loaded = loadSlot(mind.getCompound("Feeling"));
            if (loaded != null) loadActive(loaded);
        }
        if (mind.contains("DisplacedFeelings", Tag.TAG_LIST)) {
            ListTag list = mind.getList("DisplacedFeelings", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                Slot s = loadSlot(list.getCompound(i));
                if (s != null && s.kind != kind) displaced[s.kind.ordinal()] = s;
            }
        }
    }

    static float ramp(float x, float a, float b) { return Math.clamp((x - a) / (b - a), 0f, 1f); }
    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    // ---- body --------------------------------------------------------------------------------------------------------------------
    /** One look/approach per course, shared across the peak and easing goals and their interruptions. */
    private static final class GriefFocus {
        private final GoTo.Travel way = new GoTo.Travel();
        private RemainsEntity remains;
        private Vec3 stand;
        private long nextSearch;
        private boolean peakSeen;
        /** Called back to the body after guarding it: the walk back may be planned in the easing too (a peak spent elsewhere plans none there). */
        private boolean recalled;
        private String result;

        private GriefFocus(boolean peakSeen) { this.peakSeen = peakSeen; }

        private Vec3 target(YukkuriEntity y, EmotionCourse f, long now) {
            if (now >= nextSearch) {
                remains = f.about == null ? null : RemainsEntity.find((ServerLevel)y.level(), y, f.about, 16);
                nextSearch = now + 40;
            }
            Vec3 point = remains == null || remains.isRemoved() ? place(f) : remains.position();
            return point != null && y.distanceToSqr(point) <= 16 * 16 ? point : null;
        }

        private void plan(YukkuriEntity y, EmotionCourse f, Vec3 point) {
            peakSeen = true;
            // The family tableau: whoever is drawn by its tie and character walks to a slot round the body, the closest kin closest;
            // the cold stay where they stand (shared rule, family/FamilyTableau).
            double pull = f.about == null ? FamilyTableau.pullForPlace(y) : FamilyTableau.pull(y, f.closeness(f.about), f.about);
            double distance = point == null ? -1 : y.position().distanceTo(point);
            var body = remains != null && !remains.isRemoved() ? remains : null;
            double stop = y.getBbWidth() / 2 + (body == null ? .5 : body.getBbWidth() / 2 + .3);
            if (FamilyTableau.comes(pull) && distance > stop && distance <= FamilyTableau.reach(pull)) {
                Predicate<Vec3> allowed = at -> Departure.allowsAddress(y, BlockPos.containing(at));
                double ring = body == null ? stop : FamilyTableau.ring(y, body, pull, .3);
                if (body != null) {
                    for (var src : RemainsRot.sources(y, point, 0)) {
                        if (src.remains() == body) {
                            double clear = RemainsRot.retreatDistance(src.tolerance(), src.progress());
                            if (clear > 0) ring = Math.max(ring, clear + .3);
                            break;
                        }
                    }
                }
                stand = body == null ? SurfaceApproach.beside(y, point, stop, allowed)
                        : FamilyTableau.slot(y, point, body, ring, allowed);
            }
            GameplayLog.event(y, "emotion", "mourn focus target={} distance={} approach={} pull={} yawError={}",
                    point == null ? "none" : body == null ? "place" : "remains", distance, stand != null, Math.round(pull * 100) / 100.0, yawError(y, point));
        }

        private void walk(YukkuriEntity y, Vec3 point) {
            var at = stand;
            var outcome = point == null ? IntentRunner.Result.EXHAUSTED : way.tick("mourn", y, at, .7,
                    () -> SurfaceApproach.arrived(y, at), remains != null && !remains.isRemoved() ? remains : null);
            if (outcome == IntentRunner.Result.DONE) result = "arrived";
            if (outcome == IntentRunner.Result.EXHAUSTED) result = "blocked";
            if (result == null) return;
            stand = null;
            way.stop();
            SurfaceApproach.halt(y);
        }

        private void reportEnd(YukkuriEntity y, Vec3 point) {
            GameplayLog.event(y, "emotion", "mourn approach ended result={} distance={} yawError={}", result,
                    point == null ? -1 : y.position().distanceTo(point), yawError(y, point));
            result = null;
        }

        private void stop(YukkuriEntity y) {
            way.stop();
            if (stand != null || result != null) {
                stand = null;
                GameplayLog.event(y, "emotion", "mourn approach interrupted walkResult={}", result);
                result = null;
            }
        }
    }

    private static Vec3 place(EmotionCourse f) { return f.where == null ? null : Vec3.atBottomCenterOf(f.where); }
    private static float yawError(YukkuriEntity y, Vec3 point) {
        return point == null ? 0 : Math.abs(Mth.wrapDegrees(SurfaceApproach.yaw(y.position(), point) - y.getYRot()));
    }
    private static void face(YukkuriEntity y, Vec3 point) {
        if (yawError(y, point) > 3) SurfaceApproach.face(y, SurfaceApproach.yaw(y.position(), point));
    }

    /**
     * One Drive executor for the body side of the emotion course. The peak stage watches the place of a loss, sends a frightened
     * one home to tremble, or gazes after a departing child; easing sits listlessly as an idle-level offer so needs and errands win
     * without duplicating roaming strolls.
     */
    public static final class CourseGoal extends DriveGoal {
        private static final String DOMAIN = "emotion";

        static double terrorPeakWant(float courseStrength, double timid, double patient) {
            return 56 + 18 * Math.clamp(courseStrength, 0f, 1f) + 10 * Math.clamp(timid, 0, 1) - 6 * Math.clamp(patient, 0, 1);
        }
        static double griefPeakWant(float courseStrength, double attached) {
            return 56 + 18 * Math.clamp(courseStrength, 0f, 1f) + 10 * Math.clamp(attached, 0, 1);
        }
        static double legHugWant(double attached, float courseStrength) {
            return 46 + 16 * Math.clamp(attached, 0, 1) + 8 * Math.clamp(courseStrength, 0f, 1f);
        }
        static double aftermathWithdrawWant(double timid, float courseStrength) {
            return 46 + 14 * Math.clamp(timid, 0, 1) + 8 * Math.clamp(courseStrength, 0f, 1f);
        }
        static double partingWant(double attached, float courseStrength) {
            return 44 + 18 * Math.clamp(attached, 0, 1) + 10 * Math.clamp(courseStrength, 0f, 1f);
        }
        static double easingWant(float courseStrength, double timid, boolean rage) {
            return Stage.easingWant(courseStrength, timid, rage);
        }

        private final YukkuriEntity y;
        private final GoTo.Travel travel = new GoTo.Travel();
        private Stage committedStage;
        private boolean committedLegHug, committedAftermath;
        private int ticks;
        private BlockPos homeWalk;
        private Vec3 withdrawTarget, hugTarget;
        private boolean withdrew;
        private GriefFocus watched;

        public CourseGoal(YukkuriEntity y) {
            super(y);
            this.y = y;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        private EmotionCourse f() { return y.mind().feeling(); }

        private boolean baseEligible(EmotionCourse f, Stage stage) {
            // A parent carrying its young yields movement/look to getting them to safety first; the course still ticks and
            // shows its facial overlay while walking, then plays its tremble/mourn once the young are set down.
            boolean griefPeak = stage == Stage.PEAK && f.kind == Kind.GRIEF;
            boolean parting = stage == Stage.PEAK && f.kind == Kind.PARTING;
            return y.isAlive() && !y.inert() && !y.isPassenger() && !y.isPanicking()
                    && !y.isInWaterOrBubble() && !y.isOnFire() && !y.isCommandPlaying() && !y.operations().active()
                    && !(griefPeak ? f.peakGivesWay() || y.family().stemFoodUrgent() || y.life().hasUrgentNonFoodNeed()
                            : y.life().hasUrgentNeed())
                    && !y.life().isSleeping() && y.life().mealTicks() == 0 && !y.body().dying()
                    && !y.family().laboring() && !y.family().carry().carrying() && !y.mind().nonYukkuri() && !HomeClaim.retreating(y)
                    && !y.social().recallingOwnHat() && !y.headwear().gatheringShard()
                    && (!parting || !y.pet().care().walk().towed() && (committed() || !y.duty().claimed()));
        }

        @Override protected boolean eligible() {
            var f = f();
            var stage = f.goalStage();
            return stage != null && baseEligible(f, stage);
        }

        @Override protected List<Desire> wants() {
            var f = f();
            var stage = f.goalStage();
            if (stage == null) return List.of();
            var t = y.life().personality().temperament();
            if (f.legHugTicks > 0) {
                var owner = f.legHugOwner;
                return List.of(Desire.offer(DOMAIN, "leg_hug", owner, legHugWant(t.attached(), f.strength), 0,
                        io.github.longshou.mcyukkuri.intent.Tier.ORDINARY,
                        () -> List.of(y.blockPosition(), owner == null ? "" : owner), () -> "leg_hug"));
            }
            if (f.holdsAftermath()) {
                var aftermath = f.aftermathKind;
                return List.of(Desire.offer(DOMAIN, "aftermath", aftermath, aftermathWithdrawWant(t.timid(), f.strength), 0,
                        io.github.longshou.mcyukkuri.intent.Tier.ORDINARY,
                        () -> List.of(y.blockPosition(), aftermath == null ? "" : aftermath, withdrew), () -> "aftermath_withdraw"));
            }
            var kind = f.kind;
            var about = f.about;
            var aboutKey = about == null ? "" : about;
            if (stage == Stage.PEAK) {
                if (kind == Kind.TERROR) {
                    double want = terrorPeakWant(f.strength, t.timid(), t.patient());
                    return List.of(Desire.offer(DOMAIN, "peak_terror", about, want, 0,
                            io.github.longshou.mcyukkuri.intent.Tier.ORDINARY,
                            () -> List.of(kind, stage, aboutKey), () -> "terror_peak"));
                }
                if (kind == Kind.PARTING) {
                    return List.of(Desire.offer(DOMAIN, "parting", about, partingWant(t.attached(), f.strength), 0,
                            io.github.longshou.mcyukkuri.intent.Tier.ORDINARY,
                            () -> List.of(kind, stage, aboutKey), () -> "parting_gaze"));
                }
                // The shock of a loss stops the body where it is; once it has passed, the mourning is weighed against the other wants.
                return List.of(Desire.offer(DOMAIN, "peak_grief", about, griefPeakWant(f.strength, t.attached()), 0,
                        y.bereaving() ? io.github.longshou.mcyukkuri.intent.Tier.URGENT : io.github.longshou.mcyukkuri.intent.Tier.ORDINARY,
                        () -> List.of(kind, stage, aboutKey), () -> "grief_peak"));
            }
            String id = kind == Kind.RAGE ? "rage" : "easing";
            return List.of(Desire.offer(DOMAIN, id, about, easingWant(f.strength, t.timid(), kind == Kind.RAGE), 0,
                    io.github.longshou.mcyukkuri.intent.Tier.ORDINARY,
                    () -> List.of(kind, stage, aboutKey), () -> id));
        }

        @Override public Commitment commitment() { return committedStage == Stage.PEAK ? Commitment.SOFT : Commitment.NONE; }

        @Override public boolean stillValid() {
            var f = f();
            var stage = f.goalStage();
            return stage != null && stage == committedStage && (f.legHugTicks > 0) == committedLegHug
                    && (f.legHugTicks <= 0 && f.holdsAftermath()) == committedAftermath
                    && baseEligible(f, stage);
        }

        private void beginHomeWalk(BlockPos target) {
            travel.stop();
            homeWalk = target;
        }

        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
            var f = f();
            var stage = f.goalStage();
            if (stage == null || !baseEligible(f, stage)) return false;
            committedStage = stage;
            committedLegHug = f.legHugTicks > 0;
            committedAftermath = !committedLegHug && f.holdsAftermath();
            f.running = true;
            f.runningStage = stage;
            ticks = 0;
            travel.stop();
            homeWalk = null;
            withdrawTarget = null;
            hugTarget = null;
            withdrew = false;
            SurfaceApproach.halt(y);
            watched = f.griefFocus;
            if (committedAftermath) {
                Vec3 awayFrom = place(f);
                withdrawTarget = y.status().reactions().threat().flight().destination(awayFrom == null ? y.position() : awayFrom, 2.8);
            }
            if (f.kind == Kind.TERROR && stage == Stage.PEAK) {
                var home = y.life().homeStand();
                if (home != null && home.distSqr(y.blockPosition()) > 4 && home.distSqr(y.blockPosition()) <= 32 * 32)
                    beginHomeWalk(home);
            }
            return true;
        }

        @Override public Step advance() {
            var f = f();
            ticks++;
            if (f.legHugTicks > 0 && f.legHugOwner != null) {
                Player owner = y.level().getPlayerByUUID(f.legHugOwner);
                if (owner == null || !owner.isAlive() || owner.isSpectator() || y.distanceToSqr(owner) > 144.0) {
                    f.legHugTicks = 0; f.legHugOwner = null; hugTarget = null; SurfaceApproach.halt(y);
                    return Step.DONE;
                }
                if (y.distanceToSqr(owner) <= 1.8 * 1.8) {
                    SurfaceApproach.halt(y);
                    face(y, owner.position());
                    y.showReaction(YukkuriAction.NUZZLE, "teary_smile", "",
                            Math.max(24, YukkuriAction.NUZZLE.durationTicks()), FaceRules.Tier.MEDIUM, owner);
                    y.pet().care().nuzzled(owner);
                    GameplayLog.event(y, "aftermath", "leg_hug owner={} face=teary_smile", owner.getUUID());
                    f.legHugTicks = 0; f.legHugOwner = null; hugTarget = null;
                    return Step.DONE;
                }
                if (hugTarget == null || ticks % 10 == 1)
                    hugTarget = SurfaceApproach.beside(y, owner, 0.8, 1.2, 1.6);
                if (hugTarget != null) {
                    var res = SurfaceApproach.walkResult(y, hugTarget, owner, 0.8);
                    if (res == SurfaceApproach.Result.ARRIVED || res == SurfaceApproach.Result.BLOCKED) hugTarget = null;
                }
                return Step.RUNNING;
            }
            if (f.aftermathWithdrawn && committedStage == Stage.EASING) {
                if (!withdrew) {
                    if (withdrawTarget != null) {
                        var res = travel.tick("emotion_withdraw", y, withdrawTarget, 0.7,
                                () -> SurfaceApproach.arrived(y, withdrawTarget));
                        if (res == IntentRunner.Result.RUNNING) return Step.RUNNING;
                    }
                    travel.stop();
                    withdrawTarget = null;
                    withdrew = true;
                    SurfaceApproach.halt(y);
                    Vec3 awayFrom = place(f);
                    if (awayFrom != null) {
                        float awayYaw = Mth.wrapDegrees(SurfaceApproach.yaw(y.position(), awayFrom) + 180f);
                        SurfaceApproach.face(y, awayYaw);
                    }
                    double dist = awayFrom == null ? 0 : Math.round(y.position().distanceTo(awayFrom) * 10.0) / 10.0;
                    GameplayLog.event(y, "aftermath", "withdrew kind={} dist={} at={}",
                            f.aftermathKind == null ? "none" : f.aftermathKind.id(), dist, y.blockPosition());
                }
                return Step.RUNNING;
            }
            if (watched != f.griefFocus) {
                if (watched != null) watched.stop(y);
                watched = f.griefFocus;
                travel.stop();
                homeWalk = null;
                SurfaceApproach.halt(y);
            }
            if (homeWalk != null) {
                var target = homeWalk;
                var res = travel.tick("emotion_stroll", y, Vec3.atBottomCenterOf(target), 1.1,
                        () -> target.distSqr(y.blockPosition()) <= 2);
                if (res != IntentRunner.Result.RUNNING) {
                    travel.stop();
                    homeWalk = null;
                    SurfaceApproach.halt(y);
                    ticks = 0;
                }
                return Step.RUNNING;
            }
            if (watched != null) {
                long now = y.level().getGameTime();
                Vec3 point = watched.target(y, f, now);
                if (watched.stand == null) {
                    if (point != null) y.getLookControl().setLookAt(point.x, y.getEyeY(), point.z, 30, 30);
                    face(y, point);
                }
                if ((f.stage() == Stage.PEAK || f.stage() == Stage.EASING && watched.recalled) && !watched.peakSeen) watched.plan(y, f, point);
                if (watched.stand != null) {
                    watched.walk(y, point);
                    if (watched.stand != null) return Step.RUNNING;
                    face(y, point);
                }
                if (watched.result != null && yawError(y, point) <= 3) watched.reportEnd(y, point);
            }
            // Standing still here: a lingering anger puffs at the one in sight, and its stage's micro-beats count down on the executor's own tick.
            var offender = f.puffTarget();
            if (offender != null) f.puff(offender);
            f.stationaryBeat();
            if (f.kind == Kind.PARTING) {
                var level = (ServerLevel)y.level();
                if (f.about != null && level.getEntity(f.about) instanceof YukkuriEntity child && child.isAlive())
                    face(y, child.position());
                else face(y, place(f));
                return Step.RUNNING;
            }
            if (ticks == 1 && f.kind == Kind.RAGE && f.about != null && y.level() instanceof ServerLevel level
                    && level.getEntity(f.about) instanceof LivingEntity other
                    && other.distanceToSqr(y) <= 144) y.getLookControl().setLookAt(other, 30, 30);
            return Step.RUNNING;
        }

        @Override public void end(String reason) {
            if (watched != null) watched.stop(y);
            watched = null;
            travel.stop();
            var f = f();
            f.running = false;
            f.runningStage = null;
            committedStage = null;
            committedLegHug = false;
            committedAftermath = false;
            homeWalk = null;
            withdrawTarget = null;
            hugTarget = null;
            withdrew = false;
            SurfaceApproach.halt(y);
        }

        @Override public String toString() {
            var s = f().runningStage;
            return "EmotionCourse.CourseGoal(" + (s == null ? "idle" : s.name().toLowerCase(Locale.ROOT)) + ")";
        }
    }
}
