package io.github.longshou.mcyukkuri.entity.presentation;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The one table a face passes after its source chose it, read from the exported data and writing no face, tick or tier of its own:
 * the moods and rungs of the faces and their ladders ({@code rungs}/{@code ladders} of presentation_fit.json, from the registry and
 * transitions.json), how long a reaction's face holds ({@code holds.json}: the tiers, the hit and the flinch) and the transition rules
 * ({@code min_hold}, {@code rise}, {@code cross}, {@code onset}, {@code gate} of transitions.json). A body owns one {@link Gate}: the low
 * it recently felt and the faces it recently showed; {@link Gate#show} is the only step between the face a source asked for and the
 * face the arbiter publishes. The face's family, tags and intensity are the classification of {@link PresentationFit}. Pure: no
 * entity types.
 */
public final class FaceRules {
    private FaceRules() {}

    // ==== the table ====
    private static final JsonObject FIT = read("presentation_fit.json"), HOLDS = read("holds.json");
    private static final JsonObject LADDERS = FIT.getAsJsonObject("ladders"), RUNGS = FIT.getAsJsonObject("rungs");
    private static final JsonObject RISE = FIT.getAsJsonObject("rise"), CROSS = FIT.getAsJsonObject("cross");

    /** Ticks a face of each intensity stays before a face of another family replaces it; [0] is the floor every face keeps. */
    static final int[] MIN_HOLD = new int[5];
    static {
        for (int i = 0; i < MIN_HOLD.length; i++) MIN_HOLD[i] = FIT.getAsJsonObject("min_hold").get(Integer.toString(i)).getAsInt();
    }
    /** A face that has shown this long already keeps its intensity hold (0: from its first tick). */
    static final int HOLD_FROM = FIT.get("hold_from").getAsInt();
    /** An extreme with a step ({@code steps}) needs a face of at least {@code from} within the window, else its step shows first. */
    static final int RISE_FROM = RISE.get("from").getAsInt(),
            RISE_WINDOW = RISE.get("window").getAsInt(), RISE_HOLD = RISE.get("hold").getAsInt();
    static final Map<String, String> RISE_STEPS = stringMap(RISE.getAsJsonObject("steps"));
    /** A swing across the poles at this strength, or leaving a pole of an {@code exits} pair for the other, shows the bridge first. */
    static final int CROSS_FROM = CROSS.get("from").getAsInt(), CROSS_WINDOW = CROSS.get("window").getAsInt(),
            BRIDGE_MAX = CROSS.get("bridge_max").getAsInt();
    /** How long the bridge face stands between the two poles. */
    public static final int BRIDGE_HOLD = CROSS.get("bridge_hold").getAsInt();
    static final String BRIDGE = CROSS.get("bridge").getAsString();
    /** "from>to" pole pairs a face leaves only through the bridge, whatever their strength. */
    private static final Set<String> EXITS = exits(CROSS.getAsJsonArray("exits"));
    /** "from>to" face pairs whose eyes cannot jump: the named face shows between them for the floor (generated from the face geometry at export). */
    private static final Map<String, String> EYES = stringMap(CROSS.getAsJsonObject("eye"));
    private static final Set<String> SUDDEN = Set.copyOf(strings(FIT.getAsJsonArray("sudden")));
    private static final Set<String> ONSET_TAGS = Set.copyOf(strings(FIT.getAsJsonObject("onset").getAsJsonArray("tags")));
    /** How long a reaction shows an onset face (rule 2). */
    public static final int ONSET_TICKS = FIT.getAsJsonObject("onset").get("ticks").getAsInt();
    private static final Map<String, Set<String>> RESOLVES = setMap(FIT.getAsJsonObject("gate_resolves"));
    private static final String FIRST_STEP_FAMILY = FIT.getAsJsonObject("gate_first_step").get("family").getAsString();
    private static final int FIRST_STEP_INTENSITY = FIT.getAsJsonObject("gate_first_step").get("intensity").getAsInt();

    private static JsonObject read(String file) {
        try (var stream = FaceRules.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/" + file)) {
            if (stream == null) throw new IllegalStateException("Missing " + file + " (scripts/export_moments.py)");
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }

    // ==== moods, rungs and ladders ====
    /** The mood of a face: the registry family of a face off the plain rung (and of the mixed face); every other face is plain. */
    public enum Mood {
        SAD, ANGRY, FEAR, JOY,
        /** The one authored mixed face (teary_smile): a leaver's farewell, a vow, a grief closing. It has no calming path. */
        BITTERSWEET,
        NEUTRAL;

        public static Mood of(String face) {
            var row = RUNGS.getAsJsonArray(face);
            return row == null ? NEUTRAL : ofFamily(row.get(0).getAsString());
        }

        /** The mood a registry family carries. */
        static Mood ofFamily(String family) {
            return switch (family) {
                case "sad" -> SAD;
                case "anger" -> ANGRY;
                case "fear" -> FEAR;
                case "joy" -> JOY;
                case "bittersweet" -> BITTERSWEET;
                default -> NEUTRAL;
            };
        }

        /** The line style that matches a shown face: angry faces speak proud, sad or frightened faces timid, every other plain. */
        public static String lineStyle(String face) {
            return switch (of(face)) {
                case ANGRY -> "proud";
                case SAD, FEAR -> "timid";
                default -> "plain";
            };
        }
    }

    /** The rung of a face on the one scale of how good it looks to feel, -1 (a wail) to 1 (beaming); a face off the scale is 0. */
    public static float valence(String face) {
        var row = RUNGS.getAsJsonArray(face);
        return row == null ? 0f : row.get(1).getAsFloat();
    }

    /** A ladder node of transitions.json (calming, the gate's rungs, the course stages, scolds, hunger...). */
    public static JsonElement ladder(String name) {
        var node = LADDERS.get(name);
        if (node == null) throw new IllegalStateException("No face ladder " + name);
        return node;
    }

    public static JsonObject ladderObject(String name) { return ladder(name).getAsJsonObject(); }

    public static List<String> ladderList(String name) { return strings(ladder(name).getAsJsonArray()); }

    public static String ladderFace(String name) { return ladder(name).getAsString(); }

    private record Calming(List<String> faces, List<String> steps, List<String> extended) {}

    private static final List<Calming> CALMING = calmingRows();

    private static List<Calming> calmingRows() {
        var rows = new ArrayList<Calming>();
        for (var item : ladder("calming").getAsJsonArray()) {
            var row = item.getAsJsonObject();
            rows.add(new Calming(strings(row.getAsJsonArray("faces")), strings(row.getAsJsonArray("steps")),
                    row.has("long") ? strings(row.getAsJsonArray("long")) : null));
        }
        return List.copyOf(rows);
    }

    /**
     * The faces a hold calms through after it ends, in order (empty: none): never out of the mood of the face it follows, so a hold
     * that ends shows no mixed look. Anger passes a lowered brow and, after a LONG hold, a sulk.
     */
    public static List<String> calming(String face, Tier tier) {
        for (var row : CALMING) {
            if (!row.faces.contains(face)) continue;
            return tier == Tier.LONG && row.extended != null ? row.extended : row.steps;
        }
        return List.of();
    }

    // ==== how long a face holds ====
    /** The hold tier of an incidental performance's face: its band, moved inside by the individual's character. */
    public enum Tier {
        /** A notice, flick, startle or shrug. */
        SHORT,
        /** One beat of a performance: an answer, protest, give-up. */
        MEDIUM,
        /** The state an individual sits in: a sulk, a verdict, a rejection. Lasting feelings are courses, not this. */
        LONG;

        public final int lo, hi;
        private final int tail;

        Tier() {
            var band = HOLDS.getAsJsonObject("tiers").getAsJsonObject(name());
            lo = band.get("lo").getAsInt();
            hi = band.get("hi").getAsInt();
            tail = band.get("tail").getAsInt();
        }

        /** The neutral mapping of a literal tick count: it keeps the tier a plain literal already sat in. */
        public static Tier ofTicks(int ticks) { return ticks <= SHORT.hi ? SHORT : ticks <= MEDIUM.hi ? MEDIUM : LONG; }

        /** Ticks the face stays after its line has ended. */
        public int tail() { return tail; }
    }

    /** A newcomer replaces the running hold only when its tier is not lower (urgent and bound ones are decided by the caller). */
    public static boolean replaces(Tier running, Tier incoming) { return incoming.compareTo(running) >= 0; }

    /**
     * Rule 4 admission of a reaction: an urgent event or an open slot takes it; while the face's own line is still sounding a plain
     * face reaction waits (dropped, not queued; {@code row}: a performance row or a reaction that carries its own clip/motion beat,
     * {@code waitsForTurn}: a deferred line that waits for its turn in the speech gap, both pass); otherwise the incoming tier must
     * not be lower and a bound beat is never replaced.
     */
    public static boolean displaces(boolean urgent, boolean open, boolean row, boolean waitsForTurn, boolean speaking, boolean bound,
                                    Tier running, Tier incoming) {
        if (urgent || open) return true;
        if (!row && !waitsForTurn && speaking) return false;
        return !bound && replaces(running, incoming);
    }

    /** How far this face's mood takes a band (0-1) from the traits (0-100): sad by attachment and weak self-control, anger by self-control, fear by boldness, joy by friendliness. */
    public static float lean(Mood mood, int attachment, int selfControl, int boldness, int friendliness) {
        return switch (mood) {
            case SAD -> .6f * attachment / 100f + .4f * (1 - selfControl / 100f);
            case ANGRY -> 1 - selfControl / 100f;
            case FEAR -> 1 - boldness / 100f;
            case JOY -> friendliness / 100f;
            case BITTERSWEET, NEUTRAL -> .5f;
        };
    }

    /** The lean a row writes: the middle of the range plus each named trait's weight times how far that trait (0-100) sits from 50. */
    public static float lean(JsonObject lean, int attachment, int selfControl, int boldness, int friendliness) {
        float value = .5f;
        for (var entry : lean.entrySet()) {
            int trait = switch (entry.getKey()) {
                case "attachment" -> attachment;
                case "self_control" -> selfControl;
                case "boldness" -> boldness;
                case "friendliness" -> friendliness;
                default -> throw new IllegalArgumentException("Unknown lean trait " + entry.getKey());
            };
            value += entry.getValue().getAsFloat() * (trait - 50) / 100f;
        }
        return value;
    }

    /** The point of a band at {@code lean}, +-10% by the individual's own hash (never the random stream), kept inside the band. */
    private static int band(int lo, int hi, float lean, int jitterSeed) {
        float jitter = .9f + .2f * ((jitterSeed & 0xFFFF) / 65535f);
        return Math.clamp(Math.round((lo + (hi - lo) * Math.clamp(lean, 0f, 1f)) * jitter), lo, hi);
    }

    private static int band(String name, float lean, int jitterSeed) {
        var band = HOLDS.getAsJsonObject(name);
        return band(band.get("lo").getAsInt(), band.get("hi").getAsInt(), lean, jitterSeed);
    }

    /** The hold in ticks of a tier for this individual. */
    public static int hold(Tier tier, float lean, int jitterSeed) { return band(tier.lo, tier.hi, lean, jitterSeed); }

    /** The span of the hit face a body shows the instant it takes a hit ({@code struck} of holds.json). */
    public static int struckSpan(float lean, int jitterSeed) { return band("struck", lean, jitterSeed); }

    /** How long a startled body flinches and holds its action ({@code flinch} of holds.json): the timid longer. */
    public static int flinchSpan(float lean, int jitterSeed) { return band("flinch", lean, jitterSeed); }

    /** The face holds at least until its line has ended and the tail after it. */
    public static long holdEnd(long start, int hold, long lineEnd, Tier tier) { return Math.max(start + hold, lineEnd + tier.tail()); }

    /** The calming window after a hold of {@code hold} ticks. */
    public static int fade(int hold) {
        var fade = HOLDS.getAsJsonObject("fade");
        return Math.clamp(Math.round(fade.get("share").getAsFloat() * hold), fade.get("min").getAsInt(), fade.get("max").getAsInt());
    }

    /** The hold a face of this intensity keeps against another family (min_hold). */
    public static int minimumHold(String face) { return MIN_HOLD[PresentationFit.RULES.faces().get(face).intensity()]; }

    /**
     * Rule 2: the face a reaction still offers after {@code elapsed} ticks. An onset face (surprise, startle) is offered only for its
     * short opening; after that it offers nothing (""), so the arbiter hands over to the running course's stage face or back to the
     * face before it. Any other face is offered as it is.
     */
    public static String afterOnset(String face, long elapsed) {
        var classified = PresentationFit.RULES.faces().get(face);
        return classified != null && tagged(classified, ONSET_TAGS) && elapsed > ONSET_TICKS ? "" : face;
    }

    /**
     * Whether the event behind a face is sudden (transitions.json sudden): the tag of the performance entry that asked for it, else the
     * face's leading tag. A secondary tag never makes it so (the pain on a cry does not let a grief jump straight to crying).
     */
    public static boolean sudden(String entryTag, String face) {
        if (entryTag != null) return SUDDEN.contains(entryTag);
        var classified = PresentationFit.RULES.faces().get(face);
        return classified != null && !classified.tags().isEmpty() && SUDDEN.contains(classified.tags().get(0));
    }

    /** Whether {@code face} is an onset face (transitions.json onset). */
    static boolean onset(String face) {
        var classified = PresentationFit.RULES.faces().get(face);
        return classified != null && tagged(classified, ONSET_TAGS);
    }

    /**
     * How long this individual takes to get over a hurt, as a factor on the usual time (user ruling on F 6.1): attachment and unease
     * lengthen it, self-control shortens it, so the carefree (detached, calm) recover fastest. .49 to 2.37. Shared by the face ceiling
     * and the length of a grief or of a discipline aftermath (mind/EmotionCourse).
     */
    public static float recovery(int attachment, int selfControl, float unease) {
        float worry = Math.clamp((unease - 35) / 45f, 0f, 1f);
        return (.7f + .6f * Math.clamp(attachment, 0, 100) / 100f) * (1.3f - .6f * Math.clamp(selfControl, 0, 100) / 100f) * (1 + .4f * worry);
    }

    /** The range of {@link #recovery}: a detached, fully self-controlled, calm body and a clinging, impulsive, uneasy one. */
    static final float FASTEST = .7f * .7f, SLOWEST = 1.3f * 1.3f * 1.4f;

    /**
     * What the individual's own character gives the gate: attachment (0-100), self-control (0-100) and unease (0-100). Carefree is the
     * quick end of {@link #recovery}; it widens the first jump and shortens the recovery.
     */
    public record Temper(int attachment, int selfControl, float unease) {
        public float recovery() { return FaceRules.recovery(attachment, selfControl, unease); }
        /** 1 at the fastest recovery, .5 at the usual (1), 0 at the slowest. */
        float carefree() {
            float r = recovery();
            return r <= 1 ? .5f + .5f * (1 - r) / (1 - FASTEST) : .5f - .5f * Math.min(1, (r - 1) / (SLOWEST - 1));
        }
        /** The rise allowed at once above the low: .4 for the slowest to recover up to 1 for the carefree. */
        float jump() { return .4f + .6f * carefree(); }
        /** Valence per tick: the whole scale in 600 ticks for the carefree, 1800 for the slowest. */
        float rise() { return 1.5f / (600 + 1200 * (1 - carefree())); }
    }

    /** Whether {@code face} resolves a low of {@code mood} in the body's favour (gate.resolves: the triumph of the quarrel it was angry about). */
    public static boolean resolves(Mood mood, String face) {
        var classified = PresentationFit.RULES.faces().get(face);
        var tags = RESOLVES.get(mood.name());
        return classified != null && tags != null && tagged(classified, tags);
    }

    /** Whether {@code face} is the first step up after a hurt (gate.first_step, T1: a good thing first shows plain or a small joy). */
    public static boolean firstStep(String face) {
        var classified = PresentationFit.RULES.faces().get(face);
        return classified != null && classified.family().equals(FIRST_STEP_FAMILY) && classified.intensity() <= FIRST_STEP_INTENSITY;
    }

    // ==== the gate of one body ====
    /** The rungs above the mood's own lowest one, in rising valence ({@code gate_upper}); the first is the plain face. */
    static final List<String> UPPER = ladderList("gate_upper");
    /** The lowest rung by the mood of the remembered low: sad, angry, afraid ({@code gate_floor}). */
    static final Map<Mood, String> FLOOR = floors();

    private static Map<Mood, String> floors() {
        var out = new EnumMap<Mood, String>(Mood.class);
        for (var entry : ladderObject("gate_floor").entrySet()) out.put(Mood.valueOf(entry.getKey()), entry.getValue().getAsString());
        return Map.copyOf(out);
    }

    /** A face this low or lower is a low the memory keeps; the memory never sinks below {@link #LOW_CAP}. */
    static final float FEEDS_FROM = -.35f, LOW_CAP = -.8f;
    /** A requested face from here up is held under the ceiling; a plain face (sleep, yawn, neutral, chewing) always passes. */
    static final float LIMITS_FROM = .25f;
    /** Ticks a rung of the ceiling and a remembered boost hold. */
    static final int RUNG_HOLD = 10, BOOST_TICKS = 200;
    private static final int KEEP = 8;

    /**
     * What one face request carries besides the face: {@code feeds} (it is a feeling to remember as a low; a hunger or tiredness face
     * is not), {@code exempt} (it passes the ceiling: a physical state, or the low resolved in its favour), {@code override} (a physical
     * takeover: a hit, a freeze, a pin, a death; it may cut the floor and skip the bridge) and {@code fresh} (a new beat, FACE-MOTION
     * rule 2: it waives the longer hold, never the floor) and {@code sudden} (the event itself is a fright, a blow or a leak, see
     * {@link #sudden}: it may enter any intensity or cross the poles at once).
     */
    public record Ask(boolean feeds, boolean exempt, boolean override, boolean fresh, boolean sudden) {}

    /** The face to publish; {@code ceiling} is the face after the ceiling alone; {@code rule} names what stood in (gate, rise, hold, pair, cross; "" none) and {@code detail} its log fields. */
    public record Shown(String face, String ceiling, String rule, String detail) {}

    /**
     * One body's face memory: the lowest {@link #valence} it recently showed or was held in by a course (the ceiling rises from there
     * as {@code low + jump + elapsed * rise}; only upward jumps are limited, a fright or a pain passes at once) and the faces it showed
     * (a face that has begun to read finishes its hold, an extreme shows its step first, a swing across the poles a bridge first).
     */
    public static final class Gate {
        /** 1: nothing remembered (every face passes). */
        private float low = 1;
        private long lowTick;
        private Mood lowMood = Mood.SAD;
        private float boost;
        private long boostEnd;
        private String rung;
        private long rungSince;

        private static final class Seen {
            final String id;
            final PresentationFit.Face face;
            final long since;
            /** The last tick the face was still shown: the history window counts from here, not from a long hold's start. */
            long lastSeen;
            Seen(String id, PresentationFit.Face face, long since) { this.id = id; this.face = face; this.since = since; this.lastSeen = since; }
        }
        /** Newest first; the faces shown within the longest rule window. */
        private final ArrayDeque<Seen> recent = new ArrayDeque<>();
        /** A face shown before {@code to} until {@code until}: a rise's step, a pair's eye step or the bridge between poles. */
        private record Step(String to, String face, long until, String rule) {}
        private Step step;

        private float level(long now, Temper t) { return Math.min(1, low + (now - lowTick) * t.rise()); }

        /** The highest valence a face may show now. */
        public float ceiling(long now, Temper t) { return Math.min(1, level(now, t) + t.jump() + (now < boostEnd ? boost : 0)); }

        /** The mood of the remembered low (sad, angry, afraid). */
        public Mood lowMood() { return lowMood; }

        /** The remembered low as it has risen by now. */
        public float low(long now, Temper t) { return level(now, t); }

        /** Remembers a face the body shows or is held in: a low one pins the memory and restarts its rise. */
        public void feed(String face, long now, Temper t) {
            float v = valence(face);
            if (v > FEEDS_FROM) return;
            v = Math.max(v, LOW_CAP);
            float now0 = level(now, t);
            if (v < now0) lowMood = Mood.of(face);
            low = Math.min(now0, v);
            lowTick = now;
        }

        /** A real relief raises the remembered low to {@code face}'s valence (never lowers it): a course's recovery rung lifts it. */
        public void lift(String face, long now, Temper t) {
            float v = valence(face);
            if (level(now, t) >= v) return;
            low = v;
            lowTick = now;
        }

        /** A very good thing (food of a grade) lifts the ceiling for a while, less for a self-controlled body; the stronger of two holds. */
        public void boost(float cause, long now, Temper t) {
            float lift = cause * (1 - .5f * t.selfControl() / 100f);
            if (now >= boostEnd || lift > boost) { boost = lift; boostEnd = now + BOOST_TICKS; }
        }

        /** The face the ceiling lets {@code want} show now, asked without remembering or holding anything. */
        public String peek(String want, long now, Temper t) {
            float v = valence(want);
            return v < LIMITS_FROM || v <= ceiling(now, t) ? want : rungUnder(ceiling(now, t));
        }

        /** The face shown last (null: none yet). */
        public String lastFace() {
            var last = recent.peekFirst();
            return last == null ? null : last.id;
        }

        /** The tick a pair's eye step began, while it shows (-1: none): a cold body opens its eyes before the recoil starts. */
        public long pairSince() { return step != null && step.rule.equals("pair") ? step.until - MIN_HOLD[0] : -1; }

        /** The face to publish for {@code want} now, and records it as shown. */
        public Shown show(String want, Ask ask, long now, Temper t) {
            if (ask.feeds) feed(want, now, t);
            if (ask.exempt) rung = null;
            String capped = ask.exempt ? want : ceilinged(want, now, t);
            Shown shown = transition(capped, ask.override, ask.fresh, ask.sudden, now);
            if (shown == null) shown = new Shown(capped, capped, capped.equals(want) ? "" : "gate", "");
            seen(shown.face, now);
            return shown;
        }

        private String ceilinged(String want, long now, Temper t) {
            float v = valence(want), ceiling = ceiling(now, t);
            if (v < LIMITS_FROM || v <= ceiling) { rung = null; return want; }
            String next = rungUnder(ceiling);
            if (rung != null && !rung.equals(next) && now - rungSince < RUNG_HOLD) return rung;
            if (!next.equals(rung)) { rung = next; rungSince = now; }
            return next;
        }

        /** The highest rung not above the ceiling; the mood's own lowest when even the first is above it. */
        private String rungUnder(float ceiling) {
            String out = FLOOR.getOrDefault(lowMood, FLOOR.get(Mood.SAD));
            for (var face : UPPER) if (valence(face) <= ceiling) out = face;
            return out;
        }

        /** The transition rules on the capped face; null when the face shows as it is. */
        private Shown transition(String want, boolean override, boolean fresh, boolean sudden, long now) {
            if (step != null) {
                if (step.to.equals(want) && now < step.until) return new Shown(step.face, want, step.rule, "");
                step = null;
            }
            var wanted = PresentationFit.RULES.faces().get(want);
            var last = recent.peekFirst();
            if (wanted == null || last == null) return null;
            String rise = RISE_STEPS.get(want);
            if (rise != null && !sudden && strongest(now) < RISE_FROM)
                return stepTo(want, rise, now + RISE_HOLD, "rise", "enforced=" + rise + " face=" + want + " hold=" + RISE_HOLD);
            // The eyes cannot jump between these two (a shiver and a startle, either and rest): the pair's face shows for the floor.
            String pair = EYES.get(last.id + ">" + want);
            if (pair != null) return stepTo(want, pair, now + MIN_HOLD[0], "pair", "");
            if (override || want.equals(last.id)) return null;
            if (last.face != null) {
                long held = now - last.since;
                int min = MIN_HOLD[last.face.family().equals(wanted.family()) ? 0 : last.face.intensity()];
                // No face shows shorter than the floor unless a physical override takes over; a fresh beat only waives the longer hold.
                if (held < MIN_HOLD[0] || !fresh && held >= HOLD_FROM && held < min) {
                    int need = held < MIN_HOLD[0] ? MIN_HOLD[0] : min;
                    return new Shown(last.id, want, "hold", "enforced=" + last.id + " face=" + want + " held=" + held + " min=" + need);
                }
            }
            String left = swing(want, wanted, sudden, now);
            if (left == null) return null;
            return stepTo(want, BRIDGE, now + BRIDGE_HOLD, "cross", "enforced=" + BRIDGE + " face=" + want + " after=" + left);
        }

        private Shown stepTo(String want, String face, long until, String rule, String detail) {
            step = new Step(want, face, until, rule);
            return new Shown(face, want, rule, detail);
        }

        /** The strongest face shown within the rise window (-1: none); the face still shown counts however long it has been shown. */
        private int strongest(long now) {
            int most = -1;
            boolean current = true;
            for (var s : recent) {
                if (s.face != null && (current || now - s.since <= RISE_WINDOW)) most = Math.max(most, s.face.intensity());
                current = false;
            }
            return most;
        }

        /**
         * The face of the other pole {@code face} would swing from with no bridge between (null: none): a strong swing across the
         * poles (a sudden face, a fright or a pain, may make that one at once), or leaving a pole of an {@code exits} pair for the
         * other at any strength, unless the new face resolves the quarrel of the old face's family or a calm enough face held long
         * enough stood between.
         */
        private String swing(String wantedId, PresentationFit.Face face, boolean sudden, long now) {
            String pole = pole(face);
            long end = now;
            for (var s : recent) {
                if (s.face == null || now - s.lastSeen > CROSS_WINDOW) return null;
                String other = pole(s.face);
                boolean across = !sudden && polar(pole) && polar(other) && !other.equals(pole)
                        && Math.max(s.face.intensity(), face.intensity()) >= CROSS_FROM;
                if ((across || EXITS.contains(other + ">" + pole)) && !resolves(Mood.ofFamily(s.face.family()), wantedId)) return s.id;
                boolean calm = s.face.intensity() <= BRIDGE_MAX
                        && (other.equals("neutral") || other.equals("mixed") || s.face.family().equals(face.family()));
                if (calm && end - s.since >= BRIDGE_HOLD) return null;
                end = s.since;
            }
            return null;
        }

        private void seen(String face, long now) {
            var newest = recent.peekFirst();
            if (newest != null && newest.id.equals(face)) { newest.lastSeen = now; return; }
            recent.addFirst(new Seen(face, PresentationFit.RULES.faces().get(face), now));
            long window = Math.max(RISE_WINDOW, CROSS_WINDOW);
            while (recent.size() > KEEP || recent.size() > 1 && now - recent.peekLast().lastSeen > window) recent.removeLast();
        }
    }

    private static String pole(PresentationFit.Face face) { return PresentationFit.RULES.poles().get(face.family()); }

    private static boolean polar(String pole) { return pole.equals("positive") || pole.equals("negative"); }

    // ==== helpers ====
    private static boolean tagged(PresentationFit.Face face, Set<String> tags) { return face.tags().stream().anyMatch(tags::contains); }

    public static List<String> strings(JsonArray array) {
        var out = new ArrayList<String>(array.size());
        for (var item : array) out.add(item.getAsString());
        return List.copyOf(out);
    }

    private static Map<String, String> stringMap(JsonObject object) {
        var out = new HashMap<String, String>();
        for (var e : object.entrySet()) out.put(e.getKey(), e.getValue().getAsString());
        return Map.copyOf(out);
    }

    private static Map<String, Set<String>> setMap(JsonObject object) {
        var out = new HashMap<String, Set<String>>();
        for (var e : object.entrySet()) out.put(e.getKey(), Set.copyOf(strings(e.getValue().getAsJsonArray())));
        return Map.copyOf(out);
    }

    private static Set<String> exits(JsonArray pairs) {
        var out = new HashSet<String>();
        for (var pair : pairs) out.add(pair.getAsJsonArray().get(0).getAsString() + ">" + pair.getAsJsonArray().get(1).getAsString());
        return Set.copyOf(out);
    }
}
