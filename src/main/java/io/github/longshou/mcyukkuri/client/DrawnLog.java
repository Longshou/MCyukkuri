package io.github.longshou.mcyukkuri.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.longshou.mcyukkuri.entity.presentation.GaitHysteresis;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Pure-logic client drawn ring buffer (last 30 s, <= 10 Hz per body) and continuous fault detector.
 * No {@code net.minecraft.*} imports so unit tests can exercise it directly.
 */
final class DrawnLog {
    static final long WINDOW_TICKS = 600L;
    static final long MIN_SAMPLE_NS = 100_000_000L; // 10 Hz max per body
    static final double RANGE = 24.0;
    static final double RANGE_SQR = RANGE * RANGE;
    static final int MAX_ROWS = 8192;

    // Fault detector thresholds (tuned so a log line matches something a player can visibly notice).
    static final double SLIDE_SPEED = 0.035;          // blocks/tick with a non-moving clip (~0.7 b/s)
    static final double SLIDE_MIN_DIST = 0.40;        // min horizontal displacement before flagging slide
    static final int SLIDE_NO_CLIP_TICKS = 12;        // 0.6 s moving on a non-moving clip
    static final double SLIDE_STRIDE_HIGH = 2.2;      // actual speed / gait ref speed
    static final int SLIDE_STRIDE_TICKS = 20;         // 1.0 s skating faster than gait clip
    static final double STUCK_SPEED = 0.008;          // blocks/tick while a walking clip plays
    static final double STUCK_MAX_DIST = 0.15;        // displacement ceiling during stuck walk
    static final int STUCK_WALK_TICKS = 30;           // 1.5 s walking in place
    static final double STUCK_PHASE_EPS = 0.001;      // looping clip phase delta ceiling (seconds)
    static final int STUCK_PHASE_TICKS = 20;          // 1.0 s frozen looping clip
    static final int DIFF_TICKS = 20;                 // 1.0 s face or clip differs from server
    static final double JUMP_DIST = 1.5;              // discontinuous drawn position jump (blocks)
    static final double JUMP_SPEED = 0.6;             // blocks/tick jump velocity
    static final long MAX_GAP_TICKS = 10L;            // ignore speed/jump across long unseen gaps
    static final long FAULT_COOLDOWN_TICKS = 100L;    // 5 s rate limit per (uuid, kind)

    /** Clips that visibly locomote or propel the body (do not flag {@code slide} for moving while playing them). */
    private static final Set<String> MOVING_CLIPS = Set.of(
            "waddle", "run", "frail_walk", "weak_crawl", "swagger_walk",
            "hop", "hop_leg", "hat_hop_up", "joy_jump", "lunge_ram",
            "walk_look_back", "predator_fly", "predator_pounce", "predator_leap",
            "boat_paddle", "boat_paddle_braid", "boat_drift", "boat_thrown",
            "water_struggle", "water_struggle_tail", "water_flail", "water_flail_tail",
            "water_bob_lunge", "water_plunge", "water_hat_climb", "water_hat_push",
            "house_carry", "house_crawl", "slide_down", "roll",
            "supine_slide", "supine_getup", "stagger", "stagger_catch", "stagger_sit",
            "sukkiri_alice_chase", "hat_slide_over", "hat_stumble", "hat_jostle"
    );

    /** Reference horizontal ground/air pace (blocks/tick) shared with {@link GaitClock}. */
    static double gaitReference(String clip) {
        return switch (clip) {
            case "waddle", "swagger_walk" -> 0.07;
            case "frail_walk" -> 0.035;
            case "weak_crawl" -> 0.01;
            case "run" -> 0.10;
            case "predator_fly" -> 0.16;
            default -> 0.0;
        };
    }

    static boolean isMovingClip(String clip) {
        return clip != null && (MOVING_CLIPS.contains(clip) || clip.startsWith("walk_"));
    }

    record BodySample(
            long tick, float pt, long ms, long frame,
            String uuid, int id, String species,
            double x, double y, double z, float yaw,
            String clip, float phase, float duration, boolean loop,
            String face, String serverFace, String serverClip, String behavior,
            boolean passenger, String contactPose, boolean onGround, boolean hurt, boolean inWater,
            boolean onScreen,
            String bubble, int bubbleLines, boolean bubbleCut
    ) {}

