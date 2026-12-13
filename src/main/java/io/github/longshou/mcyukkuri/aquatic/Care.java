package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceTier;
import io.github.longshou.mcyukkuri.family.FamilyFeedingContact;
import io.github.longshou.mcyukkuri.family.CareApproach;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.family.BraidFetch;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.life.InfantFood;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.WaterDistress;
import io.github.longshou.mcyukkuri.motor.action.Pick;
import io.github.longshou.mcyukkuri.motor.action.Release;
import io.github.longshou.mcyukkuri.motor.surface.SeatTarget;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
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
 *       ({@code boat_nuzzle}).</li>
 * </ul>
 */
final class Care implements Intent {
    /** The longest feeding and comfort (ticks); how long a contact may take to come about; the nuzzle's length. */
    private static final int FEED = 900, COMFORT = 400, CONTACT = 160, NUZZLE = 120;

    private final YukkuriEntity parent, child;
    private final boolean feed;
    private final Runnable settled;
    private final long started;
    private long chewEnd;
    private int contact;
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
        return child.family().stage() == FamilyLife.Stage.BABY && PlayAboard.onBrim(child, hat)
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
        @Override public Commitment commitment() { return Commitment.HARD; }
        @Override public boolean satisfied() { return release.released(); }
        @Override public List<Method> methods() { return List.of(Plan.of(id(), this::derive)); }
        private List<Supplier<Step>> derive() {
            if (lowering) {
                // the braid takes the head rider down (Grab from the head), then sets it on the cabin floor
                var steps = new ArrayList<>(BraidFetch.lift(parent, child, hat));
                steps.add(() -> new Step.Do(release));
                return steps;
            }
            if (hat != null && child.getVehicle() != parent) return BraidFetch.lift(parent, child, hat);
            return List.of(() -> new Step.Do(release));
        }
        @Override public void ended(IntentRunner.Result result) {
            if (child.getVehicle() == parent && ParentCarry.hold(parent, child) != ParentCarry.Hold.HEAD)
                parent.family().carry().finish(child, id() + "_ended");
            GameplayLog.event(parent, "aquatic", "care transfer end kind={} child={} result={} released={} ground={} head={}",
                    id(), child.getUUID(), result, release.released(), SurfaceApproach.supportedGround(child, child.position()),
                    child.getVehicle() == parent && ParentCarry.hold(parent, child) == ParentCarry.Hold.HEAD);
        }
    }

    /** Called by the care owner's goal; the receiver's own goal performs its approach. */
    CareApproach.Result tick() {
        return parent.careApproach().tick(child, CareApproach.Kind.FEED);
    }

    /** Its care is due now: hungry, and unable to eat by itself (fed by her), or gasping after the water (comforted). */
    static boolean hungry(YukkuriEntity parent, YukkuriEntity child) {
        return child.isAlive() && parent.family().caresFor(child) && !child.family().canEatIndependently() && child.life().canReceiveCareFood()
                && parent.careApproach().mayTry(child)
                && (!child.childhood().firstMealDone() || child.life().nutrition() < parent.life().nutrition() - parent.species().traits().dote());
    }

    /** Gasping after the water (or its incident closed a moment ago and it has dried enough to be nuzzled), or cold:
     *  the young she comforts. */
    static boolean upset(YukkuriEntity child) {
        return child.isAlive() && (child.waterDistress().phase() == WaterDistress.Phase.RECOVER
                || child.waterDistress().closedWithin((long) PlayAboard.number("comfort_again")) && CareApproach.dry(child)
                || child.life().temperature().cold());
    }

    @Override public String id() { return feed ? "feed_young" : "comfort_young"; }
    @Override public long deadline() { return started + (feed ? FEED : COMFORT); }
    @Override public boolean satisfied() { return done; }
    @Override public List<Method> methods() { return List.of(Plan.of(id(), this::derive)); }

    private List<Supplier<Step>> derive() {
        var hat = AquaticLife.riding(parent);
        if (hat == null || !child.isAlive() || child.getVehicle() != hat) return null;
        contact = 0;
        if (!feed) return mouthToMouth(Behaviors.BOAT_NUZZLE, NUZZLE + CONTACT, this::nuzzled);
        var held = parent.family().carrying();
        if (held.isEmpty()) {
            var larder = HullLarder.of(hat);
            var portion = larder == null ? null : larder.source(hat, parent, one -> child.life().canReceiveCareFood(one), "feed");
            return portion == null ? null : Provision.reach(new Pick(portion, parent.family()::holdCareFood));
        }
        if (child.family().needsMash() && !InfantFood.isMash(held)) {
            if (chewEnd == 0) chewEnd = parent.level().getGameTime() + FamilyLife.CHEW_TICKS;
            return List.of(() -> new Step.Wait(this::chewed, FamilyLife.CHEW_TICKS + 5, Behaviors.FAMILY_CHEW));
        }
        return mouthToMouth(Behaviors.BOAT_FEED_YOUNG, CONTACT, this::handed);
    }

    /** A feeding that did not hand the food over puts the portion she took back into her hold, if the stores have capacity. */
    @Override public void ended(IntentRunner.Result result) {
        parent.careApproach().cancel();
        if (!feed) settled.run();
        if (!feed || done) return;
        var hat = AquaticLife.riding(parent);
        var larder = HullLarder.of(hat);
        var held = parent.family().carrying();
        if (larder != null && !held.isEmpty() && parent.family().putBackCareFood(one -> larder.keep(hat, one, parent)))
            GameplayLog.event(parent, "aquatic", "feed_young put back item={} child={} result={}", held.getItem(), child.getUUID(), result);
    }

    /** Chewing done: the held portion becomes mash (its form only). */
    private boolean chewed() {
        if (parent.level().getGameTime() < chewEnd) return false;
        parent.family().chewCareFood(child);
        chewEnd = 0;
        return true;
    }

    /** Their mouths have met for the contact time: the held portion passes into its meal. */
    private boolean handed() {
        if (!meet()) return false;
        done = parent.family().handCareFood(child);
        if (done) GameplayLog.event(parent, "aquatic", "feed_young handed child={} nutrition={}", child.getUUID(), Math.round(child.life().nutrition()));
        return done;
    }

    private boolean nuzzled() {
        if (!FamilyFeedingContact.mouthsMeet(parent, child)) { contact = 0; return false; }
        if (++contact == 10) { Performances.play(parent, "joy.care_nuzzle", Facts.of("nuzzle")); Performances.play(child, "joy.care_answer", Facts.of("caregiver")); }
        if (contact < NUZZLE) return false;
        GameplayLog.event(parent, "aquatic", "comfort_young done child={}", child.getUUID());
        return done = true;
    }

    /** Each tick of the wait: both look at each other; true once their mouths have met for the feeding's contact time. */
    private boolean meet() {
        parent.getLookControl().setLookAt(child, 30, 30);
        child.getLookControl().setLookAt(parent, 30, 30);
        contact = FamilyFeedingContact.mouthsMeet(parent, child) ? contact + 1 : 0;
        return contact >= FamilyFeedingContact.REQUIRED_CONTACT_TICKS;
    }

    /** Contact is observed by the bounded wait; approach belongs to the two actors' goals. */
    private List<Supplier<Step>> mouthToMouth(String clip, int ticks, BooleanSupplier until) {
        return List.of(() -> new Step.Wait(until, ticks, clip));
    }
}
