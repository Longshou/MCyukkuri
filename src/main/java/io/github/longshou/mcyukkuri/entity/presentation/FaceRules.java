package io.github.longshou.mcyukkuri.entity.presentation;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.mind.MindMood;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The one table a face passes after its source chose it, read from the exported data and writing no face, tick or tier of its own:
 * the moods and rungs of the faces and the course ladders ({@code rungs}/{@code ladders} of presentation_fit.json, from the registry and
 * transitions.json), how long a reaction's face holds ({@code holds.json}: the tiers, the hit and the flinch), the crossing rules and their
 * generated lead-ins ({@code cross}) and the mood's reach ({@code response.reach}, {@code response.faces}).
 *
 * <p>Two decisions live here (presentation/README.md 过渡规则). {@link #lead} admits a beat (a row, a reaction) before it starts: from
 * the side the body last showed and its mood (mind/MindMood) it opens on its authored face, or on the export-generated lead-in that
 * carries the crossing inside the beat itself; nothing is inserted into a beat once it plays. {@link Gate#show} publishes every other
 * face (an activity, a course stage, an idle clip): out of the mood's reach it falls to the nearest resting face, a crossing first shows
 * the plain bridge, a face that has begun to read keeps its floor and two faces whose eyes cannot jump pass their generated eye bridge.
 * The face's family, tags and intensity are the classification of {@link PresentationFit}. Pure: no entity types.
 */
public final class FaceRules {
    private FaceRules() {}

    // ==== the table ====
    private static final JsonObject FIT = read("presentation_fit.json"), HOLDS = read("holds.json");
    private static final JsonObject LADDERS = FIT.getAsJsonObject("ladders"), RUNGS = FIT.getAsJsonObject("rungs");
    private static final List<String> BIRTH_REST = LADDERS.getAsJsonArray("birth_rest").asList().stream().map(face -> face.getAsString()).toList();
    /** The faces after a live birth, one of which each birth takes; the clips are written with the first. */
    public static List<String> birthRest() { return BIRTH_REST; }
    private static final JsonObject CROSS = FIT.getAsJsonObject("cross"), RESPONSE = FIT.getAsJsonObject("response");

    /** Ticks a face of each intensity stays before a face of another family replaces it; [0] is the floor every face keeps. */
    static final int[] MIN_HOLD = new int[5];
    static {
        for (int i = 0; i < MIN_HOLD.length; i++) MIN_HOLD[i] = FIT.getAsJsonObject("min_hold").get(Integer.toString(i)).getAsInt();
    }
    /** A face that has shown this long already keeps its intensity hold (0: from its first tick). */
    static final int HOLD_FROM = FIT.get("hold_from").getAsInt();
    /** A crossing counts within this many ticks since the side it leaves was last seen; the plain bridge and every lead face stand this long. */
    static final int CROSS_WINDOW = CROSS.get("window").getAsInt(), BRIDGE_MAX = CROSS.get("bridge_max").getAsInt();
    public static final int BRIDGE_HOLD = CROSS.get("bridge_hold").getAsInt();
    static final String BRIDGE = CROSS.get("bridge").getAsString();
    /** "pole>pole" pairs a face leaves only through a readable intermediate. */
    private static final Set<String> EXITS = exits(CROSS.getAsJsonArray("exits"));
    /** By family left: the tags of a face that resolves it in the body's favour (the triumph of the quarrel it was angry about). */
    private static final Map<String, Set<String>> RESOLVES = setMap(CROSS.getAsJsonObject("resolves"));
    /** "from>to" face pairs whose eyes cannot jump: the named face shows between them for the floor (generated from the face geometry). */
    private static final Map<String, String> EYES = stringMap(CROSS.getAsJsonObject("eye"));
    /** By face reached, then family left: the id of the lead-in a beat opening on that face shows first (generated at export). */
    private static final Map<String, Map<String, String>> LEADS = leads(CROSS.getAsJsonObject("leads"));
    /** By lead id: its faces and their ticks. */
    private static final Map<String, List<Lead>> LEAD_FACES = leadFaces(CROSS.getAsJsonObject("lead_faces"));
    /** A face of rung r opens while sign(r) * comfort + margin (+ activation per level of A below zero) >= |r| * slope (response.reach). */
    private static final float SLOPE = RESPONSE.getAsJsonObject("reach").get("slope").getAsFloat(),
            ACTIVATION = RESPONSE.getAsJsonObject("reach").get("activation").getAsFloat();
    /** By family: the resting faces a background face out of the mood's reach falls to (response.faces). */
    private static final Map<String, List<String>> REST = listMap(RESPONSE.getAsJsonObject("faces"));
    /** The quieter smiles a glad beat steps down through when the smile it asked for is not admitted, gladdest first (response.glad). */
    private static final List<String> GLAD = strings(RESPONSE.getAsJsonArray("glad"));
    private static final Set<String> ONSET_TAGS = Set.copyOf(strings(FIT.getAsJsonObject("onset").getAsJsonArray("tags")));
    /** How long a reaction shows an onset face (rule 2). */
    public static final int ONSET_TICKS = FIT.getAsJsonObject("onset").get("ticks").getAsInt();

    private static JsonObject read(String file) {
        try (var stream = FaceRules.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/" + file)) {
            if (stream == null) throw new IllegalStateException("Missing " + file + " (scripts/export_moments.py)");
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }

    /** The mood response ranges (transitions.json response) MindMood moves by. */
    public static JsonObject response() { return RESPONSE; }

    // ==== moods, rungs and ladders ====
    /** The mood of a face: the registry family of a face off the plain rung (and of the mixed face); every other face is plain. */
    public enum Mood {
        SAD, ANGRY, FEAR, JOY,
        /** The one authored mixed face (teary_smile): a leaver's farewell, a vow, a grief closing. */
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

    /** A ladder node of transitions.json (the course stages and recovery, scolds, hunger...). */
    public static JsonElement ladder(String name) {
        var node = LADDERS.get(name);
        if (node == null) throw new IllegalStateException("No face ladder " + name);
        return node;
    }

    public static JsonObject ladderObject(String name) { return ladder(name).getAsJsonObject(); }

    public static List<String> ladderList(String name) { return strings(ladder(name).getAsJsonArray()); }

    public static String ladderFace(String name) { return ladder(name).getAsString(); }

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

    /** Maximum ticks an ordinary activity waits for a running performance row to finish its clip. */
    public static final int WAIT_FINISH_MAX = 40;
    /** Maximum ticks a non-reflex urgent need or danger waits for a clip seam before taking over. */
    public static final int SEAM_MAX_WAIT = 20;
    /** Short leaving face shown when a non-reflex urgent takeover ends a running performance at a seam. */
    public static final int LEAVE_FACE_TICKS = MIN_HOLD[0];
    /** Minimum ticks before a non-override background change may flip straight back to the previous face. */
    public static final int SETTLE_TICKS = MIN_HOLD[2];

    /** How a newcomer may take a body from a running non-decorative performance. */
    public enum Takeover { IMMEDIATE, AT_SEAM, WAIT }

    /**
     * Weighs who may take a body from a running performance: physical reflexes cut immediately, non-reflex urgent needs or danger
     * take over at a clip seam with a short leaving face, and ordinary work waits out the second or two left in the clip.
     */
    public static Takeover preempts(boolean physicalOrReflex, boolean urgentOrDanger, boolean runningPerformance,
                                    boolean decorative, long remainingTicks) {
        if (!runningPerformance || decorative || physicalOrReflex) return Takeover.IMMEDIATE;
        if (urgentOrDanger) return Takeover.AT_SEAM;
        return remainingTicks > 0 && remainingTicks <= WAIT_FINISH_MAX ? Takeover.WAIT : Takeover.IMMEDIATE;
    }

    /** Whether a running clip has reached a seam (or waited out its short seam cap) for a non-reflex urgent takeover. */
    public static boolean seamReady(long elapsedTicks, int clipTicks, long remainingTicks, long waitedTicks) {
        return remainingTicks <= MIN_HOLD[0] || waitedTicks >= SEAM_MAX_WAIT
                || clipTicks > 0 && elapsedTicks >= MIN_HOLD[0] && elapsedTicks % clipTicks <= 2;
    }

    /** Short neutral or worry leaving face when a non-reflex urgent takeover ends a running performance. */
    public static String leaveFace(String fromFace) {
        Mood mood = Mood.of(fromFace);
        return mood == Mood.JOY || mood == Mood.NEUTRAL ? BRIDGE : "confused_small";
    }

    /**
     * Whether a performance row may begin right now: a row that cannot show on this body or whose non-urgent line cannot be spoken
     * now is not begun (its line is not spoken).
     */
    public static boolean canBeginRow(boolean forced, boolean urgent, boolean ownerReply, boolean bodyLocked,
                                      boolean sleeping, boolean activeEating, boolean mouthObstructed,
                                      boolean hasLine, boolean midSentence, boolean blockedQueue, boolean muted) {
        if (forced) return true;
        if (bodyLocked || sleeping && !urgent || activeEating && !urgent) return false;
        if (!hasLine || urgent) return true;
        if (muted || mouthObstructed || blockedQueue) return false;
        return ownerReply || !midSentence;
    }

    /** Whether {@code a} and {@code b} belong to the same registry face family (true when either is unclassified). */
    public static boolean sameFamily(String a, String b) {
        if (a == null || b == null || a.equals(b)) return true;
        String fa = family(a), fb = family(b);
        return fa.isEmpty() || fb.isEmpty() || fa.equals(fb);
    }

    /** Whether a newcomer beat opening on {@code incoming} respects the 10-tick reading floor of {@code shown} (same-family steps pass). */
    public static boolean beatFloorServed(boolean urgent, String shown, String incoming, long held) {
        return urgent || shown == null || shown.isEmpty() || sameFamily(shown, incoming) || held >= MIN_HOLD[0];
    }

    /** Single owner of head look direction on a tick (highest priority wins; no smoothing across writers). */
    public enum LookOwner { LOCKED, ACTIVE_LOOK, ADDRESS, IDLE }

    /** Picks which system may write {@code LookControl} on a tick so two writers never alternate. */
    public static LookOwner lookOwner(boolean physicalOrFleeLocked, boolean activeLookOverride, boolean holdingAddress) {
        if (physicalOrFleeLocked) return LookOwner.LOCKED;
        if (activeLookOverride) return LookOwner.ACTIVE_LOOK;
        if (holdingAddress) return LookOwner.ADDRESS;
        return LookOwner.IDLE;
    }

    /**
     * Whether a body addressing {@code listener} should turn/hold facing toward it (skipping flight/panic, holds, purposeful sulk or
     * shame turn-aways, and side-pressed nuzzles).
     */
    public static boolean shouldFaceAddressee(boolean physicalLock, boolean fleeingOrPanicking, boolean purposefulTurnAway,
                                              boolean sidePressed, boolean canTurnBody, boolean movingOrRunning,
                                              boolean motorFree, boolean wantBodyTurn) {
        if (physicalLock || fleeingOrPanicking || purposefulTurnAway || sidePressed) return false;
        return !wantBodyTurn || canTurnBody && !movingOrRunning && motorFree;
    }

    /** A newcomer replaces the running hold only when its tier is not lower (urgent and bound ones are decided by the caller). */
    public static boolean replaces(Tier running, Tier incoming) { return incoming.compareTo(running) >= 0; }

    /**
     * Prevents a non-urgent reaction or performance row from jumping straight to the opposite emotional pole
     * (positive &lt;-&gt; negative) before the running face has read out its anti-flicker {@code minHold}.
     */
    public static boolean blocksCrossPolarityUnderHold(boolean urgent, boolean open, boolean bound,
                                                       long held, int minHold, String runningFace, String incomingFace) {
        if (urgent || open || bound || held >= minHold) return false;
        String from = pole(runningFace), to = pole(incomingFace);
        return ("positive".equals(from) && "negative".equals(to))
                || ("negative".equals(from) && "positive".equals(to));
    }

    /** A body actively in pain (not fighting on or pressing a hunt) or suffering spice never wears a non-reflex joy reaction or linger. */
    public static boolean blocksJoyOnDiscomfort(boolean reflex, boolean spicy, boolean pain,
                                                boolean fightsOn, boolean pressingHunt, String face) {
        if (reflex || Mood.of(face) != Mood.JOY) return false;
        return spicy || pain && !fightsOn && !pressingHunt;
    }

    /**
     * Rule 4 admission of a reaction: an urgent event or an open slot takes it; while the face's own line is still sounding a plain
     * face reaction waits (dropped, not queued; {@code row}: a performance row or a reaction that carries its own clip/motion beat,
     * {@code waitsForTurn}: a deferred line that waits for its turn in the speech gap, both pass); otherwise the incoming tier must
     * not be lower and a bound beat is never replaced.
     */
    public static boolean displaces(boolean urgent, boolean open, boolean row, boolean waitsForTurn, boolean speaking, boolean bound,
                                    Tier running, Tier incoming) {
        return displaces(urgent, open, row, waitsForTurn, speaking, bound, running, incoming, false, Long.MAX_VALUE, 0, 0, 0, 0);
    }

    /**
     * As {@link #displaces(boolean, boolean, boolean, boolean, boolean, boolean, Tier, Tier)}, and when the running reaction's own
     * clip has ended ({@code lingering}) and only its hold tail remains, a real performance row ({@code row}) may replace the last
     * seconds of that older, unbound, non-speaking hold once the shown face has read out its anti-flicker minimum ({@code held >= minHold}):
     * up to {@code 2 * tail} left when the incoming beat is at least as strong (always required over {@link Tier#LONG}), or the final
     * {@code tail} left over a shorter-tiered lingering mood.
     */
    public static boolean displaces(boolean urgent, boolean open, boolean row, boolean waitsForTurn, boolean speaking, boolean bound,
                                    Tier running, Tier incoming, boolean lingering, long remaining, long held, int minHold,
                                    int runningIntensity, int incomingIntensity) {
        if (urgent || open) return true;
        if (!row && !waitsForTurn && speaking) return false;
        if (bound) return false;
        if (replaces(running, incoming)) return true;
        return row && lingering && !speaking && held >= minHold
                && remaining <= running.tail() * 2L
                && (running != Tier.LONG || incomingIntensity >= runningIntensity)
                && (incomingIntensity >= runningIntensity || remaining <= running.tail());
    }

    /**
     * A milestone never cuts a running or holding non-decorative reaction at any tier, never cuts a sounding line, and never cuts a
     * bound face; it waits for retry instead. It may start when the slot is open or only a silent decorative flourish is running.
     */
    public static boolean milestoneDisplaces(boolean open, boolean runningDecorative, boolean lineSounding, boolean bound) {
        if (lineSounding || bound) return false;
        return open || runningDecorative;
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

    /** The hold a face of this intensity keeps against another family (min_hold), or the base floor when unknown. */
    public static int minimumHold(String face) {
        var classified = face == null || face.isEmpty() ? null : PresentationFit.RULES.faces().get(face);
        return MIN_HOLD[classified == null ? 0 : classified.intensity()];
    }

    /** The intensity (0-4) of a face in the fit table, or 0 when empty/unknown. */
    public static int intensity(String face) {
        var classified = face == null || face.isEmpty() ? null : PresentationFit.RULES.faces().get(face);
        return classified == null ? 0 : classified.intensity();
    }

    /**
     * Rule 2: the face a reaction still offers after {@code elapsed} ticks. An onset face (surprise, startle) is offered only for its
     * short opening; after that it offers nothing (""), so the arbiter hands over to the running course's stage face or back to the
     * face before it. Any other face is offered as it is.
     */
    public static String afterOnset(String face, long elapsed) {
        return onset(face) && elapsed > ONSET_TICKS ? "" : face;
    }

    /** Whether {@code face} is an onset face (transitions.json onset): a startle, itself the in-between step of a sudden event. */
    static boolean onset(String face) {
        var classified = PresentationFit.RULES.faces().get(face);
        return classified != null && classified.tags().stream().anyMatch(ONSET_TAGS::contains);
    }

    /**
     * How long this individual takes to get over a hurt, as a factor on the usual time (user ruling on F 6.1): attachment and unease
     * lengthen it, self-control shortens it, so the carefree (detached, calm) recover fastest. .49 to 2.37. Shared by the mood's climb
     * out of a low (mind/MindMood) and the length of a grief or of a discipline aftermath (mind/EmotionCourse).
     */
    public static float recovery(int attachment, int selfControl, float unease) {
        float worry = Math.clamp((unease - 35) / 45f, 0f, 1f);
        return (.7f + .6f * Math.clamp(attachment, 0, 100) / 100f) * (1.3f - .6f * Math.clamp(selfControl, 0, 100) / 100f) * (1 + .4f * worry);
    }

    /** The range of {@link #recovery}: a detached, fully self-controlled, calm body and a clinging, impulsive, uneasy one. */
    public static final float FASTEST = .7f * .7f, SLOWEST = 1.3f * 1.3f * 1.4f;

    // ==== crossings and reach ====
    /** One face of a lead-in and the ticks it stands. */
    public record Lead(String face, int ticks) {}

    /** The pole of a face's family (positive, negative, mixed, neutral, vacant; "" unclassified). */
    static String pole(String face) {
        var classified = PresentationFit.RULES.faces().get(face);
        return classified == null ? "" : PresentationFit.RULES.poles().get(classified.family());
    }

    private static String family(String face) {
        var classified = PresentationFit.RULES.faces().get(face);
        return classified == null ? "" : classified.family();
    }

    /**
     * Whether {@code face} is within the mood's reach: a face of rung r opens while sign(r) * comfort + margin >= |r| * slope (a face on
     * the plain rung always does), so a smile waits for comfort to climb back and a wail for it to fall; quieter faces reach further. A
     * face below zero reaches further by the body's activation: a fresh fright or blow raised it at once, so the strong reaction it
     * calls for opens without comfort having moved yet (user 12-16: activation at once, comfort never flips at once).
     */
    public static boolean reaches(String face, MindMood mood) {
        float r = valence(face);
        if (r == 0) return true;
        float reach = Math.signum(r) * mood.comfort() + mood.margin(r > 0) + (r < 0 ? ACTIVATION * mood.activation() : 0);
        return reach >= Math.abs(r) * SLOPE;
    }

    /**
     * The lead-in a beat (a row or a reaction) opening on {@code face} needs before it starts ("": it opens as authored), decided once,
     * before it starts (presentation/README.md 过渡规则): an onset face is itself the in-between step; otherwise a beat that would cross
     * from the side the body last showed takes the lead-in for the family it leaves, and one out of the mood's reach takes the lead-in
     * from the feeling the mood is low about (a smile) or from contentment (a wail), unless that lead is only the plain bridge (a body
     * that showed nothing across has no plain face to pass). A face its own first step (no lead) opens as it is, and so does every beat
     * of a body in a {@code physical} state (dying, frozen, seized, held, struck): the state owns its face.
     */
    public static String lead(String face, Gate gate, MindMood mood, long now, boolean physical) {
        if (physical || onset(face) || face.equals(gate.lastFace())) return "";
        var per = LEADS.get(face);
        if (per == null) return "";
        String crossed = gate.crossedFrom(face, now);
        if (crossed != null) return per.getOrDefault(crossed, "");
        if (reaches(face, mood)) return "";
        String lead = per.getOrDefault(valence(face) > 0 ? mood.low() == null ? "" : mood.low() : "joy", "");
        return lead.equals(BRIDGE) ? "" : lead;
    }

    /**
     * The gladdest face of a glad beat this body admits now: {@code want} when {@code admits} says so, else the first quieter smile of
     * response.glad (below {@code want}) it admits, the last of them when none is (a face on the plain rung needs no reach). A face
     * that is no smile is returned as it is. One notion for every glad beat: a performance row's {@code mood} fact and the item swallow.
     */
    public static String glad(String want, Predicate<String> admits) {
        float rung = valence(want);
        if (rung <= 0 || admits.test(want)) return want;
        String last = want;
        for (String face : GLAD) {
            if (valence(face) >= rung) continue;
            last = face;
            if (admits.test(face)) return face;
        }
        return last;
    }

    /** The faces of a lead-in (empty for ""). */
    public static List<Lead> leadFaces(String lead) { return lead.isEmpty() ? List.of() : LEAD_FACES.get(lead); }

    /** What one face request carries besides the face: {@code exempt} (a physical state or a takeover's own face: it is not held to the
     *  mood's reach), {@code override} (a physical takeover: a hit, a freeze, a pin, a death; it shows at once), {@code beat} (the face of an
     *  admitted row or reaction, or the hold it leaves: it plays as authored), {@code fresh} (a new background beat, FACE-MOTION rule 2:
     *  it waives the longer hold, never the floor) and {@code timeline} (the identity of the authored face timeline of a clip or a
     *  moment row the face is sampled from, "" none: once its face has shown, the rest of it plays as authored). */
    public record Ask(boolean exempt, boolean override, boolean beat, boolean fresh, String timeline) {}

    /** The face to publish; {@code rule} names what stood in (reach, cross, hold, pair; "" none) and {@code detail} its log fields. */
    public record Shown(String face, String rule, String detail) {}

    /**
     * One body's record of what it showed: the face shown last and since when, and the last face of a side an exit leaves (a smile, a
     * tear or fright, a blank stare) with the tick it was last seen and since when calm faces have shown after it. Nothing requested and
     * nothing waiting is kept: the next beat is admitted against this record before it starts ({@link FaceRules#lead}).
     */
    public static final class Gate {
        private String last, prev, lastFamily = "";
        private long since, familySince;
        private String polar;
        private long polarSeen, calmSince = -1;
        /** The authored clip or moment timeline whose face is showing (null: none): its later faces are not judged again. */
        private String admitted;

        /** The face shown last (null: none yet). */
        public String lastFace() { return last; }

        /** Whether the face shown last has read out its floor, so that {@code face} would show at once. */
        public boolean floorServed(String face, long now) { return last == null || face.equals(last) || now - since >= MIN_HOLD[0]; }

        /** Whether a non-urgent beat opening on {@code incoming} respects the 10-tick reading floor of the current face family shown before it. */
        public boolean beatFloorServed(String face, long now) {
            return FaceRules.beatFloorServed(false, last, face, now - familySince);
        }

        /**
         * The family of the face a change to {@code face} would cross from now (null: none): the last face of a side whose exit pair leads
         * to {@code face}'s pole, seen within the window, with no calm face read for the bridge's hold since, unless {@code face} resolves
         * that feeling in the body's favour.
         */
        public String crossedFrom(String face, long now) {
            if (polar == null || now - polarSeen > CROSS_WINDOW || calmSince >= 0 && now - calmSince >= BRIDGE_HOLD) return null;
            var wanted = PresentationFit.RULES.faces().get(face);
            if (wanted == null || !EXITS.contains(pole(polar) + ">" + pole(face))) return null;
            var resolved = RESOLVES.get(family(polar));
            if (resolved != null && wanted.tags().stream().anyMatch(resolved::contains)) return null;
            return family(polar);
        }

        /** The face to publish for {@code want} now, and records it as shown. */
        public Shown show(String want, Ask ask, long now, MindMood mood) {
            String face = want, rule = "", detail = "";
            boolean authored = ask.beat() || !ask.timeline().isEmpty() && ask.timeline().equals(admitted);
            if (!ask.override() && !authored) {
                if (!ask.exempt() && valence(want) > 0 && !reaches(want, mood)) {
                    face = rest(want, mood, now);
                    rule = "reach";
                    detail = "enforced=" + face + " face=" + want + " " + mood.describe();
                }
                String crossed = crossedFrom(face, now);
                if (crossed != null) {
                    detail = "enforced=" + BRIDGE + " face=" + face + " after=" + polar;
                    face = BRIDGE;
                    rule = "cross";
                }
                if (last != null && !face.equals(last)) {
                    int need = need(face, ask.fresh(), now);
                    if (need > 0) {
                        detail = "enforced=" + last + " face=" + face + " held=" + (now - since) + " min=" + need;
                        face = last;
                        rule = "hold";
                    } else if (EYES.containsKey(last + ">" + face)) {
                        face = EYES.get(last + ">" + face);
                        rule = "pair";
                        detail = "";
                    }
                }
            }
            seen(face, now);
            if (ask.timeline().isEmpty()) admitted = null;
            else if (face.equals(want)) admitted = ask.timeline();
            return new Shown(face, rule, detail);
        }

        /** The hold the last face still needs before {@code face} replaces it (0: none): the floor always, the intensity hold unless fresh. */
        private int need(String face, boolean fresh, long now) {
            var shown = PresentationFit.RULES.faces().get(last);
            var wanted = PresentationFit.RULES.faces().get(face);
            if (shown == null || wanted == null) return 0;
            long held = now - since;
            int min = MIN_HOLD[shown.family().equals(wanted.family()) ? 0 : shown.intensity()];
            if (held < MIN_HOLD[0]) return MIN_HOLD[0];
            if (!fresh && face.equals(prev) && !shown.family().equals(wanted.family()) && held < SETTLE_TICKS) return SETTLE_TICKS;
            return !fresh && held >= HOLD_FROM && held < min ? min : 0;
        }

        /**
         * The resting face a background smile out of reach falls to: of the smile's family, of the feeling the mood is low about while
         * comfort is below zero, or plain; the one within reach and not crossing that is nearest the smile's rung, keeping the one shown
         * when it is nearly as near (no flicker between two), else the plain bridge.
         */
        private String rest(String want, MindMood mood, long now) {
            var candidates = new ArrayList<String>(REST.getOrDefault(family(want), List.of()));
            if (mood.comfort() < 0 && mood.low() != null) candidates.addAll(REST.getOrDefault(mood.low(), List.of()));
            candidates.add(BRIDGE);
            float v = valence(want);
            String best = null;
            float bestGap = Float.MAX_VALUE;
            for (var face : candidates) {
                if (!reaches(face, mood) || crossedFrom(face, now) != null) continue;
                float gap = Math.abs(valence(face) - v);
                if (gap < bestGap) { best = face; bestGap = gap; }
            }
            if (last != null && candidates.contains(last) && reaches(last, mood) && crossedFrom(last, now) == null
                    && Math.abs(valence(last) - v) <= bestGap + .1f) return last;
            return best == null ? BRIDGE : best;
        }

        private void seen(String face, long now) {
            if (!face.equals(last)) {
                String fam = family(face);
                if (last == null || fam.isEmpty() || !fam.equals(lastFamily)) {
                    lastFamily = fam;
                    familySince = now;
                }
                prev = last; last = face; since = now;
            }
            String pole = pole(face);
            if (pole.equals("positive") || pole.equals("negative") || pole.equals("vacant")) {
                polar = face;
                polarSeen = now;
                calmSince = -1;
            } else if (calm(face)) {
                if (calmSince < 0) calmSince = now;
            } else calmSince = -1;
        }
    }

    /** A face that reads as the calm between two sides: of the neutral or mixed pole, at most the bridge's strength. */
    private static boolean calm(String face) {
        var classified = PresentationFit.RULES.faces().get(face);
        String pole = pole(face);
        return classified != null && classified.intensity() <= BRIDGE_MAX && (pole.equals("neutral") || pole.equals("mixed"));
    }

    // ==== helpers ====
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

    private static Map<String, List<String>> listMap(JsonObject object) {
        var out = new HashMap<String, List<String>>();
        for (var e : object.entrySet()) out.put(e.getKey(), strings(e.getValue().getAsJsonArray()));
        return Map.copyOf(out);
    }

    private static Map<String, Map<String, String>> leads(JsonObject object) {
        var out = new HashMap<String, Map<String, String>>();
        for (var e : object.entrySet()) out.put(e.getKey(), stringMap(e.getValue().getAsJsonObject()));
        return Map.copyOf(out);
    }

    private static Map<String, List<Lead>> leadFaces(JsonObject object) {
        var out = new HashMap<String, List<Lead>>();
        for (var e : object.entrySet()) {
            var faces = new ArrayList<Lead>();
            for (var step : e.getValue().getAsJsonArray())
                faces.add(new Lead(step.getAsJsonArray().get(0).getAsString(), step.getAsJsonArray().get(1).getAsInt()));
            out.put(e.getKey(), List.copyOf(faces));
        }
        return Map.copyOf(out);
    }

    private static Set<String> exits(JsonArray pairs) {
        var out = new HashSet<String>();
        for (var pair : pairs) out.add(pair.getAsJsonArray().get(0).getAsString() + ">" + pair.getAsJsonArray().get(1).getAsString());
        return Set.copyOf(out);
    }
}
