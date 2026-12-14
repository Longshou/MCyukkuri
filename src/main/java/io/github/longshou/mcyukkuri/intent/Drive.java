package io.github.longshou.mcyukkuri.intent;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import net.minecraft.world.phys.Vec3;

/** The one desire competition of one domain: it scores the desires with the data weights, starts the best and switches only when a candidate clears the commitment margin ten times. */
public final class Drive {
    /** The live drives by body, for the readout only: weak keys and weak values, so neither keeps a removed body. */
    private static final Map<YukkuriEntity, List<WeakReference<Drive>>> LIVE = new WeakHashMap<>();

    /** One evaluated desire and the score it got with the data weight applied. */
    public record Scored(Desire desire, double score) {}

    private final YukkuriEntity body;
    private final String domain;
    private final Supplier<List<Desire>> desires;
    private final Supplier<IntentRunner.Target> target;
    private final DriveMath.Sustain sustain = new DriveMath.Sustain();
    private final Map<String, Object> failed = new HashMap<>();
    private List<Scored> ranked = List.of();
    private long rankedAt = Long.MIN_VALUE, decided = Long.MIN_VALUE;
    private IntentRunner runner;
    private Desire current;
    private String topChoice;
    private boolean urgent = true;

    /** {@code target} keys the runner's own method exclusion; the drive's failure exclusion uses each desire's world. */
    public Drive(YukkuriEntity body, String domain, Supplier<List<Desire>> desires, Supplier<IntentRunner.Target> target) {
        this.body = body;
        this.domain = domain;
        this.desires = desires;
        this.target = target;
        synchronized (LIVE) { LIVE.computeIfAbsent(body, b -> new ArrayList<>()).add(new WeakReference<>(this)); }
    }

    public String domain() { return domain; }
    /** The desire being run, or null between intents. */
    public Desire current() { return current; }
    public IntentRunner runner() { return runner; }
    public boolean running() { return runner != null; }
    /** {@code intentId} ended EXHAUSTED or LOST on facts that still hold (it does not compete now). */
    public boolean failed(String intentId) { return failed.containsKey(intentId); }

    /** Some drive of {@code body} has {@code intentId} failed on facts that still hold (another body reads it). */
    public static boolean failed(YukkuriEntity body, String intentId) {
        return drives(body).stream().anyMatch(d -> d.failed(intentId));
    }

    /** Ask {@code body}'s {@code domain} drive to evaluate on its next tick: another body read a refusal from an older pose and
     *  wants that body's own answer to it, not the stale one. */
    public static void urgent(YukkuriEntity body, String domain) {
        for (var d : drives(body)) if (d.domain.equals(domain)) d.urgent = true;
    }

    /** The intent {@code body}'s drive of {@code domain} runs now (between two of its actions too), or null; another body reads it. */
    public static Intent running(YukkuriEntity body, String domain) {
        for (var d : drives(body)) if (d.domain.equals(domain) && d.runner != null) return d.runner.intent();
        return null;
    }

    /** The approach offered by the runner currently moving this helper. */
    public static Vec3 rescueApproach(YukkuriEntity helper, String incident) {
        for (var d : drives(helper)) {
            if (d.runner == null || !d.runner.active() || helper.motor().owner() != d.runner) continue;
            Vec3 at = d.runner.intent().rescueApproach(incident);
            if (at != null) return at;
        }
        return null;
    }

    /** Evaluate on the next tick whatever the stagger (water entry, a hit, a fright, an ended intent). */
    public void urgent() { urgent = true; }

    /** Some desire would start now (the Goal's {@code canUse}); evaluates when due. */
    public boolean wants() { return !rank().isEmpty(); }

    /** The Goal's tick, inside a decision: the runner starts its actions through the BodyDriver. Never from a passive clock. */
    public void tick() {
        if (body.level().isClientSide) return;
        IntentRunner r = runner;
        if (r != null) {
            r.tick();
            if (r.result() != IntentRunner.Result.RUNNING) ended(r);
        }
        // Another owner's action holds the body (a newborn's greeting turn): an intent started now could not start its first action, so
        // none starts and none fails on it; the drive starts once the body is free.
        if (runner == null && body.motor().heldByOther(ownerId())) return;
        var list = rank();
        if (runner == null) { if (!list.isEmpty()) start(list.get(0), list); decided = rankedAt; return; }
        // one switching decision per evaluation, so the sustain counts evaluations
        if (decided == rankedAt) return;
        decided = rankedAt;
        Scored best = list.isEmpty() ? null : list.get(0), held = find(list, current.intentId());
        if (best == null || best.desire().intentId().equals(current.intentId())) { sustain.reset(); return; }
        double heldScore = held == null ? 0 : held.score();
        if (!DriveMath.switchable(best.score(), heldScore, runner.intent().commitment(), best.desire().danger())) { sustain.reset(); return; }
        if (DriveMath.needsSustain(best.desire().danger()) && !sustain.observe(best.desire().intentId(), true)) return;
        stop("drive_switch:" + best.desire().intentId());
        start(best, list);
    }

