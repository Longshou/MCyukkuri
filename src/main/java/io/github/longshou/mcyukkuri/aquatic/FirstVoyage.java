package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.HatProp;
import io.github.longshou.mcyukkuri.headwear.HullBounds;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.Paddle;
import io.github.longshou.mcyukkuri.motor.action.PlaceProp;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * A young's first voyage on its own hat (初航; AQUATIC 家庭、照护与初航, CHILDHOOD 水生幼体): old enough and able (solid food, hopping,
 * learning, the shared young-seat limit), wearing its own hat with a stick for it, its parent aboard her boat near it on a calm day,
 * it tries its own hat as a boat. Off its parent's hat it sets out by whichever way is physically open: onto the bank when a hop
 * reaches one (it sets its hat down on the water from there and boards it, {@code SetOut.Launch}), else from her brim, setting
 * its hat down on the calm water beside her hull and hopping onto it from hull to hull. Once aboard its own hat afloat, it may
 * paddle out to an open-water point near its parent's boat when a route exists (never mandatory), then comes back to the bank and
 * takes its hat back (its own {@code come_ashore}). Back ashore wearing it after having floated on it, it sails from then on
 * ({@code ChildhoodLife.learnSailing}). A fall into the water on the way is real: it cannot climb its own hat yet, so it struggles
 * toward the bank and the voyage has failed. Only the bounded push-off/boarding beat is HARD; the rest of the voyage is ordinary
 * competing work with hysteresis so danger or stronger needs can take over. Its launch and landing are tried once: a failure there
 * ends the voyage (no re-entry), and the goal lets the young try again only the next day.
 */
final class FirstVoyage implements Intent {
    /** The whole voyage (ticks); how far from the parent's boat (blocks) the optional point lies; within how far it counts as reached. */
    private static final int DEADLINE = 4800, MIN = 2, MAX = 4;
    private static final double ARRIVE = .8;

    private final YukkuriEntity young, parent;
    private final Supplier<IntentRunner> runner;
    private final Runnable failed;
    private final long started;
    private BlockPos turn;
    private boolean boarded, roundDone, wandering, rounded, begun, stuck;
    /** How it left its parent's hat: "bank" or "brim"; "none" until it has. */
    private String route = "none";

    /** {@code runner}: the run this voyage is the intent of (its counted failures); {@code failed}: told once it ends unfinished. */
    FirstVoyage(YukkuriEntity young, YukkuriEntity parent, Supplier<IntentRunner> runner, Runnable failed) {
        this.young = young;
        this.parent = parent;
        this.runner = runner;
        this.failed = failed;
        this.started = young.level().getGameTime();
    }

    @Override public String id() { return "first_voyage"; }
    @Override public long deadline() { return started + DEADLINE; }
    @Override public Commitment commitment() {
        var own = AquaticLife.hat(young);
        // Only the bounded push-off/boarding beat (from parent's brim to own afloat hat, or settling into own seat) is HARD;
        // the rest of the voyage competes normally with hysteresis.
        if (own != null && !young.isInWaterOrBubble()
                && (AquaticLife.aboard(young, own) && !own.settled(young)
                        || AquaticLife.riding(young) != null && AquaticLife.afloat(own))) return Commitment.HARD;
        return Commitment.NONE;
    }
    @Override public boolean satisfied() {
        return (young.motor().current() == null || young.motor().current().interruptible())
                && boarded && young.life().custody().worn() && AquaticLife.ashore(young);
    }
    @Override public List<Method> methods() {
        return List.of(
                new Plan("own_hat", () -> stuck ? Feasibility.of(Reason.NO_PROGRESS, 0, "voyage_failed") : Feasibility.pass(),
                        Set.of(Reason.NO_PROGRESS, Reason.NO_SUPPORT, Reason.TOO_FAR, Reason.NO_CONTACT),
                        () -> { var steps = derive(); stuck |= steps == null; return steps; }),
                new Plan("return_home", () -> wandering && boarded && !roundDone && !young.isInWaterOrBubble()
                                && AquaticLife.aboard(young, AquaticLife.hat(young)) && AquaticLife.afloat(AquaticLife.hat(young))
                                ? Feasibility.pass() : Feasibility.of(Reason.NO_PROGRESS, 0, "not_wandering"),
                        Set.of(Reason.NO_PROGRESS, Reason.NO_PATH, Reason.NO_CONTACT, Reason.TOO_FAR, Reason.TARGET_MOVED),
                        this::returnHome));
    }

    private List<Supplier<Step>> returnHome() {
        wandering = false;
        roundDone = true;
        GameplayLog.event(young, "aquatic", "first_voyage round skipped reason=paddle_failed");
        return List.of(() -> new Step.Sub(Ashore.come(young)),
                () -> AquaticLife.ashore(young) && !young.life().custody().worn() ? new Step.Sub(Ashore.reclaim(young)) : null);
    }

