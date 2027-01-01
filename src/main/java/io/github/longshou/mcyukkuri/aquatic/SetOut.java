package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.headwear.HullBounds;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.dialogue.ReactionSpeech;
import io.github.longshou.mcyukkuri.dialogue.SpeechTurn;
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
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Grab;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.Pick;
import io.github.longshou.mcyukkuri.motor.action.PlaceProp;
import io.github.longshou.mcyukkuri.motor.action.Release;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.Temperament;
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
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;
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
 * fetch ends this setting out. Every other young is aboard, coming or not coming, by what she sees and hears of it in one
 * {@link #look} after another, and she goes when nobody is coming any more. Before the hat goes down and before she casts off she
 * counts ({@link Count}); every child she goes without is written to her headcount when she sets out.
 * The hat is set down at a dry stand with her own hop reach to its brim, and she approaches a wandering child on foot before lifting it.
 */
final class SetOut implements Intent {
    /** The whole setting out (ticks), the walk to a far shore included. */
    private static final int DEADLINE = 6000;
    /** The longest stretch (blocks) she walks toward a far shore before she waits for her young. */
    private static final double STRIDE = 6;
    /** How far under her limit a read of the hull with the last child counts as near it (a ratio). */
    private static final double NEAR = .10;
    /** Less than this (blocks) nearer is a turn or a nudge, not a young on its way. */
    private static final double NEARER = .1;
    /** The longest (ticks) she holds her departure in all for her mouth to be free for the order to stay. */
    private static final int ORDER_WAIT = 2 * SpeechTurn.MAX_WAIT;

    private final YukkuriEntity owner;
    private final long started;
    private final Set<UUID> sticks = new HashSet<>();
    /** The young she already hesitated before this setting out. */
    private final Set<UUID> paused = new HashSet<>();
    /** The far shores she already walked to this setting out (the berth was still none there): not chosen again. */
    private final Set<BlockPos> shores = new HashSet<>();
    /** Berth stands blocked by an uncarriable body or failed walk this setting out: pick another berth instead of retrying. */
    private final Set<BlockPos> triedBerths = new HashSet<>();
    private BlockPos lastBerthStand;
    /** The young she saw or heard on its way since her last look ended. */
    private final Set<UUID> coming = new HashSet<>();
    /** The nearest she saw each young come to the place she waits at: only one nearer than ever is on its way, so neither a young that
     *  hovers nor a hull that drifts keeps her. */
    private final Map<UUID, Double> nearest = new HashMap<>();
    /** The young the shared family call runs for now, or null when no call does. */
    private UUID called;
    /** The young she already called this setting out: one call is her try, answered or not, so no round is repeated. */
    private final Set<UUID> callTried = new HashSet<>();
    /** True after a pre-hat gather call is logged until {@code set_out gathered} closes it (for berth and far-shore gathers alike). */
    private boolean gatherOpen;
    /** When she stops waiting for her mouth and gives the order to stay as it is (game time; 0 before she first had to wait). */
    private long orderBy;
    /** The far shore she is heading for, or null. */
    private Waters.Edge heading;
    /** The young she already called to lift this setting out: one that did not come, or was let go on the way, is led from then on. */
    private final Set<UUID> asked = new HashSet<>();
    private final Ferry.Beckoning beckoning = new Ferry.Beckoning();
    /** The young that did not come though she looked and called, and for what, until she sees them come after all. These never exclude a
     *  child from the count. */
    private final Map<UUID, String> attempts = new LinkedHashMap<>();
    /** Told the young her hull newly left ashore (the account of every child she leaves is her headcount's own). */
    private final Consumer<Map<UUID, String>> left;
    /** What her day weighs against waiting for a missing child ({@link Count}). */
    private final DoubleSupplier pressure;

    SetOut(YukkuriEntity owner, Consumer<Map<UUID, String>> left, DoubleSupplier pressure) {
        this.owner = owner;
        this.started = owner.level().getGameTime();
        this.left = left;
        this.pressure = pressure;
    }

    @Override public String id() { return "set_out"; }
    @Override public long deadline() { return started + DEADLINE; }
    @Override public Commitment commitment() {
        var hat = AquaticLife.hat(owner);
        // Only the short fragile physical stretch from boarding the hat until seated is HARD; the rest of departure stays SOFT.
        // Urgent offers (dangers, rescue, birth) still preempt HARD immediately.
        if (hat != null && AquaticLife.aboard(owner, hat) && !hat.settled(owner)) return Commitment.HARD;
        return Commitment.SOFT;
    }
    @Override public boolean valid() { return !calledOff(owner); }

    /** What ends a departure at its next interruptible boundary: labour due ashore, a newborn in her care or asleep on the bank, and,
     *  once she is aboard, a child she decided to find while hunger leaves room for it (the bank comes first). */
    static boolean calledOff(YukkuriEntity owner) {
        var headcount = owner.family().headcount();
        return owner.family().shoreBirthDue() || !headcount.nursing().isEmpty() || newbornAsleepAshore(owner)
                || owner.isPassenger() && WaterHome.searchBeforeWater(headcount.seekingAny(), owner.life().nutrition());
    }

    /** A newborn she would take along sleeps on the bank in her sight, and she sees no other parent of it ashore. She does not cast off
     *  from it, whether it dozed off before or after she stepped aboard: she waits ashore until it wakes. */
    static boolean newbornAsleepAshore(YukkuriEntity owner) {
        var hat = AquaticLife.hat(owner);
        var headcount = owner.family().headcount();
        return headcount.perceivedNow().stream().anyMatch(y -> y.childhood().isNewborn() && y.life().isSleeping() && AquaticLife.ashore(y)
                && headcount.account(y.getUUID()) == Headcount.Account.NONE && !headcount.stayingHere(y.getUUID())
                && (hat == null || hat.loadRefusal(owner, y) == null) && !otherParentAshore(owner, y));
    }

    static boolean otherParentAshore(YukkuriEntity owner, YukkuriEntity young) {
        var level = (ServerLevel) owner.level();
        for (var id : young.family().caregiverIds())
            if (id != null && !id.equals(owner.getUUID()) && level.getEntity(id) instanceof YukkuriEntity p
                    && p.isAlive() && AquaticLife.ashore(p) && Senses.sees(owner, p)) return true;
        return false;
    }

    /** She sits in her hull with everybody who comes aboard, and nobody is missing or still on its way. */
    @Override public boolean satisfied() {
        var hat = AquaticLife.hat(owner);
        return AquaticLife.afloat(hat) && hat.settled(owner) && AquaticLife.carried(owner) == null
                && !owner.family().headcount().departureDue() && !calledOff(owner) && awaited(hat).isEmpty();
    }

    /** The young that still have to come aboard: neither seated nor staying ashore for a reason. */
    private List<YukkuriEntity> awaited(PlacedHatEntity hat) {
        return awaitedYoung(hat).stream().filter(y -> !hat.settled(y) && staying(y) == null).toList();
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
        // she never casts off under one that is climbing aboard
        if (climbs(y)) return null;
        var own = ownReason(y);
        if (own != null) return own;
        if (perceived) {
            if (y.life().isSleeping()) return "asleep";
            if (y.isInWaterOrBubble()) return "in_water";
        }
        return comes(y) ? null : attempts.get(y.getUUID());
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
        if (headcount.stayingHere(y.getUUID()) || stayForFerry(y, headcount)) return "ferry_stay";
        // one she heard announce that it paddles out beside her needs no place on her hull
        if (convoys(y, hat)) return null;
        // one her own load rule would not put aboard (with what she brings herself) stays with the family ashore,
        // and stays chosen until the load or the place changes so two children are not swapped in turn
        if (headcount.heldForFull(y.getUUID(), owner.blockPosition(), fullLoadKey(owner, hat))) return "hull_full";
        if (headcount.perceivesNow(y) && AquaticLife.afloat(hat) && !AquaticLife.aboard(y, hat) && hat.loadRefusal(owner, y) != null) return "hull_full";
        if (headcount.perceivesNow(y) && hat != null && hat.settled(owner) && !AquaticLife.aboard(y, hat) && hat.restSpot(y) == null) return "no_room";
        // one she left on purpose is not gathered again
        var account = headcount.account(y.getUUID());
        return account == Headcount.Account.HOME ? "at_home"
                : account == Headcount.Account.LEFT_RETURN || account == Headcount.Account.LEFT_FINAL ? "left" : null;
    }

    /** Quantized key of the hull size and the young currently with this parent: stays constant across re-placing the same hat until load or place changes. */
    static int fullLoadKey(YukkuriEntity owner, PlacedHatEntity hat) {
        if (hat == null) return -1;
        double sum = 0;
        var withHer = owner.family().headcount().withHer();
        for (var c : withHer) sum += c.growthScale() * c.getScale();
        return java.util.Objects.hash(Math.round(hat.hullScale() * 10.0), withHer.size(), Math.round(sum * 5.0));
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

    private boolean convoys(YukkuriEntity y, PlacedHatEntity hat) {
        return hat != null && owner.family().headcount().heardConvoyFor(y.getUUID(), hat.getUUID());
    }

    /** She sees it hop onto her hull. */
    private boolean climbs(YukkuriEntity y) {
        var hat = AquaticLife.hat(owner);
        return hat != null && owner.family().headcount().perceivesNow(y) && y.motor().current() instanceof Hop hop && hop.targets(hat);
    }

    /** She sees it on its way: nearer than ever, hopping onto her hull, or, once it announced that it paddles out beside her, going
     *  about its own hat. */
    private boolean comes(YukkuriEntity y) {
        if (!owner.family().headcount().perceivesNow(y)) return false;
        var action = y.motor().current();
        return climbs(y) || y.distanceTo(owner) < nearest.getOrDefault(y.getUUID(), 0.0) - NEARER
                || convoys(y, AquaticLife.hat(owner)) && (action instanceof Walk || action instanceof PlaceProp || action instanceof Hop);
    }

    /** Whom she sees on its way while she looks; one she had given up counts again. */
    private void watch() {
        for (var y : owner.family().headcount().perceivedNow()) {
            var id = y.getUUID();
            double gap = y.distanceTo(owner);
            if (comes(y)) {
                coming.add(id);
                attempts.remove(id);
                nearest.merge(id, gap, Math::min);
            } else nearest.putIfAbsent(id, gap);
        }
    }

    /** She goes on to another place to wait at: the way there is a new one for all but those she gave up. */
    private void moveOn() { nearest.keySet().retainAll(attempts.keySet()); }

    /** Only a hull too full for the child is a reason she means to come back for it (its load changes when the hull empties); a child
     *  asleep, in the water, without a seat or that did not come is left, and what it does next is its own evidence. */
    private static boolean returns(String reason) { return "hull_full".equals(reason) || "ferry_stay".equals(reason); }

    /** What she settles before the hat goes down and before she casts off: a child missing from her count is shown, called and decided on
     *  ({@link Count}), and those who stay with the food are told so while she still stands beside them. Null when nothing is open. */
    private List<Supplier<Step>> count() {
        var headcount = owner.family().headcount();
        headcount.look();
        headcount.meet();
        var gap = headcount.atDeparture();
        if (gap != null) return List.of(this::setDown, () -> new Step.Sub(new Count(owner, gap.child(), gap.basis(), pressure)));
        return tellToStay(headcount);
    }

    /** One line to all the children who are to stay with the food; she goes on with her departure while it comes. A line lost takes
     *  the order with it, so she first lets the words before it out (the relish after the meal), {@link #ORDER_WAIT} at the most. */
    private List<Supplier<Step>> tellToStay(Headcount count) {
        var staying = count.perceivedNow().stream().filter(y -> !count.stayingHere(y.getUUID()) && stayForFerry(y, count)).toList();
        if (staying.isEmpty()) return null;
        if (!orderCanBeSaid()) {
            long now = owner.level().getGameTime();
            if (orderBy == 0) orderBy = now + ORDER_WAIT;
            if (now < orderBy) // one tick past orderBy, so the wait ends as met and not as failed
                return List.of(() -> new Step.Wait(() -> orderCanBeSaid() || owner.level().getGameTime() >= orderBy, (int) (orderBy - now) + 1,
                        Behaviors.BOAT_CALL));
        }
        for (var y : staying) count.tellStay(y.getUUID(), y.blockPosition());
        var t = owner.life().personality().temperament();
        boolean cold = !t.is(Temperament.Gate.ATTACHED) && t.is(Temperament.Gate.HARSH);
        owner.speakResolved(ReactionSpeech.leftAshore(cold, false, false), 2, spoken -> {
            for (var y : staying)
                if (spoken) y.family().hearWait(owner, cold, false, true);
                else count.tellStay(y.getUUID(), null);
        });
        return null;
    }

    /** No line waits in her mouth, and one asked for now would have its turn before it is given up. */
    private boolean orderCanBeSaid() {
        return !owner.hasDelayedLine() && owner.nextSpeech(2) - owner.level().getGameTime() <= SpeechTurn.MAX_WAIT;
    }

    /** Her way aboard. A child hops after her once it sees her on the hull, so while one is to stay her own hop comes after the order. */
    private List<Supplier<Step>> board(PlacedHatEntity hat) {
        var way = Ferry.hopAboard(owner, hat, beckoning);
        if (way == null) return null;
        var count = owner.family().headcount();
        var steps = new ArrayList<>(way);
        steps.add(steps.size() - 1, () -> owner.hasDelayedLine() && count.perceivedNow().stream().anyMatch(y -> count.stayingHere(y.getUUID()))
                ? new Step.Wait(() -> !owner.hasDelayedLine(), SpeechTurn.MAX_WAIT, Behaviors.BOAT_CALL) : null);
        return steps;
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
            if ("convoy".equals(why)) continue;
            headcount.leave(y.getUUID(), why, returns(why));
            if ("hull_full".equals(why)) headcount.holdForFull(y.getUUID(), owner.blockPosition(), fullLoadKey(owner, hat));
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
        if (hat == null && !(HatProp.usable(owner) && owner.life().custody().worn())) {
            GameplayLog.event(owner, "aquatic", "set_out ended reason=hat_gone");
            return null;
        }
        if (WaterHome.searchBeforeWater(owner.family().headcount().seekingAny(), owner.life().nutrition())) return null;
        if (hat == null) {
            if (lastBerthStand != null && owner.motor().last() instanceof io.github.longshou.mcyukkuri.motor.Outcome.Blocked blocked
                    && (blocked.reason() == Reason.NO_PATH || blocked.reason() == Reason.NO_PROGRESS)
                    && Walk.ID.equals(owner.motor().lastAction())) {
                triedBerths.add(lastBerthStand);
                lastBerthStand = null;
            }
            var edge = Waters.berth(owner, triedBerths);
            if (edge == null) heading = nextFarShore(owner, shores, heading);
            if (edge != null || heading != null) {
                var gather = gather(edge);
                if (gather != null) return gather;
                if (edge == null) return toShore(heading);
                var count = count();
                if (count != null) return count;
                var blocker = blockingOwnChild(edge);
                if (blocker != null) {
                    boolean canLift = carriable(blocker);
                    Waters.Edge alt = null;
                    if (!canLift) {
                        triedBerths.add(edge.stand());
                        alt = Waters.berth(owner, triedBerths);
                    }
                    var far = !canLift && alt == null ? nextFarShore(owner, shores, heading) : null;
                    switch (WatersKeys.berthBlock(canLift, alt != null, far != null)) {
                        case LIFT_CHILD -> {
                            GameplayLog.event(owner, "aquatic", "set_out carry blocking child={} stand={}", blocker.getUUID(), edge.stand().toShortString());
                            return List.of(() -> lift(blocker));
                        }
                        case USE_ALT -> {
                            edge = alt;
                            GameplayLog.event(owner, "aquatic", "set_out alternate berth stand={} blocked_by={}", alt.stand().toShortString(), blocker.getUUID());
                        }
                        case FAR_SHORE -> {
                            heading = far;
                            return toShore(heading);
                        }
                        case GIVE_UP -> {
                            GameplayLog.event(owner, "aquatic", "set_out berth blocked child={} stand={} reason=uncarriable_last_berth", blocker.getUUID(), edge.stand().toShortString());
                            return null;
                        }
                    }
                }
            }
            lastBerthStand = edge == null ? null : edge.stand();
            return place(owner, triedBerths);
        }
        if (!AquaticLife.afloat(hat)) return null;
        var held = AquaticLife.carried(owner);
        if (held != null) {
            if (!AquaticLife.aboard(owner, hat)) return board(hat);
            return List.of(() -> new Step.Do(owner.family().carry().transfer(hat, new Release(held, hat))));
        }
        // A hull the landing left moored at this bank is still the hull she is about to sit in: children who stay with the
        // food are told where they stand before she steps aboard (from the brim she is no longer ashore to read it).
        if (AquaticLife.ashore(owner)) {
            var count = count();
            if (count != null) return count;
        }
        var dependent = dependentAshore(hat);
        if (!dependent.isEmpty()) return load(hat, dependent);
        if (!hat.settled(owner)) {
            moveOn();
            return board(hat);
        }
        // One that dropped out of her sight a moment ago is looked for until she misses it.
        var awaited = awaited(hat);
        if (!awaited.isEmpty() && (!owner.family().headcount().departureDue() || awaited.stream().anyMatch(owner.family().headcount()::perceivesNow)))
            return look(() -> awaited(hat), "did_not_board");
        var count = count();
        if (count != null) return count;
        return List.of(() -> new Step.Wait(() -> true, 1, null));
    }

    /** The young that go with her come to her side before the hat goes down ({@code berth}: those that cannot get aboard by themselves), or
     *  before the next stretch to the far shore. One that would fall behind on the way to the water is carried there, called first when it
     *  is not beside her. Null when nobody is waited for. */
    private List<Supplier<Step>> gather(Waters.Edge berth) {
        var stand = berth != null ? Waters.boardingStand(berth, owner) : heading.stand(owner.getBbWidth());
        // one that came after all is with her again
        for (var y : owner.family().headcount().perceivedNow()) if (gathered(y)) attempts.remove(y.getUUID());
        Supplier<List<YukkuriEntity>> late = () -> (berth != null ? dependentAshore(null) : strays(owner)).stream()
                .filter(y -> !gathered(y) && staying(y) == null).toList();
        var waited = late.get();
        var slow = dependentAshore(null).stream().filter(y -> (waited.isEmpty() || waited.contains(y)) && carriable(y)
                && owner.family().carry().fallsBehind(y, y.position().distanceTo(stand))).findFirst().orElse(null);
        if (slow != null && (waited.isEmpty() || !callable(slow))) return List.of(() -> lift(slow));
        if (waited.isEmpty()) {
            if (gatherOpen) {
                gatherOpen = false;
                var children = berth != null ? dependentAshore(null) : strays(owner);
                GameplayLog.event(owner, "aquatic", "set_out gathered children={}",
                        children.stream().map(y -> y.getUUID() + "@" + GameplayLog.at(y.position())).toList());
            }
            return null;
        }
        var lookAt = waited.getFirst().position();
        var steps = new ArrayList<Supplier<Step>>();
        if (berth != null) steps.add(() -> SurfaceApproach.arrived(owner, stand) ? null : new Step.Do(new Walk(stand)));
        steps.add(this::setDown);
        steps.add(() -> new Step.Do(new Face(SurfaceApproach.yaw(owner.position(), lookAt))));
        if (slow != null) steps.add(() -> call(slow, late));
        else steps.addAll(look(late, "did_not_gather"));
        return steps;
    }

    /** One look at the young she waits for, over at once when none is left. One that did not come meanwhile, in her sight or out of it,
     *  is called, once; one that does not come for that either is fetched from the bank when she can carry it, and else it is not coming. */
    private List<Supplier<Step>> look(Supplier<List<YukkuriEntity>> waited, String missed) {
        return List.of(() -> {
            long end = owner.level().getGameTime() + Count.LOOK_TICKS;
            return new Step.Wait(() -> {
                watch();
                return waited.get().isEmpty() || owner.level().getGameTime() >= end;
            }, Count.LOOK_TICKS + 20, owner.isPassenger() ? Behaviors.BOAT_DRIFT : null);
        }, () -> {
            var idle = waited.get().stream().filter(y -> !coming.contains(y.getUUID())).toList();
            coming.clear();
            var silent = idle.stream().filter(this::callable).min(Comparator.comparingDouble(owner::distanceToSqr)).orElse(null);
            if (silent != null) return call(silent, waited);
            for (var y : idle) {
                if (AquaticLife.hat(owner) == null && carriable(y)) return lift(y);
                attempts.put(y.getUUID(), missed);
                GameplayLog.event(owner, "aquatic", "set_out not coming child={} at={} reason={}", y.getUUID(), GameplayLog.at(y.position()), missed);
            }
            return null;
        });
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
            if (!HatProp.usable(owner) || !owner.life().custody().worn()) return null;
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
        return current != null ? current : Waters.farShore(owner, shores,
                p -> owner.forageTrip().pilfer().isBare(p, owner.level().getGameTime()));
    }

    /** One of her own perceived young standing on this berth's boarding stand, or null. */
    private YukkuriEntity blockingOwnChild(Waters.Edge edge) {
        var stand = Waters.boardingStand(edge, owner);
        for (var child : owner.family().headcount().perceivedNow()) {
            if (!child.isAlive() || child.isPassenger() || Math.abs(child.getY() - stand.y) >= 1) continue;
            if (child.position().subtract(stand).horizontalDistance() < (owner.getBbWidth() + child.getBbWidth()) / 2 + .1)
                return child;
        }
        return null;
    }

    /** Sets her worn hat down at a berth she can hop aboard from. With none she does not call for a boat she is wearing: the
     *  setting out ends here (a later one looks for another shore). */
    private static List<Supplier<Step>> place(YukkuriEntity owner) {
        return place(owner, Set.of());
    }

    private static List<Supplier<Step>> place(YukkuriEntity owner, Set<BlockPos> triedBerths) {
        var edge = Waters.berth(owner, triedBerths);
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
        moveOn();
        var stand = shore.stand(owner.getBbWidth());
        int suppressed = GameplayLog.admit(owner, "aquatic", "set_out.far_shore", 200);
        if (suppressed >= 0) GameplayLog.limitedEvent(owner, "aquatic", suppressed,
                "set_out far shore stand={} water={} distance={} young={}",
                GameplayLog.at(stand), shore.water().toShortString(), Math.round(Math.sqrt(owner.distanceToSqr(stand))), strays(owner).size());
        return List.of(() -> SurfaceApproach.arrived(owner, stand) ? null : new Step.Do(new Walk(stride(stand))));
    }

    /** She has not lifted it yet this setting out, and her holds can carry it now. */
    private boolean carriable(YukkuriEntity y) {
        return !asked.contains(y.getUUID()) && ParentCarry.capacityProblem(owner, y) == null;
    }

    /** She neither calls nor waits with a young in her mouth: it is set down beside her and lifted again when she goes on. */
    private Step setDown() {
        var held = AquaticLife.carried(owner);
        if (held == null) return null;
        asked.remove(held.getUUID());
        return new Step.Do(new Release(held));
    }

    /** Re-evaluate the hold after every walk. Only a grip attempt counts as asking this child. */
    private Step lift(YukkuriEntity child) {
        if (!owner.family().headcount().perceivesNow(child)) return null;
        var action = owner.family().carry().pickup(child, null);
        if (action instanceof Grab) {
            asked.add(child.getUUID());
            GameplayLog.event(owner, "aquatic", "set_out carry child={} purpose=to_water at={}", child.getUUID(), GameplayLog.at(child.position()));
        }
        return new Step.Do(action);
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

    /** Walk beside the stick, face it, pick it up into her hat. */
    private static List<Supplier<Step>> fetch(YukkuriEntity owner, ItemEntity stick) {
        GameplayLog.event(owner, "aquatic", "stick target chosen item={} at={} afloat={}", stick.getUUID(), GameplayLog.at(stick.position()), stick.isInWater());
        return List.of(() -> {
                    if (!stick.isAlive()) return null;
                    var at = stick.isInWater() ? SurfaceApproach.beside(owner, stick, owner.getBbWidth() / 2 + .2, 1.2)
                            : ItemContact.reachable(owner, stick.position());
                    return at == null ? null : new Step.Do(Walk.stand(at, 1, SurfaceApproach.ARRIVAL));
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
                        && AquaticLife.ashore(y) && staying(y) == null && !AquaticLife.aboard(y, hat) && !convoys(y, hat))
                .toList();
    }

    /** The young ends its walk to her by this same distance, or lies within her braid's reach: she never waits for one that has come. */
    private boolean gathered(YukkuriEntity child) {
        return child.family().withinFollowDistance(owner) || BraidFetch.withinReach(owner, child);
    }

    /** The shared family call speaks its own line and is over with its answer or its round: a young out of earshot is never called. */
    private Step call(YukkuriEntity child, Supplier<List<YukkuriEntity>> waited) {
        var id = child.getUUID();
        if (AquaticLife.hat(owner) == null) {
            gatherOpen = true;
            GameplayLog.event(owner, "aquatic", "set_out gather start child={} at={}", id, GameplayLog.at(child.position()));
        }
        callTried.add(id);
        called = id;
        owner.family().beginBeckon(id);
        return new Step.Wait(() -> {
            if (owner.family().beckonAnswered(id)) {
                coming.add(id);
                // it sets off from wherever it had strayed to
                nearest.remove(id);
            }
            return (coming.contains(id) || !waited.get().contains(child) || !owner.family().beckon(id)) && endCall();
        }, DEADLINE, Behaviors.BOAT_CALL);
    }

    /** A young of hers she can call now: hers to call, not called yet this setting out, and within earshot. */
    private boolean callable(YukkuriEntity y) {
        return !callTried.contains(y.getUUID()) && y.isAlive() && !y.isPassenger() && !y.isInWaterOrBubble()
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