    /** The Goal's {@code stop()}: the runner observes completion before cancelling the running action. */
    public void stop(String why) {
        IntentRunner r = runner;
        runner = null;
        current = null;
        sustain.reset();
        if (r != null) r.stop(why);
        urgent = true;
    }

    /** The data weight of the intent id multiplies the desire. */
    public double scoreOf(Desire d) { return DriveMath.score(d.desire(), DriveWeights.of(domain, d.intentId()), d.costEstimate()); }

    // ---- one evaluation ----

    /** The desires scored above zero, best first, without the failed ones whose facts still hold; recomputed when due. */
    private List<Scored> rank() {
        long now = now();
        if (!urgent && !DriveMath.due(now, rankedAt, body.getId())) return ranked;
        urgent = false;
        rankedAt = now;
        List<Desire> all = desires.get();
        for (var d : all) {
            if (failed.containsKey(d.intentId()) && !Objects.equals(failed.get(d.intentId()), d.world())) failed.remove(d.intentId());
        }
        var out = new ArrayList<Scored>();
        for (var d : all) {
            double s = scoreOf(d);
            if (s > 0 && !failed.containsKey(d.intentId())) out.add(new Scored(d, s));
        }
        out.sort(Comparator.comparingDouble(Scored::score).reversed());
        ranked = List.copyOf(out);
        String choice = ranked.isEmpty() ? "none" : ranked.getFirst().desire().intentId();
        if (!choice.equals(topChoice)) {
            GameplayLog.limited(body, domain, "drive_top:" + topChoice + "->" + choice, 100,
                    "drive evaluated gameTime={} from={} to={} top={} current={} failed={} fp={}", () -> new Object[]{now, topChoice, choice, describe(ranked),
                    current == null ? "none" : current.intentId(), failed.keySet(), DriveWeights.fingerprint()});
            topChoice = choice;
        }
        return ranked;
    }

    /** Starts {@code chosen}; the runner becomes the drive's only once its intent was built and started. */
    private void start(Scored chosen, List<Scored> list) {
        sustain.reset();
        Desire d = chosen.desire();
        Intent intent = d.intent().get();
        if (intent == null) return;
        var next = new IntentRunner(body, intent, ownerId()).target(target);
        next.start(String.format(Locale.ROOT, "source=drive:%s top=%s why=%s fp=%s", domain, describe(list), d.why().get(), DriveWeights.fingerprint()));
        runner = next;
        current = d;
        // Take the new intent's first step on the handoff tick: a body between two intents must not idle a tick with no action.
        next.tick();
        if (next.result() != IntentRunner.Result.RUNNING) ended(next);
    }

    private void ended(IntentRunner r) {
        var result = r.result();
        if ((result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST) && current != null) {
            // The intent may have travelled since admission. Exclude the facts at refusal, never its starting position or a timer.
            var atFailure = desires.get().stream().filter(d -> d.intentId().equals(current.intentId())).findFirst().orElse(null);
            failed.put(current.intentId(), atFailure == null ? null : atFailure.world());
        }
        runner = null;
        current = null;
        urgent = true;
    }

    private static Scored find(List<Scored> list, String id) {
        for (var s : list) if (s.desire().intentId().equals(id)) return s;
        return null;
    }

    /** {@code [a:72, b:40, c:12]}: the top three scores. */
    private static String describe(List<Scored> list) {
        var out = new StringBuilder("[");
        for (int i = 0; i < list.size() && i < 3; i++) {
            if (i > 0) out.append(", ");
            out.append(list.get(i).desire().intentId()).append(':').append(Math.round(list.get(i).score()));
        }
        return out.append(']').toString();
    }

    /** Every desire with its score and the facts it came from, for the readout. */
    private String top(List<Desire> all) {
        var out = new StringBuilder("[");
        for (var d : all) {
            if (out.length() > 1) out.append(", ");
            out.append(d.intentId()).append(':').append(Math.round(scoreOf(d)));
            var why = d.why().get();
            if (!why.isEmpty()) out.append('(').append(why).append(')');
        }
        return out.append(']').toString();
    }

    private static List<Drive> drives(YukkuriEntity body) {
        var out = new ArrayList<Drive>();
        synchronized (LIVE) {
            var refs = LIVE.get(body);
            if (refs == null) return out;
            refs.removeIf(ref -> ref.get() == null);
            for (var ref : refs) { var d = ref.get(); if (d != null) out.add(d); }
        }
        return out;
    }

    /** The {@code <domain>.desire} readout: each drive of this body with its current intent, every desire and the failed ones. */
    public static String status(YukkuriEntity body) {
        var drives = drives(body);
        if (drives.isEmpty()) return "none";
        var out = new StringBuilder();
        for (var d : drives) {
            out.append(d.domain).append(" current=").append(d.current == null ? "none" : d.current.intentId()).append(" desires=")
                    .append(d.top(d.desires.get())).append(" failed=").append(d.failed.keySet()).append(' ');
        }
        return out.toString().trim();
    }

    private long now() { return body.level().getGameTime(); }

    /** The motor owner id this drive's runners act under. */
    private String ownerId() { return "drive:" + domain; }
}