    record PlayerSample(
            long tick, long ms, long frame, int fps, double frameMs,
            double x, double y, double z, float yaw, float pitch,
            double lx, double ly, double lz
    ) {}

    record Cost(long samples, double avgUs, double maxUs, int ringRows, long faults) {
        JsonObject toJson() {
            var obj = new JsonObject();
            obj.addProperty("samples", samples);
            obj.addProperty("avgUs", round2(avgUs));
            obj.addProperty("maxUs", round2(maxUs));
            obj.addProperty("ringRows", ringRows);
            obj.addProperty("faults", faults);
            return obj;
        }
    }

    record Snapshot(long tick, List<String> lines, Cost cost) {}

    private record Entry(long tick, String line) {}

    private static final class Track {
        long lastSampleNs = Long.MIN_VALUE;
        BodySample prev;
        // Slide tracking (no moving clip)
        long slideStartTick = -1;
        double slideStartX, slideStartZ;
        // Stride-too-fast tracking
        long fastStrideStartTick = -1;
        // Stuck walking-in-place tracking
        long stuckWalkStartTick = -1;
        double stuckStartX, stuckStartZ;
        // Frozen looping clip phase tracking
        long stuckPhaseStartTick = -1;
        // Server mismatch tracking
        long faceDiffStartTick = -1;
        long clipDiffStartTick = -1;
        // Rate limiting per kind
        final Map<String, Long> lastFaultTick = new HashMap<>();
        String lastBubbleCutKey = "";
    }

    private final Deque<Entry> ring = new ArrayDeque<>();
    private final Map<String, Track> tracks = new HashMap<>();
    private long lastPlayerSampleNs = Long.MIN_VALUE;
    private long sampleCount;
    private long totalNs;
    private long maxNs;
    private long faultCount;
    private Consumer<String> sink;

    void setSink(Consumer<String> sink) { this.sink = sink; }

    boolean shouldSampleBody(String uuid, long nowNs) {
        var track = tracks.get(uuid);
        return track == null || nowNs - track.lastSampleNs >= MIN_SAMPLE_NS;
    }

    boolean shouldSamplePlayer(long nowNs) {
        return lastPlayerSampleNs == Long.MIN_VALUE || nowNs - lastPlayerSampleNs >= MIN_SAMPLE_NS;
    }

    void recordPlayer(PlayerSample s, long nowNs) {
        lastPlayerSampleNs = nowNs;
        var row = new JsonObject();
        row.addProperty("k", "pl");
        row.addProperty("t", s.tick);
        row.addProperty("ms", s.ms);
        row.addProperty("f", s.frame);
        row.addProperty("fps", s.fps);
        row.addProperty("fms", round2(s.frameMs));
        row.add("pos", vec3(s.x, s.y, s.z));
        row.addProperty("yaw", round2(s.yaw));
        row.addProperty("pitch", round2(s.pitch));
        row.add("look", vec3(s.lx, s.ly, s.lz));
        push(s.tick, row.toString());
    }

