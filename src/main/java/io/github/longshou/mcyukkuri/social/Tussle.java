package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.Clash;
import io.github.longshou.mcyukkuri.motor.action.Stagger;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * The shoving match of a sumo bout and of a contest settled by sumo. Both bodies set themselves, charge and meet cheek to cheek
 * ({@link Clash}); the one that pushes less gives and totters off ({@link Stagger}) as far as the other's weight, strength and breath
 * send it, comes back and tries again, each round harder than the last. Whoever is pushed off in the last round has lost, or sooner:
 * whoever lands on its rump, and whoever has no breath left for another shove.
 */
final class Tussle {
    private static final int ROUNDS = 3, SHOVE_ENERGY = 2;
    /** The share of a body's full shove in the first round; the last one is its whole strength. */
    private static final double FIRST_EFFORT = .45;
    /** One day's luck: how well a body meets the other in one round, on either side of its real strength. */
    private static final double LUCK = .15;
    /** How far apart (blocks beyond the touch) the two set themselves for a charge, and how much farther than that still is one charge. */
    private static final double RUN_UP = .3, REACH = .25;
    /** The part of its throw by which the pair already slides while the one still holds against it. */
    private static final double YIELD = .25;

    private final YukkuriEntity first, second;
    private YukkuriEntity pusher, pushed;
    private int round;
    private double speed;
    /** The running clash: its first tick, its middle and the way it slides; the clock is behind it once the loser of the round gave. */
    private long clashAt = Long.MIN_VALUE;
    private Vec3 middle, slide;
    private String lastFace = "";
    private boolean awaitingRecovery;

    Tussle(YukkuriEntity first, YukkuriEntity second) {
        this.first = first;
        this.second = second;
        boolean stronger = Contest.might(first) >= Contest.might(second);
        pusher = stronger ? first : second;
        pushed = stronger ? second : first;
    }

    /** Who shoved and who was shoved off last; before the first round, who looks the stronger and the weaker. */
    YukkuriEntity winner() { return pusher; }
    YukkuriEntity loser() { return pushed; }
    int rounds() { return round; }

    /** Between two clashes both bodies come back to where they can charge from. */
    boolean closing(YukkuriEntity body) {
        return clashAt == Long.MIN_VALUE && !staggering(body) && !(body.motor().current() instanceof Clash);
    }

    /** The distance the two take up for a charge. */
    double stance() { return Clash.touch(first, second) + RUN_UP; }

    private static boolean staggering(YukkuriEntity body) {
        return body.groupInteraction().shoved() || body.motor().current() instanceof Stagger;
    }

    private static Stagger stagger(YukkuriEntity body) { return body.motor().current() instanceof Stagger s ? s : null; }

    /** The shared clock, ticked by one of the two; true once the match is decided and its loser has stopped tottering. */
    boolean tick() {
        long now = first.level().getGameTime();
        if (clashAt != Long.MIN_VALUE) {
            int t = (int) (now - clashAt);
            if (t == Clash.IMPACT) impact();
            if (t >= Clash.GIVE) give();
            return false;
        }
        var fallen = stagger(pushed);
        if (pushed.groupInteraction().shoved() || fallen != null && fallen.reeling()) return false;
        if (round == ROUNDS || fallen != null && fallen.down()) return true;
        if (!ready()) return false;
        if (!first.life().spendEnergy(SHOVE_ENERGY) || !second.life().spendEnergy(SHOVE_ENERGY)) {
            GameplayLog.event(pusher, "social", "tussle out_of_breath peer={} rounds={}/{}", pushed.getUUID(), round, ROUNDS);
            return true;
        }
        charge(now);
        return false;
    }

    private boolean ready() {
        double reach = stance() + REACH;
        return !staggering(first) && !staggering(second) && first.onGround() && second.onGround()
                && first.distanceToSqr(second) <= reach * reach && Contest.facing(first, second) && Contest.facing(second, first);
    }

    private static double shove(YukkuriEntity body, YukkuriEntity peer) {
        return BodyAbility.shoveSpeed(body, peer) * (1 - LUCK + 2 * LUCK * body.getRandom().nextDouble());
    }

    private void charge(long now) {
        round++;
        double a = shove(first, second), b = shove(second, first);
        pusher = a >= b ? first : second;
        pushed = a >= b ? second : first;
        speed = Math.max(a, b) * (FIRST_EFFORT + (1 - FIRST_EFFORT) * (round - 1) / (ROUNDS - 1));
        clashAt = now;
        middle = first.position().add(second.position()).scale(.5);
        slide = pushed.position().subtract(pusher.position()).multiply(1, 0, 1).normalize().scale(speed * YIELD);
    }

    /** A body's own part, on its own tick: it takes its side of the running clash, and recovers its stance face once a stagger ends. */
    void act(YukkuriEntity body, MotorOwner feet) {
        if (awaitingRecovery && round < ROUNDS && body == pushed && !staggering(body)) {
            awaitingRecovery = false;
            var own = body.life().personality();
            body.forceReaction(ContestOdds.standoffFace(ContestOdds.Level.SUMO_DECIDE, own.boldness(), own.selfControl()), "", FaceRules.Tier.SHORT);
        }
        if (clashAt == Long.MIN_VALUE || body.motor().current() instanceof Clash) return;
        body.motor().run(feet, new Clash(body == first ? second : first, clashAt, middle, slide));
    }

    /** Cheek meets cheek; the strain on both faces is the clip's own. */
    private void impact() {
        first.level().playSound(null, middle.x, middle.y + first.getBbHeight() * .5, middle.z, SoundEvents.SLIME_BLOCK_HIT, SoundSource.NEUTRAL,
                .35f + .15f * round, 1.2f - .1f * round);
    }

    private void give() {
        clashAt = Long.MIN_VALUE;
        GroupInteractionGoal.shove(pushed, pusher, speed);
        awaitingRecovery = true;
        var p = pushed.life().personality();
        lastFace = ContestOdds.sumoPushedFace(p.boldness(), p.selfControl(), lastFace, pushed.getRandom().nextDouble());
        pushed.forceReaction(lastFace, "", FaceRules.Tier.SHORT);
        var own = pusher.life().personality();
        pusher.forceReaction(ContestOdds.standoffFace(ContestOdds.Level.SUMO_DECIDE, own.boldness(), own.selfControl()), "", FaceRules.Tier.SHORT);
        GameplayLog.event(pushed, "social", "sumo pushed_back face={} round={} pusher={} speed={}", lastFace, round, pusher.getUUID(),
                Math.round(speed * 100) / 100.0);
    }
}
