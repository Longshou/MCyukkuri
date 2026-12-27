package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.Breathe;
import io.github.longshou.mcyukkuri.motor.action.Clash;
import io.github.longshou.mcyukkuri.motor.action.Stagger;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * The shoving match of a sumo bout and of a contest settled by sumo. Both bodies set themselves, charge and meet cheek to cheek
 * ({@link Clash}); the one that pushes less gives and slides off ({@link Stagger}) as far as the other's weight, strength and breath
 * send it, comes back and tries again. The first rounds only feel the other out; the last is each one's whole strength and throws.
 * Whoever is pushed off in the last round has lost, or sooner: whoever lands on its rump, and whoever has no breath left for another
 * shove. Each pants ({@link Breathe}) from when it stands, looking at the other; only when both have their breath back is the match over
 * for anybody, and each has stood calm for a moment.
 */
final class Tussle {
    private static final int ROUNDS = 3, SHOVE_ENERGY = 2;
    /** The share of a body's full shove it puts into each round. */
    private static final double[] EFFORT = {.35, .5, 1};
    /** One day's luck: how well a body meets the other in one round, on either side of its real strength. */
    private static final double LUCK = .15;
    /** How far apart (blocks beyond the touch) the two set themselves for a charge, and how much farther than that still is one charge. */
    private static final double RUN_UP = .3, REACH = .25;
    /** The part of its throw by which the pair already slides while the one still holds against it. */
    private static final double YIELD = .25;
    /** Breath back, the two still stand calm this long: a smile straight after the panting face would be a jump. */
    private static final int CALM = FaceRules.BRIDGE_HOLD + 2;
    private static final long NEVER = -1;

    private final YukkuriEntity first, second;
    private YukkuriEntity pusher, pushed;
    private int round;
    private double speed;
    /** The running clash: its first tick, its middle and the way it slides; the clock is behind it once the loser of the round gave. */
    private long clashAt = NEVER;
    private Vec3 middle, slide;
    private String lastFace = "";
    /** The one pushed last is still on its way; it landed on its rump; somebody has no breath left for another shove. */
    private boolean reeling, fell, winded;
    /** Until when each of the two pants, known once both stand after the last shove, and when both have their breath back. */
    private long firstPants = NEVER, secondPants = NEVER, restedAt = NEVER;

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
    boolean closing(YukkuriEntity body) { return clashAt == NEVER && !decided() && !busy(body); }

    /** The distance the two take up for a charge. */
    double stance() { return Clash.touch(first, second) + RUN_UP; }

    private boolean decided() { return round == ROUNDS || fell || winded; }

    /** Both stand after the last shove. The last clash is still a clash, though it is settled that no other follows. */
    boolean over() { return restedAt != NEVER; }

    private static boolean busy(YukkuriEntity body) {
        var action = body.motor().current();
        return body.groupInteraction().shoved() || action instanceof Stagger || action instanceof Clash;
    }

    /** The shared clock, ticked by one of the two; true once the match is decided and both have their breath back. */
    boolean tick() {
        long now = first.level().getGameTime();
        if (restedAt != NEVER) return now >= restedAt;
        if (clashAt != NEVER) {
            int t = (int) (now - clashAt);
            if (t == Clash.IMPACT) impact();
            if (t >= Clash.GIVE) give();
            return false;
        }
        if (pushed.motor().current() instanceof Stagger stagger) fell = stagger.down();
        if (busy(first) || busy(second)) return false;
        if (reeling && !decided()) brace(pushed);
        reeling = false;
        if (decided()) { rest(now); return false; }
        if (!ready()) return false;
        if (!first.life().spendEnergy(SHOVE_ENERGY) || !second.life().spendEnergy(SHOVE_ENERGY)) {
            GameplayLog.event(pusher, "social", "tussle out_of_breath peer={} rounds={}/{}", pushed.getUUID(), round, ROUNDS);
            winded = true;
            return false;
        }
        charge(now);
        return false;
    }

    private boolean ready() {
        double reach = stance() + REACH;
        return first.onGround() && second.onGround()
                && first.distanceToSqr(second) <= reach * reach && Contest.facing(first, second) && Contest.facing(second, first);
    }

    private static double shove(YukkuriEntity body, YukkuriEntity peer) {
        return BodyAbility.shoveSpeed(body, peer) * (1 - LUCK + 2 * LUCK * body.getRandom().nextDouble());
    }

    private void charge(long now) {
        double a = shove(first, second), b = shove(second, first);
        pusher = a >= b ? first : second;
        pushed = a >= b ? second : first;
        speed = Math.max(a, b) * EFFORT[round++];
        clashAt = now;
        middle = first.position().add(second.position()).scale(.5);
        slide = pushed.position().subtract(pusher.position()).multiply(1, 0, 1).normalize().scale(speed * YIELD);
    }

    /** A body's own part, on its own tick: its side of the running clash, or its panting from when it stands after the last one. */
    void act(YukkuriEntity body, MotorOwner feet) {
        var action = body.motor().current();
        if (clashAt != NEVER && !(action instanceof Clash)) body.motor().run(feet, new Clash(body == first ? second : first, clashAt, middle, slide));
        else if (clashAt == NEVER && decided() && !busy(body) && !(action instanceof Breathe)) {
            // The set jaw goes with the effort.
            body.cancelReaction();
            body.motor().run(feet, new Breathe(() -> pants(body), () -> restedAt == NEVER || body.level().getGameTime() < restedAt));
        }
    }

    private boolean pants(YukkuriEntity body) {
        long until = body == first ? firstPants : secondPants;
        return until == NEVER || body.level().getGameTime() < until;
    }

    /** It is decided and both stand: from here the fitter one has its breath back sooner. */
    private void rest(long now) {
        firstPants = now + Breathe.ticks(first);
        secondPants = now + Breathe.ticks(second);
        restedAt = Math.max(firstPants, secondPants) + CALM;
        GameplayLog.event(pusher, "social", "tussle decided loser={} rounds={}/{} fell={} winded={} breath={}/{}", pushed.getUUID(), round, ROUNDS,
                fell, winded, firstPants - now, secondPants - now);
    }

    /** Cheek meets cheek; the strain on both faces is the clip's own. */
    private void impact() {
        first.level().playSound(null, middle.x, middle.y + first.getBbHeight() * .5, middle.z, SoundEvents.SLIME_BLOCK_HIT, SoundSource.NEUTRAL,
                .35f + .15f * round, 1.2f - .1f * round);
    }

    /** Set for the next shove. */
    private static void brace(YukkuriEntity body) {
        var own = body.life().personality();
        body.forceReaction(ContestOdds.standoffFace(ContestOdds.Level.SUMO_DECIDE, own.boldness(), own.selfControl()), "", FaceRules.Tier.SHORT);
    }

    private void give() {
        clashAt = NEVER;
        reeling = true;
        var p = pushed.life().personality();
        // The set jaw is knocked off its face.
        pushed.cancelReaction();
        lastFace = ContestOdds.sumoPushedFace(p.boldness(), p.selfControl(), lastFace, pushed.getRandom().nextDouble());
        GroupInteractionGoal.shove(pushed, pusher, speed, lastFace);
        brace(pusher);
        GameplayLog.event(pushed, "social", "sumo pushed_back face={} round={} pusher={} speed={}", lastFace, round, pusher.getUUID(),
                Math.round(speed * 100) / 100.0);
    }
}
