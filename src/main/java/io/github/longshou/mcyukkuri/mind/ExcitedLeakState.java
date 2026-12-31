package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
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
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

/** World state of a physiological or deliberate leak, including pressure discharge and the one puddle emission. */
final class ExcitedLeakState {
    private final YukkuriEntity entity;
    private final ExcitedLeak.EventDeduper deduper = new ExcitedLeak.EventDeduper();
    private ExcitedLeak.Beat beat;
    private boolean puddleEmitted;

    ExcitedLeakState(YukkuriEntity entity) { this.entity = entity; }

    boolean cooling(long now) { return beat != null && beat.cooling(now); }

    void deliberate(float amount, float width, long now) {
        beat = new ExcitedLeak.Beat(now, now, now, now + 50, width, amount, false, true);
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

        float growth = entity.family().leakAgeFraction();
        boolean illOrWeak = entity.body().weak() || entity.body().sick() || entity.body().mold() > 0 || entity.body().dying();
        var op = entity.operations().pose();
        boolean heldOrSqueezed = op == OperationLife.Pose.GRIP || op == OperationLife.Pose.PIN
                || op == OperationLife.Pose.FIXED || op == OperationLife.Pose.HOOK || op == OperationLife.Pose.VIBRATE
                || Pin.predatorHeld(entity) != null || ParentCarry.predatorHeld(entity) != null;
        var inputs = new ExcitedLeak.Inputs(
                pressure, life.ticksSinceUrineRelief(), growth,
                pending.intensity(), pending.suddenness(),
                pers.selfControl(), pers.boldness(), life.energy(),
                life.isSleeping(), illOrWeak, heldOrSqueezed, pending.joy());

        var id = entity.getUUID();
        var runSeed = ModRandom.runSeed();
        long seed = id.getMostSignificantBits() ^ id.getLeastSignificantBits() ^ Long.rotateLeft(now, 32)
                ^ (runSeed == null ? 0 : runSeed);
        var outcome = ExcitedLeak.roll(inputs, seed, now, entity.getBbWidth());
        if (outcome.beat() == null) {
            if ("drop".equals(stimulus) || outcome.chance() >= 0.05f)
                GameplayLog.limited(entity, "leak", "dry_" + stimulus, "drop".equals(stimulus) ? 0 : 200,
                        "stage={} growth={} self_control={} boldness={} energy={} asleep={} weak={} held={} stimulus={} result=dry roll={} chance={} pressure={}",
                        stageId, growth, pers.selfControl(), pers.boldness(), life.energy(), inputs.asleep(), illOrWeak, heldOrSqueezed,
                        stimulus, outcome.roll(), outcome.chance(), pressure);
            return;
        }

        var rawBeat = outcome.beat();
        var style = selfStyle(rawBeat.joy(), false);
        beat = new ExcitedLeak.Beat(rawBeat.start(), rawBeat.flowAt(), rawBeat.puddleAt(), rawBeat.endAt(),
                rawBeat.width(), rawBeat.amount(), rawBeat.joy(), false, afterFace(style));
        life.dischargeUrine(beat.amount());
        puddleEmitted = false;
        GameplayLog.event(entity, "leak",
                "stage={} growth={} self_control={} boldness={} energy={} asleep={} weak={} held={} stimulus={} result=flow roll={} chance={} flow_at={} puddle_at={} width={} pressure={} -> {} released={}",
                stageId, growth, pers.selfControl(), pers.boldness(), life.energy(), inputs.asleep(), illOrWeak, heldOrSqueezed,
                stimulus, outcome.roll(), outcome.chance(), beat.flowAt(), beat.puddleAt(), beat.width(), pressure, life.urine(), beat.amount());
    }

    /** The one wet trace of a real discharge: the skin-drawn urine flow and the sole decal start fading from {@code at}. */
    void wet(long at) { entity.syncLeakTrace(at); }

    void tick(long now) {
        if (beat != null && !beat.cooling(now)) beat = null;
        if (deduper.hasPending()) evaluate(deduper.consumePending(), now);
        if (beat == null) return;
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
            case UNBOTHERED -> Performances.play(entity, "anger.pee_leak_shrug", Facts.of("pee_leak_shrug"));
            case TAUNT -> {}
        }
    }

    String face(long now) { return beat == null ? "" : beat.face(now); }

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