    private List<Supplier<Step>> derive() {
        if (!begun) {
            begun = true;
            var home = AquaticLife.hat(parent);
            GameplayLog.event(young, "aquatic", "first_voyage start parent={} parent_hat={} scale={} stick={} from={}", parent.getUUID(),
                    home == null ? "none" : home.getUUID(), young.family().scale(), AquaticLife.stick(young), AquaticLife.ashore(young) ? "bank" : "parent_hat");
        }
        var run = runner.get();
        var own = AquaticLife.hat(young);
        var ride = AquaticLife.riding(young);
        boolean onParentHat = own == null && ride != null && !boarded;
        if (WatersKeys.firstVoyageAborts(young.isInWaterOrBubble(), wandering, onParentHat, run == null ? 0 : run.attempts().used()))
            return null;
        if (own == null) {
            if (boarded) return null;
            if (ride != null) return leave(ride);
            return AquaticLife.ashore(young) ? List.of(() -> new Step.Sub(new SetOut.Launch(young, deadline(), true))) : null;
        }
        if (!AquaticLife.aboard(young, own)) {
            if (ride != null) return List.of(() -> new Step.Wait(own::steady, 60, "hat_settles"), () -> new Step.Do(new Hop(own)),
                    () -> { note("hopped onto own hat"); return null; });
            // Back ashore after floating on its own hat: reclaim it to finish the voyage.
            return AquaticLife.ashore(young) ? List.of(() -> new Step.Sub(boarded ? Ashore.reclaim(young) : new SetOut.Launch(young, deadline(), true))) : null;
        }
        if (!AquaticLife.afloat(own)) return null;
        if (!boarded) {
            boarded = true;
            GameplayLog.event(young, "aquatic", "first_voyage boarded route={} hat={} at={}", route, own.getUUID(),
                    GameplayLog.at(own.position()));
        }
        if (!roundDone) {
            if (turn == null) turn = Waters.wander(own, MIN, MAX);
            if (turn == null) {
                roundDone = true;
                GameplayLog.event(young, "aquatic", "first_voyage round skipped reason=no_open_water");
            } else if (Waters.surface(own.level(), turn).subtract(own.position()).horizontalDistance() > ARRIVE) {
                var path = Waters.route(own, turn);
                Waters.log(own, young, turn, path, id());
                if (path.isEmpty()) {
                    roundDone = true;
                    GameplayLog.event(young, "aquatic", "first_voyage round skipped reason=no_route at={}", turn.toShortString());
                } else {
                    wandering = true;
                    return List.of(() -> new Step.Do(new Paddle(Waters.leg(own, path), ARRIVE)));
                }
            } else {
                wandering = false;
                roundDone = true;
                rounded = true;
                GameplayLog.event(young, "aquatic", "first_voyage rounded at={} parent_distance={}", turn.toShortString(),
                        Math.round(own.distanceTo(parent) * 10) / 10.0);
            }
        }
        wandering = false;
        // Back to the bank (the shared landing leaves the hull), then take its own hat up from the bank (the shared reclaim, next derive).
        return List.of(() -> new Step.Sub(Ashore.come(young)));
    }

    /** Off its parent's hat, whichever way is physically open: onto the bank when a hop reaches one, else its own hat set down on the
     *  water beside her hull from her brim (along the brim to the launch place first when it stands elsewhere), then hopped onto
     *  from hull to hull. */
    private List<Supplier<Step>> leave(PlacedHatEntity ride) {
        if (!ride.steady()) return List.of(() -> new Step.Wait(ride::steady, 60, "hat_settles"));
        if (Waters.brimAshore(ride, young) != null) {
            route = "bank";
            GameplayLog.event(young, "aquatic", "first_voyage route=bank reason=bank_in_hop_reach hat={}", ride.getUUID());
            return List.of(Ferry.hopAshore(young));
        }
        var launch = Waters.brimLaunch(young, ride);
        if (launch == null) {
            GameplayLog.event(young, "aquatic", "first_voyage route=none reason=no_way_off_parent_hat hat={}", ride.getUUID());
            return null;
        }
        route = "brim";
        var edge = launch.edge();
        GameplayLog.event(young, "aquatic", "first_voyage route=brim reason=no_bank_in_hop_reach hat={} water={}", ride.getUUID(),
                edge.water().toShortString());
        var steps = new ArrayList<Supplier<Step>>();
        steps.add(() -> Waters.standsAt(ride, young, launch.stop()) ? null : new Step.Do(new Hop(ride, launch.stop())));
        steps.add(() -> new Step.Do(new Face(edge.yaw())));
        steps.add(() -> new Step.Do(new PlaceProp(new HatProp(young, true, true), Waters.hatAt(edge, young), edge.yaw() + (float) HullBounds.BOARDING_YAW)));
        steps.add(() -> { note("hat set on water"); return null; });
        return steps;
    }

    /** What the finished step before it left behind: said once, the step itself is the shared action's. */
    private void note(String what) {
        var own = AquaticLife.hat(young);
        GameplayLog.event(young, "aquatic", "first_voyage {} route={} hat={} at={} aboard={}", what, route, own == null ? "none" : own.getUUID(),
                GameplayLog.at(own == null ? young.position() : own.position()), AquaticLife.aboard(young, own));
    }

    @Override public void ended(IntentRunner.Result result) {
        var own = AquaticLife.hat(young);
        if (result == IntentRunner.Result.DONE) {
            // Back ashore with its own hat on, its first voyage behind it (初航成功的雀跃).
            Performances.play(young, "joy.first_sail_hello", Facts.of("first_sail_hello"));
            young.childhood().learnSailing(id());
            GameplayLog.event(young, "aquatic", "first_voyage success parent={} route={} ticks={}", parent.getUUID(), route, young.level().getGameTime() - started);
            return;
        }
        GameplayLog.event(young, "aquatic", "first_voyage fail result={} route={} boarded={} rounded={} in_water={} own_hat={} at={}", result, route, boarded, rounded,
                young.isInWaterOrBubble(), own == null ? young.life().custody().worn() ? "worn" : "none" : AquaticGoal.form(own), GameplayLog.at(young.position()));
        failed.run();
    }
}
