package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.interaction.OperationLife;
import io.github.longshou.mcyukkuri.life.ToiletContact;
import io.github.longshou.mcyukkuri.life.UrinePuddles;
import io.github.longshou.mcyukkuri.motor.action.Pin;
import io.github.longshou.mcyukkuri.random.ModRandom;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

/** World state of a physiological or deliberate leak, including pressure discharge and the one puddle emission. */
final class ExcitedLeakState {
    private static final int DRIP_TICKS = 3;
    /** Keeps a squeeze's draw apart from the draw of the lift that began the same hold. */
    private static final long SQUEEZE_DRAW = 0x5D0F1E2C3B4A5968L;
    private final YukkuriEntity entity;
    private final ExcitedLeak.EventDeduper deduper = new ExcitedLeak.EventDeduper();
    private ExcitedLeak.Beat beat;
    private boolean puddleEmitted;
    /** Whose squeezing forced the running leak (null: none did). Not saved: a reload finds the hand gone. */
    private UUID forcedBy;

    ExcitedLeakState(YukkuriEntity entity) { this.entity = entity; }

    boolean cooling(long now) { return beat != null && beat.cooling(now); }

    void deliberate(float amount, float width, long now) {
        beat = new ExcitedLeak.Beat(now, now, now, now + 50, width, amount, false, true);
        forcedBy = null;
        puddleEmitted = true;
        deduper.clearPending();
        wet(now);
    }

    /** Full bladder wets a closed leaf or cloth wrap: shares the leak cooldown and self-reaction without a ground puddle or bare flow. */
    void wetWrap(float amount, long now) {
        float growth = entity.family().leakAgeFraction();
        int selfControl = entity.life().personality().selfControl();
        float width = ExcitedLeak.width(growth, selfControl, entity.getBbWidth(), amount);
        var style = selfStyle(false, false);
        beat = new ExcitedLeak.Beat(now, now, now, now + 50, width, amount, false, false, afterFace(style));
        forcedBy = null;
        puddleEmitted = true;
        deduper.clearPending();
        reactSelf();
    }

    void spike(float intensity, float suddenness, boolean joy, String label, String eventKey, long holdTicks, long now) {
        if (!entity.isAlive() || entity.level().isClientSide) return;
        String stimulus = label == null || label.isBlank() ? "stimulus" : label.toLowerCase(Locale.ROOT);
        if (beat != null && beat.cooling(now)) {
            if ("drop".equals(stimulus) || intensity >= 0.65f)
                GameplayLog.limited(entity, "leak", "cool_" + stimulus, "drop".equals(stimulus) ? 0 : 200,
                        "stage={} stimulus={} result=cooldown pressure={} eligible_at={}",
                        entity.family().stage().name().toLowerCase(Locale.ROOT), stimulus,
                        entity.life().urine(), beat.start() + ExcitedLeak.COOLDOWN_TICKS);
            return;
        }
        deduper.offer(eventKey, intensity, suddenness, joy, stimulus, holdTicks, now);
    }

