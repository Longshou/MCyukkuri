package io.github.longshou.mcyukkuri.intent;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.perception.DangerMath;
import io.github.longshou.mcyukkuri.social.PersonMath;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.Locale;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

/**
 * The body's one chooser (a READY component). Each participating Goal is a {@link Executor}: it offers wants read purely from this body,
 * owns its own execution (whether an {@link IntentRunner} or a native controller) and runs only while chosen. Selection is separated from
 * execution via {@link Chooser}: admission commits nothing, a held choice is weighed before its executor steps (never mid-stretch), and
 * an EXHAUSTED/LOST outcome refuses that keyed choice on the facts read at failure until they change.
 */
public final class Drive implements ExecutorGate.Port<Drive.Executor> {
    /** One executor Goal competing in the body's chooser. */
    public interface Executor {
        /** The Goal registered in vanilla's GoalSelector. */
        Goal goal();

        /** Pure: current offers this executor could run now (empty while ineligible). Never writes state. */
        List<Desire> offers();

        /** Pure: how hard the currently committed work holds against ordinary contenders. */
        default Commitment commitment() { return Commitment.NONE; }

        /** Pure: progress through the currently committed natural stretch on {@code 0..1}. */
        default double progress() { return 0; }

        /** Pure: whether the currently committed work is still eligible to continue (false ends it before hysteresis). */
        default boolean stillValid() { return true; }

        /** Pure: whether the executor is in an indivisible physical stretch that must finish before yielding. */
        default boolean busy() { return false; }

        /** Pure: the active {@link Intent} when this executor runs an {@link IntentRunner}, else null. */
        default Intent runningIntent() { return null; }
    }

    private final YukkuriEntity body;
    private final Chooser<Executor> chooser;

    public Drive(YukkuriEntity body) {
        this.body = body;
        this.chooser = new Chooser<>(Executor::offers, this::weight, Executor::commitment, Executor::stillValid,
                Executor::busy, this::logTopChange, this::holdOf);
    }

    private DriveMath.Hold holdOf(Chooser.Offer<Executor> offer, long heldTicks) {
        var p = body.life().personality();
        String domain = offer.key().domain();
        boolean kinOrCare = "family".equals(domain) || "care".equals(domain) || "kin".equals(domain)
                || "social".equals(domain) || "daily".equals(domain);
        return new DriveMath.Hold(p.selfControl(), p.attachment(), offer.executor().progress(), heldTicks, kinOrCare);
    }

    /** The want's own weight, less what danger or a person on this body's mind takes off an ordinary act ({@code drive/unguarded.json}). */
    private double weight(Desire desire) {
        double base = DriveWeights.of(desire.domain(), desire.intentId());
        if (desire.tier() != Tier.ORDINARY) return base;
        double openness = DriveWeights.of("unguarded", desire.domain() + "." + desire.intentId(), DriveWeights.of("unguarded", desire.domain(), 0));
        if (openness == 0) return base;
        double alert = body.danger().alert();
        // Hunger rises against fear so a settlement does not starve from one slap.
        if ("forage".equals(desire.domain())
                || "habitat".equals(desire.domain()) && ("food".equals(desire.intentId()) || "granary_take".equals(desire.intentId()))) {
            alert *= DangerMath.hungerRelief(body.life().nutrition(), HungerDrive.URGENT, body.life().personality().boldness());
        }
        return base * PersonMath.ease(openness, alert);
    }

    /** Binds executors once every READY component exists (add-on and land Goals alike). */
    public void bind(List<? extends Executor> add) { chooser.bind(add); }

    // ---- admission, continuation and execution handoff

    /** Whether the best admissible offer belongs to {@code executor} and nothing else is held (commits nothing). */
    public boolean selected(Executor executor) { return chooser.selected(executor, now(), body.getId()); }

    /** Whether {@code executor} keeps its vanilla Goal slot on this full pass (returns false to free flags for another executor). */
    public boolean continues(Executor executor) { return chooser.continues(executor, now(), body.getId(), motorBusy()); }

    /** Pre-step release check inside {@code executor}'s tick: non-null when held work must stop before stepping. */
    public String shouldRelease(Executor executor) { return chooser.shouldRelease(executor, now(), body.getId(), motorBusy()); }

    /** Release reason already decided for {@code executor}, or null. */
    public String releaseReason(Executor executor) { return chooser.releaseReason(executor); }

    /** Revalidates and returns the winning offer for {@code executor} to commit on its surviving tick, or null. */
    public Chooser.Offer<Executor> nextToStart(Executor executor) { return chooser.nextToStart(executor, now(), body.getId()); }

    /** Records that {@code executor} committed {@code offer} on its surviving tick. */
    public void commit(Executor executor, Chooser.Offer<Executor> offer) { chooser.commit(executor, offer); }

    /** Records that {@code executor} released its committed work cleanly (DONE, INTERRUPTED, or Goal stop). */
    public void released(Executor executor) { chooser.released(executor); }

    /** Records that {@code executor}'s committed work ended EXHAUSTED or LOST: refuses it on failure-tick facts and re-ranks once. */
    public void failed(Executor executor) { chooser.failed(executor, now()); }

    /** Records that the winning {@code offer} could not begin: refused on the facts it was read on, until they change. */
    public void refuse(Chooser.Offer<Executor> offer) { chooser.refuse(offer); }

    @Override public void noteDeclined(Chooser.Offer<Executor> offer, boolean refused) {
        GameplayLog.limited(body, offer.key().domain(), "drive_declined:" + offer.key(), 100,
                "drive declined key={} refused={}", offer.key(), refused);
    }

