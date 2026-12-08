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
    private final long start;
    private final String[] beats;
    private final int[] lengths;
    private final int contact;
    private int begun;
    private boolean woke, contacted;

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
        this.waker = waker; this.sleeper = sleeper; this.style = style; this.toward = toward;
        this.start = waker.level().getGameTime();
        if (style == Style.GENTLE) {
            beats = new String[]{"joy.wake_call", "joy.wake_touch"};
            lengths = new int[]{length(beats[0], "wake_call"), length(beats[1], "")};
            // the call is said and bowed, then the touch lands half way through its clip
            contact = lengths[0] + lengths[1] / 2;
        } else {
            beats = new String[]{"anger.wake_ram"};
            lengths = new int[]{length(beats[0], "wake_shout")};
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

    /** One tick of the session: true while it goes on, false when its beats are over (the sleeper is awake, or could not be woken). */
    boolean tick(long now) {
        int at = (int) (now - start);
        // It woke by itself before the contact: nothing is left to do for the waker.
        if (!contacted && !sleeper.life().isSleeping()) return false;
        waker.getLookControl().setLookAt(sleeper, 30, 30);
        SurfaceApproach.haltInput(waker);
        Motor.face(waker, SurfaceApproach.yaw(waker.position(), sleeper.position()));
        int edge = 0;
        for (int i = 0; i < beats.length; i++) {
            if (begun == i && at >= edge) {
                begun++;
                Performances.play(waker, beats[i], Facts.of(i == 0 ? (style == Style.GENTLE ? "wake_call" : "wake_shout") : "").to(sleeper));
            }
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
        }
        return false;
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
        int cost = WakeMath.closenessCost(style);
        if (cost != 0) YukkuriWorldData.get((ServerLevel) sleeper.level()).relate(sleeper.getUUID(), waker.getUUID(), cost);
        // Until its transition ends the ordinary ask to step aside does not move it; a body that gives way is released then, one that keeps its place is not.
        sleeper.life().holdPlaceAgainst(waker);
        String semantic = transition(answer);
        boolean shown = Performances.play(sleeper, semantic, Facts.of(line(answer)).to(waker));
        GameplayLog.event(sleeper, "social", "wake answer answer={} hold={} style={} waker=#{} waker_uuid={} closeness_change={} semantic={} shown={}",
                answer.name().toLowerCase(Locale.ROOT), number(WakeMath.holdGround(reading)), style, waker.getId(), waker.getUUID(), cost, semantic, shown);
        int transition = Moments.ticks(Moments.performanceRow(semantic, Facts.of(line(answer))));
        PetScenes.later(sleeper, transition, () -> followThrough(answer));
        return true;
    }

    private WakeMath.Sleeper sleeperReading() {
        double size = Mth.clamp(sleeper.getBbWidth() / waker.getBbWidth() - 1, -1, 1);
        return new WakeMath.Sleeper(sleeper.life().personality().temperament(),
                SocialDisposition.confidence(SocialDisposition.selfEsteem(sleeper)), size, sleeper.life().personality().fear(waker.getUUID()),
                !Performances.relation(sleeper, waker).isEmpty(), sleeper.isBaby(), sleeper.life().energy() <= 0);
    }

    private static String transition(Answer answer) {
        return switch (answer) {
            case POLITE -> "sad.wake_dazed";
            case STARTLED -> "fear.wake_startled";
            case GRUMPY -> "anger.wake_peer_grumpy";
            case STAY_PUT -> "anger.wake_stay";
            case STAND_GROUND -> "anger.wake_defy";
        };
    }

    /** The dialogue event of the answer; the grumbling ones reuse the existing wake lines (none of them addresses an owner). */
    private static String line(Answer answer) {
        return switch (answer) {
            case POLITE -> "wake_sorry";
            case STARTLED -> "wake_startle_peer";
            case GRUMPY, STAY_PUT, STAND_GROUND -> "wake_grumpy";
        };
    }

    /** The answer after its transition beat: a body that gives way steps off the waker's line by the shared give-way, one that keeps its place stays. */
    private void followThrough(Answer answer) {
        if (!sleeper.isAlive() || !waker.isAlive()) return;
        if (!answer.yields()) {
            GameplayLog.event(sleeper, "social", "wake follow answer={} give_way=none keeps_place=true waker=#{}", answer.name().toLowerCase(Locale.ROOT), waker.getId());
            return;
        }
        sleeper.life().holdPlaceAgainst(null);
        boolean gave = YukkuriGroundNavigation.giveWay(sleeper, waker, toward);
        GameplayLog.event(sleeper, "social", "wake follow answer={} give_way={} waker=#{}", answer.name().toLowerCase(Locale.ROOT), gave ? "started" : "no_room", waker.getId());
    }
}