    /** Records one drawn body sample and returns any newly emitted {@code [drawn] ...} fault lines. */
    List<String> recordBody(BodySample s, long nowNs) {
        long t0 = System.nanoTime();
        var track = tracks.computeIfAbsent(s.uuid, k -> new Track());
        track.lastSampleNs = nowNs;

        var prev = track.prev;
        double speed = 0.0;
        double stride = 0.0;
        List<String> faults = null;

        if (prev != null && s.tick > prev.tick && s.tick - prev.tick <= MAX_GAP_TICKS) {
            long dt = s.tick - prev.tick;
            double dx = s.x - prev.x;
            double dy = s.y - prev.y;
            double dz = s.z - prev.z;
            double horiz = Math.hypot(dx, dz);
            double dist3 = Math.sqrt(dx * dx + dy * dy + dz * dz);
            speed = horiz / dt;
            double ref = gaitReference(s.clip);
            stride = ref > 0 ? speed / ref : 0.0;
            faults = checkFaults(track, prev, s, dt, horiz, dist3, speed, stride, ref);
        } else if (prev == null || s.tick != prev.tick) {
            resetStreaks(track);
            if (s.bubbleCut && s.bubble != null && !s.bubble.isEmpty()) {
                faults = maybeEmitBubbleCut(track, s, speed, stride, null);
            }
        }

        if (s.bubbleCut && s.bubble != null && !s.bubble.isEmpty() && (prev == null || s.tick > prev.tick)) {
            faults = maybeEmitBubbleCut(track, s, speed, stride, faults);
        }

        // Only advance prev when tick actually advanced (or first sample) so pause frames keep their baseline.
        if (prev == null || s.tick != prev.tick) {
            track.prev = s;
        }

        var row = new JsonObject();
        row.addProperty("k", "dr");
        row.addProperty("t", s.tick);
        row.addProperty("pt", round2(s.pt));
        row.addProperty("ms", s.ms);
        row.addProperty("f", s.frame);
        row.addProperty("u", s.uuid);
        row.addProperty("id", s.id);
        row.addProperty("sp", s.species);
        row.add("pos", vec3(s.x, s.y, s.z));
        row.addProperty("yaw", round2(s.yaw));
        row.addProperty("clip", s.clip);
        row.addProperty("phase", round3(s.phase));
        row.addProperty("dur", round3(s.duration));
        row.addProperty("loop", s.loop);
        row.addProperty("spd", round3(speed));
        row.addProperty("str", round2(stride));
        row.addProperty("face", s.face);
        row.addProperty("sFace", s.serverFace);
        row.addProperty("sClip", s.serverClip);
        row.addProperty("beh", s.behavior);
        row.addProperty("veh", s.passenger);
        row.addProperty("op", s.contactPose);
        row.addProperty("gnd", s.onGround);
        row.addProperty("hurt", s.hurt);
        row.addProperty("water", s.inWater);
        row.addProperty("on", s.onScreen);
        if (s.bubble != null && !s.bubble.isEmpty()) {
            row.addProperty("bubble", s.bubble);
            row.addProperty("bLines", s.bubbleLines);
            row.addProperty("bCut", s.bubbleCut);
        }
        push(s.tick, row.toString());

        long elapsed = System.nanoTime() - t0;
        sampleCount++;
        totalNs += elapsed;
        if (elapsed > maxNs) maxNs = elapsed;
        if (faults != null) faultCount += faults.size();
        return faults == null ? List.of() : faults;
    }

    /** Immediate check from {@link SpeechBubble} so truncated lines are caught even between 10 Hz samples. */
    String checkBubbleCut(String uuid, int id, String species, long tick,
                          double x, double y, double z, String clip,
                          String key, int lines) {
        if (lines <= 4) return null;
        var track = tracks.computeIfAbsent(uuid, k -> new Track());
        String sig = key + "#" + lines;
        if (sig.equals(track.lastBubbleCutKey) && !cooldownReady(track, "bubble_cut", tick)) return null;
        if (!cooldownReady(track, "bubble_cut", tick)) return null;
        track.lastBubbleCutKey = sig;
        track.lastFaultTick.put("bubble_cut", tick);
        faultCount++;
        return format("bubble_cut", species, id, uuid, tick, x, y, z, clip, 0, 0,
                "lines=" + lines + "/4,key=" + key, 0);
    }

    Snapshot snapshot(String markId, long tick) {
        trim(tick);
        var cost = cost();
        var lines = new ArrayList<String>(ring.size() + 1);
        var head = new JsonObject();
        head.addProperty("k", "head");
        head.addProperty("schema", 1);
        head.addProperty("markId", markId);
        head.addProperty("tick", tick);
        head.addProperty("windowTicks", WINDOW_TICKS);
        head.addProperty("range", RANGE);
        head.add("cost", cost.toJson());
        lines.add(head.toString());
        for (var entry : ring) lines.add(entry.line);
        return new Snapshot(tick, lines, cost);
    }

    Cost cost() {
        double avgUs = sampleCount == 0 ? 0.0 : (totalNs / 1000.0) / sampleCount;
        return new Cost(sampleCount, avgUs, maxNs / 1000.0, ring.size(), faultCount);
    }

    void clear() {
        ring.clear();
        tracks.clear();
        lastPlayerSampleNs = Long.MIN_VALUE;
    }

    /** Drops tracks for entities not seen for more than the ring window. */
    void prune(long nowTick) {
        trim(nowTick);
        tracks.entrySet().removeIf(e -> e.getValue().prev != null && nowTick - e.getValue().prev.tick > WINDOW_TICKS);
    }

