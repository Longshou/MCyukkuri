package io.github.longshou.mcyukkuri.entity.presentation;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * How long the face of an incidental performance holds: three tiers (a notice, one beat, an individual state), each a range that the
 * individual's own character shifts, floored by the line spoken over it, and followed by a short calming. The ranges, the tail after
 * a line and the calming window are the data of {@code presentation/holds.json}; this class holds none of them. Pure functions: the
 * entity keeps the state ({@code YukkuriEntity}) and the arbiter reads it (LINGER rank).
 */
public final class FaceTier {
    private FaceTier() {}

    private static final String DATA = "/assets/mcyukkuri/yukkuri_presentation/holds.json";

    /** holds.json, parsed once on first use. */
    private static final class Holds {
        static final JsonObject ROOT = read();

        private static JsonObject read() {
            try (var stream = FaceTier.class.getResourceAsStream(DATA)) {
                return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            } catch (IOException failure) { throw new UncheckedIOException(failure); }
        }
    }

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
            var band = Holds.ROOT.getAsJsonObject("tiers").getAsJsonObject(name());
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

    /** How far this face's mood takes the range (0-1) from the traits (0-100): sad by attachment and weak self-control, anger by self-control, fear by boldness, joy by friendliness. */
    public static float lean(FaceMood mood, int attachment, int selfControl, int boldness, int friendliness) {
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

    /** The hold in ticks: the tier's range at {@code lean}, +-10% by the individual's own hash (never the random stream), kept inside the range. */
    public static int hold(Tier tier, float lean, int jitterSeed) {
        float jitter = .9f + .2f * ((jitterSeed & 0xFFFF) / 65535f);
        float ticks = (tier.lo + (tier.hi - tier.lo) * Math.clamp(lean, 0f, 1f)) * jitter;
        return Math.clamp(Math.round(ticks), tier.lo, tier.hi);
    }

    /** The span in ticks of the hit face a body shows the instant it takes a hit: the {@code struck} band of holds.json at {@code lean}, jittered like {@link #hold}. */
    public static int struckBeat(float lean, int jitterSeed) {
        var band = Holds.ROOT.getAsJsonObject("struck");
        int lo = band.get("lo").getAsInt(), hi = band.get("hi").getAsInt();
        float jitter = .9f + .2f * ((jitterSeed & 0xFFFF) / 65535f);
        return Math.clamp(Math.round((lo + (hi - lo) * Math.clamp(lean, 0f, 1f)) * jitter), lo, hi);
    }

    /** The face holds at least until its line has ended and the tail after it. */
    public static long holdEnd(long start, int hold, long lineEnd, Tier tier) { return Math.max(start + hold, lineEnd + tier.tail()); }

    /** The calming window after a hold of {@code hold} ticks. */
    public static int fade(int hold) {
        var fade = Holds.ROOT.getAsJsonObject("fade");
        return Math.clamp(Math.round(fade.get("share").getAsFloat() * hold), fade.get("min").getAsInt(), fade.get("max").getAsInt());
    }
}
