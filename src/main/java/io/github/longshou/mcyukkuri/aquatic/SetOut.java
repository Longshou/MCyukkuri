package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.headwear.HullBounds;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.dialogue.ReactionSpeech;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.Headcount;
import io.github.longshou.mcyukkuri.family.BraidFetch;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.headwear.HatProp;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.headwear.HatScale;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Grab;
import io.github.longshou.mcyukkuri.motor.action.Pick;
import io.github.longshou.mcyukkuri.motor.action.PlaceProp;
import io.github.longshou.mcyukkuri.motor.action.Release;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Setting out (出航; SOFT, with only the short fragile boarding-to-seated stretch HARD against ordinary wants; danger, rescue, birth and missing-child checks always preempt immediately): with her stick (tucked in the hat, or
 * one picked up nearby, lying or afloat beside the bank; with none in reach she sets out without) she walks to a bank edge beside
 * calm water with room for the hull (the nearest one carrying a hull within {@link Waters#FAR} blocks when none is within berth
 * reach, calling for the young that follow on their own between strides of a few blocks), sets her hat down on the water
 * ({@code PlaceProp} in water mode, {@code hat_off_self_aq}), and the family gets aboard: a young that hops boards by its own
 * {@code board_parent} desire. A young ashore that cannot get to the water by itself is lifted by the shared Grab (the hold it
 * picks) and carried to that shore; she sets it down at the berth stand before she places the hat, and picks it up again from the
 * near brim and seats it after reaching her own seat.
 * Sleeping young, those in the water, those without a seat and those her load rule keeps off the hull stay behind; a failed
 * fetch ends this setting out. She gathers responsive young at the bank first; any child she cannot account for is handled by
 * the competing {@code count_young} offer in {@link AquaticGoal} (never nested here), and every child she goes without is written
 * to her headcount when she sets out.
 * The hat is set down at a dry stand with her own hop reach to its brim, and she approaches a wandering child on foot before lifting it.
 */
final class SetOut implements Intent {
    /** The whole setting out (the walk to a far shore included), the post-launch boarding call, and the longer bank gather (ticks). */
    private static final int DEADLINE = 6000, WAIT_YOUNG = 300, GATHER_YOUNG = WAIT_YOUNG * 4;
    /** The longest stretch (blocks) she walks toward a far shore before she waits for her young. */
    private static final double STRIDE = 6;
    /** How far under her limit a read of the hull with the last child counts as near it (a ratio). */
    private static final double NEAR = .10;
    /** Farther than this (blocks) from the nearest it came to the hull a young is seen to walk off, not to turn or be nudged. */
    private static final double TURNED_BACK = 1;

    private final YukkuriEntity owner;
    private final long started;
    private final Set<UUID> sticks = new HashSet<>();
    /** The young she already hesitated before this setting out. */
    private final Set<UUID> paused = new HashSet<>();
    /** The far shores she already walked to this setting out (the berth was still none there): not chosen again. */
    private final Set<BlockPos> shores = new HashSet<>();
    /** End of the one bounded boarding wait afloat, or zero before she starts waiting aboard. */
    private long boardWaitUntil;
    /** End of the one bounded grace for an awaited young already on its way aboard (walking to the stand or mid-hop), or zero. */
    private long boardingUntil;
    /** The nearest each young she saw on its way aboard has come to the hull. */
    private final Map<UUID, Double> approached = new HashMap<>();
    /** End of the one gather call, or zero when no gather wait is running. */
    private long gatherUntil;
    /** The young the shared family call runs for now, or null when no call does. */
    private UUID called;
    /** The young she already called this setting out: one call is her try, answered or not, so no round is repeated. */
    private final Set<UUID> callTried = new HashSet<>();
    /** The far shore she is heading for, or null. */
    private Waters.Edge heading;
    /** The young she already called to lift this setting out: one that did not come, or was let go on the way, is led from then on. */
    private final Set<UUID> asked = new HashSet<>();
    private final Ferry.Beckoning beckoning = new Ferry.Beckoning();
    /** Spent gathering and boarding efforts. These never exclude a child from the count. */
    private final Map<UUID, String> attempts = new LinkedHashMap<>();
    /** Told the young her hull newly left ashore (the account of every child she leaves is her headcount's own). */
    private final Consumer<Map<UUID, String>> left;
    /** The bank gather call is over for this outing; the current departure checkpoint found a gap ready for the competing count_young offer;
     *  the bank, aboard and post-wait count checkpoints each run at most once per setting out (preserved across the Count handoff). */
    private boolean gatherDone, countReady, countedAshore, countedAboard, countedAfterWait;
    /** End of the one bounded wait for a young getting ready to convoy, or zero before she first sees one. */
    private long convoyUntil;

    SetOut(YukkuriEntity owner, Consumer<Map<UUID, String>> left) {
        this(owner, left, false, false, false);
    }

    SetOut(YukkuriEntity owner, Consumer<Map<UUID, String>> left, boolean countedAshore, boolean countedAboard, boolean countedAfterWait) {
        this.owner = owner;
        this.started = owner.level().getGameTime();
        this.left = left;
        this.countedAshore = countedAshore;
        this.countedAboard = countedAboard;
        this.countedAfterWait = countedAfterWait;
    }

    @Override public String id() { return "set_out"; }
    @Override public long deadline() { return started + DEADLINE; }
    @Override public Commitment commitment() {
        var hat = AquaticLife.hat(owner);
        // Only the short fragile physical stretch from boarding the hat until seated is HARD; the rest of departure stays SOFT.
        // Urgent offers (dangers, rescue, birth, departure count) still preempt HARD immediately.
        if (hat != null && AquaticLife.aboard(owner, hat) && !hat.settled(owner)) return Commitment.HARD;
        return Commitment.SOFT;
    }
    /** The birth's own lead forbids a departure once labour is due ashore, and a newborn asleep on the bank holds her there: the departure
     *  ends at its next interruptible boundary. */
    @Override public boolean valid() { return !owner.family().shoreBirthDue() && !newbornAsleepAshore(owner); }

    /** A newborn she would take along sleeps on the bank in her sight, and she sees no other parent of it ashore. She does not cast off
     *  from it, whether it dozed off before or after she stepped aboard: she waits ashore until it wakes. */
    static boolean newbornAsleepAshore(YukkuriEntity owner) {
        var hat = AquaticLife.hat(owner);
        var headcount = owner.family().headcount();
        return headcount.perceivedNow().stream().anyMatch(y -> y.childhood().isNewborn() && y.life().isSleeping() && AquaticLife.ashore(y)
                && headcount.account(y.getUUID()) == Headcount.Account.NONE && !headcount.stayingHere(y.getUUID())
                && (hat == null || hat.loadRefusal(owner, y) == null) && !otherParentAshore(owner, y));
    }

    private static boolean otherParentAshore(YukkuriEntity owner, YukkuriEntity young) {
        var level = (ServerLevel) owner.level();
        for (var id : young.family().caregiverIds())
            if (id != null && !id.equals(owner.getUUID()) && level.getEntity(id) instanceof YukkuriEntity p
                    && p.isAlive() && AquaticLife.ashore(p) && Senses.sees(owner, p)) return true;
        return false;
    }

    @Override public boolean satisfied() {
        var hat = AquaticLife.hat(owner);
        if (!AquaticLife.afloat(hat) || !hat.settled(owner) || AquaticLife.carried(owner) != null
                || owner.family().headcount().seekingAny() || owner.family().headcount().departureDue() || newbornAsleepAshore(owner)) return false;
        var awaited = awaitedYoung(hat);
        return awaited.stream().allMatch(y -> hat.settled(y) || staying(y) != null)
                && awaited.stream().noneMatch(y -> expecting(y, hat));
    }

    /** Her young she perceives now or remembers being nearby, omitting any already left for
     *  good or confirmed at home — never reads an unseen child's live position. */
    private List<YukkuriEntity> awaitedYoung(PlacedHatEntity hat) {
        var headcount = owner.family().headcount();
        var seen = new LinkedHashSet<YukkuriEntity>();
        if (hat != null) {
            for (var p : hat.getPassengers())
                if (p instanceof YukkuriEntity y && y.isAlive() && !y.family().adult() && owner.family().careParentOf(y)) seen.add(y);
        }
        for (var p : owner.getPassengers())
            if (p instanceof YukkuriEntity y && y.isAlive() && !y.family().adult() && owner.family().careParentOf(y)) seen.add(y);
        for (var y : headcount.awaited())
            if (!settledAway(headcount, y)) seen.add(y);
        return List.copyOf(seen);
    }

    /** Already accounted for elsewhere by her headcount (left for good or confirmed at home): no longer awaited on this departure. */
    private static boolean settledAway(Headcount headcount, YukkuriEntity y) {
        var account = headcount.account(y.getUUID());
        return account == Headcount.Account.LEFT_FINAL || account == Headcount.Account.HOME;
    }

    /** Why this young stays ashore now, or null. */
    private String staying(YukkuriEntity y) {
        var headcount = owner.family().headcount();
        boolean perceived = headcount.perceivesNow(y);
        // a young that sails and chose its own hat alongside is on the water beside her, not left: she sees or hears it paddling
        var hat = AquaticLife.hat(owner);
        if (hat != null && perceived && Convoy.alongside(y, hat)) return "convoy";
        // a young she perceives already riding or carried by its other care-parent is with that parent, not left ashore
        if (perceived && withOtherParent(y, hat)) return "other_parent";
        var own = ownReason(y);
        if (own != null) return own;
        if (perceived) {
            if (y.life().isSleeping()) return "asleep";
            if (y.isInWaterOrBubble()) return "in_water";
        }
        return attempts.get(y.getUUID());
    }

    /** Whether {@code y} is riding another care-parent's hat or carried by another care-parent (visible physical ride, not private intent). */
    private boolean withOtherParent(YukkuriEntity y, PlacedHatEntity hat) {
        var vehicle = y.getVehicle();
        if (vehicle instanceof PlacedHatEntity other && other != hat) {
            var captain = other.owner();
            return captain != null && captain != owner && captain.family().careParentOf(y);
        }
        return vehicle instanceof YukkuriEntity carrier && carrier != owner && carrier.family().careParentOf(y);
    }

    /** The reasons that are hers: her own hull and load rule and what she decided or recorded herself, none read from the state of a
     *  child she has not perceived. */
    private String ownReason(YukkuriEntity y) {
        var hat = AquaticLife.hat(owner);
        var headcount = owner.family().headcount();
        if (headcount.stayingHere(y.getUUID())) return "ferry_stay";
        // one her own load rule would not put aboard (with what she brings herself) stays with the family ashore
        if (headcount.perceivesNow(y) && AquaticLife.afloat(hat) && !AquaticLife.aboard(y, hat) && hat.loadRefusal(owner, y) != null) return "hull_full";
        if (headcount.perceivesNow(y) && hat != null && hat.settled(owner) && !AquaticLife.aboard(y, hat) && hat.restSpot(y) == null) return "no_room";
        // one she sees getting its own hat ready to paddle out with her (on the bank, placing it, boarding it) is on its way: she gives it
        // a bounded time before she casts off, and then it is one that did not come
        if (hat != null && expecting(y, hat)) return "convoy";
        // one she decided to go and find stays where it is until she does; one she left on purpose is not gathered again
        if (headcount.seeking(y.getUUID())) return "searching";
        var account = headcount.account(y.getUUID());
        return account == Headcount.Account.HOME ? "at_home"
                : account == Headcount.Account.LEFT_RETURN || account == Headcount.Account.LEFT_FINAL ? "left" : null;
    }

    /** She stands on safe dry ground in fair weather while a child she left meaning to return for is away across the water, and her
     *  hull cannot take that child with the children who are with her: those she perceives on this bank stay here. */
    private boolean stayForFerry(YukkuriEntity y, Headcount headcount) {
        if (!AquaticLife.ashore(owner) || !headcount.perceivesNow(y) || !AquaticLife.ashore(y)
                || owner.isPanicking() || AquaticLife.rain(owner)) return false;
        var hat = AquaticLife.hat(owner);
        var away = toFetch(headcount, hat);
        if (away.isEmpty()) return false;
        var all = new ArrayList<UUID>();
        for (var child : headcount.withHer())
            if (!(headcount.perceivesNow(child) && withOtherParent(child, hat))) all.add(child.getUUID());
        for (var child : away) if (!all.contains(child)) all.add(child);
        return all.contains(y.getUUID()) && !away.contains(y.getUUID())
                && !PlacedHatEntity.estimate(owner, HullPresentation.number("load_warning"), HatScale.of(owner) / HullBounds.SCALE,
                        all, all.stream().map(headcount::knownSize).toList()).accepts();
    }

    private List<UUID> toFetch(Headcount count, PlacedHatEntity hat) {
        var away = new ArrayList<>(count.away());
        for (var child : count.perceivedNow()) if (withOtherParent(child, hat)) away.remove(child.getUUID());
        return away;
    }

    /** An awaited young she sees on its way aboard: hopping onto this hull, walking to it, or standing within its hop of the hull after
     *  such a walk (the turn at the brink). One that lies down, was told to wait or walks back from the nearest it came has given up. */
    private boolean boarding(YukkuriEntity y, PlacedHatEntity hat) {
        if (hat.settled(y) || !owner.family().headcount().perceivesNow(y) || staying(y) != null) return false;
        double gap = y.position().subtract(hat.position()).horizontalDistance() - hat.getBbWidth() / 2;
        if (!AquaticLife.headingTo(y, hat) && !(approached.containsKey(y.getUUID()) && gap <= BodyAbility.of(y).hopReach())) return false;
        return gap <= approached.merge(y.getUUID(), gap, Math::min) + TURNED_BACK;
    }

    /** A young she sees setting down its own hat, or recently heard announce its convoy call for this hull, within one bounded wait. */
    private boolean expecting(YukkuriEntity y, PlacedHatEntity hat) {
        var headcount = owner.family().headcount();
        boolean perceived = headcount.perceivesNow(y);
        if (perceived && Convoy.alongside(y, hat)) return false;
        var own = AquaticLife.hat(y);
        boolean ownPlaced = perceived && own != null && own != hat && !y.isInWaterOrBubble() && !y.life().isSleeping();
        if (!ownPlaced && !headcount.heardConvoyFor(y.getUUID(), hat.getUUID())) return false;
        long now = owner.level().getGameTime();
        if (convoyUntil == 0) convoyUntil = now + WAIT_YOUNG;
        return now < convoyUntil;
    }

    /** Only a hull too full for the child is a reason she means to come back for it (its load changes when the hull empties); a child
     *  asleep, in the water, without a seat or that did not come is left, and what it does next is its own evidence. */
    private static boolean returns(String reason) { return "hull_full".equals(reason) || "ferry_stay".equals(reason); }

    boolean countReady() { return countReady; }
    boolean countedAshore() { return countedAshore; }
    boolean countedAboard() { return countedAboard; }
    boolean countedAfterWait() { return countedAfterWait; }

    /** Updates perception, issues any due ferry stay order ashore, and yields to the competing {@code count_young} offer when a gap opens. */
    private List<Supplier<Step>> yieldForCountOrOrder() {
        var headcount = owner.family().headcount();
        headcount.look();
        headcount.meet();
        if (headcount.departureDue()) {
            countReady = true;
            owner.drive().urgent();
            return List.of(() -> new Step.Wait(() -> !headcount.departureDue(), 60, owner.isPassenger() ? Behaviors.BOAT_DRIFT : null));
        }
        headcount.atDeparture();
        countReady = false;
        if (AquaticLife.ashore(owner)) {
            for (var child : headcount.perceivedNow()) {
                if (!headcount.stayingHere(child.getUUID()) && stayForFerry(child, headcount))
                    return List.of(() -> ferryOrder(child, headcount));
            }
        }
        return null;
    }

    /** Take a single speaking turn, then count again before lifting anyone or giving the next order. */
    private Step ferryOrder(YukkuriEntity child, Headcount count) {
        boolean[] asked = {false};
        return new Step.Wait(() -> {
            if (!stayForFerry(child, count)) return true;
            if (asked[0]) return count.stayingHere(child.getUUID());
            if (owner.nextSpeech(2) > owner.level().getGameTime()) return false;
            asked[0] = true;
            var at = child.blockPosition();
            owner.speakResolved(ReactionSpeech.leftAshore(false, false, false), 2, spoken -> {
                if (!spoken) return;
                count.tellStay(child.getUUID(), at);
                child.family().hearWait(owner, false, false, false);
            });
            return count.stayingHere(child.getUUID());
        }, WAIT_YOUNG, Behaviors.BOAT_CALL);
    }

    /** A boarding hop that lands short of the seat but on the hull (a hull moored tight to the bank) ends blocked for lack of support
     *  with her aboard on the brim: the launch derives again from where she is, which seats her, instead of giving the way up. */
    @Override public List<Method> methods() {
        var retry = Set.of(Reason.NO_PROGRESS, Reason.NO_CONTACT, Reason.TOO_FAR, Reason.TARGET_MOVED, Reason.NO_SUPPORT);
        return List.of(
                new Plan("launch", Feasibility::pass, retry, () -> derive(true)),
                new Plan("launch_no_stick", () -> sticks.isEmpty() ? Feasibility.of(Reason.NO_PROGRESS, 0, "no_stick_tried") : Feasibility.pass(),
                        Set.of(), () -> derive(false)));
    }

    @Override public void ended(IntentRunner.Result result) {
        endCall();
        var held = AquaticLife.carried(owner);
        // what an unfinished carry still holds goes to the carry's own set-down
        if (result != IntentRunner.Result.DONE && held != null) owner.family().carry().finish(held, id() + "_ended");
        if (result != IntentRunner.Result.DONE) return;
        var hat = AquaticLife.hat(owner);
        var stayed = new LinkedHashMap<UUID, String>();
        var young = awaitedYoung(hat);
        var aboard = new ArrayList<UUID>();
        for (var y : young) {
            if (AquaticLife.aboard(y, hat)) { aboard.add(y.getUUID()); continue; }
            var count = owner.family().headcount();
            if (!count.perceivesNow(y) && !count.stayingHere(y.getUUID())) continue;
            String why = staying(y);
            if ("other_parent".equals(why)) continue;
            stayed.put(y.getUUID(), why);
        }
        GameplayLog.event(owner, "aquatic", "set_out complete hat={} aboard={}/{} children={}", hat.getUUID(), aboard.size(),
                young.size(), aboard);
        // Only actual boarding decisions can leave a child here. An unnamed gap stays unnamed.
        var newly = new LinkedHashMap<UUID, String>();
        var headcount = owner.family().headcount();
        // Every child on this bank is aboard or told to wait here, and one she left meaning to come back for waits across the water: that
        // one is what she sets out for, and she goes to it now (her pull to it no longer waits on the time since she left it).
        var away = toFetch(headcount, hat);
        if (!away.isEmpty() && young.stream().allMatch(y -> AquaticLife.aboard(y, hat) || "other_parent".equals(staying(y))
                || away.contains(y.getUUID()) || "ferry_stay".equals(stayed.get(y.getUUID())))) {
            for (var id : away) headcount.seek(id);
            GameplayLog.event(owner, "aquatic", "set_out fetch children={}", away);
        }
        for (var y : young) {
            if (!stayed.containsKey(y.getUUID()) || headcount.account(y.getUUID()) != Headcount.Account.NONE) continue;
            String why = stayed.get(y.getUUID());
            if (why == null) why = "did_not_board";
            if ("searching".equals(why) || "convoy".equals(why)) continue;
            headcount.leave(y.getUUID(), why, returns(why));
            newly.put(y.getUUID(), why);
        }
        if (stayed.isEmpty()) return;
        GameplayLog.event(owner, "aquatic", "set_out left_ashore={}", stayed);
        left.accept(newly);
    }

    private List<Supplier<Step>> derive(boolean takeStick) {
        var hat = AquaticLife.hat(owner);
        if (takeStick && hat == null && !AquaticLife.stick(owner)) {
            var stick = Waters.stick(owner, 10, true);
            if (stick != null && sticks.add(stick.getUUID())) return fetch(owner, stick);
        }
        // her hat knocked off or lost mid set-out: nothing left to set down, so the drive offers her own hat back
        if (hat == null && !owner.life().custody().worn()) {
            GameplayLog.event(owner, "aquatic", "set_out ended reason=hat_gone");
            return null;
        }
        if (hat == null) {
            var fetch = dependentAshore(hat);
            var edge = Waters.berth(owner);
            if (edge == null) {
                heading = nextFarShore(owner, shores, heading);
                if (heading != null) {
                    var carriable = carriable(y -> true);
                    return carriable != null ? lift(carriable, heading) : toShore(heading);
                }
            }
            if (edge != null && gatherUntil == 0 && !fetch.isEmpty() && !gatherDone) {
                GameplayLog.event(owner, "aquatic", "set_out gather start children={}", fetch.stream()
                        .map(y -> y.getUUID() + "@" + GameplayLog.at(y.position())).toList());
                var stand = Waters.boardingStand(edge, owner);
                var lookAt = fetch.getFirst().position();
                var steps = new ArrayList<Supplier<Step>>();
                steps.add(() -> SurfaceApproach.arrived(owner, stand) ? null : new Step.Do(new Walk(stand)));
                steps.add(() -> new Step.Do(new Face(SurfaceApproach.yaw(owner.position(), lookAt))));
                steps.add(() -> {
                    gatherUntil = owner.level().getGameTime() + GATHER_YOUNG;
                    return null;
                });
                steps.addAll(gatherCall(this::gatherOver, () -> dependentAshore(AquaticLife.hat(owner))));
                return steps;
            }
            if (edge != null && gatherUntil != 0) {
                if (!gatherOver()) return gatherCall(this::gatherOver, () -> dependentAshore(AquaticLife.hat(owner)));
                // One that has not come, or that she went to and that would not keep up with her back to the berth, is carried there.
                double back = owner.position().distanceTo(Waters.boardingStand(edge, owner));
                var carriable = carriable(y -> !gathered(y) || owner.family().carry().fallsBehind(y, back));
                if (carriable != null) return lift(carriable, edge);
                boolean ready = gathered();
                for (var y : fetch) if (!gathered(y) && !BraidFetch.withinReach(owner, y)) {
                    attempts.put(y.getUUID(), "did_not_gather");
                    GameplayLog.event(owner, "aquatic", "set_out gather missed child={} at={} reason=did_not_gather", y.getUUID(), GameplayLog.at(y.position()));
                }
                gatherUntil = 0;
                gatherDone = true;
                if (ready) GameplayLog.event(owner, "aquatic", "set_out gathered children={}", fetch.stream()
                        .map(y -> y.getUUID() + "@" + GameplayLog.at(y.position())).toList());
            }
            // Before the hat goes down: issue any due ferry stay order and yield if a missing child needs the competing count_young offer.
            if (edge != null && !countedAshore) {
                var check = yieldForCountOrOrder();
                if (check != null) return check;
                if (owner.family().headcount().seekingAny()) return null;
                countedAshore = true;
            }
            return place(owner);
        }
        if (!AquaticLife.afloat(hat)) return null;
        var held = AquaticLife.carried(owner);
        if (held != null) {
            if (!AquaticLife.aboard(owner, hat)) return Ferry.hopAboard(owner, hat, beckoning);
            return List.of(() -> new Step.Do(owner.family().carry().transfer(hat, new Release(held, hat))));
        }
        // A hull the landing left moored at this bank is still the hull she is about to sit in: children who stay with the
        // food are told where they stand before she steps aboard (from the brim she is no longer ashore to read it).
        if (AquaticLife.ashore(owner) && !countedAshore) {
            var check = yieldForCountOrOrder();
            if (check != null) return check;
            if (owner.family().headcount().seekingAny()) return null;
            countedAshore = true;
        }
        var dependent = dependentAshore(hat);
        if (!dependent.isEmpty()) return load(hat, dependent);
        if (!hat.settled(owner)) return Ferry.hopAboard(owner, hat, beckoning);
        if (!countedAboard) {
            var checkAboard = yieldForCountOrOrder();
            if (checkAboard != null) {
                if (countReady) countedAboard = true;
                return checkAboard;
            }
            if (owner.family().headcount().seekingAny()) return null;
            countedAboard = true;
        }
        if (satisfied()) return List.of(() -> new Step.Wait(() -> true, 1, null));
        if (!countedAfterWait) {
            long now = owner.level().getGameTime();
            if (boardWaitUntil == 0) boardWaitUntil = now + WAIT_YOUNG;
            if (now < boardWaitUntil) {
                // A child can see one parent's departing hull and miss the other parent's moored one.
                // Invite visible stragglers during the same boarding wait, once each, as on the bank.
                BooleanSupplier over = () -> satisfied() || !dependentAshore(hat).isEmpty()
                        || owner.level().getGameTime() >= boardWaitUntil;
                return gatherCall(over, () -> owner.family().headcount().perceivedNow().stream()
                        .filter(y -> AquaticLife.ashore(y) && staying(y) == null).toList());
            }
            var awaited = awaitedYoung(hat);
            // Never pull the hull out from under an awaited child already on its way aboard (walking to the stand or mid-hop):
            // one bounded grace covers its approach, the turn at the brink between the walk and the hop included.
            if (awaited.stream().anyMatch(y -> boarding(y, hat))) {
                if (boardingUntil == 0) boardingUntil = now + WAIT_YOUNG;
                if (now < boardingUntil) {
                    long left = Math.max(1, boardingUntil - now);
                    return List.of(() -> new Step.Wait(() -> satisfied() || !dependentAshore(hat).isEmpty()
                            || awaitedYoung(hat).stream().noneMatch(y -> boarding(y, hat))
                            || owner.level().getGameTime() >= boardingUntil, (int) left + 20, Behaviors.BOAT_DRIFT));
                }
            }
            // The boarding wait elapsed: if a remembered nearby child dropped out of sight, yield to the competing count_young offer.
            var afterWait = yieldForCountOrOrder();
            if (afterWait != null) {
                if (countReady) countedAfterWait = true;
                return afterWait;
            }
            if (owner.family().headcount().seekingAny()) return null;
            countedAfterWait = true;
        }
        long now = owner.level().getGameTime();
        // The look can reveal a dependent that could never take the hop on its own.
        dependent = dependentAshore(hat);
        if (!dependent.isEmpty()) return load(hat, dependent);
        var awaited = awaitedYoung(hat);
        for (var y : awaited)
            if (owner.family().headcount().perceivesNow(y) && AquaticLife.jumper(y)
                    && !AquaticLife.aboard(y, hat) && staying(y) == null) attempts.put(y.getUUID(), "did_not_board");
        if (awaited.stream().anyMatch(y -> expecting(y, hat))) {
            long left = Math.max(1, convoyUntil - now);
            return List.of(() -> new Step.Wait(() -> satisfied() || owner.level().getGameTime() >= convoyUntil,
                    (int) left + 20, Behaviors.BOAT_DRIFT));
        }
        return List.of(() -> new Step.Wait(this::satisfied, 60, Behaviors.BOAT_DRIFT));
    }

    private List<Supplier<Step>> load(PlacedHatEntity hat, List<YukkuriEntity> dependent) {
        var pause = pauseBefore(hat, dependent);
        return pause != null ? pause : Ferry.loadFromBank(owner, hat, dependent.getFirst(), beckoning);
    }

    /** A careful parent (clever, timid) hesitates before she takes the last child aboard when her read of the hull with it is just under
     *  her limit: a glance at the hull, a glance at the child (20 to 40 ticks, once for that child this setting out). A careless one,
     *  or a hull she reads as comfortably light, does not. */
    private List<Supplier<Step>> pauseBefore(PlacedHatEntity hat, List<YukkuriEntity> dependent) {
        var child = dependent.getFirst();
        if (dependent.size() != 1 || paused.contains(child.getUUID())) return null;
        var t = owner.life().personality().temperament();
        double careful = .6 * t.clever() + .4 * t.timid();
        var read = hat.loadReadWith(owner, child);
        if (careful < .5 || !read.accepts() || read.perceived() < read.limit() - NEAR) return null;
        paused.add(child.getUUID());
        int ticks = 20 + (int) Math.round(40 * (careful - .5));
        long half = owner.level().getGameTime() + ticks / 2, end = owner.level().getGameTime() + ticks;
        GameplayLog.event(owner, "aquatic", "load hesitate child={} est={} limit={} ticks={}", child.getUUID(),
                String.format(Locale.ROOT, "%.3f", read.perceived()), String.format(Locale.ROOT, "%.3f", read.limit()), ticks);
        // A look at the hull and the child is a careful, not a sad one: no tears on a ferry load.
        var facts = Facts.of("load_hesitate").band(t.attached() >= .5 ? "attached" : "detached");
        Performances.play(owner, "fear.load_hesitate", facts);
        owner.beat("load_hesitate", "load_hesitate");
        var lookAt = child.getEyePosition();
        return List.of(() -> new Step.Wait(() -> {
                    owner.getLookControl().setLookAt(hat, 30, 30);
                    return owner.level().getGameTime() >= half;
                }, ticks + 20, Behaviors.CALL_LISTEN),
                () -> new Step.Wait(() -> {
                    owner.getLookControl().setLookAt(lookAt.x, lookAt.y, lookAt.z, 30, 30);
                    return owner.level().getGameTime() >= end;
                }, ticks + 20, Behaviors.CALL_LISTEN));
    }

    /** Launch and sit only; the parent runner consumes this result before rescue or family boarding continues. */
    static final class Launch implements Intent {
        private final YukkuriEntity owner;
        private final long deadline;
        /** Her hat afloat out of hop reach of every stand is drawn in with a braid paddling session, as a landing family does. */
        private final Ferry.Beckoning beckoning = new Ferry.Beckoning();

        /** A journey takes the stick within reach before the hat goes down; a rescue must not detour for one. */
        private final boolean fetchStick;
        private final Set<UUID> sticks = new HashSet<>();
        private final Set<BlockPos> shores = new HashSet<>();
        private Waters.Edge heading;

        Launch(YukkuriEntity owner, long deadline, boolean fetchStick) {
            this.owner = owner;
            this.deadline = deadline;
            this.fetchStick = fetchStick;
        }

        @Override public long deadline() { return deadline; }
        @Override public String id() { return "launch"; }
        @Override public Commitment commitment() { return Commitment.HARD; }
        @Override public boolean satisfied() {
            var hat = AquaticLife.hat(owner);
            return AquaticLife.afloat(hat) && hat.settled(owner);
        }
        @Override public List<Method> methods() { return List.of(Plan.of("launch", this::derive)); }
        private List<Supplier<Step>> derive() {
            var hat = AquaticLife.hat(owner);
            if (fetchStick && hat == null && !AquaticLife.stick(owner)) {
                var stick = Waters.stick(owner, 10, true);
                if (stick != null && sticks.add(stick.getUUID())) return fetch(owner, stick);
            }
            if (hat != null) return AquaticLife.afloat(hat) ? Ferry.hopAboard(owner, hat, beckoning) : null;
            if (!owner.life().custody().worn()) return null;
            // no berth here: walk to the nearest far shore that has one, as a full setting out does
            if (Waters.berth(owner) == null) {
                heading = nextFarShore(owner, shores, heading);
                if (heading != null) {
                    var stand = heading.stand(owner.getBbWidth());
                    return List.of(() -> SurfaceApproach.arrived(owner, stand) ? null : new Step.Do(new Walk(stand)));
                }
            }
            return place(owner);
        }
    }

    /** Advances toward a far shore when no berth lies within reach; records arrived stands without a berth in {@code shores}. */
    static Waters.Edge nextFarShore(YukkuriEntity owner, Set<BlockPos> shores, Waters.Edge current) {
        if (current != null && SurfaceApproach.arrived(owner, current.stand(owner.getBbWidth()))) {
            shores.add(current.stand());
            current = null;
        }
        return current != null ? current : Waters.farShore(owner, shores);
    }

    /** Sets her worn hat down at a berth she can hop aboard from. With none she does not call for a boat she is wearing: the
     *  setting out ends here (a later one looks for another shore). */
    private static List<Supplier<Step>> place(YukkuriEntity owner) {
        var edge = Waters.berth(owner);
        if (edge == null) {
            GameplayLog.limited(owner, "aquatic", "berth.none", 200, "berth none reason=no_launch_berth_with_hop_reach at={}", () -> new Object[]{
                        GameplayLog.at(owner.position())});
            return null;
        }
        GameplayLog.event(owner, "aquatic", "berth stand={} water={} yaw={}", edge.stand().toShortString(), edge.water().toShortString(), edge.yaw());
        var stand = Waters.boardingStand(edge, owner);
        return List.of(() -> SurfaceApproach.arrived(owner, stand) ? null : new Step.Do(new Walk(stand)),
                // a young carried here is set down at the stand: the hat never leaves her head with one on the brim or in the braid
                () -> {
                    var held = AquaticLife.carried(owner);
                    return held == null ? null : new Step.Do(new Release(held));
                },
                () -> new Step.Do(new Face(edge.yaw())),
                // Keep the whole hull clear of the bank; boarding reaches its supported brim first.
                () -> new Step.Do(new PlaceProp(new HatProp(owner, true, true), Waters.hatAt(edge, owner), edge.yaw() + (float) HullBounds.BOARDING_YAW)));
    }

    /** Too far from any water to set a hat down: walk to the nearest bank edge that carries one (the young follow her there), then
     *  set out from it. */
    private List<Supplier<Step>> toShore(Waters.Edge shore) {
        var stand = shore.stand(owner.getBbWidth());
        int suppressed = GameplayLog.admit(owner, "aquatic", "set_out.far_shore", 200);
        if (suppressed >= 0) GameplayLog.limitedEvent(owner, "aquatic", suppressed,
                "set_out far shore stand={} water={} distance={} young={}",
                GameplayLog.at(stand), shore.water().toShortString(), Math.round(Math.sqrt(owner.distanceToSqr(stand))), strays(owner).size());
        var steps = new ArrayList<Supplier<Step>>();
        steps.add(() -> SurfaceApproach.arrived(owner, stand) ? null : new Step.Do(new Walk(stride(stand))));
        // She does not stand a gather call out with a young in her mouth: it is set down on the stand and, no longer
        // asked, lifted again for the next stretch.
        steps.add(() -> {
            var held = AquaticLife.carried(owner);
            if (held == null || !lagging()) return null;
            asked.remove(held.getUUID());
            return new Step.Do(new Release(held));
        });
        var until = new long[1];
        steps.add(() -> {
            if (!lagging()) return null;
            until[0] = owner.level().getGameTime() + GATHER_YOUNG;
            return null;
        });
        steps.addAll(gatherCall(() -> !lagging() || owner.level().getGameTime() >= until[0], () -> strays(owner)));
        return steps;
    }

    /** Of her young ashore that cannot get to the water by themselves, one of {@code those} that her holds can carry now, or null. */
    private YukkuriEntity carriable(Predicate<YukkuriEntity> those) {
        return dependentAshore(null).stream().filter(those)
                .filter(y -> !asked.contains(y.getUUID()) && ParentCarry.capacityProblem(owner, y) == null)
                .findFirst().orElse(null);
    }

    /** Re-evaluate the hold after every walk. Only a grip attempt counts as asking this child. */
    private List<Supplier<Step>> lift(YukkuriEntity child, Waters.Edge shore) {
        return List.of(() -> {
            if (!owner.family().headcount().perceivesNow(child)) return null;
            var action = owner.family().carry().pickup(child, null);
            if (action instanceof Grab) {
                asked.add(child.getUUID());
                GameplayLog.event(owner, "aquatic", "set_out carry child={} purpose=to_water at={} shore={}", child.getUUID(),
                        GameplayLog.at(child.position()), shore.stand().toShortString());
            }
            return new Step.Do(action);
        });
    }

    /** The next stretch toward the stand: the whole way when no young follows her, else at most {@link #STRIDE} blocks on a floor she
     *  can walk to, so that the young (slow when small) keep up. */
    private Vec3 stride(Vec3 stand) {
        var to = stand.subtract(owner.position()).multiply(1, 0, 1);
        if (to.length() <= STRIDE || strays(owner).isEmpty()) return stand;
        for (double d = STRIDE; d >= 2; d -= 2) {
            var at = SurfaceApproach.floor(owner, owner.position().add(to.normalize().scale(d)));
            if (at != null && SurfaceApproach.canApproach(owner, at)) return at;
        }
        return stand;
    }

    /** Some young of hers on land has not yet come to her side. */
    private boolean lagging() { return strays(owner).stream().anyMatch(y -> !gathered(y)); }

    /** Walk beside the stick, face it, pick it up into her hat. */
    private static List<Supplier<Step>> fetch(YukkuriEntity owner, ItemEntity stick) {
        GameplayLog.event(owner, "aquatic", "stick target chosen item={} at={} afloat={}", stick.getUUID(), GameplayLog.at(stick.position()), stick.isInWater());
        return List.of(() -> {
                    if (!stick.isAlive()) return null;
                    var at = SurfaceApproach.beside(owner, stick, owner.getBbWidth() / 2 + .2, 1.2);
                    return at == null ? null : new Step.Do(Walk.stand(at, 1));
                },
                () -> !stick.isAlive() ? null : new Step.Do(new Face(SurfaceApproach.yaw(owner.position(), stick.position()))),
                () -> !stick.isAlive() ? null : new Step.Do(new Pick(stick, one -> {
                    boolean stowed = AquaticLife.stow(owner, one);
                    if (stowed) GameplayLog.event(owner, "aquatic", "stick taken item={} stowed_in={}", one.getItem(), AquaticLife.hat(owner) != null ? "hat" : "worn_hat");
                    return stowed;
                })));
    }

    /** Her currently perceived young ashore that cannot hop, cannot reach this hull from any dry stand, or cannot keep up on the way
     *  back. Uses only what the parent observes directly, never another actor's Drive refusal or memory alone. */
    private List<YukkuriEntity> dependentAshore(PlacedHatEntity hat) {
        return owner.family().headcount().perceivedNow().stream()
                .filter(y -> (!AquaticLife.jumper(y)
                        || hat != null && (!Ferry.canBoard(y, hat) || !owner.isPassenger() && ParentCarry.needsCarry(y)
                        && owner.family().carry().fallsBehind(y, owner.distanceTo(hat))) && ParentCarry.capacityProblem(owner, y) == null
                        && hat.loadRefusal(owner, y) == null)
                        && AquaticLife.ashore(y) && staying(y) == null && !AquaticLife.aboard(y, hat))
                .toList();
    }

    /** The gather call is over: all have come, the time is up, or a young that has not come cannot reach her at its own gait (a crawl
     *  for a baby) before the time is up; she then goes to it instead of standing at the berth. */
    private boolean gatherOver() {
        long left = Math.max(0, gatherUntil - owner.level().getGameTime());
        return gathered() || left == 0 || dependentAshore(AquaticLife.hat(owner)).stream().anyMatch(y -> !gathered(y)
                && Math.sqrt(y.distanceToSqr(owner)) > (y.crawler() ? y.crawlSpeed() : BodyAbility.of(y).walkSpeed()) * left);
    }

    /** Whether the current responsive wards have reached her braid on the bank. */
    private boolean gathered() {
        var fetch = dependentAshore(AquaticLife.hat(owner));
        return fetch.stream().allMatch(this::gathered);
    }

    /** The young ends its walk to her by this same distance: she never waits for one that has already come. */
    private boolean gathered(YukkuriEntity child) { return child.family().withinFollowDistance(owner); }

    /** Calls each un-gathered young in turn through the shared family call, then waits for them quietly: the call pose lasts only as
     *  long as the call itself, and a young out of earshot is waited for, never called silently. */
    private List<Supplier<Step>> gatherCall(BooleanSupplier over, Supplier<List<YukkuriEntity>> waiting) {
        return List.of(() -> callStep(over, waiting), () -> quietStep(over, waiting));
    }

    /** The next young in earshot she has not called yet: the shared family call speaks its own line and the call ends with it. */
    private Step callStep(BooleanSupplier over, Supplier<List<YukkuriEntity>> waiting) {
        if (over.getAsBoolean()) return null;
        var target = waiting.get().stream().filter(this::callable).min(Comparator.comparingDouble(owner::distanceToSqr)).orElse(null);
        if (target == null) return null;
        callTried.add(target.getUUID());
        called = target.getUUID();
        owner.family().beginBeckon(target.getUUID());
        return new Step.Wait(() -> over.getAsBoolean() || owner.family().beckonAnswered(target.getUUID())
                || !owner.family().beckon(target.getUUID()) ? endCall() : false, GATHER_YOUNG + 1, Behaviors.BOAT_CALL);
    }

    /** The wait for them to come with no call under way: until the gather is over, or another young can be called. */
    private Step quietStep(BooleanSupplier over, Supplier<List<YukkuriEntity>> waiting) {
        return new Step.Wait(() -> over.getAsBoolean() || waiting.get().stream().anyMatch(this::callable),
                GATHER_YOUNG + 1, owner.isPassenger() ? Behaviors.BOAT_DRIFT : null);
    }

    /** A young of hers she can call now: hers to call, not called yet this setting out, out of follow distance and within earshot. */
    private boolean callable(YukkuriEntity y) {
        return !callTried.contains(y.getUUID()) && owner.family().headcount().perceivesNow(y) && !gathered(y)
                && y.isAlive() && !y.isPassenger() && !y.isInWaterOrBubble()
                && y.childhood().shouldStayWithParents() && owner.life().canRecognize(y)
                && owner.distanceToSqr(y) <= 24 * 24;
    }

    /** Ends the family call if one is running; always true, so a wait ends with it. */
    private boolean endCall() {
        if (called == null) return true;
        called = null;
        owner.family().endBeckon();
        return true;
    }

    /** Her own currently perceived young on land that still need to follow her (the pace of a walk to a far shore only). */
    private static List<YukkuriEntity> strays(YukkuriEntity parent) {
        return parent.family().headcount().perceivedNow().stream()
                .filter(y -> !y.isPassenger() && !y.isInWaterOrBubble()).toList();
    }

}
