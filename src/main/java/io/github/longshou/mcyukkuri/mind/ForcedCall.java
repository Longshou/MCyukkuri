package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Shared pressure mechanism for repeated forced calls (greetings and unwanted naming).
 * No Minecraft types: {@link MindLife} owns one transient instance per body, calls {@link #decay}
 * as time/rest passes, and feeds {@link #press} from both greeting and naming entry points.
 *
 * <p>Repeated calls soon after the last accumulate {@code strain} and step through
 * {@link Stage#FRESH} -> {@link Stage#PUZZLED} -> {@link Stage#BOTHERED} -> {@link Stage#PLEADING} -> {@link Stage#BROKEN}.
 * Tolerance shifts with temperament and age so patient adults break later, young or impatient bodies break sooner,
 * and proud/cocky non-babies snap back angrily. Rest heals strain faster than waking time; spaced-out kind greetings stay {@link Stage#FRESH}.
 */
public final class ForcedCall {
    public enum Kind { GREET, NAME }

    public enum Stage { FRESH, PUZZLED, BOTHERED, PLEADING, BROKEN }

    /** Snapshot of the body's temperament and age traits read on each call. */
    public record Profile(int boldness, int friendliness, int selfControl, int attachment, int intelligence,
                          boolean baby, boolean juvenile) {
        public Temperament temperament() {
            return new Temperament(intelligence, friendliness, boldness, attachment, selfControl);
        }

        /** Tolerance multiplier (~0.65..1.35): patient warm adults absorb more calls before escalating. */
        public double tolerance() {
            var t = temperament();
            double age = baby ? 0.78 : juvenile ? 0.88 : 1.0;
            return Math.clamp((0.80 + 0.35 * t.patient() + 0.15 * t.caring()) * age, 0.65, 1.35);
        }

        /** Whether this body answers mounting pressure angrily/defiantly rather than helplessly pleading. */
        public boolean angryUnderPressure() {
            if (baby) return false;
            var t = temperament();
            return t.cocky() >= 0.35 || (t.is(Gate.BOLDISH) && friendliness < 45 && selfControl < 55);
        }
    }

    /** Result of one forced call, driving presentation, costs, interruption and punishment learning. */
    public record Outcome(Kind kind, Stage stage, float strain, float level, int streak, long gapTicks,
                          float uneaseDelta, float energyCost, int closenessDelta, int fearGain,
                          boolean angry, boolean interruptSoft, boolean interruptMeal,
                          boolean torment, boolean countPunishment) {}

    /** Decay time constants (ticks): 30 s awake, 9 s while resting or sleeping calmly. */
    public static final float TAU_AWAKE = 600f;
    public static final float TAU_REST = 180f;
    /** Gap within which consecutive calls from the same caller count as one rapid streak (25 s for players, covers longest full answer + sob; 20 s for peers). */
    public static final long STREAK_WINDOW = 500L;
    public static final long PEER_STREAK_WINDOW = 400L;
    /** Strain thresholds divided by {@link Profile#tolerance()} (players/naming measured against full-answer cooldown: ~6-9 answers to break). */
    public static final float PUZZLED_AT = 2.00f;
    public static final float BOTHERED_AT = 3.40f;
    public static final float PLEADING_AT = 5.00f;
    public static final float BROKEN_AT = 6.80f;
    /** Original thresholds kept for peer greetings (no player full-answer cooldown hold). */
    public static final float PEER_PUZZLED_AT = 1.55f;
    public static final float PEER_BOTHERED_AT = 2.65f;
    public static final float PEER_PLEADING_AT = 4.00f;
    public static final float PEER_BROKEN_AT = 5.60f;
    /** Strain added per call; unwanted naming cuts deeper into identity than a plain greeting (2-3 rapid renames escalate across tempers). */
    public static final float GREET_WEIGHT = 1.0f;
    public static final float NAME_WEIGHT = 2.55f;

    private static final int MAX_CALLERS = 16;
    private static final float EPS = 0.01f;
    private static final UUID COMMAND_CALLER = new UUID(0L, 0L);

    private static final class CallerRecord {
        long lastAt;
        float actorStrain;
        int streak;
        boolean punishmentCounted;
    }

    private float strain;
    private long lastTick = Long.MIN_VALUE;
    private long heldUntil = Long.MIN_VALUE;
    private long lastPressAt = Long.MIN_VALUE / 2;
    private final Map<UUID, CallerRecord> callers = new HashMap<>();

    public float strain() { return strain; }
    public long lastPressAt() { return lastPressAt; }

    public int streak(UUID caller) {
        var rec = callers.get(caller == null ? COMMAND_CALLER : caller);
        return rec == null ? 0 : rec.streak;
    }

    public Stage stageFor(Profile profile) {
        return stageOf(levelFor(profile), Kind.GREET);
    }

    public float levelFor(Profile profile) {
        return (float) (strain / profile.tolerance());
    }

    /** Pauses decay while the body is actively forced to answer a greeting so full answers do not heal faster than strain builds. */
    public void holdUntil(long until) {
        if (until > heldUntil) heldUntil = until;
    }

    /** Advances exponential decay up to {@code now}; resting/sleeping heals more than three times faster. */
    public void decay(long now, boolean resting) {
        if (lastTick == Long.MIN_VALUE || now <= lastTick) {
            if (lastTick == Long.MIN_VALUE) lastTick = now;
            return;
        }
        long start = Math.max(lastTick, heldUntil);
        lastTick = now;
        if (now <= start) return;
        long dt = now - start;
        float tau = resting ? TAU_REST : TAU_AWAKE;
        float factor = (float) Math.exp(-dt / tau);
        strain = strain * factor < EPS ? 0f : strain * factor;
        callers.entrySet().removeIf(e -> {
            var r = e.getValue();
            r.actorStrain *= factor;
            if (now - r.lastAt > STREAK_WINDOW || r.actorStrain < 0.5f) {
                r.streak = 0;
                r.punishmentCounted = false;
            }
            return r.actorStrain < EPS && now - r.lastAt > STREAK_WINDOW * 2;
        });
    }

    /** Registers one greeting or unwanted naming event from {@code caller} (may be null for commands); player/naming thresholds apply. */
    public Outcome press(Kind kind, UUID caller, long now, boolean resting, Profile profile) {
        return press(kind, caller, now, resting, profile, false);
    }

    /** Registers one forced call; {@code peer} keeps the original greeting streak window and stage thresholds for peer greetings. */
    public Outcome press(Kind kind, UUID caller, long now, boolean resting, Profile profile, boolean peer) {
        decay(now, resting);
        UUID key = caller == null ? COMMAND_CALLER : caller;
        if (!callers.containsKey(key) && callers.size() >= MAX_CALLERS) {
            UUID oldest = null;
            long oldestAt = Long.MAX_VALUE;
            for (var e : callers.entrySet()) {
                if (e.getValue().lastAt < oldestAt) {
                    oldestAt = e.getValue().lastAt;
                    oldest = e.getKey();
                }
            }
            if (oldest != null) callers.remove(oldest);
        }
        var rec = callers.computeIfAbsent(key, ignored -> {
            var r = new CallerRecord();
            r.lastAt = Long.MIN_VALUE / 2;
            return r;
        });
        long gap = rec.lastAt < 0 ? Long.MAX_VALUE : Math.max(0L, now - rec.lastAt);
        long streakWindow = peer ? PEER_STREAK_WINDOW : STREAK_WINDOW;
        boolean continuing = gap <= streakWindow && rec.actorStrain >= 0.5f;
        rec.streak = continuing ? rec.streak + 1 : 1;
        if (!continuing) rec.punishmentCounted = false;
        rec.lastAt = now;
        lastPressAt = now;

        float weight = kind == Kind.NAME ? NAME_WEIGHT : GREET_WEIGHT;
        strain += weight;
        rec.actorStrain += weight;

        float level = (float) (strain / profile.tolerance());
        Stage stage = stageOf(level, kind, peer);
        boolean angry = profile.angryUnderPressure();
        boolean torment = stage.ordinal() >= Stage.PLEADING.ordinal();
        boolean countPunishment = false;
        if (torment && !rec.punishmentCounted) {
            rec.punishmentCounted = true;
            countPunishment = true;
        }

        // Escalating costs: each call soon after the last costs more within and across stages.
        float ramp = Math.min(1.6f, 1.0f + 0.10f * Math.max(0f, level - 1.0f));
        float ageScale = profile.baby() ? 1.25f : profile.juvenile() ? 1.10f : 1.0f;
        float unease = switch (stage) {
            case FRESH -> 0f;
            case PUZZLED -> 1.5f * ramp * ageScale;
            case BOTHERED -> 3.5f * ramp * ageScale;
            case PLEADING -> 6.5f * ramp * ageScale;
            case BROKEN -> 10.0f * ramp * ageScale;
        };
        float energy = switch (stage) {
            case FRESH -> 0.2f;
            case PUZZLED -> 0.8f;
            case BOTHERED -> 1.8f;
            case PLEADING -> 3.0f;
            case BROKEN -> 4.5f;
        };
        int closeness = switch (stage) {
            case FRESH, PUZZLED -> 0;
            case BOTHERED -> -2;
            case PLEADING -> -4;
            case BROKEN -> -6;
        };
        int fear = switch (stage) {
            case FRESH, PUZZLED -> 0;
            case BOTHERED -> 2;
            case PLEADING -> 5;
            case BROKEN -> 8;
        };
        boolean interruptSoft = stage.ordinal() >= Stage.PUZZLED.ordinal();
        boolean interruptMeal = stage.ordinal() >= Stage.BOTHERED.ordinal();
        return new Outcome(kind, stage, strain, level, rec.streak, gap, unease, energy, closeness, fear,
                angry, interruptSoft, interruptMeal, torment, countPunishment);
    }

    public static Stage stageOf(float level, Kind kind) {
        return stageOf(level, kind, false);
    }

    public static Stage stageOf(float level, Kind kind, boolean peer) {
        float puzzled = peer ? PEER_PUZZLED_AT : PUZZLED_AT;
        float bothered = peer ? PEER_BOTHERED_AT : BOTHERED_AT;
        float pleading = peer ? PEER_PLEADING_AT : PLEADING_AT;
        float broken = peer ? PEER_BROKEN_AT : BROKEN_AT;
        Stage s;
        if (level >= broken) s = Stage.BROKEN;
        else if (level >= pleading) s = Stage.PLEADING;
        else if (level >= bothered) s = Stage.BOTHERED;
        else if (level >= puzzled) s = Stage.PUZZLED;
        else s = Stage.FRESH;
        // Naming denies identity, so even the first unwanted name is at least a correction/protest.
        if (kind == Kind.NAME && s == Stage.FRESH) return Stage.PUZZLED;
        return s;
    }

    public void clear() {
        strain = 0f;
        lastTick = Long.MIN_VALUE;
        heldUntil = Long.MIN_VALUE;
        lastPressAt = Long.MIN_VALUE / 2;
        callers.clear();
    }
}