    private void evaluate(ExcitedLeak.EventDeduper.Pending pending, long now) {
        if (!entity.isAlive() || entity.level().isClientSide) return;
        String stimulus = pending.label();
        var life = entity.life();
        var pers = life.personality();
        var stage = entity.family().stage();
        String stageId = stage.name().toLowerCase(Locale.ROOT);
        float pressure = life.urine();
        if (beat != null && beat.cooling(now)) {
            if ("drop".equals(stimulus) || pending.intensity() >= 0.65f)
                GameplayLog.limited(entity, "leak", "cool_" + stimulus, "drop".equals(stimulus) ? 0 : 200,
                        "stage={} stimulus={} result=cooldown pressure={} eligible_at={}",
                        stageId, stimulus, pressure, beat.start() + ExcitedLeak.COOLDOWN_TICKS);
            return;
        }
        deduper.recordHandled(pending, now);
        // A squeezing hand asks its own question as it presses (#squeezed): what it hurts or frightens meanwhile is part of that one.
        if (entity.operations().squeezing() && !entity.body().dying()) return;

        float growth = entity.family().leakAgeFraction();
        var op = entity.operations().pose();
        boolean heldOrSqueezed = op == OperationLife.Pose.GRIP || op == OperationLife.Pose.PIN
                || op == OperationLife.Pose.FIXED || op == OperationLife.Pose.HOOK || op == OperationLife.Pose.VIBRATE
                || Pin.predatorHeld(entity) != null || ParentCarry.predatorHeld(entity) != null;
        var inputs = inputs(pending.intensity(), pending.suddenness(), heldOrSqueezed, pending.joy());
        boolean illOrWeak = inputs.illOrWeak();

        long seed = seed(now);
        var outcome = ExcitedLeak.roll(inputs, seed, now, entity.getBbWidth());
        if (outcome.beat() == null) {
            if ("drop".equals(stimulus) || outcome.chance() >= 0.05f)
                GameplayLog.limited(entity, "leak", "dry_" + stimulus, "drop".equals(stimulus) ? 0 : 200,
                        "stage={} growth={} self_control={} boldness={} energy={} asleep={} weak={} held={} stimulus={} result=dry roll={} chance={} pressure={}",
                        stageId, growth, pers.selfControl(), pers.boldness(), life.energy(), inputs.asleep(), illOrWeak, heldOrSqueezed,
                        stimulus, outcome.roll(), outcome.chance(), pressure);
            return;
        }

        forcedBy = null;
        begin(outcome.beat(), outcome.beat().flowAt());
        GameplayLog.event(entity, "leak",
                "stage={} growth={} self_control={} boldness={} energy={} asleep={} weak={} held={} stimulus={} result=flow roll={} chance={} flow_at={} puddle_at={} width={} pressure={} -> {} released={}",
                stageId, growth, pers.selfControl(), pers.boldness(), life.energy(), inputs.asleep(), illOrWeak, heldOrSqueezed,
                stimulus, outcome.roll(), outcome.chance(), beat.flowAt(), beat.puddleAt(), beat.width(), pressure, life.urine(), beat.amount());
    }

    /**
     * A hand squeezing the body asks whether it can still hold: {@code force} 0..1, {@code ticks} of squeezing so far, {@code fear}
     * of that hand. One draw lasts the whole hold ({@code heldSince}), so the chance only has to rise to it: harder, longer and more
     * frightened make it likelier, and easing off and pressing again draws nothing new. When it gives way it holds it in a moment first.
     */
    boolean squeezed(float force, int ticks, float fear, long heldSince, UUID by) {
        long now = entity.level().getGameTime();
        if (!entity.isAlive() || entity.level().isClientSide || beat != null && beat.cooling(now)) return false;
        var life = entity.life();
        var pers = life.personality();
        float pressure = life.urine(), intensity = ExcitedLeak.squeezeIntensity(force, ticks, fear);
        var inputs = inputs(intensity, 1f, true, false);
        var outcome = ExcitedLeak.roll(inputs, seed(heldSince) ^ SQUEEZE_DRAW, now, entity.getBbWidth());
        var raw = outcome.beat();
        if (raw == null) {
            if (outcome.chance() >= 0.05f)
                GameplayLog.limited(entity, "leak", "dry_squeeze", 40,
                        "stage={} growth={} self_control={} boldness={} fear={} force={} squeezed={} stimulus=squeeze result=dry roll={} chance={} pressure={}",
                        entity.family().stage().name().toLowerCase(Locale.ROOT), inputs.growth(), pers.selfControl(), pers.boldness(),
                        fear, force, ticks, outcome.roll(), outcome.chance(), pressure);
            return false;
        }
        forcedBy = by;
        int holdIn = ExcitedLeak.holdInTicks(pers.selfControl());
        begin(raw, now + holdIn);
        entity.cancelReaction();
        entity.showReaction(YukkuriAction.TREMBLE, ExcitedLeak.holdInFace(pers.selfControl()), "", holdIn, FaceRules.Tier.SHORT, null);
        GameplayLog.event(entity, "leak",
                "stage={} growth={} self_control={} boldness={} fear={} force={} squeezed={} stimulus=squeeze result=flow roll={} chance={} hold_in={} flow_at={} puddle_at={} width={} pressure={} -> {} released={}",
                entity.family().stage().name().toLowerCase(Locale.ROOT), inputs.growth(), pers.selfControl(), pers.boldness(), fear, force, ticks,
                outcome.roll(), outcome.chance(), holdIn, beat.flowAt(), beat.puddleAt(), beat.width(), pressure, life.urine(), beat.amount());
        return true;
    }

