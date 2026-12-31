package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Hearing;
import io.github.longshou.mcyukkuri.life.SleepWakeMath;
import io.github.longshou.mcyukkuri.perception.Sight;
import io.github.longshou.mcyukkuri.social.OwnerFear;

/**
 * The numbers behind the owner's four everyday commands (docs/features/pets-and-shop.md): how a call is heard, how fast and how
 * eagerly a pet comes, how far it trails, how easily a lure distracts it, how long it keeps still, how long a time-out in the nest
 * lasts. Every value is an interval moved by the pet's own stats, none a threshold. Pure: no entity types, so tests run without Minecraft.
 */
public final class CommandMath {
    /** The commands the owner can give. */
    public enum Command { COME, FOLLOW, STAY, NEST, POINT }

    /** How a pet answers a call to come: bounding up, an ordinary walk, or creeping in (what it shows on arrival follows the same). */
    public enum Arrival {
        EAGER(1.25), PLAIN(1.0), WARY(.75), AFRAID(.6);

        /** The walk request (1.0 = a walk, 1.25 = the hop-run of a body that can spring). */
        public final double speed;
        Arrival(double speed) { this.speed = speed; }
    }

    /** The farthest a call carries in open air (the wheel's voice reach); a wall or a bold ear shortens it, a timid ear stretches it. */
    public static final double VOICE = Cue.OWNER_CALL.loudness;
    /** A pet that trails its owner farther than this has lost it: the command ends. */
    public static final double LOSE_OWNER = 20;
    /** Ticks a command waits for its goal to start (a busier goal, a penance, a meal) before it lapses unanswered. */
    public static final int PENDING = 600;
    /** Ticks between two rolls of a lure pulling a following pet off its owner's heel. */
    public static final int LURE_ROLL = 40;
    /** Ticks after it was brought back (or noticed its owner had gone) that a following pet is not led off again: it keeps to its owner's heel for about ten seconds. */
    public static final int LURE_GRACE = 200;
    /** How far a food item or a toy lures a following pet from. */
    public static final double LURE_RANGE = 6;
    /** A walk to the owner or to the nest ends within this many ticks of starting, however far and however slowly it creeps (a minute). */
    public static final int WALK = 1200;

    private CommandMath() {}

    // hearing

    /** Blocks the call carries to this listener (the shared hearing law, with the call's loudness). */
    public static double hearRadius(int boldness, boolean asleep, boolean panicking, int layers) {
        return Hearing.radius(Cue.OWNER_CALL.loudness, boldness, false, asleep, panicking, layers);
    }

    /** Whether a listener at this distance catches the call; a sleeper never does (the call is a mild sound). */
    public static boolean heard(double distance, int boldness, boolean asleep, boolean panicking, int layers) {
        if (asleep && !Cue.OWNER_CALL.loud) return false;
        return Hearing.audible(hearRadius(boldness, asleep, panicking, layers), distance * distance);
    }

    // waking

    /**
     * Whether a pet woken by its owner's scold wakes startled and afraid (else grumpy and groggy): the light sleeper, the timid, the
     * young and the one that dreads its owner start; the bold, grown and unafraid grumble. An interval of the sum, not a switch on one stat.
     */
    public static boolean wakesStartled(int boldness, double dread, boolean young) {
        return .5 * (1 - Sight.ramp(boldness, 30, 70)) + .5 * Math.clamp(dread, 0, 1) + (young ? .25 : 0) >= .35;
    }

    /**
     * Groggy window after a scold or loud call wakes a sleeper: {@code ticks} before the scold lands and {@code speedScale}
     * applied through {@code BodyAbility.temperament} while groggy. Low energy, mid-sleep depth, youth, timidity and low
     * intelligence lengthen and deepen grogginess; a bold or light sleeper snaps awake ({@code ticks == 0}, {@code speedScale == 1.0}).
     */
    public record WakeGroggy(int ticks, double speedScale) {
        public boolean snapped() { return ticks <= 0; }
    }

    public static WakeGroggy wakeGroggy(float energyBefore, int sleptTicks, int sleepLength, int boldness, int intelligence, boolean young) {
        var d = SleepWakeMath.scoldDaze(energyBefore, sleptTicks, sleepLength, boldness, intelligence, young);
        return new WakeGroggy(d.ticks(), d.speedScale());
    }

    // come

    /**
     * How the pet answers a call: one that dreads its owner creeps in (more so past the plead line), one tied to its owner and without
     * dread bounds up, the rest walk.
     */
    public static Arrival arrival(double dread, double tie) {
        if (dread >= OwnerFear.PLEAD_DREAD) return Arrival.AFRAID;
        if (dread >= OwnerFear.SHRINK_DREAD) return Arrival.WARY;
        return tie >= .5 ? Arrival.EAGER : Arrival.PLAIN;
    }

