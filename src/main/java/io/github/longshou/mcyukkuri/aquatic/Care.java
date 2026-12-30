package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.CareAct;
import io.github.longshou.mcyukkuri.family.CareApproach;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.life.InfantFood;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.WaterDistress;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.MotionPose;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import io.github.longshou.mcyukkuri.motor.action.Pick;
import io.github.longshou.mcyukkuri.motor.action.Release;
import io.github.longshou.mcyukkuri.motor.surface.SeatTarget;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.function.Supplier;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * A parent's care aboard (照料; docs/FEATURES.md 子代生命周期与离家的新生受喂, 帽船采用自身的移动、口部接触条件相同): on her
 * hat afloat she takes stored food in place, then the young approaches for feeding or comfort, using the same contact as care on land:
 * <ul>
 *   <li>{@code feed_young}: a hungry young that cannot eat by itself, her care decision accepted: she takes a stored portion with her
 *       mouth as her care food (the feeding's own held portion: kept, saved and shown), chews it into mash for a young that needs
 *       mash, stands mouth to mouth with it and, their mouths meeting for the contact time, hands it into its meal. Done once
 *       handed; a young turned away or moved on ends the wait and the next try aims again.</li>
 *   <li>{@code comfort_young}: a young gasping after the water, or cold: it approaches her and she nuzzles it
 *       ({@code CareAct.RUB}).</li>
 * </ul>
 */
final class Care implements Intent {
    /** The longest feeding and comfort (ticks); how long a contact may take to come about. */
    private static final int FEED = 900, COMFORT = 400, CONTACT = 160;

    private final YukkuriEntity parent, child;
    private final boolean feed;
    private final Runnable settled;
    private final long started;
    private boolean done;

    private Care(YukkuriEntity parent, YukkuriEntity child, boolean feed, Runnable settled) {
        this.settled = settled;
        this.parent = parent;
        this.child = child;
        this.feed = feed;
        this.started = parent.level().getGameTime();
    }

    static Care feed(YukkuriEntity parent, YukkuriEntity child) { return new Care(parent, child, true, () -> { }); }
    /** {@code settled} runs when the comfort ends, so it is not offered again at once while it is still going on. */
    static Care comfort(YukkuriEntity parent, YukkuriEntity child, Runnable settled) { return new Care(parent, child, false, settled); }

    /** A frightened brim rider needs her braid only when the cabin is full and her head has real room. */
    static boolean needsShelter(YukkuriEntity child, PlacedHatEntity hat) {
        return PlayAboard.onBrim(child, hat)
                // rain is no reason to go up on her head, which is no roof either: a child the cabin cannot take huddles on the brim
                && !PlayAboard.fear(child, hat).equals("none") && !PlayAboard.fear(child, hat).equals("rain")
                // a huddler keeps its seat against her through the thunder too (it hides there and goes back to shivering)
                && !BrimHuddle.at(child, hat) && hat.places(child, SeatTarget.Kind.CABIN, 1).isEmpty()
                && !hat.places(child, SeatTarget.Kind.HEAD, 1).isEmpty();
    }

    /** A hungry head rider is out of mouth reach: with a free cabin place she lowers it there to feed it; with none it is set down and fed
     *  on dry ground (come_ashore, then set_down_young). */
    static boolean canLowerToFeed(YukkuriEntity parent, YukkuriEntity child, PlacedHatEntity hat) {
        return child.getVehicle() == parent && ParentCarry.hold(parent, child) == ParentCarry.Hold.HEAD
                && !hat.places(child, SeatTarget.Kind.CABIN, 1).isEmpty();
    }

    /** Ordinary parental placement: lift a brim child to shelter, lower a head rider into a free cabin place to feed it, or lower a head
     *  rider onto supported ground. */
    static final class Transfer implements Intent {
        private final YukkuriEntity parent, child;
        private final PlacedHatEntity hat;
        private final Release release;
        private final long started;
        private final boolean lowering;

        Transfer(YukkuriEntity parent, YukkuriEntity child, PlacedHatEntity hat) {
            this.parent = parent;
            this.child = child;
            this.hat = hat;
            lowering = hat != null && child.getVehicle() == parent;
            release = lowering ? Release.toCabin(child, hat) : new Release(child, hat);
            started = parent.level().getGameTime();
        }

        @Override public String id() { return hat == null ? "set_down_young" : lowering ? "lower_young" : "shelter_young"; }
        @Override public long deadline() { return started + COMFORT; }
        @Override public Commitment commitment() {
            // Only the bounded transfer release beat once the child is held in braid/mouth is HARD.
            return child.getVehicle() == parent && ParentCarry.hold(parent, child) != ParentCarry.Hold.HEAD
                    ? Commitment.HARD : Commitment.SOFT;
        }
        @Override public boolean satisfied() { return release.released(); }
        @Override public List<Method> methods() { return List.of(Plan.of(id(), this::derive)); }
        private List<Supplier<Step>> derive() {
            return List.of(() -> new Step.Do(parent.family().carry().transfer(hat, release)));
        }
        @Override public void ended(IntentRunner.Result result) {
            if (child.getVehicle() == parent && ParentCarry.hold(parent, child) != ParentCarry.Hold.HEAD)
                parent.family().carry().finish(child, id() + "_ended");
            GameplayLog.event(parent, "aquatic", "care transfer end kind={} child={} result={} released={} ground={} head={}",
                    id(), child.getUUID(), result, release.released(), SurfaceApproach.supportedGround(child, child.position()),
                    child.getVehicle() == parent && ParentCarry.hold(parent, child) == ParentCarry.Hold.HEAD);
        }
    }

    /** Its care is due now: hungry, and unable to eat by itself (fed by her), or gasping after the water (comforted). */
    static boolean hungry(YukkuriEntity parent, YukkuriEntity child) {
        return child.isAlive() && !child.life().isSleeping() && !child.isPanicking() && !child.family().awaitingLanding()
                && !child.careApproach().heldByOther(parent) && !child.isInWaterOrBubble()
                && parent.family().caresFor(child) && !child.family().canEatIndependently() && child.life().canReceiveCareFood()
                && parent.careApproach().mayTry(child)
                && (!child.childhood().firstMealDone() || child.life().nutrition() < parent.life().nutrition() - parent.species().traits().dote());
    }

    /** Gasping after the water (or its incident closed a moment ago), or cold, once dry enough to be nuzzled:
     *  the young she comforts. */
    static boolean upset(YukkuriEntity child) {
        return child.isAlive() && CareApproach.dry(child)
                && (child.waterDistress().phase() == WaterDistress.Phase.RECOVER
                        || child.waterDistress().closedWithin((long) PlayAboard.number("comfort_again"))
                        || child.life().temperature().cold());
    }

    @Override public String id() { return feed ? "feed_young" : "comfort_young"; }
    @Override public long deadline() { return started + (feed ? FEED : COMFORT); }
    @Override public boolean satisfied() { return done; }
    @Override public List<Method> methods() { return List.of(Plan.of(id(), this::derive)); }

    private List<Supplier<Step>> derive() {
        var hat = AquaticLife.riding(parent);
        if (hat == null || !child.isAlive() || child.getVehicle() != hat) return null;
        if (feed && parent.family().carrying().isEmpty()) {
            var larder = HullLarder.of(hat);
            var portion = larder == null ? null : larder.source(hat, parent, one -> child.life().canReceiveCareFood(one), "feed");
            return portion == null ? null : Provision.reach(new Pick(portion, parent.family()::holdCareFood));
        }
        return List.of(() -> new Step.Do(new Contact(hat)));
    }

    /** A feeding that did not hand the food over puts the portion she took back into her hold, if the stores have capacity. */
    @Override public void ended(IntentRunner.Result result) {
        parent.careApproach().cancel();
        if (!feed) { if (done) settled.run(); return; }
        if (done || !parent.isAlive()) return;
        var hat = AquaticLife.riding(parent);
        var larder = HullLarder.of(hat);
        var held = parent.family().carrying();
        if (held.isEmpty()) return;
        if (larder != null && parent.family().putBackCareFood(one -> larder.keep(hat, one, parent)))
            GameplayLog.event(parent, "aquatic", "feed_young put back item={} child={} result={}", held.getItem(), child.getUUID(), result);
        else if (parent.family().putBackCareFood(one -> ItemContact.release(parent, one, 20) != null))
            GameplayLog.event(parent, "aquatic", "feed_young released item={} child={} result={}", held.getItem(), child.getUUID(), result);
    }

    /** The rider stays on her own floor. The receiver's goal walks to her. */
    final class Contact implements Action {
        private final PlacedHatEntity floor;
        private long startedAt, end;
        private String clip;
        /** The food is through: she stays with the young to the end of the act. */
        private boolean handed;

        Contact(PlacedHatEntity floor) { this.floor = floor; }
        @Override public String id() { return Care.this.id(); }
        @Override public Feasibility check(YukkuriEntity body) { return Feasibility.pass(); }
        @Override public void start(YukkuriEntity body) {
            startedAt = parent.level().getGameTime();
            if (feed && child.family().needsMash() && !InfantFood.isMash(parent.family().carrying())) {
                clip = Behaviors.FAMILY_CHEW;
                end = deadline();
            } else meet();
        }
        private void meet() {
            clip = Behaviors.BOAT_DRIFT;
            startedAt = parent.level().getGameTime();
            end = Math.min(deadline(), startedAt + CONTACT);
        }
        @Override public MotionPose pose() { return new MotionPose(clip, startedAt, true); }
        @Override public Progress tick(YukkuriEntity body) {
            long left = end - parent.level().getGameTime();
            if (parent.getVehicle() != floor || child.getVehicle() != floor || !child.isAlive())
                return Outcome.of(Reason.TARGET_MOVED, 0, "left_floor");
            if (left < 0) return Outcome.of(Reason.NO_CONTACT, 0, "contact_timeout");
            var meeting = parent.careApproach();
            // What the act itself takes is not time without a contact.
            if (meeting.acting()) end = Math.min(deadline(), parent.level().getGameTime() + CONTACT);
            if (handed) {
                meeting.hold();
                done = meeting.actOver();
            } else if (feed) {
                switch (parent.family().serve(child)) {
                    case READY -> meet();
                    case REFUSED -> { return Outcome.of(Reason.NO_CONTACT, 0, "meal_refused"); }
                    case HANDED -> {
                        handed = true;
                        GameplayLog.event(parent, "aquatic", "feed_young handed child={} nutrition={}", child.getUUID(), Math.round(child.life().nutrition()));
                    }
                    default -> { }
                }
            } else {
                if (meeting.tick(child, CareAct.Work.RUB) == CareApproach.Result.FAILED)
                    return Outcome.of(Reason.NO_CONTACT, 0, "comfort_refused");
                if (meeting.contactTicks() == 10) {
                    Performances.play(parent, "joy.care_nuzzle", Facts.of("nuzzle_comfort_child"));
                    Performances.play(child, "joy.care_answer", Facts.of("care_answer"));
                }
                if (meeting.acting() && meeting.actOver()) {
                    done = true;
                    child.mind().soothe(4, "care_nuzzle");
                    parent.mind().soothe(2, "care_nuzzle");
                    GameplayLog.event(parent, "aquatic", "comfort_young done child={}", child.getUUID());
                }
            }
            // The motor drops an action whose measure stands still: the time left for all of it runs down, that for a contact does not in an act.
            return done ? new Outcome.Done(id()) : new Running(deadline() - parent.level().getGameTime(), TravelMode.PASS);
        }
    }
}
