package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Moments;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.WakeMath;
import io.github.longshou.mcyukkuri.social.WakeMath.Answer;
import io.github.longshou.mcyukkuri.social.WakeMath.Style;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Locale;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * One body waking a sleeping peer that holds its way (the narrow lane's {@link Encounter}; any later holder-up uses the same):
 * {@link #choose} says from the waker's own values whether to wake it and how, the session plays the waker's beats (a gentle call and a
 * touch, or a shout and a ram on the spot, never a push and never a wound) and wakes the sleeper at the contact, and the sleeper
 * answers by its own values ({@link WakeMath#answer}): a transition beat of its own, then it gives way or keeps its place. The sleeper's
 * energy is never touched ({@code YukkuriLife#wakeByPeer}).
 */
final class PeerWake {
    private final YukkuriEntity waker, sleeper;
    private final Style style;
    private final Vec3 toward;
    private final boolean nestExit;
    private final long start;
    private final int[] lengths;
    private final int contact;
    private int begun;
    private boolean woke, contacted, keeps, answered;

    /** The waker's decision about {@code sleeper}; logged once, whatever it is. */
    static Style choose(YukkuriEntity waker, YukkuriEntity sleeper) {
        var life = waker.life();
        double size = Mth.clamp(waker.getBbWidth() / sleeper.getBbWidth() - 1, -1, 1);
        var reading = new WakeMath.Waker(life.personality().temperament(), WakeMath.urgency(waker.isPanicking(), life.nutrition() < 30), size,
                life.personality().fear(sleeper.getUUID()), !Performances.relation(waker, sleeper).isEmpty(),
                !waker.family().adult() && sleeper.family().adult());
        Style style = WakeMath.choose(reading);
        GameplayLog.event(waker, "social", "wake choice style={} drive={} roughness={} sleeper=#{} sleeper_uuid={} sleeper_energy={}",
                style, number(WakeMath.drive(reading)), number(WakeMath.roughness(reading)),
                sleeper.getId(), sleeper.getUUID(), sleeper.life().energy());
        return style;
    }

    /** {@code toward}: where the waker is going (the sleeper, once awake, gives way off that line). */
    PeerWake(YukkuriEntity waker, YukkuriEntity sleeper, Style style, Vec3 toward) {
        this(waker, sleeper, style, toward, false);
    }

    PeerWake(YukkuriEntity waker, YukkuriEntity sleeper, Style style, Vec3 toward, boolean nestExit) {
        this.waker = waker; this.sleeper = sleeper; this.style = style; this.toward = toward; this.nestExit = nestExit;
        this.start = waker.level().getGameTime();
        if (style == Style.GENTLE) {
            lengths = new int[]{length("joy.wake_call", "wake_call"), length("joy.wake_touch", "")};
            // the call is said and bowed, then the touch lands half way through its clip
            contact = lengths[0] + lengths[1] / 2;
        } else {
            lengths = new int[]{length("anger.wake_ram", "wake_shout")};
            // the shout and the ram land together half way through the clip
            contact = lengths[0] / 2;
        }
        GameplayLog.event(waker, "social", "wake begin style={} sleeper=#{} sleeper_uuid={} contact_in={} total={}",
                style, sleeper.getId(), sleeper.getUUID(), contact, total());
    }

    private static String number(double value) { return String.format(Locale.ROOT, "%.2f", value); }

    private static int length(String semantic, String line) { return Moments.ticks(Moments.performanceRow(semantic, Facts.of(line))); }

    /** Ticks from the first beat to the end of the last (the encounter's own bound grows by this). */
    int total() {
        int sum = 0;
        for (int length : lengths) sum += length;
        return sum;
    }

    /** The sleeper answered by keeping its place (it was woken and does not give way). */
    boolean keepsPlace() { return keeps; }

    /** One tick of the session: true while it goes on, false when its beats are over (the sleeper is awake, or could not be woken). */
    boolean tick(long now) {
        int at = (int) (now - start);
        // It woke by itself before the contact: nothing is left to do for the waker.
        if (!contacted && !sleeper.life().isSleeping()) return false;
        waker.getLookControl().setLookAt(sleeper, 30, 30);
        SurfaceApproach.haltInput(waker);
        Motor.face(waker, SurfaceApproach.yaw(waker.position(), sleeper.position()));
        int edge = 0;
        for (int i = 0; i < lengths.length; i++) {
            if (begun == i && at >= edge) { begun++; beat(i); }
            edge += lengths[i];
        }
        if (!contacted && at >= contact) {
            contacted = true;
            woke = touch();
        }
        if (at < total()) return true;
        if (!woke) {
            Performances.play(waker, "sad.wake_failed", Facts.of("wake_failed").to(sleeper));
            GameplayLog.event(waker, "social", "wake failed style={} sleeper=#{} sleeper_uuid={}", style, sleeper.getId(), sleeper.getUUID());
            return false;
        }
        // The waker stands by until the woken body has played its own beat and answered (the encounter's own bound ends it otherwise): walking
        // on into a body still coming round would shove it along the lane before it could step aside.
        return !answered && sleeper.isAlive();
    }

    /** One beat of the waker: the gentle call and then the touch, or the shout with the ram. */
    private void beat(int i) {
        if (style == Style.GENTLE) {
            if (i == 0) Performances.play(waker, "joy.wake_call", Facts.of("wake_call").to(sleeper));
            else Performances.play(waker, "joy.wake_touch", Facts.of("").to(sleeper));
        } else Performances.play(waker, "anger.wake_ram", Facts.of("wake_shout").to(sleeper));
    }

    /** The contact: a shout is heard through the shared perception, then the sleeper wakes (or cannot: a drugged or frozen body) and answers. */
    private boolean touch() {
        boolean heard = style != Style.ROUGH || Senses.witnesses((ServerLevel) waker.level(), waker.getEyePosition(), null, Cue.WAKE_SHOUT, waker)
                .stream().anyMatch(w -> w.body() == sleeper);
        var reading = sleeperReading();
        GameplayLog.event(waker, "social", "wake contact style={} heard={} sleeper=#{} sleeper_uuid={} drug_sleep={}",
                style, heard, sleeper.getId(), sleeper.getUUID(), sleeper.life().drugSleep());
        if (!heard || !sleeper.life().wakeByPeer(waker, style)) return false;
        Answer answer = WakeMath.answer(style, reading);
        keeps = !answer.yields();
        int cost = WakeMath.closenessCost(style);
        if (cost != 0) YukkuriWorldData.get((ServerLevel) sleeper.level()).relate(sleeper.getUUID(), waker.getUUID(), cost);
        // Until its transition ends the ordinary ask to step aside does not move it; a body that gives way is released then, one that keeps its place is not.
        sleeper.life().holdPlaceAgainst(waker);
        sleeper.getLookControl().setLookAt(waker, 30, 30);
        boolean shown = Performances.play(sleeper, switch (answer) {
            case POLITE -> "fear.wake_dazed";
            case STARTLED -> "fear.wake_startled";
            case GRUMPY -> "anger.wake_peer_grumpy";
            case STAY_PUT -> "anger.wake_stay";
            case STAND_GROUND -> "anger.wake_defy";
        }, Facts.of(line(answer)).to(waker));
        // The sleeper's own beat, as long as it plays (a refused beat leaves none): the answer's move comes after it, with no snap from the sleep.
        String beat = sleeper.reactionMoment();
        // A refused beat still leaves the dazed beat's time before the answer moves: no snap from the sleep to the answer.
        int transition = shown && !beat.isEmpty() ? Moments.ticks(beat) : length("fear.wake_dazed", "");
        GameplayLog.event(sleeper, "social", "wake answer answer={} hold={} style={} waker=#{} waker_uuid={} closeness_change={} shown={} transition={}",
                answer.name().toLowerCase(Locale.ROOT), number(WakeMath.holdGround(reading)), style, waker.getId(), waker.getUUID(), cost, shown, transition);
        PetScenes.later(sleeper, transition, () -> followThrough(answer));
        return true;
    }

    private WakeMath.Sleeper sleeperReading() {
        double size = Mth.clamp(sleeper.getBbWidth() / waker.getBbWidth() - 1, -1, 1);
        return new WakeMath.Sleeper(sleeper.life().personality().temperament(),
                SocialDisposition.confidence(SocialDisposition.selfEsteem(sleeper)), size, sleeper.life().personality().fear(waker.getUUID()),
                !Performances.relation(sleeper, waker).isEmpty(), sleeper.isBaby(), sleeper.life().energy() < 25);
    }

    /** The dialogue event of the woken sleeper's answer (all peer-to-peer, never owner-addressed). */
    private static String line(Answer answer) {
        return switch (answer) {
            case POLITE -> "wake_sorry";
            case STARTLED -> "wake_startle_peer";
            case GRUMPY -> "wake_peer_grumpy";
            case STAY_PUT -> "wake_stay";
            case STAND_GROUND -> "wake_defy";
        };
    }

    /** The answer after its transition beat: a body that gives way steps off the waker's line by the shared give-way, one that keeps its place stays. */
    private void followThrough(Answer answer) {
        answered = true;
        if (answer.yields()) sleeper.life().holdPlaceAgainst(null);
        if (!sleeper.isAlive() || sleeper.isRemoved() || !waker.isAlive() || waker.isRemoved()
                || sleeper.level() != waker.level() || sleeper.inert() || sleeper.isPanicking()
                || sleeper.isPassenger() || sleeper.operations().active() || sleeper.life().isSleeping()
                || sleeper.distanceToSqr(waker) > 16) return;
        if (!answer.yields()) {
            GameplayLog.event(sleeper, "social", "wake follow answer={} give_way=none keeps_place=true waker=#{}", answer.name().toLowerCase(Locale.ROOT), waker.getId());
            return;
        }
        // The step is its answer: it goes before any walk of its own it has set out on since it woke.
        sleeper.getNavigation().stop();
        boolean gave = YukkuriGroundNavigation.giveWay(sleeper, waker, toward, nestExit);
        GameplayLog.event(sleeper, "social", "wake follow answer={} give_way={} waker=#{}", answer.name().toLowerCase(Locale.ROOT), gave ? "started" : "no_room", waker.getId());
    }
}