    private List<String> checkFaults(Track track, BodySample prev, BodySample s,
                                     long dt, double horiz, double dist3, double speed, double stride, double ref) {
        List<String> out = null;
        boolean operated = s.contactPose != null && !s.contactPose.equals("NONE");
        boolean selfGround = !s.passenger && !operated && s.onGround && !s.hurt && !s.inWater;
        boolean movingClip = isMovingClip(s.clip);
        boolean walkingGait = ref > 0 && !s.clip.equals("predator_fly");

        // 1. jump: sudden discontinuous displacement (not passenger state flip)
        if (s.passenger == prev.passenger && !operated && dist3 >= JUMP_DIST && dist3 / dt >= JUMP_SPEED) {
            out = emit(out, track, "jump", s, speed, stride,
                    String.format(Locale.ROOT, "beh=%s,clip=%s,d=%.2f", s.behavior, s.clip, dist3), dt);
            resetStreaks(track);
            return out;
        }

        // 2a. slide: moving on ground on its own while playing a non-moving clip
        if (selfGround && !movingClip && speed >= SLIDE_SPEED) {
            if (track.slideStartTick < 0) {
                track.slideStartTick = prev.tick;
                track.slideStartX = prev.x;
                track.slideStartZ = prev.z;
            }
            long dur = s.tick - track.slideStartTick;
            double disp = Math.hypot(s.x - track.slideStartX, s.z - track.slideStartZ);
            if (dur >= SLIDE_NO_CLIP_TICKS && disp >= SLIDE_MIN_DIST) {
                out = emit(out, track, "slide", s, speed, stride, serverSummary(s), dur);
            }
        } else {
            track.slideStartTick = -1;
        }

        // 2b. slide: walking clip speed far exceeds clip reference pace
        if (selfGround && walkingGait && stride >= SLIDE_STRIDE_HIGH) {
            if (track.fastStrideStartTick < 0) track.fastStrideStartTick = prev.tick;
            long dur = s.tick - track.fastStrideStartTick;
            if (dur >= SLIDE_STRIDE_TICKS) {
                out = emit(out, track, "slide", s, speed, stride, serverSummary(s) + ",reason=stride_fast", dur);
            }
        } else {
            track.fastStrideStartTick = -1;
        }

        // 3a. stuck_clip: walking clip playing while going nowhere (shared per-gait speed floor with GaitHysteresis)
        if (selfGround && walkingGait && speed < GaitHysteresis.minSpeed(s.clip)) {
            if (track.stuckWalkStartTick < 0) {
                track.stuckWalkStartTick = prev.tick;
                track.stuckStartX = prev.x;
                track.stuckStartZ = prev.z;
            }
            long dur = s.tick - track.stuckWalkStartTick;
            double disp = Math.hypot(s.x - track.stuckStartX, s.z - track.stuckStartZ);
            if (dur >= STUCK_WALK_TICKS && disp <= STUCK_MAX_DIST) {
                out = emit(out, track, "stuck_clip", s, speed, stride, serverSummary(s) + ",reason=walk_in_place", dur);
            }
        } else {
            track.stuckWalkStartTick = -1;
        }

        // 3b. stuck_clip: looping clip phase stops advancing while selected
        if (s.loop && prev.loop && s.clip.equals(prev.clip) && s.duration > 0.05f
                && Math.abs(s.phase - prev.phase) < STUCK_PHASE_EPS) {
            if (track.stuckPhaseStartTick < 0) track.stuckPhaseStartTick = prev.tick;
            long dur = s.tick - track.stuckPhaseStartTick;
            if (dur >= STUCK_PHASE_TICKS) {
                out = emit(out, track, "stuck_clip", s, speed, stride,
                        serverSummary(s) + String.format(Locale.ROOT, ",reason=phase_frozen@%.3f", s.phase), dur);
            }
        } else {
            track.stuckPhaseStartTick = -1;
        }

        // 4. face_differs: drawn face != server face for > 1 s (excluding empty/unknown)
        if (!s.face.isEmpty() && !s.serverFace.isEmpty() && !s.face.equals(s.serverFace)) {
            if (track.faceDiffStartTick < 0) track.faceDiffStartTick = prev.tick;
            long dur = s.tick - track.faceDiffStartTick;
            if (dur >= DIFF_TICKS) {
                out = emit(out, track, "face_differs", s, speed, stride,
                        "beh=" + s.behavior + ",face=" + s.serverFace + ",drawn=" + s.face, dur);
            }
        } else {
            track.faceDiffStartTick = -1;
        }

        // 5. clip_differs: drawn clip != server clip for > 1 s (excluding passenger/operated/slide_down remaps)
        boolean clipRemapAllowed = s.passenger || operated || "slide_down".equals(s.behavior)
                || ("house_carry".equals(s.clip) && ("idle".equals(s.serverClip) || "waddle".equals(s.serverClip)));
        if (!clipRemapAllowed && !s.clip.isEmpty() && !s.serverClip.isEmpty() && !s.clip.equals(s.serverClip)) {
            if (track.clipDiffStartTick < 0) track.clipDiffStartTick = prev.tick;
            long dur = s.tick - track.clipDiffStartTick;
            if (dur >= DIFF_TICKS) {
                out = emit(out, track, "clip_differs", s, speed, stride,
                        "beh=" + s.behavior + ",clip=" + s.serverClip + ",drawn=" + s.clip, dur);
            }
        } else {
            track.clipDiffStartTick = -1;
        }

        return out;
    }

