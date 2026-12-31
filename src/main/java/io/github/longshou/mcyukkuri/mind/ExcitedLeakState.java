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
    /** Keeps a squeeze's draw apart from the draw of the lift that began the same hold. */
    private static final long SQUEEZE_DRAW = 0x5D0F1E2C3B4A5968L;
    private final YukkuriEntity entity;
    private final ExcitedLeak.EventDeduper deduper = new ExcitedLeak.EventDeduper();
    private ExcitedLeak.Beat beat;
    private boolean puddleEmitted;
    /** The running leak was squeezed out of it. Not saved: a reload finds the hand gone. */
    private boolean forced;
    /** It leaked in a hand and answers that only once it is out of it. */
    private boolean unanswered;

    ExcitedLeakState(YukkuriEntity entity) { this.entity = entity; }

    boolean cooling(long now) { return beat != null && beat.cooling(now); }

    void deliberate(float amount, float width, long now) {
        beat = new ExcitedLeak.Beat(now, now, now, now + 50, width, amount, false, true);
        forced = unanswered = false;
        puddleEmitted = true;
        deduper.clearPending();
        wet(now);
    }

    /** Full bladder wets a closed leaf or cloth wrap: shares the leak cooldown and self-reaction without a ground puddle or bare flow. */
    void wetWrap(float amount, long now) {
        float growth = entity.family().leakAgeFraction();
        int selfControl = entity.life().personality().selfControl();
        float width = ExcitedLeak.width(growth, selfControl, entity.getBbWidth(), amount);
        beat = new ExcitedLeak.Beat(now, now, now, now + 50, width, amount, false, false);
        forced = unanswered = false;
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

        begin(outcome.beat(), false);
        GameplayLog.event(entity, "leak",
                "stage={} growth={} self_control={} boldness={} energy={} asleep={} weak={} held={} stimulus={} result=flow roll={} chance={} flow_at={} puddle_at={} width={} pressure={} -> {} released={}",
                stageId, growth, pers.selfControl(), pers.boldness(), life.energy(), inputs.asleep(), illOrWeak, heldOrSqueezed,
                stimulus, outcome.roll(), outcome.chance(), beat.flowAt(), beat.puddleAt(), beat.width(), pressure, life.urine(), beat.amount());
    }

    /**
     * A hand squeezing the body asks whether it can still hold: {@code force} 0..1, {@code ticks} of squeezing so far, {@code fear}
     * of that hand. One draw lasts the whole hold ({@code heldSince}), so the chance only has to rise to it: harder, longer and more
     * frightened make it likelier, and easing off and pressing again draws nothing new. When it gives way it simply runs.
     */
    void squeezed(float force, int ticks, float fear, long heldSince) {
        long now = entity.level().getGameTime();
        if (!entity.isAlive() || entity.level().isClientSide || beat != null && beat.cooling(now)) return;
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
            return;
        }
        begin(raw, true);
        GameplayLog.event(entity, "leak",
                "stage={} growth={} self_control={} boldness={} fear={} force={} squeezed={} stimulus=squeeze result=flow roll={} chance={} flow_at={} puddle_at={} width={} pressure={} -> {} released={}",
                entity.family().stage().name().toLowerCase(Locale.ROOT), inputs.growth(), pers.selfControl(), pers.boldness(), fear, force, ticks,
                outcome.roll(), outcome.chance(), beat.flowAt(), beat.puddleAt(), beat.width(), pressure, life.urine(), beat.amount());
    }

    /** Whether the body is giving way right now. */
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

    /** The leak starts: what will come out leaves the bladder now. */
    private void begin(ExcitedLeak.Beat raw, boolean forced) {
        beat = raw;
        this.forced = forced;
        entity.life().dischargeUrine(beat.amount());
        puddleEmitted = unanswered = false;
    }

    /** The wet trace of a real discharge over at {@code at}: the last of the stream on its skin and the sole decal, which fade from then. */
    void wet(long at) { entity.syncLeakTrace(at, at); }

    void tick(long now) {
        if (beat != null && !beat.cooling(now)) beat = null;
        if (deduper.hasPending()) evaluate(deduper.consumePending(), now);
        if (beat == null) return;
        if (unanswered && !inHand() && !entity.hasReaction() && !entity.fleeing()) {
            unanswered = false;
            reactSelf();
        }
        boolean wrapped = entity.life().wrappedUp();
        // All that is seen of it lies on the skin (LeakLayer), over whatever face, clip or struggle the body is in.
        if (!wrapped && entity.leakTraceAt() != beat.puddleAt()) entity.syncLeakTrace(beat.flowAt(), beat.puddleAt());
        if (now >= beat.puddleAt()) {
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
                    if (!entity.isPassenger()) UrinePuddles.emit(entity, beat.width(), end, forward, true, false);
                }
                if (inHand()) unanswered = true;
                else if (!beat.deliberate()) reactSelf();
            }
        }
    }

    private boolean inHand() {
        var pose = entity.operations().pose();
        return pose == OperationLife.Pose.LIFT || pose == OperationLife.Pose.GRIP;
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
                // One that does not care about the wet has only the crushing hand to get over; it does not shrug that off.
                if (!forced) Performances.play(entity, "anger.pee_leak_shrug", Facts.of("pee_leak_shrug"));
            }
            case TAUNT -> {}
        }
    }

    boolean occupies(long now) { return beat != null && beat.occupies(now); }

    String tauntFace(long now) { return beat == null ? "" : beat.tauntFace(now); }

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
        tag.putBoolean("PuddleEmitted", puddleEmitted);
        mind.put("StartleLeak", tag);
    }

    void load(CompoundTag mind) {
        var tag = mind.getCompound("StartleLeak");
        beat = tag.isEmpty() ? null : new ExcitedLeak.Beat(tag.getLong("Start"), tag.getLong("FlowAt"),
                tag.getLong("PuddleAt"), tag.getLong("End"), tag.getFloat("Width"), tag.getFloat("Amount"),
                tag.getBoolean("Joy"), tag.getBoolean("Deliberate"));
        puddleEmitted = tag.getBoolean("PuddleEmitted");
    }
}