    @Override public void noteEnd(Executor executor, String reason) {
        var h = chooser.held();
        if (h == null || h.executor() != executor) return;
        long held = chooser.heldTicks(now());
        GameplayLog.event(body, h.key().domain(), "drive ended key={} reason={} held={}", h.key(), reason, held);
    }

    /** Records why a winning offer deferred starting (diagnostic only, e.g. {@code held_by_other}). */
    public void noteBlocked(String why) { chooser.noteBlocked(why); }

    /** Evaluate on the next decision read whatever the stagger (water entry, hurt, fright, external pose change). */
    public void urgent() { chooser.urgent(); }

    /** Clears held state on death or removal without recording a refusal. */
    public void clear() { chooser.clear(); }

    // ---- pure reads

    /** The currently committed offer, or null between choices. */
    public Chooser.Offer<Executor> held() { return chooser.held(); }

    /** The Goal currently owning committed drive work, or null. */
    public Goal activeGoal() { var h = chooser.held(); return h == null ? null : h.executor().goal(); }

    /** The key of the currently committed choice, or null. */
    public DriveMath.Key activeKey() { var h = chooser.held(); return h == null ? null : h.key(); }

    /** Pure read: whether this choice is under way, or the last evaluation found it open to compete. */
    public boolean offering(String domain, String intentId) {
        var key = new DriveMath.Key(domain, intentId, null);
        return key.equals(activeKey()) || chooser.ranked().stream().anyMatch(offer -> offer.key().equals(key));
    }

    /** The running {@link Intent} if committed work belongs to {@code domain}, else null. */
    public Intent running(String domain) {
        var h = chooser.held();
        return h != null && h.desire().domain().equals(domain) ? h.executor().runningIntent() : null;
    }

    /** Pure read: whether this exact choice is currently refused on {@code world}. */
    public boolean refused(DriveMath.Key key, Object world) { return chooser.refusals().refused(key, world); }

    /** Pure read: whether this exact choice is in the refusal table. */
    public boolean failed(String domain, String intentId, Object target) {
        return chooser.refusals().refused(new DriveMath.Key(domain, intentId, target));
    }

    /** Pure read: whether any target of {@code intentId} in {@code domain} is refused on facts that still hold. */
    public boolean failed(String domain, String intentId) { return chooser.refusals().refused(domain, intentId); }

    /** Pure read: whether some target of {@code intentId} is refused on facts that still hold. */
    public boolean failed(String intentId) { return chooser.refusals().refused(intentId); }

    /** Pure read-only snapshot of the last evaluation and current choice (null before the first evaluation; never re-probes). */
    public Chooser.Snapshot<Executor> snapshot() { return chooser.snapshot(now()); }

    /** Formats the {@code [intent] start} reason suffix from the last evaluation's ranking. */
    public String startDetail(Chooser.Offer<Executor> offer) {
        return String.format(Locale.ROOT, "source=drive:%s key=%s tier=%s top=%s why=%s fp=%s",
                offer.desire().domain(), offer.key(), offer.tier(), describe(chooser.ranked()), offer.desire().why(),
                DriveWeights.fingerprint());
    }

    // ---- cross-body queries (resolved through the body's DRIVE component, no static registry)

    public static boolean failed(YukkuriEntity body, String intentId) { return body.drive().failed(intentId); }

    /** Another body read a refusal of {@code body}'s from an older pose and asks it to re-evaluate on its next decision. */
    public static void urgent(YukkuriEntity body) { body.drive().urgent(); }

    /** The intent {@code body} runs for {@code domain} now (between two of its actions too), or null; another body reads it. */
    public static Intent running(YukkuriEntity body, String domain) { return body.drive().running(domain); }

    /** The {@code aquatic.desire} readout: last evaluation age, current choice, all offers with captured reasons, and refused choices. */
    public static String status(YukkuriEntity body) { return status(body, true); }

    /** The change watcher compares decisions without counting elapsed time as a change. */
    public static String status(YukkuriEntity body, boolean includeAge) {
        var snap = body.drive().snapshot();
        if (snap == null) return "none";
        var out = new StringBuilder();
        if (includeAge) out.append("age=").append(snap.age()).append(' ');
        out.append("current=").append(snap.current() == null ? "none" : snap.current().key())
                .append(" offers=[");
        var offers = snap.offers();
        for (int i = 0; i < offers.size(); i++) {
            if (i > 0) out.append(", ");
            out.append(Chooser.formatOffer(offers.get(i)));
        }
        out.append("] failed=").append(snap.failed());
        if (snap.blocked() != null) out.append(" blocked=").append(snap.blocked());
        return out.toString();
    }

    // ---- helpers

    public boolean motorBusy() {
        var action = body.motor().current();
        return action != null && !action.interruptible();
    }

    private void logTopChange(Chooser.TopChange<Executor> change) {
        var domain = change.to() != null ? change.to().domain() : change.from() != null ? change.from().domain() : "intent";
        GameplayLog.limited(body, domain, "drive_top:" + change.from() + "->" + change.to(), 100,
                "drive evaluated gameTime={} from={} to={} top={} current={} failed={} fp={}", () -> new Object[]{
                        change.gameTime(), change.from(), change.to(), describe(change.ranked()),
                        change.heldKey() == null ? "none" : change.heldKey(), change.failed(), DriveWeights.fingerprint()});
    }

    /** {@code [a:72, b@id:95!urgent, ...]}: the top three admissible offers. */
    private static String describe(List<Chooser.Offer<Executor>> list) { return Chooser.formatTop(list); }

    public long now() { return body.level().getGameTime(); }
}