    private List<String> maybeEmitBubbleCut(Track track, BodySample s, double speed, double stride, List<String> out) {
        if (!cooldownReady(track, "bubble_cut", s.tick)) return out;
        track.lastFaultTick.put("bubble_cut", s.tick);
        if (out == null) out = new ArrayList<>(1);
        out.add(format("bubble_cut", s.species, s.id, s.uuid, s.tick, s.x, s.y, s.z, s.clip, speed, stride,
                "lines=" + s.bubbleLines + "/4", 0));
        return out;
    }

    private List<String> emit(List<String> out, Track track, String kind, BodySample s,
                              double speed, double stride, String server, long forTicks) {
        if (!cooldownReady(track, kind, s.tick)) return out;
        track.lastFaultTick.put(kind, s.tick);
        if (out == null) out = new ArrayList<>(1);
        out.add(format(kind, s.species, s.id, s.uuid, s.tick, s.x, s.y, s.z, s.clip, speed, stride, server, forTicks));
        return out;
    }

    private boolean cooldownReady(Track track, String kind, long tick) {
        Long last = track.lastFaultTick.get(kind);
        return last == null || tick - last >= FAULT_COOLDOWN_TICKS || tick < last;
    }

    private static void resetStreaks(Track track) {
        track.slideStartTick = -1;
        track.fastStrideStartTick = -1;
        track.stuckWalkStartTick = -1;
        track.stuckPhaseStartTick = -1;
        track.faceDiffStartTick = -1;
        track.clipDiffStartTick = -1;
    }

    private static String serverSummary(BodySample s) {
        return "beh=" + s.behavior + ",clip=" + s.serverClip + ",face=" + s.serverFace;
    }

    private static String format(String kind, String species, int id, String uuid, long tick,
                                 double x, double y, double z, String clip,
                                 double speed, double stride, String server, long forTicks) {
        return String.format(Locale.ROOT,
                "[drawn] %s %s #%d uuid=%s t=%d pos=%.2f,%.2f,%.2f clip=%s speed=%.3f stride=%.2f server=%s for=%dticks",
                kind, species, id, uuid, tick, x, y, z, clip, speed, stride, server, forTicks);
    }

    private void push(long tick, String line) {
        if (!ring.isEmpty() && tick < ring.peekLast().tick) {
            ring.clear();
        }
        ring.addLast(new Entry(tick, line));
        if (sink != null) sink.accept(line);
        trim(tick);
    }

    private void trim(long nowTick) {
        long cutoff = nowTick - WINDOW_TICKS;
        while (!ring.isEmpty() && (ring.peekFirst().tick < cutoff || ring.size() > MAX_ROWS)) {
            ring.removeFirst();
        }
    }

    private static JsonArray vec3(double x, double y, double z) {
        var arr = new JsonArray(3);
        arr.add(round2(x));
        arr.add(round2(y));
        arr.add(round2(z));
        return arr;
    }

    private static double round2(double v) { return Math.round(v * 100.0) / 100.0; }
    private static double round3(double v) { return Math.round(v * 1000.0) / 1000.0; }
}