    /** Whether the body is still giving way: holding it in, or letting go. */
    boolean givingWay(long now) { return beat != null && now < beat.puddleAt(); }

    private ExcitedLeak.Inputs inputs(float intensity, float suddenness, boolean heldOrSqueezed, boolean joy) {
        var life = entity.life();
        var pers = life.personality();
        boolean illOrWeak = entity.body().weak() || entity.body().sick() || entity.body().mold() > 0 || entity.body().dying();
        return new ExcitedLeak.Inputs(life.urine(), life.ticksSinceUrineRelief(), entity.family().leakAgeFraction(),
                intensity, suddenness, pers.selfControl(), pers.boldness(), life.energy(),
                life.isSleeping(), illOrWeak, heldOrSqueezed, joy);
    }

    private long seed(long at) {
        var id = entity.getUUID();
        var runSeed = ModRandom.runSeed();
        return id.getMostSignificantBits() ^ id.getLeastSignificantBits() ^ Long.rotateLeft(at, 32) ^ (runSeed == null ? 0 : runSeed);
    }

    /** The leak starts: what will come out leaves the bladder now, and flows from {@code flowAt} for as long as the roll gave it. */
    private void begin(ExcitedLeak.Beat raw, long flowAt) {
        long later = flowAt - raw.flowAt();
        beat = new ExcitedLeak.Beat(raw.start(), flowAt, raw.puddleAt() + later, raw.endAt() + later,
                raw.width(), raw.amount(), raw.joy(), false, afterFace(selfStyle(raw.joy(), false)));
        entity.life().dischargeUrine(beat.amount());
        puddleEmitted = false;
    }

    /** The one wet trace of a real discharge: the skin-drawn urine flow and the sole decal start fading from {@code at}. */
    void wet(long at) { entity.syncLeakTrace(at); }

    void tick(long now) {
        if (beat != null && !beat.cooling(now)) beat = null;
        if (deduper.hasPending()) evaluate(deduper.consumePending(), now);
        if (beat == null) return;
        // In a hand the flow runs over it and falls to the ground below, drop after drop, while it lasts.
        // The stream on its skin runs from the first drop there too, whatever its mouth is doing under the hand.
        if (now >= beat.flowAt() && now < beat.puddleAt() && inHand() && !entity.life().wrappedUp()) {
            if (entity.leakTraceAt() != beat.flowAt()) wet(beat.flowAt());
            if (now % DRIP_TICKS == 0) ToiletContact.drip(entity);
        }
        if (now >= beat.puddleAt()) {
            boolean wrapped = entity.life().wrappedUp();
            if (!wrapped && entity.leakTraceAt() != beat.puddleAt()) wet(beat.puddleAt());
            if (!puddleEmitted) {
                puddleEmitted = true;
                Vec3 forward = Vec3.directionFromRotation(0, entity.bodyYaw());
                Vec3 outlet = ToiletContact.urineOutlet(entity);
                Vec3 end = outlet.add(forward.scale(ExcitedLeak.puddleReach(beat.width())));
                if (wrapped) {
                    entity.life().relievedUrine();
                    entity.life().changeHygiene(-10);
                    GameplayLog.event(entity, "leak", "puddle caught_by={} amount={}",
                            entity.pet().care().swaddled() ? "cloth" : "leaf", beat.amount());
                } else {
                    ToiletContact.stream(entity, outlet, end.add(0, -beat.width() * .25, 0), beat.amount());
                    if (!entity.isPassenger()) UrinePuddles.emit(entity, beat.width(), end, forward, true, false);
                }
                if (!beat.deliberate()) reactSelf();
            }
        }
    }