    /** Ticks a pet that has just done something it should not stands there before it starts toward the owner (0 for a clean one). */
    public static int hesitation(boolean guilty, int selfControl, double roll) {
        if (!guilty) return 0;
        return 10 + (int) ((100 - selfControl) / 100.0 * 50 * Math.clamp(roll, 0, 1));
    }

    /**
     * The chance that a called pet turns its head away: only one that is disobedient, bold, unafraid of its owner and not tied to it,
     * all at once, is likely to.
     */
    public static double defiance(int obedience, int boldness, double dread, double tie) {
        double unruly = Math.clamp(1 - obedience / 100.0, 0, 1) * Math.clamp(boldness / 100.0, 0, 1) * (1 - Math.clamp(dread, 0, 1))
                * (1 - .8 * Math.clamp(tie, 0, 1));
        return unruly * unruly;
    }

    // follow

    /** How independent a body is, 0 (clinging, timid) to 1 (bold, loose): the same reading the outing escort uses. */
    private static double independence(int boldness, int attachment) {
        return Math.clamp((100 + boldness - attachment) / 200.0, 0, 1);
    }

    /** The distance a trailing pet closes to before it stops (blocks, 2.5 for a clinging one to 4.5 for a loose one). */
    public static double followInner(int boldness, int attachment) { return 2.5 + 2 * independence(boldness, attachment); }

    /** The distance past which a pet falls in behind its owner again (blocks, 5 to 7). */
    public static double followOuter(int boldness, int attachment) { return followInner(boldness, attachment) + 2.5; }

    /** Ticks a pet keeps following of its own accord before it drifts off again (3 to 8 minutes by obedience and attachment). */
    public static int followTicks(int obedience, int attachment) { return 3600 + 36 * obedience + 24 * attachment; }

    /**
     * The chance per roll that a lure (food in sight, a toy) takes a following pet's mind off its owner: the product of how far it is
     * from obedient and how far from self-controlled, so only a pet that is both loose and unruly is easily led astray.
     */
    public static double distraction(int obedience, int selfControl) {
        return Math.clamp(1 - obedience / 100.0, 0, 1) * Math.clamp(1 - selfControl / 100.0, 0, 1);
    }

    /** Ticks a distracted pet dwells on the lure before it notices its owner has moved on (60 for a steady one to 180). */
    public static int dwellTicks(int selfControl) { return 60 + (int) ((100 - Math.clamp(selfControl, 0, 100)) * 1.2); }

    // stay

    /** Ticks a pet keeps still on its owner's word (16 seconds for an unruly one, up to 5 minutes for a well taught one that has learnt to wait). */
    public static int stayTicks(int obedience, int selfControl, int waitGrade) {
        return Math.min(6000, 600 + 24 * obedience + 12 * selfControl + 300 * Math.max(waitGrade, 0));
    }

    /** The chance that a pet cannot keep still the whole stay and starts to fidget and peek about: nil for a fully self-controlled one, certain for one with none. */
    public static double restlessness(int selfControl) { return 1 - Math.clamp(selfControl, 0, 100) / 100.0; }

    /** The tick of the stay at which a restless pet starts to fidget (about half way, later the more self control it has). */
    public static int fidgetAt(int stay, int selfControl) { return (int) (stay * (.45 + .4 * Math.clamp(selfControl, 0, 100) / 100.0)); }

    /** The owner has walked off from a staying pet once it is this far away. */
    public static final double LEFT_ALONE = 4;

    /**
     * The chance that a pet does not keep to its spot once its owner walks off: even odds for an ordinary one nobody has taught to wait,
     * less with every grade of waiting, none for a practised one.
     */
    public static double straying(int obedience, int selfControl, int waitGrade) {
        return Math.sqrt(distraction(obedience, selfControl)) * (1 - Math.clamp(waitGrade, 0, 3) / 3.0);
    }

    /** Ticks from the owner walking off until a pet that will not keep to its spot leaves it (2 to 8 seconds, later with self control). */
    public static int strayAfter(int selfControl, double roll) { return 40 + (int) (Math.clamp(selfControl, 0, 100) * .6 + 60 * roll); }

    /** A stay this long is waiting learnt by doing (half a minute). */
    public static final int STAY_LEARNT = 600;

    // nest

    /** Ticks a pet stays in its nest after it arrives: a short rest when nothing is wrong, a long sulk when it has been scolded. */
    public static int nestHold(boolean scolded, double dread, int selfControl) {
        if (!scolded) return 200 + 2 * (100 - Math.clamp(selfControl, 0, 100));
        return 600 + (int) (600 * Math.max(.3, Math.clamp(dread, 0, 1)));
    }

    /** The walk request into the nest: a scolded pet drags its feet (a slow walk request is a much slower body: about half the pace), any other walks. */
    public static double nestSpeed(boolean scolded) { return scolded ? .8 : 1.0; }
}