    private boolean inHand() {
        var pose = entity.operations().pose();
        return pose == OperationLife.Pose.LIFT || pose == OperationLife.Pose.GRIP;
    }

    private LeakReaction.SelfStyle selfStyle(boolean joy, boolean deliberate) {
        var p = entity.life().personality();
        float growth = entity.family().leakAgeFraction();
        return LeakReaction.self(growth, p.selfControl(), p.attachment(), p.boldness(), p.friendliness(), joy, deliberate);
    }

    private static String afterFace(LeakReaction.SelfStyle style) {
        return switch (style) {
            case HAPPY_GIGGLE -> "satisfied";
            case CRY -> "cry";
            case ASHAMED -> "ashamed";
            case UNBOTHERED -> "hmph";
            case TAUNT -> "smug";
        };
    }

    private void reactSelf() {
        var life = entity.life();
        var p = life.personality();
        float growth = entity.family().leakAgeFraction();
        var style = LeakReaction.self(growth, p.selfControl(), p.attachment(), p.boldness(), p.friendliness(),
                beat.joy(), beat.deliberate());
        GameplayLog.event(entity, "leak", "self_reaction style={} joy={} growth={} self_control={} attachment={} boldness={}",
                style, beat.joy(), growth, p.selfControl(), p.attachment(), p.boldness());
        // Accidental physiological leaks (fright, joy, handling) never break pet toilet rules or trigger aftermath punishment.
        if (entity.body().dying() || life.isSleeping()) return;
        switch (style) {
            case HAPPY_GIGGLE -> Performances.play(entity, "joy.pee_leak_joy", Facts.of("pee_leak_joy"));
            case CRY -> Performances.play(entity, "sad.pee_leak_cry", Facts.of("pee_leak_cry"));
            case ASHAMED -> Performances.play(entity, "shy.pee_leak_ashamed", Facts.of("pee_leak_ashamed"));
            case UNBOTHERED -> {
                // One that does not care about the wet itself, but had it pressed out of it, turns on whoever did that.
                var hand = forcedBy == null || !inHand() ? null : entity.operations().loadedOperator();
                if (hand != null) Performances.play(entity, "anger.release_puff", Facts.of("gripped_stranger_hold").to(hand));
                else Performances.play(entity, "anger.pee_leak_shrug", Facts.of("pee_leak_shrug"));
            }
            case TAUNT -> {}
        }
    }

    String face(long now) {
        if (beat == null) return "";
        if (forcedBy != null && now < beat.flowAt()) return ExcitedLeak.holdInFace(entity.life().personality().selfControl());
        return beat.face(now);
    }

    void save(CompoundTag mind) {
        if (beat == null) return;
        var tag = new CompoundTag();
        tag.putLong("Start", beat.start());
        tag.putLong("FlowAt", beat.flowAt());
        tag.putLong("PuddleAt", beat.puddleAt());
        tag.putLong("End", beat.endAt());
        tag.putFloat("Width", beat.width());
        tag.putFloat("Amount", beat.amount());
        tag.putBoolean("Joy", beat.joy());
        tag.putBoolean("Deliberate", beat.deliberate());
        tag.putString("AfterFace", beat.afterFace());
        tag.putBoolean("PuddleEmitted", puddleEmitted);
        mind.put("StartleLeak", tag);
    }

    void load(CompoundTag mind) {
        var tag = mind.getCompound("StartleLeak");
        beat = tag.isEmpty() ? null : new ExcitedLeak.Beat(tag.getLong("Start"), tag.getLong("FlowAt"),
                tag.getLong("PuddleAt"), tag.getLong("End"), tag.getFloat("Width"), tag.getFloat("Amount"),
                tag.getBoolean("Joy"), tag.getBoolean("Deliberate"),
                tag.contains("AfterFace") ? tag.getString("AfterFace") : null);
        puddleEmitted = tag.getBoolean("PuddleEmitted");
    }
}
