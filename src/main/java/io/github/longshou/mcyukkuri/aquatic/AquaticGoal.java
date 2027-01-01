package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.DomainHooks;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationGoals;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.headwear.HatProp;
import io.github.longshou.mcyukkuri.headwear.HatScale;
import io.github.longshou.mcyukkuri.headwear.HullBounds;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.family.CareDecisionLedger;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.family.Fetch;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.family.Headcount;
import io.github.longshou.mcyukkuri.family.LateFather;
import io.github.longshou.mcyukkuri.intent.Ask;
import io.github.longshou.mcyukkuri.intent.AskLedger;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.DriveMath;
import io.github.longshou.mcyukkuri.intent.DriveWeights;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.life.NeedDesire;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.motor.AbilityModifier;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.action.Await;
import io.github.longshou.mcyukkuri.motor.action.Beckon;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.HeadLeap;
import io.github.longshou.mcyukkuri.motor.action.Paddle;
import io.github.longshou.mcyukkuri.motor.surface.SeatTarget;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.PersonMath;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.RainShelter;
import io.github.longshou.mcyukkuri.status.ThunderFear;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;

/**
 * The aquatic life's one goal: below the escape from water (0) and the birth roles (2), above the daily life. It offers the wants read
 * from this body's real state to the body's {@link Drive} and executes the aquatic choice when it wins. An owner ashore wants the
 * water (a constant preference less what pulls her ashore, dusk and rain: {@code set_out}) or her hat back
 * ({@code resolve_own_hat}); afloat she wants the bank (hunger with nothing aboard or afloat to eat and food of hers lying ashore,
 * a hull sinking under her young, no stick, wet weather, a mate, young left ashore, dusk: {@code come_ashore}) or cruises
 * in daylight ({@code cruise}). She eats, feeds and comforts her young,
 * and rescues a young in the water once she accepts its incident. A young boards or follows its parent ashore, eats aboard,
 * and once able tries its own hat ({@code first_voyage}), then comes ashore and takes it back. Who goes
 * first between bodies follows only from these desires (P11, Q4). Every number is in
 * {@code data/mcyukkuri/drive/aquatic.json}. While an intent runs afloat, or a committed one ashore, only an emergency takes the
 * body (the land goals cannot steer a body on the water); with no intent running any goal may.
 */
final class AquaticGoal extends DriveGoal implements DomainHooks.Inputs {
    static final String DOMAIN = "aquatic";
    /** The clips of the boat life the presentation may show while this goal drives the body. */
    private static final Set<String> SHOWN = Set.of(Behaviors.BOAT_CALL, Behaviors.BOAT_DRIFT, Behaviors.BOAT_DRINK,
            Behaviors.BOAT_EAT, Behaviors.BOAT_REASSURE, Behaviors.FAMILY_CHEW,
            Behaviors.KID_BRIM_SPLASH, Behaviors.KID_MIMIC_PADDLE, Behaviors.BOAT_RIM_PEEK, Behaviors.KID_HIDE_BEHIND, Behaviors.KID_BRIM_HUDDLE, Behaviors.BOAT_TOILET, Behaviors.BOAT_RUMP_DANCE,
            Behaviors.CALL_LISTEN, Behaviors.CALL_UNANSWERED, Behaviors.BECKON_CHILD);
    /** How many comforted young she remembers. */
    private static final int COMFORT_MAX = 16;

    private final YukkuriEntity body;
    /** The active aquatic intent runner owned by this executor (separated from {@link Drive} selection). */
    private IntentRunner runner;
    /** Young she comforted, until when (ticks): a young still cold or gasping is comforted again only after a while. */
    private Map<UUID, Long> comforted;
    /** A first voyage that ended unfinished: not tried again before this game tick (the next morning). Never saved. */
    private long voyageAfter;
    /** When she may say again that she misses the water (game tick; never saved). */
    private long missedAloudUntil;
    /** The last person-awareness stir for which she already reacted while unable to paddle off. */
    private long corneredFor = -1;
    private long predatorCorneredAt = -200, corneredCriedAt = -400;
    /** The day whose night found her no still water to lie on: that night she sleeps ashore (not saved). */
    private long shoreNight = Long.MIN_VALUE;
    private Day day;
    private Help help;
    private PlacedHatEntity boardingHat;
    private WaterHome.CaptainIssue strandedIssue = WaterHome.CaptainIssue.NONE;
    private boolean observing;
    /** The brood whose late interval was already reported: the shore return is announced once per brood. */
    private UUID shoreBrood;
    private BoardingLoad refusedBoarding;
    /** A young getting off a docking hull stays off until it sees the captain ashore or hears her invite it back.
     *  It may have been following another parent when she disembarked. A call before that ride cannot reopen it. */
    private UUID rodeHat;
    private long lastAboard;
    /** The tick each fall's grace ends (incident id): a child that sails tries its own way out first; bounded, never saved. */
    private final Map<String, Long> graces = new HashMap<>();
    private static final int GRACES = 16;
    /** Hat aboard which a boat dance noticed a loosened stool need; cleared once relieved, left, or empty. */
    private UUID danceLoosenedHat;
    /** The world (hull cell, her cell, the captain aboard, riders) in which no stand reached the hull for this young: the stand
     *  search is not run again until one of them changes. */
    private Object noBoardingStand;
    /** What her day weighs against waiting for a child (0..100), read from her own pulls each time she weighs her desires. */
    private double pressure;
    /** Transient shore-and-water clocks and scans shared by amphibious bodies (not saved). */
    private long enteredWaterAt = -1, underwaterChatAt, nextAmphibiousScan;
    private boolean amphibiousBedScanned;
    private BlockPos amphibiousBed, amphibiousRunningBed;
    private Vec3 amphibiousSunStand, amphibiousMeetStand;
    private YukkuriEntity amphibiousPeer;
    private final Map<UUID, Long> metAshore = new HashMap<>();
    /** Transient stall counter for {@code resolve_own_hat} so repeated failed or interrupted trips without approach lose weight (not saved). */
    private BlockPos reclaimCell;
    private String reclaimForm;
    private double reclaimBestDist = Double.POSITIVE_INFINITY;
    private int reclaimStreak;

    private AquaticGoal(YukkuriEntity body) {
        super(body);
        this.body = body;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    /** The factory the base calls in the entity's constructor: the goal, bound to the presentation under its activity. */
    static Goal bound(YukkuriEntity body, PresentationGoals presentation) {
        var goal = new AquaticGoal(body);
        return presentation.bind(new PresentationGoals.Source<AquaticGoal>(DOMAIN, (e, g) -> g.activity(), PresentationGoals.Actions.ORDINARY), goal);
    }

    /** Her way out over the water is open: she is setting out or would now, or takes her hat up to set it down again. */
    static boolean leadsOut(YukkuriEntity body) {
        return body.drive().offering(DOMAIN, "set_out") || body.drive().offering(DOMAIN, "resolve_own_hat");
    }

    static double num(String key, double fallback) { return DriveWeights.of(DOMAIN, key, fallback); }

    private Drive drive() { return body.drive(); }

    private static DriveMath.Key key(String id) { return new DriveMath.Key(DOMAIN, id, null); }
    private static DriveMath.Key key(String id, Object target) { return new DriveMath.Key(DOMAIN, id, target); }

    @Override protected List<Desire> wants() { return observing ? desires() : List.of(); }
    @Override public Commitment commitment() { return runner == null ? Commitment.NONE : runner.intent().commitment(); }
    @Override public double progress() { return runner == null ? 0 : runner.intent().progress(); }
    @Override public boolean stillValid() { return runner == null || runner.intent().valid(); }
    @Override public boolean busy() { var action = body.motor().current(); return action != null && !action.interruptible(); }
    @Override public Intent runningIntent() { return runner == null ? null : runner.intent(); }

    /** What the aquatic runners key a failed method on: where she and her hull are, and who rides or stands beside it. */
    private IntentRunner.Target facts() {
        var hat = AquaticLife.riding(body);
        if (hat == null) hat = AquaticLife.hat(body);
        return new IntentRunner.Target(body.position(), hat == null ? null : hat.position(), Encounter.hostBlockers(body, hat));
    }

    /** An aquatic body, or the young of a parent whose hat is out; awake, not carried. Water belongs to the escape goal except
     *  while this drive's own reclaim owns the water way. */
    @Override protected boolean eligible() {
        return body.isAlive() && !body.inert() && !body.level().isClientSide
                && (!body.inHostileWater() || landing() || ownsWaterWay() || body.motor().current() instanceof HeadLeap)
                && !body.life().isSleeping() && !body.life().carrierRestOpen() && !heldInBraidOrMouth() && !body.family().carry().setDownDue()
                && (waterFamily() || youngInWater());
    }

    private boolean waterFamily() {
        return body.profile().aquatic() || body.profile().amphibious() || AquaticLife.parent(body) != null
                || body.getVehicle() instanceof PlacedHatEntity;
    }

    /** One of its young has an open water incident: any parent answers that, one of a land family from the bank. */
    private boolean youngInWater() {
        if (!body.family().adult()) return false;
        var ledger = AskLedger.server();
        for (var id : body.component(YukkuriComponents.COMPANION_MEMORY).dependents()) if (ledger.openOf(id, "water") != null) return true;
        return false;
    }

    /** A body a carrier holds is driven by it; a young sitting on her head keeps its own day (it can look, hide and be fed there). */
    private boolean heldInBraidOrMouth() {
        return body.getVehicle() instanceof YukkuriEntity carrier && ParentCarry.hold(carrier, body) != ParentCarry.Hold.HEAD;
    }

    private boolean ownsWaterWay() { return runner != null && runner.intent().ownsBodyInWater(); }

    private boolean landing() { return body.motor().current() instanceof Hop hop && !hop.interruptible(); }

    @Override public boolean canCommit() {
        if (body.social().greeting()) return false;
        if (!body.motor().heldByOther("drive:" + DOMAIN)) return true;
        drive().noteBlocked("held_by_other");
        return false;
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        Intent intent = offer.desire().buildIntent();
        if (intent == null || !intent.valid()) return false;
        runner = new IntentRunner(body, intent, "drive:" + DOMAIN).target(this::facts);
        runner.start(drive().startDetail(offer));
        return true;
    }

    @Override public ExecutorGate.Step advance() {
        body.family().headcount().meet();
        if (body.social().greeting()) return ExecutorGate.Step.RUNNING;
        runner.tick();
        var result = runner.result();
        if (result == IntentRunner.Result.RUNNING) return ExecutorGate.Step.RUNNING;
        recordReclaimEnd(runner, result);
        runner = null;
        return result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST
                ? ExecutorGate.Step.FAILED : ExecutorGate.Step.DONE;
    }

    @Override public void end(String reason) {
        var r = runner;
        runner = null;
        if (r != null) {
            r.stop(reason);
            recordReclaimEnd(r, IntentRunner.Result.INTERRUPTED);
        }
    }

    private void recordReclaimEnd(IntentRunner finished, IntentRunner.Result result) {
        if (finished == null || !"resolve_own_hat".equals(finished.intent().id())) return;
        var hat = AquaticLife.hat(body);
        if (result == IntentRunner.Result.DONE || hat == null) {
            reclaimCell = null;
            reclaimForm = null;
            reclaimBestDist = Double.POSITIVE_INFINITY;
            reclaimStreak = 0;
            return;
        }
        var hCell = cell(hat);
        var hForm = form(hat);
        double dist = hat.distanceTo(body);
        if (!Objects.equals(reclaimCell, hCell) || !Objects.equals(reclaimForm, hForm)) {
            reclaimCell = hCell;
            reclaimForm = hForm;
            reclaimBestDist = dist;
            reclaimStreak = 1;
        } else if (dist <= reclaimBestDist - 2.0) {
            reclaimBestDist = dist;
            reclaimStreak = 0;
        } else {
            reclaimStreak = Math.min(reclaimStreak + 1, 8);
        }
    }

    /** Pure read of reclaim desire from the last ended attempt's stall record (never mutates during offer evaluation). */
    private double reclaimWant(PlacedHatEntity hat) {
        boolean same = Objects.equals(reclaimCell, cell(hat)) && Objects.equals(reclaimForm, form(hat));
        double dist = hat.distanceTo(body);
        int streak = same && dist > reclaimBestDist - 2.0 ? reclaimStreak : 0;
        boolean urgentFood = body.life().nutrition() < HungerDrive.URGENT;
        return WaterHome.reclaimWant(num("reclaim", 85), streak, body.life().nutrition(), dist, urgentFood);
    }

    @Override protected boolean interruptible() {
        return runner == null || BehaviorContinuity.emergency(body) || body.family().birthRole() != null
                || body.careApproach().waiting() || body.family().carry().setDownDue() || body.life().carrierRestOpen()
                || !(body.getVehicle() instanceof PlacedHatEntity) && runner.intent().commitment() == Commitment.NONE;
    }

    /** What the presentation shows: the paddle stroke, or the boat clip a wait plays (calling, drifting, eating, caring). */
    private String activity() {
        var action = body.motor().current();
        if (action instanceof Paddle) return Behaviors.BOAT_PADDLE;
        if (action instanceof Beckon) return Behaviors.BANK_BECKON;
        return (action instanceof Await || action instanceof Care.Contact) && SHOWN.contains(action.pose().clip()) ? action.pose().clip() : null;
    }

    /** SetOut's report of the young her hull newly left ashore (her headcount holds the accounts): the biggest one her full hull
     *  leaves on the bank gets her look from the hull. */
    private void leftAshore(Map<UUID, String> young) {
        // A ferry stay was already spoken on the bank, before she boarded.
        body.family().headcount().perceivedNow().stream().filter(y -> "hull_full".equals(young.get(y.getUUID())))
                .max(Comparator.comparingDouble(y -> y.growthScale() * y.getScale())).ifPresent(y -> LeaveBehind.leftAshore(body, y));
    }

    /** Resolve decisions once before selection. The body's chooser can then read offers again without taking another turn. */
    @Override public void updateInputs() {
        day = null;
        help = null;
        boardingHat = null;
        strandedIssue = WaterHome.CaptainIssue.NONE;
        // the time away is read every tick, so a moment back on the water is never missed
        if (body.tickCount % 20 == 0) AquaticLife.ticksAway(body);
        if (danceLoosenedHat != null) {
            var current = AquaticLife.hat(body);
            if (current == null || !danceLoosenedHat.equals(current.getUUID()) || !AquaticLife.aboard(body, current)
                    || body.life().bowel() < 10 || body.life().constipated()) danceLoosenedHat = null;
        }
        boolean active = eligible();
        if (active != observing) drive().urgent();
        observing = active;
        if (body.profile().amphibious()) {
            updateAmphibious(active);
            return;
        }
        if (!active) return;
        if (body.getVehicle() instanceof PlacedHatEntity ride && AquaticLife.afloat(ride) && ride.owner() != body) {
            strandedIssue = AquaticLife.disabledCaptainIssue(body, body, ride);
            if (strandedIssue != WaterHome.CaptainIssue.NONE) AquaticLife.callForHelp(body);
        }
        boolean adult = body.family().adult();
        if (adult) {
            var currentHat = AquaticLife.hat(body);
            if (currentHat != null) body.family().headcount().syncFullStay(body.blockPosition(), SetOut.fullLoadKey(body, currentHat));
        }
        boolean owner = adult ? HatProp.usable(body) && !body.life().custody().lost()
                : body.childhood().canSail() && AquaticLife.selfReliant(body);
        var splashing = adult ? AquaticLife.splashing(body) : List.<YukkuriEntity>of();
        if (adult) help = observeHelp(splashing);
        // A land family has no day on the water: only the young in it brought it here.
        if (!waterFamily()) return;
        if (owner) day = observeOwner(saving(splashing));
        else if (!adult) {
            observeRodeHat();
            var parent = AquaticLife.parent(body);
            if (parent != null) {
                var hat = AquaticLife.hat(parent);
                if (observeBoarding(parent, hat)) boardingHat = hat;
            }
        }
    }

    private List<Desire> desires() {
        var out = new ArrayList<Desire>();
        if (body.profile().amphibious()) {
            amphibious(out);
            return out;
        }
        if (help != null) out.add(help.watch() ? watch(help.faller(), help.incident(), help.until())
                : rescue(help.faller(), help.incident(), help.ask()));
        if (body.family().adult() && body.profile().aquatic() && !body.isPassenger()
                && (!HatProp.usable(body) || body.life().custody().lost())) offerWaterSide(out, false);
        if (strandedIssue != WaterHome.CaptainIssue.NONE && body.getVehicle() instanceof PlacedHatEntity ride && AquaticLife.afloat(ride) && ride.owner() != body)
            offerStrandedPassenger(out, ride, strandedIssue);
        if (day != null && day.hat() == AquaticLife.hat(body) && day.aboard() == AquaticLife.aboard(body, day.hat()))
            owner(out, day);
        else if (!body.family().adult() && !(body.childhood().canSail() && AquaticLife.selfReliant(body))) young(out);
        return out;
    }

    /** A passenger aboard a boat whose captain is perceived disabled leaves via a dry exit (or, only if starving and grown with no
     *  boat food or dry exit, wades one block to a visible bank). Calling runs in {@link #updateInputs()} so offers stay read-only. */
    private void offerStrandedPassenger(List<Desire> out, PlacedHatEntity ride, WaterHome.CaptainIssue issue) {
        var exit = Waters.brimAshore(ride, body);
        boolean jumper = AquaticLife.jumper(body);
        boolean starving = body.life().nutrition() < HungerDrive.STARVING;
        var larder = HullLarder.of(ride);
        boolean hasBoatFood = larder != null && larder.has(body.life()::seeksFood);
        boolean wadeAllowed = exit == null && jumper && body.family().adult() && starving && !hasBoatFood && Waters.hasWadeExit(ride, body);
        if (!WaterHome.mayAbandonBoat(jumper, exit != null, body.family().adult(), starving, hasBoatFood, wadeAllowed)) return;
        boolean urgent = issue == WaterHome.CaptainIssue.DEAD || issue == WaterHome.CaptainIssue.MAD
                || body.life().nutrition() < 35 || body.life().wetPastTolerance()
                || body.life().temperature().urgentColdNow();
        double want = urgent ? Math.max(num("rescue_want", 95) - 5, num("follow", 65)) : num("follow", 65);
        out.add(Desire.of(DOMAIN, "follow_ashore", want,
                () -> List.of(ride.getUUID(), ride.blockPosition(), exit == null ? "wade" : exit),
                () -> "captain_disabled issue=" + issue.name().toLowerCase(Locale.ROOT) + " hat=" + ride.getUUID(),
                () -> Follow.abandon(body, ride, wadeAllowed))
                .as(urgent ? Tier.URGENT : Tier.ORDINARY));
    }

    /** How much she wants to be on the water now ({@link WaterHome#wish}). */
    private double homeWish() {
        return WaterHome.wish(body.life().personality().attachment(), AquaticLife.ticksAway(body), AquaticLife.dusk(body.level()),
                body.life().energy(), AquaticLife.rain(body));
    }

    /**
     * With no hull to get onto the water she goes and sits by it, asking on the way: a wish among others, weighed as setting out is.
     * It stays under a hat to get back ({@code reclaiming}: her set-down one; else one of hers she knows the place of).
     */
    private void offerWaterSide(List<Desire> out, boolean reclaiming) {
        // sitting by it is where she is while she does: the offer stays, or the next stroll would pull her off
        if (AquaticLife.atHome(body) || !atWaterSide() && AquaticLife.besideWater(body)) return;
        var headcount = body.family().headcount();
        var weather = weatherNow();
        boolean dusk = AquaticLife.dusk(body.level()), rain = AquaticLife.rain(body);
        var hat = AquaticLife.hat(body);
        boolean hasLarderFood = hat != null && HullLarder.of(hat) != null && HullLarder.of(hat).has(body.life()::seeksFood);
        double foodNeed = Math.max(hunger(body.life().nutrition()),
                youngHunger(hat, headcount.perceivedNow(), rain, dusk, hasLarderFood, false));
        // Sitting by the water never feeds her or lets her look elsewhere, so hunger (hers or a young's ashore) always keeps her searching.
        double foodStay = WaterHome.food(foodNeed, false, false, false).stay();
        double pull = Math.max(Math.max(foodStay, weather.draw()), breed());
        boolean held = headcount.perceivedNow().stream().anyMatch(y -> y.life().isSleeping()) || headcount.sleeperNear()
                || body.family().searchingChild() || !headcount.away().isEmpty() || body.family().strayInSight()
                || body.family().shoreBirthDue() || !headcount.nursing().isEmpty() || feedDue(body, hat)
                || wetHeld(rain, dusk, weather.soaked());
        double want = WaterHome.weighed(homeWish(), 0, pull, dusk ? num("night_pull", 60) : 0, held);
        double hatBack = reclaiming ? num("reclaim", 85) : body.social().canOfferAccessory() ? body.social().accessoryWant() : Double.MAX_VALUE;
        want = Math.min(want, hatBack - 2 * DriveMath.SWITCH_SLACK);
        out.add(Desire.of(DOMAIN, "water_side", floor(want),
                () -> List.of(body.blockPosition().getX() >> 3, body.blockPosition().getZ() >> 3),
                () -> String.format(Locale.ROOT, "away=%d pull=%.0f", AquaticLife.ticksAway(body), pull),
                () -> new WaterSide(body, this::missesAloud)));
    }

    private boolean atWaterSide() { return runner != null && "water_side".equals(runner.intent().id()); }

    private void updateAmphibious(boolean active) {
        long now = body.level().getGameTime();
        metAshore.values().removeIf(until -> until <= now);
        boolean wet = body.isInWaterOrBubble();
        if (wet) {
            if (enteredWaterAt < 0) enteredWaterAt = now;
            amphibiousBed = null;
            amphibiousBedScanned = false;
            if (active && now >= underwaterChatAt && now - enteredWaterAt >= 40
                    && !body.isPanicking() && body.life().mealTicks() == 0 && !body.life().isSleeping()) {
                underwaterChatAt = now + 400 + body.getRandom().nextInt(400);
                body.speak("shell_underwater");
            }
        } else {
            enteredWaterAt = -1;
            if (runner == null || !"sun_ashore".equals(runner.intent().id())) amphibiousSunStand = null;
            if (runner == null || !"meet_ashore".equals(runner.intent().id())) {
                amphibiousPeer = null;
                amphibiousMeetStand = null;
            }
        }
        if (!active || body.isPassenger() || !AquaticLife.selfReliant(body)) {
            amphibiousBed = null;
            amphibiousBedScanned = false;
            if (!wet) {
                amphibiousSunStand = null;
                amphibiousPeer = null;
                amphibiousMeetStand = null;
            }
            return;
        }
        if (now < nextAmphibiousScan) return;
        nextAmphibiousScan = now + 20;
        if (!wet) {
            amphibiousBed = null;
            int tests = 0;
            for (var edge : Waters.edges(body, body.position(), WaterSide.LOOK, false)) {
                var bed = AmphibiousWater.bedCell(body, edge.water());
                if (bed == null) continue;
                if (++tests > 6) break;
                if (body.life().reachable(bed, false)) {
                    amphibiousBed = bed;
                    break;
                }
            }
            if (amphibiousBed != null) AquaticLife.clearStranded(body);
            amphibiousBedScanned = true;
            return;
        }
        amphibiousSunStand = null;
        int sunTests = 0, sunChecked = 0;
        for (var edge : Waters.edges(body, body.position(), 12, false)) {
            if (++sunChecked > 16) break;
            var stand = edge.stand(body.getBbWidth());
            var cell = BlockPos.containing(stand);
            if (!body.level().canSeeSky(cell)) continue;
            if (++sunTests > 4) break;
            if (body.life().reachable(cell, false)) {
                amphibiousSunStand = stand;
                break;
            }
        }
        if (runner != null && "meet_ashore".equals(runner.intent().id())) return;
        amphibiousPeer = null;
        amphibiousMeetStand = null;
        var peers = body.level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(16, 4, 16),
                other -> other != body && other.isAlive() && !other.isPassenger() && !other.isInWaterOrBubble()
                        && !metAshore.containsKey(other.getUUID())
                        && (Senses.sees(body, other) || Senses.hears(body, other.getEyePosition(), null, Cue.FAMILY_CALL)));
        peers.sort(Comparator.comparingDouble(body::distanceToSqr));
        int peerTests = 0;
        for (var peer : peers) {
            if (++peerTests > 3) break;
            var stand = Vec3.atBottomCenterOf(peer.blockPosition());
            if (body.life().dryStand(peer.blockPosition()) && body.life().reachable(peer.blockPosition(), false)) {
                amphibiousPeer = peer;
                amphibiousMeetStand = stand;
                break;
            }
        }
    }

    /** Same {@link WaterHome} wishes and {@link AquaticLife} memory as hat-boat aquatic bodies, adapted to walking in and out of water. */
    private void amphibious(List<Desire> out) {
        if (body.isPassenger() || !AquaticLife.selfReliant(body)) return;
        var life = body.life();
        var p = life.personality();
        var headcount = body.family().headcount();
        var perceived = headcount.perceivedNow();
        long now = body.level().getGameTime();
        String running = runner == null ? null : runner.intent().id();
        boolean wet = body.isInWaterOrBubble();
        boolean dusk = AquaticLife.dusk(body.level()), rain = AquaticLife.rain(body);
        boolean heldShore = dusk || rain || body.isPanicking() || life.nutrition() < 35 || life.energy() < 30 || body.family().shoreBirthDue();
        boolean heldReturn = WaterHome.amphibiousHeld(
                body.isVehicle() || body.family().carry().carrying(),
                perceived.stream().anyMatch(y -> y.life().isSleeping()) || headcount.sleeperNear(),
                body.family().searchingChild() || !headcount.away().isEmpty() || body.family().strayInSight(),
                !headcount.nursing().isEmpty() || body.family().hasChildAwaitingFeed(),
                perceived.stream().anyMatch(y -> !y.profile().amphibious() && !y.isInWaterOrBubble()),
                body.family().shoreBirthDue(),
                life.energy());
        boolean sunny = amphibiousSunStand != null && body.level().canSeeSky(BlockPos.containing(amphibiousSunStand));
        if ("sun_ashore".equals(running) && !heldShore && sunny) {
            var stand = amphibiousSunStand;
            double stay = Math.max(42, WaterHome.sunWish(2400, true, life.temperature().hot(), p.boldness(), p.attachment()));
            out.add(Desire.of(DOMAIN, "sun_ashore", floor(stay), () -> List.of(BlockPos.containing(stand)),
                    () -> "basking", () -> AmphibiousWater.sun(body, stand, WaterHome.sunBaskTicks(p.boldness(), p.attachment()))));
        }
        if ("meet_ashore".equals(running) && !heldShore && amphibiousPeer != null && amphibiousPeer.isAlive() && !amphibiousPeer.isInWaterOrBubble()) {
            out.add(Desire.of(DOMAIN, "meet_ashore", floor(46), () -> List.of(amphibiousPeer.getUUID()),
                    () -> "peer=" + amphibiousPeer.getUUID(), () -> AmphibiousWater.meet(body, amphibiousPeer,
                            amphibiousMeetStand != null ? amphibiousMeetStand : amphibiousPeer.position(),
                            id -> metAshore.put(id, now + 1200 + 12L * (100 - p.attachment())))));
        }
        if ("return_water".equals(running) && amphibiousRunningBed != null && !body.isPanicking() && !heldReturn) {
            var bed = amphibiousRunningBed;
            out.add(Desire.of(DOMAIN, "return_water", floor(Math.max(35, homeWish())),
                    () -> List.of(bed, body.blockPosition().getX() >> 3, body.blockPosition().getZ() >> 3),
                    () -> "continuing bed=" + bed.toShortString(),
                    () -> AmphibiousWater.enter(body, bed)));
        }
        if (!wet) {
            double foodStay = WaterHome.food(hunger(life.nutrition()), life.foodAtHand(), body.forage().fruitlessSearch(), false).stay();
            double pull = Math.max(Math.max(foodStay, weatherNow().draw()), breed());
            boolean hasNest = life.homeStand() != null;
            double nightPull = dusk && hasNest ? num("night_pull", 60) : 0;
            double want = WaterHome.weighed(homeWish(), 0, pull, nightPull, heldReturn);
            if (!"return_water".equals(running) && amphibiousBed != null) {
                var bed = amphibiousBed;
                out.add(Desire.of(DOMAIN, "return_water", floor(want),
                        () -> List.of(bed, body.blockPosition().getX() >> 3, body.blockPosition().getZ() >> 3),
                        () -> String.format(Locale.ROOT, "wish=%.0f pull=%.0f bed=%s", homeWish(), pull, bed.toShortString()),
                        () -> {
                            amphibiousRunningBed = bed;
                            return AmphibiousWater.enter(body, bed);
                        }));
            } else if (!"return_water".equals(running) && amphibiousBedScanned) {
                offerWaterSide(out, false);
            }
            return;
        }
        if (!"return_water".equals(running)) amphibiousRunningBed = null;
        if (heldShore) return;
        long inWaterTicks = enteredWaterAt < 0 ? 0 : Math.max(0, now - enteredWaterAt);
        if (!"sun_ashore".equals(running) && sunny) {
            double sun = WaterHome.sunWish(inWaterTicks, true, life.temperature().hot(), p.boldness(), p.attachment());
            if (sun > 0) {
                var stand = amphibiousSunStand;
                out.add(Desire.of(DOMAIN, "sun_ashore", floor(sun),
                        () -> List.of(BlockPos.containing(stand)),
                        () -> String.format(Locale.ROOT, "in_water=%d sun=%.0f", inWaterTicks, sun),
                        () -> AmphibiousWater.sun(body, stand, WaterHome.sunBaskTicks(p.boldness(), p.attachment()))));
            }
        }
        if (!"meet_ashore".equals(running) && amphibiousPeer != null && amphibiousMeetStand != null && !body.mind().feeling().mourning()) {
            var peer = amphibiousPeer;
            var stand = amphibiousMeetStand;
            double meet = WaterHome.meetWish(p.friendliness(), p.attachment(), p.boldness(),
                    Bonds.careOrMate(body, peer), body.distanceTo(peer));
            if (meet > 0) {
                out.add(Desire.of(DOMAIN, "meet_ashore", floor(meet),
                        () -> List.of(peer.getUUID()),
                        () -> String.format(Locale.ROOT, "peer=%s meet=%.0f", peer.getUUID(), meet),
                        () -> AmphibiousWater.meet(body, peer, stand,
                                id -> metAshore.put(id, now + 1200 + 12L * (100 - p.attachment())))));
            }
        }
    }

    /** Now and then, not at every try. */
    private boolean missesAloud() {
        long now = body.level().getGameTime();
        if (now < missedAloudUntil) return false;
        missedAloudUntil = now + WaterHome.sayGap(body.life().personality().attachment());
        return true;
    }

    private static double hunger(float nutrition) { return Math.max(0, num("hunger_from", 55) - nutrition) * num("hunger_slope", 3); }

    /** Fair-weather hunger of dependent young without hat stores (never pulls across water in rain or dusk). */
    private static double youngHunger(PlacedHatEntity hat, List<YukkuriEntity> young, boolean rain, boolean dusk,
                                      boolean hasLarderFood, boolean aboard) {
        if (rain || dusk || hasLarderFood) return 0;
        return young.stream().filter(y -> aboard ? AquaticLife.aboard(y, hat) || hat != null && y.getVehicle() == hat.owner()
                        : AquaticLife.ashore(y) && !y.isPassenger())
                .mapToDouble(y -> hunger(y.life().nutrition())).max().orElse(0);
    }

    /** What a mate draws her: none while she mourns, nor one she neither sees nor remembers near. */
    private double breed() {
        var mateId = body.family().partner();
        boolean mateNear = mateId != null && body.level() instanceof ServerLevel server
                && server.getEntity(mateId) instanceof YukkuriEntity mate && mate.isAlive()
                && (Senses.sees(body, mate) || body.component(YukkuriComponents.COMPANION_MEMORY).current(mateId));
        return body.family().ready(false) && mateNear && !body.mind().feeling().mourning() ? num("breed_need", 35) : 0;
    }

    /** Rain or thunder on her (or on passengers she carries): how much it draws her to cover, whether she is past her own tolerance and whether it cannot wait. */
    private record Wet(boolean soaked, boolean urgent, boolean passengerRain, double draw) {}

    private Wet weatherNow() {
        var life = body.life();
        var personality = life.personality();
        boolean thunder = body.status().reactions().weather().thunderFrightened(body.level().getGameTime());
        boolean storm = body.level().isThundering();
        boolean rainHit = life.rainOnBody();
        boolean passengerRain = false;
        float wet = life.wetness();
        var ride = AquaticLife.riding(body);
        if (ride != null && ride.owner() == body) {
            for (var rider : AquaticLife.ridersOn(ride, body)) {
                if (rider.life().rainOnBody()) {
                    passengerRain = true;
                    wet = Math.max(wet, rider.life().wetness());
                }
            }
        }
        boolean soaked = rainHit && life.wetPastTolerance();
        boolean earlyCover = passengerRain || rainHit && RainShelter.darkeningEarlyCover(
                storm || body.level().getRainLevel(1.0f) >= 0.35f, storm, personality.intelligence(), body.family().adult());
        float tol = RainShelter.tolerance(personality.boldness(), personality.intelligence());
        double coverWant = soaked || earlyCover
                ? RainShelter.coverDesire(wet, tol, body.body().healthRatio(), storm, life.nutrition(),
                        0, personality.intelligence(), body.family().adult())
                : 0;
        if (passengerRain && coverWant < floor(num("cruise_want", 30) + 10)) coverWant = num("cruise_want", 30) + 10;
        boolean urgent = thunder || coverWant > 0
                && RainShelter.coverUrgent(wet, tol, body.body().healthRatio(), storm, life.nutrition(), body.family().adult());
        // Thunder adds to the rain, never cancels it: a soaked body keeps its wet pull through a clap.
        double draw = Math.max(thunder ? ThunderFear.ashoreNeed(num("thunder_need", 60), personality.boldness()) : 0, coverWant);
        return new Wet(soaked, urgent, passengerRain, draw);
    }

    /** Perceived cold on this body (and on riders she carries aboard her hull), weighed by the shared warmth curve. */
    private record Cold(boolean cold, boolean freezing, double share, boolean mustReturn, boolean urgent, double draw,
                        boolean wokenEscape) {}

    private int coldBandNow(PlacedHatEntity hat) {
        var temp = body.life().temperature();
        boolean cold = temp.cold();
        boolean freezing = temp.freezing();
        double share = temp.exposureShare();
        if (hat != null && hat.owner() == body) {
            for (var rider : AquaticLife.ridersOn(hat, body)) {
                var rt = rider.life().temperature();
                if (rt.cold()) {
                    cold = true;
                    freezing |= rt.freezing();
                    share = Math.max(share, rt.exposureShare());
                }
            }
        }
        return WaterHome.coldBand(cold, freezing, share);
    }

    private Cold coldNow(PlacedHatEntity hat, double bankDist, double paddlePace, double paddleCost) {
        var life = body.life();
        var temp = life.temperature();
        boolean cold = temp.cold();
        boolean freezing = temp.freezing();
        double share = temp.exposureShare();
        if (hat != null && hat.owner() == body) {
            for (var rider : AquaticLife.ridersOn(hat, body)) {
                var rt = rider.life().temperature();
                if (rt.cold()) {
                    cold = true;
                    freezing |= rt.freezing();
                    share = Math.max(share, rt.exposureShare());
                }
            }
        }
        boolean woken = life.coldWakeEscapeActive();
        if (!cold) return new Cold(false, false, 0, false, false, 0, woken);
        boolean mustReturn = WaterHome.boatColdReturn(true, freezing, share, life.energy(), bankDist, paddlePace, paddleCost, woken);
        double draw = NeedDesire.warmth(true, true, freezing, share, mustReturn);
        boolean urgent = mustReturn || share >= 0.25;
        return new Cold(true, freezing, share, mustReturn, urgent, draw, woken);
    }

    /** Nearest reachable warm land refuge (own warm home stand first, else nearby heat/nest/sun) when leaving water for cold. */
    private BlockPos warmLandTarget() {
        var life = body.life();
        var home = life.homeStand();
        if (home != null && !life.temperature().coldAt(home)) return home;
        return life.temperature().warmRescueStand(body.blockPosition(), 16);
    }

    private boolean wetHeld(boolean rain, boolean dusk, boolean soaked) {
        var life = body.life();
        return rain && (dusk || soaked
                || life.wetness() >= RainShelter.dashWetLimit(life.nutrition(), body.body().healthRatio(), body.level().isThundering()));
    }

    private static double floor(double desire) { return desire >= num("floor", 20) ? desire : 0; }

    /** Where her hull lies, four cells wide: a failed trip over the water is not offered again for the one cell another errand moved it. */
    private static List<Integer> region(PlacedHatEntity hat) {
        var c = cell(hat);
        return List.of(c.getX() >> 2, c.getY(), c.getZ() >> 2);
    }
    private static List<Integer> regionOrEmpty(PlacedHatEntity hat) { return hat == null ? List.of() : region(hat); }
    /** The hat's calm cell, or its block: what a route or a landing is chosen from (a stable fact while it drifts). */
    private static BlockPos cell(PlacedHatEntity hat) {
        var c = Waters.cell(hat);
        return c != null ? c : hat.blockPosition();
    }
    private static BlockPos cellOrZero(PlacedHatEntity hat) { return hat == null ? BlockPos.ZERO : cell(hat); }
    private static String formOrNone(PlacedHatEntity hat) { return hat == null ? "none" : form(hat); }

    private record Day(PlacedHatEntity hat, boolean aboard, List<YukkuriEntity> young, List<UUID> nursing,
                       boolean dusk, boolean rain, boolean soaked, boolean nightAshore, boolean birth, boolean saving,
                       double hunger, double foodNeed, Vec3 foodSpot, double weather, boolean weatherUrgent, boolean passengerRain) {}

    private Day observeOwner(boolean saving) {
        var hat = AquaticLife.hat(body);
        boolean aboard = AquaticLife.aboard(body, hat);
        if (body.isPassenger() && !aboard) return null;
        var life = body.life();
        boolean dusk = AquaticLife.dusk(body.level()), rain = AquaticLife.rain(body);
        double hunger = hunger(life.nutrition());
        var young = body.family().headcount().perceivedNow();
        boolean hasLarderFood = hat != null && HullLarder.of(hat) != null && HullLarder.of(hat).has(life::seeksFood);
        // Fair-weather hungry young with no hat stores also pull her across water for food (never in rain: open hulls take rain damage).
        double youngHunger = youngHunger(hat, young, rain, dusk, hasLarderFood, aboard);
        double foodNeed = Math.max(hunger, youngHunger);
        // Hunger (hers, or a hungry dependent's in fair weather) draws her to the bank, or keeps her there, only while food of hers
        // lies there: a bank without it feeds nobody, and she looks across the water instead. Starvation stays real.
        // Ashore it is food she can walk to; afloat, food lying on a bank she could land beside.
        var foodSpot = foodNeed > 0 ? foodAshore(body, !aboard) : null;
        boolean landFood = foodSpot != null;
        double landHunger = landFood ? foodNeed : 0;
        // Rain she has taken past her own tolerance (the interval her young hide by: timid and clever turn for the bank at the first
        // drops, bold ones once soaked) draws her ashore; thunder draws by her boldness.
        var personality = life.personality();
        var wet = weatherNow();
        boolean soaked = wet.soaked(), weatherUrgent = wet.urgent(), passengerRain = wet.passengerRain();
        double weather = wet.draw();
        // Tired below the energy a voyage takes: rest comes only on dry ground (grounded rest), so it draws her ashore and keeps her there.
        // R6: the night is slept on the water, so dusk pulls her ashore only in rain or thunder, or on a night when no still water could be had.
        long night = Math.floorDiv(body.level().getDayTime(), 24000L);
        if (dusk && hat != null && drive().refused(key("night_rest"), List.of(region(hat), night, young.size()))) shoreNight = night;
        boolean nightAshore = dusk && (rain || shoreNight == night);
        // The birth's own lead also forbids departures after landing, until delivery is complete.
        var brood = body.family().brood();
        boolean birth = body.family().shoreBirthDue();
        if (birth && !brood.id.equals(shoreBrood)) {
            shoreBrood = brood.id;
            GameplayLog.event(body, "aquatic", "birth shore return brood={} remaining={} aboard={} reason=birth_lead lead={}",
                    brood.id, brood.duration - brood.elapsed, aboard, body.family().currentShoreBirthLead());
        }
        pressure = Math.min(100, Math.max(Math.max(landHunger, weather), Math.max(nightAshore ? num("night_pull", 60) : 0, rain ? num("rain_pull", 60) : 0)));
        LeaveBehind.update(body, saving);
        if (comforted != null) comforted.values().removeIf(until -> until <= body.level().getGameTime());
        for (var y : young) {
            if (canFeed(body, y, hat) && (AquaticLife.ashore(y) || y.getVehicle() == body || hat != null && y.getVehicle() == hat))
                body.family().careDecisions().decide(y, CareDecisionLedger.Need.FEED,
                        y.life().nutrition() < 30 || !y.childhood().firstMealDone());
        }
        var nursing = body.family().headcount().nursing();
        if (!aboard) {
            if (!birth && !nursing.isEmpty() && AquaticLife.ashore(body)) {
                int suppressed = GameplayLog.admit(body, "aquatic", "nursery.ashore", 1200);
                if (suppressed >= 0) GameplayLog.limitedEvent(body, "aquatic", suppressed,
                        "set_out held reason=newborn_care children={}", nursing);
            }
        } else if (young.stream().anyMatch(y -> nursing.contains(y.getUUID()) && onTheWater(y))) {
            GameplayLog.limited(body, "aquatic", "nursery.aboard", 1200,
                    "departure held reason=newborn_care children={}", nursing);
        }
        if (aboard && dusk) GameplayLog.limited(body, "aquatic", "night_rest.withheld", 600,
                "night_rest {} night_ashore={} drowsy={} may_lie={} open={} rest_wait_ready={} energy={}", () -> new Object[]{
                    !nightAshore && life.drowsy() && life.mayLieDown() && !life.carrierRestOpen() ? "offered" : "withheld", nightAshore, life.drowsy(),
                    life.mayLieDown(), life.carrierRestOpen(), life.readyForCarrierRest(), Math.round(life.energy())});
        return new Day(hat, aboard, young, nursing, dusk, rain, soaked, nightAshore, birth, saving, hunger, foodNeed, foodSpot, weather, weatherUrgent, passengerRain);
    }

    private void owner(List<Desire> out, Day input) {
        var hat = input.hat();
        var young = input.young();
        var nursing = input.nursing();
        var foodSpot = input.foodSpot();
        var life = body.life();
        var personality = life.personality();
        boolean aboard = input.aboard(), birth = input.birth(), saving = input.saving(), dusk = input.dusk(), rain = input.rain();
        boolean stick = AquaticLife.stick(body), soaked = input.soaked(), nightAshore = input.nightAshore(), landFood = foodSpot != null;
        double weather = input.weather(), hunger = input.hunger(), foodNeed = input.foodNeed(), landHunger = landFood ? foodNeed : 0;
        // A grieving adult does not leave the water to seek a mate while still mourning; an unseen mate far away pulls nothing either.
        double breed = breed();
        double birthWant = birth ? num("birth_ashore_want", 200) : 0;
        long night = Math.floorDiv(body.level().getDayTime(), 24000L);
        LeaveBehind.offer(out, body, steadyFooting() && !saving);
        // Finish the first meal/toilet care ashore; a crawling child can gather for a braid lift without learning to jump.
        var unloadedNewborns = young.stream().filter(y -> !y.isPassenger() && y.family().stage() == FamilyLife.Stage.BABY && y.childhood().isNewborn()
                && y.childhood().shouldStayWithParents()).toList();
        boolean nursery = !nursing.isEmpty();
        // Her count of the children she has with her: one missing, heard crying or decided on is dealt with before the rest of her day.
        var headcount = body.family().headcount();
        offerCount(out, headcount, saving || birth || nursery || !steadyFooting());
        if (!aboard) {
            // labour's shore requirement is urgent unless saving a drowning child: it comes before every ordinary want, a committed departure included
            if (birth && hat != null && !Ashore.landed(body, hat)) out.add(Desire.of(DOMAIN, "come_ashore", floor(birthWant),
                    () -> List.of(cellOrZero(AquaticLife.hat(body)), body.family().shoreBirthDue()),
                    () -> "birth_lead", () -> Ashore.come(body)).as(saving ? Tier.ORDINARY : Tier.URGENT));
            // A running weather come_ashore stays offered on the bank until its hat is taken up, so weather:shelter waits for the landing to finish.
            if (!birth && runner != null && "come_ashore".equals(runner.intent().id()) && hat != null && !Ashore.landed(body, hat) && AquaticLife.weatherAshore(body))
                out.add(Desire.of(DOMAIN, "come_ashore", floor(Math.max(weather, num("wet_need", 70))),
                        () -> List.of(cellOrZero(AquaticLife.hat(body)), AquaticLife.weatherAshore(body)),
                        () -> "weather_landing", () -> Ashore.come(body)).as(Tier.URGENT));

            // A missing stick never keeps her ashore: SetOut takes one lying (or afloat beside the bank) within reach first, and afloat
            // she goes for sticks on the water or comes ashore for one (fetch_stick, come_ashore).
            boolean nearStick = !stick && Waters.stick(body, 10, true) != null;
            boolean asleep = young.stream().anyMatch(y -> y.life().isSleeping() && !AquaticLife.aboard(y, hat)) || headcount.sleeperNear();
            boolean noRoom = noRoom();
            // a search for a child ends at the child (greeting, halt) before she turns to the water
            boolean searching = body.family().searchingChild();
            // the young on her head would sink her hull into its load warning: an ordinary parent sets it down first (set_down_young)
            boolean overladen = overladen(body, hat);
            // a hungry young set down on the bank is fed there first (the ground feed takes a portion from the hull's stores beside the bank)
            boolean feedDue = feedDue(body, hat);
            boolean usable = hat == null ? life.custody().worn() : AquaticLife.afloat(hat);
            var reclaimWorld = hat == null ? null : List.of(cell(hat), form(hat));
            boolean reclaimFailed = hat != null && drive().refused(key("resolve_own_hat"), reclaimWorld);
            long now = body.level().getGameTime();
            boolean canLaunch = hat != null || !usable || Waters.berth(body) != null
                    || Waters.farShore(body, Set.of(), p -> body.forageTrip().pilfer().isBare(p, now)) != null;
            boolean boardable = hat == null ? canLaunch : !usable || reclaimFailed || Ferry.canBoard(body, hat);
            boolean hereEmpty = body.forage().fruitlessSearch() || body.forageTrip().pilfer().isBare(body.blockPosition(), now);
            boolean hasLarder = hat != null && HullLarder.of(hat) != null && HullLarder.of(hat).has(life::seeksFood);
            boolean elsewhere = foodNeed > 0 && !landFood && hereEmpty && usable && boardable && canLaunch
                    && (hasLarder || (hat != null && AquaticLife.afloat(hat)
                            ? Waters.unbareBank(hat, body, p -> body.forageTrip().pilfer().isBare(p, now)) != null
                            : Waters.unbareShore(body, p -> body.forageTrip().pilfer().isBare(p, now))));
            // One weighing with FoodPlaces: hungry ashore waits for foraging to sweep first; once searched out here she sets out
            // only if her boat has stores or an unbare bank to look at, never bouncing back to a barren puddle.
            var foodPull = WaterHome.food(foodNeed, landFood, hereEmpty, elsewhere);
            double ashoreCold = life.temperature().cold()
                    ? NeedDesire.warmth(true, true, life.temperature().freezing(), life.temperature().exposureShare(), life.temperature().urgentWarmthTier())
                    : 0;
            double pull = Math.max(Math.max(foodPull.stay(), Math.max(weather, ashoreCold)), breed);
            double hungerSeek = foodPull.seek();
            // The water is home: the wish to be back on it is there from the first moment ashore; an errand across it, for food or for the
            // child she left there, is wanted at least as much.
            boolean errand = hungerSeek > 0 || !headcount.away().isEmpty();
            double wish = homeWish(), outing = errand ? Math.max(wish, num("water_life", 60)) : wish;
            double setOut = WaterHome.weighed(outing, hungerSeek, pull, nightAshore ? num("night_pull", 60) : 0,
                    asleep || noRoom && hungerSeek == 0 || searching || birth || nursery || overladen || feedDue || wetHeld(rain, dusk, soaked));
            // Setting out begins with gathering her young: one she sees strayed from her side pulls the same way, not to a walk home first.
            if (floor(setOut) > 0 && body.family().strayInSight()) setOut += num("stray_pull", 25);
            var world = setOutFacts(body.blockPosition(), regionOrEmpty(hat), stick, nearStick, young.size(), noRoom, searching, birth,
                    nursery, overladen, landFood, hereEmpty, elsewhere, feedDue);
            boolean setOutFailed = drive().refused(key("set_out"), world);
            if (usable && boardable && !setOutFailed && !reclaimFailed) {
                var berth = hat == null ? Waters.berth(body) : null;
                if (hat != null || berth != null && Waters.edgeSeen(body, berth)) AquaticLife.clearStranded(body);
            }
            // Leaving the water for good (the night ashore, rain or thunder): the hull is taken up then. A hull that stays on the
            // water is left moored while she does something on the bank; only an unreachable one she means to set out on is gone after.
            boolean leavingWater = nightAshore || AquaticLife.weatherAshore(body);
            if (AquaticLife.ashore(body) && (!usable || !boardable || floor(setOut) == 0 || setOutFailed)) {
                for (var rider : body.family().carry().riders()) if (ParentCarry.hold(body, rider) == ParentCarry.Hold.HEAD || overladen) {
                    var riderId = rider.getUUID();
                    out.add(Desire.of(DOMAIN, "set_down_young", PlayAboard.number("hide_want"), () -> List.of(body.blockPosition(), riderId),
                            () -> (overladen ? "overladen_ashore" : "head_rider_ashore") + " child=" + riderId, () -> new Care.Transfer(body, rider, null)).on(riderId));
                    break;
                }
                // The young still riding the afloat hull come ashore too, through the family landing: a capable one hops off by
                // itself, a dependent one she takes over the rim from the bank, or boards for when the bank does not reach it.
                var rider = youngAboard(body, hat);
                if (rider != null) {
                    var riderId = rider.getUUID();
                    out.add(Desire.of(DOMAIN, "unload_young", PlayAboard.number("hide_want"),
                            () -> List.of(cellOrZero(AquaticLife.hat(body)), riderId), () -> "aboard child=" + riderId, () -> Ashore.come(body)).on(riderId));
                }
            }
            // While she makes do by the water the failed trip is not taken up again at every block she walks.
            boolean makingDo = atWaterSide();
            // Shut in on foot, the water is her way out: it is worth what getting out is worth, and as pressing. Nothing that holds
            // her ashore is overridden by it.
            double escape = floor(setOut) > 0 ? body.egress().shutInWant() : 0;
            double leave = Math.max(floor(setOut), escape);
            if (usable && boardable && !makingDo) {
                var offer = Desire.of(DOMAIN, "set_out", leave, world, this::liveSetOutWorld, () -> String.format(Locale.ROOT,
                        "wish=%.0f pull=%.0f hunger=%.0f land_food=%b weather=%.0f breed=%.0f stick=%b stick_near=%b dusk=%b rain=%b young=%d asleep=%b no_room=%b searching=%b nursery=%b overladen=%b shut_in=%.0f",
                        wish, pull, hunger, landFood, weather, breed, stick, nearStick, dusk, rain, young.size(), asleep, noRoom, searching, nursery, overladen, escape),
                        () -> new SetOut(body, this::leftAshore, () -> pressure));
                out.add(escape > 0 ? offer.as(Tier.URGENT) : offer);
            }
            // Newborns ashore go through family loading, never the solo reclaim that may finish aboard without them.
            boolean reclaiming = hat != null && !birth && !nursery && (unloadedNewborns.isEmpty() || !boardable)
                    && (leavingWater || !AquaticLife.afloat(hat) || floor(setOut) > 0 && !boardable || setOutFailed);
            // Shut in with a hull she cannot board where it lies, taking it up to set it down again is the same way out.
            double shutOut = reclaiming && !boardable ? escape : 0;
            double reclaimScore = reclaiming ? Math.max(floor(reclaimWant(hat)), shutOut) : 0;
            if (reclaiming && reclaimScore > 0) {
                var offer = Desire.of(DOMAIN, "resolve_own_hat", reclaimScore, reclaimWorld,
                        () -> { var h = AquaticLife.hat(body); return List.of(cellOrZero(h), formOrNone(h)); },
                        () -> "hat=" + form(hat) + " streak=" + reclaimStreak, () -> Ashore.reclaim(body));
                out.add(shutOut > 0 ? offer.as(Tier.URGENT) : offer);
            }
            // The way to her hull failed: she still wants the water, and goes to sit by it.
            if (makingDo || setOutFailed || reclaimFailed || !usable) offerWaterSide(out, reclaiming && !reclaimFailed && reclaimScore > 0);
            var strandedKin = saving || birth || !steadyFooting() ? null : AquaticLife.seenStrandedPassenger(body);
            if (strandedKin != null && (usable || new io.github.longshou.mcyukkuri.motor.action.Grab(strandedKin).grip(body).possible())) {
                var kinId = strandedKin.getUUID();
                out.add(Desire.urgent(DOMAIN, "fetch_stranded", num("rescue_want", 95) - 2,
                        () -> List.of(kinId, strandedKin.blockPosition(), body.blockPosition()),
                        () -> "stranded_kin=" + kinId, () -> new Follow.FetchStranded(body, strandedKin)).on(kinId));
            }
            return;
        }
        if (!AquaticLife.afloat(hat)) return;
        // A hull rocking hard, going over or being righted is no footing to set off from: she holds on until it lies still (an intent
        // already under way keeps the body; nothing new starts to fail at once on the unsteady seat).
        if (!hat.steady()) return;
        // A departure under way stays offered once she is aboard, so come_ashore/cruise never preempt boarding or strand a young.
        if (runner != null && runner.intent() instanceof SetOut && !saving && weather <= 0 && !SetOut.calledOff(body)) {
            out.add(Desire.of(DOMAIN, "set_out", floor(num("water_life", 60)), this::liveSetOutWorld,
                    () -> "finishing_departure", () -> new SetOut(body, this::leftAshore, () -> pressure)));
            return;
        }
        // A failed ordinary Release leaves the child held; the family landing owns the remaining route to dry support.
        var child = body.family().carry().childForShore();
        boolean canRow = Paddle.canRow(body, hat).ok();
        boolean shoreHopNow = Waters.brimAshore(hat, body) != null;
        boolean spentStranded = life.energy() <= 0 && !canRow && !shoreHopNow;
        if (child != null && (canRow || shoreHopNow)) {
            var childId = child.getUUID();
            var carryWorld = List.of(cell(hat), childId);
            out.add(Desire.of(DOMAIN, "carry_ashore", num("birth_ashore_want", 200), carryWorld,
                    () -> List.of(cellOrZero(AquaticLife.hat(body)), childId),
                    () -> "held_child=" + childId, () -> Ashore.come(body)).on(childId));
            // A landing that failed holds under the same facts (hull cell, child). She does not stand idle with the child in her
            // mouth meanwhile: the ordinary hull life goes on, and a paddle to another cell is what reopens the landing.
            // Nor does she skip offering boat food, water plants, rest, or urgent shore landing when hungry or spent.
            if (!drive().refused(key("carry_ashore", childId), carryWorld)
                    && !life.hungryUrgent() && life.energy() > 0) return;
        }
        var at = cell(hat);
        if (canRow) paddleOff(out, hat);
        else corneredWithoutEnergy();
        var strandedKin = saving ? null : AquaticLife.seenStrandedPassenger(body);
        if (strandedKin != null && (canRow || new io.github.longshou.mcyukkuri.motor.action.Grab(strandedKin).grip(body).possible())) {
            var kinId = strandedKin.getUUID();
            out.add(Desire.urgent(DOMAIN, "fetch_stranded", num("rescue_want", 95) - 2,
                    () -> List.of(kinId, strandedKin.blockPosition(), regionOrEmpty(AquaticLife.hat(body))),
                    () -> "stranded_kin=" + kinId, () -> new Follow.FetchStranded(body, strandedKin)).on(kinId));
        }
        // Her mate waits beside her through her own-hat water labour, so a newborn that lands in the water is within a stroke of him.
        var labouring = GuardLabour.labouringMate(body);
        if (labouring != null) out.add(Desire.of(DOMAIN, "guard_labour", num("guard_want", 90),
                () -> { var h = AquaticLife.hat(body); return List.of(cellOrZero(h), h == null ? BlockPos.ZERO : h.blockPosition(), labouring.blockPosition()); },
                () -> "mother=" + labouring.getUUID() + " hold=" + labouring.family().birthBlock(), () -> new GuardLabour(body, labouring)).on(labouring.getUUID()).aside(0.25));
        // A mate returning after the birth finished greets its newborns for the first time aboard its own afloat hat.
        // Keep offering the running intent once state.begin has set fatherMetLate, so lower-scoring desires cannot cut it off.
        var runningLate = runner != null && runner.intent() instanceof LateBirthBoat lb && !lb.satisfied() ? lb : null;
        if (runningLate != null) {
            var id = runningLate.broodId();
            out.add(Desire.of(DOMAIN, "late_birth", num("late_birth_want", 88),
                    () -> List.of(id, cellOrZero(AquaticLife.hat(body))),
                    () -> "brood=" + id, () -> runningLate).on(id).aside(0.25));
        } else {
            var lateBrood = labouring != null ? null : LateFather.findBrood(body);
            if (lateBrood != null) out.add(Desire.of(DOMAIN, "late_birth", num("late_birth_want", 88),
                    () -> List.of(lateBrood.id, cellOrZero(AquaticLife.hat(body))),
                    () -> "brood=" + lateBrood.id, () -> new LateBirthBoat(body, lateBrood)).on(lateBrood.id).aside(0.25));
        }
        double bankDist = Waters.nearestBankDist(hat, body, hat.position());
        double paddlePace = Paddle.pace(body, hat), paddleCost = Paddle.cost(body, hat);
        double cruiseReserve = WaterHome.shoreReserve(bankDist, paddlePace, paddleCost);
        var cold = coldNow(hat, bankDist, paddlePace, paddleCost);
        double rainFoodPressure = rain && (input.weather() > 0 || life.wetPastTolerance()
                || runner != null && runner.intent() instanceof ShelterAfloat)
                ? Math.max(input.weather(), floor(num("cruise_want", 30) + 10)) : 0;
        double foodPressure = Math.max(rainFoodPressure, cold.draw());
        var larder = HullLarder.of(hat);
        boolean food = larder != null && larder.has(life::seeksFood);
        double eat = eat(body);
        var eatWorld = food ? List.of(at, larder.count()) : null;
        double eatWant = food && eat > 0
                ? floor(WaterHome.boatFoodDesire(eat + num("eat_bonus", 15), life.nutrition(), false, foodPressure, life.energy(), cruiseReserve))
                : 0;
        if (eatWant > 0) {
            var eatDesire = Desire.of(DOMAIN, "eat_aboard", eatWant, eatWorld,
                    () -> { var h = AquaticLife.hat(body); var l = h == null ? null : HullLarder.of(h); return List.of(cellOrZero(h), l == null ? 0 : l.count()); },
                    () -> "nutrition=" + Math.round(life.nutrition()) + " stores=" + larder.count(), () -> Provision.eat(body));
            out.add(life.nutrition() < HungerDrive.STARVING ? eatDesire.as(Tier.URGENT) : eatDesire);
        }
        var boatFood = offerBoatForage(out, hat, larder, eat, canRow, true, foodPressure, cruiseReserve);
        var catchable = boatFood.catchable();
        var forageWorld = catchable == null ? null : List.of(region(hat), catchable.getUUID());
        var waterPlant = boatFood.plant();
        var plantWorld = waterPlant == null ? null : List.of(region(hat), waterPlant, canRow);
        // no stick aboard (never had one, or lost it: one state) and one afloat in sight she can paddle to: fetch it.
        // A capsize or a righting changes the hull itself, so what failed before it is not a fact of this hull any more.
        var floating = stick ? null : Waters.floatingStick(hat, (int) num("stick_sight", 16));
        if (floating != null && !canRow && hat.distanceToSqr(floating) > Waters.GRAZE_REACH * Waters.GRAZE_REACH) floating = null;
        if (floating != null) {
            var stickId = floating.getUUID();
            var targetStick = floating;
            out.add(Desire.of(DOMAIN, "fetch_stick", floor(num("stick_want", 55)),
                    () -> { var h = AquaticLife.hat(body); return List.of(regionOrEmpty(h), stickId, targetStick.blockPosition(), h == null ? 0 : HullAfloat.capsizeCount(h)); },
                    () -> "item at=" + GameplayLog.at(targetStick.position()), () -> Provision.stick(body, targetStick)).on(stickId));
        }
        care(out, hat, young);
        DrinkAboard.offer(out, body, hat);
        boolean loosened = danceLoosenedHat != null && danceLoosenedHat.equals(hat.getUUID());
        BoatToilet.offer(out, body, hat, loosened, () -> danceLoosenedHat = null);
        BoatDance.offer(out, body, hat, loosened, () -> danceLoosenedHat = hat.getUUID());
        // Newborns in her care on the water (in her hat, her mate's, or the water itself) hold her where she is; those ashore are young
        // left ashore like any other, and pull her to them (young_ashore).
        if (young.stream().anyMatch(y -> nursing.contains(y.getUUID()) && onTheWater(y))) return;
        // What pulls her back to the bank is only what she knows of her own children: one she decided to find, one she left meaning to
        // return (the pull rises with the time since), and one she sees standing on dry ground that she has not accounted for (not off on its
        // own first voyage). A child she never saw, or one she left for good, pulls nothing.
        // A child she sees (or heard answer her call) boarding this hull, or aboard it, is not left behind: it pulls her ashore nowhere.
        // The call to it is scored from the unfiltered pulls, so the fetch stays competitive while it comes.
        var pulls = headcount.pulls();
        var pulling = ashorePulls(hat, pulls);
        long ashore = pulling.size();
        double youngPull = pulling.values().stream().mapToDouble(Double::doubleValue).max().orElse(0) * num("young_ashore_need", 60);
        // the child she is going back for: the bank she left it on, as she saw it
        BlockPos fetch = pulling.entrySet().stream().max(Map.Entry.comparingByValue()).map(e -> headcount.lastSeen(e.getKey())).orElse(null);
        // no stick aboard pulls her ashore only when one lies there to be had; hunger only with nothing aboard or afloat she can eat
        boolean toHave = !stick && Waters.stick(body, 12, false) != null;
        boolean fed = food && !drive().refused(key("eat_aboard"), eatWorld)
                || catchable != null && !drive().refused(key("forage", catchable.getUUID()), forageWorld)
                || waterPlant != null && !drive().refused(key("graze_aboard"), plantWorld);
        // The hull sits low and rocks under her young's weight (its load warning): a parent who reads it so takes the family ashore to
        // unload before it goes over, by what she reads of it (a dim parent may read it wrong and keep going: FEATURES 载重).
        boolean heavy = overladen(body, hat);
        // A hungry head rider with no free cabin place is out of her mouth's reach: she is fed on dry ground.
        boolean headFeed = young.stream().anyMatch(y -> y.getVehicle() == body && ParentCarry.hold(body, y) == ParentCarry.Hold.HEAD
                && hungryYoung(body, y, hat) && hat.places(y, SeatTarget.Kind.CABIN, 1).isEmpty());
        // The kin a person struck ashore draws her to the bank it lies on, once she dares (family/KinWitness); from there she walks to it.
        var hurtKin = hurtKinAshore(hat);
        double kinPull = hurtKin == null ? 0 : body.kinWitness().returnWant();
        boolean verdictAshore = !saving && LeaveBehind.wantsAshore(body);
        double verdictPull = verdictAshore ? num("leave_want", 100) : 0;
        boolean waterlessThirst = DrinkAboard.waterless(body, hat);
        double thirstPull = waterlessThirst ? NeedDesire.drink(life.dryness(), true) : 0;
        long now = body.level().getGameTime();
        BlockPos unbareBank = foodNeed > 0 && !fed && !landFood
                ? Waters.unbareBank(hat, body, p -> body.forageTrip().pilfer().isBare(p, now)) : null;
        var foodPull = WaterHome.food(foodNeed, fed, !fed, landFood || unbareBank != null);
        double hungerPull = foodPull.seek();
        var world = afloatFacts(region(hat), stick, young.size(), ashore, birth, heavy, nightAshore, landFood, unbareBank != null, headFeed, verdictAshore, kinPull > 0, waterlessThirst, canRow, coldBandNow(hat), WaterHome.energyBand(life.energy()), headcount.summary());
        boolean thunder = body.status().reactions().weather().thunderFrightened(body.level().getGameTime());
        var runningShelter = runner != null && runner.intent() instanceof ShelterAfloat sa && !sa.satisfied() ? sa : null;
        boolean landingAshoreNow = runner != null && runner.intent() instanceof Ashore a && a.landing() && !a.satisfied();
        var curCell = Waters.cell(hat);
        BlockPos coverWater = !rain || child != null || thunder ? null
                : runningShelter != null ? runningShelter.berth()
                : (soaked || input.weather() > 0 || life.rainOnBody() || input.passengerRain())
                        ? Waters.rainShelter(hat, body, 14, p -> !drive().refused(key("shelter_afloat", p), List.of(region(hat), p, canRow)))
                        : null;
        var shelterWorld = coverWater == null ? null : List.of(region(hat), coverWater, canRow);
        boolean coverReachable = coverWater != null
                && (canRow || curCell != null && coverWater.equals(curCell) && Waters.shelteredWater(hat, body, curCell))
                && (runningShelter != null || !drive().refused(key("shelter_afloat", coverWater), shelterWorld));
        double coverDist = coverReachable
                ? Waters.surface(body.level(), coverWater).subtract(hat.position()).horizontalDistance()
                : Double.POSITIVE_INFINITY;
        boolean dryUnderCover = coverReachable && curCell != null && coverWater.equals(curCell)
                && !life.rainOnBody() && !input.passengerRain() && Waters.shelteredWater(hat, body, curCell);
        boolean shoreFailed = drive().refused(key("come_ashore"), world);
        boolean canShore = (canRow || shoreHopNow) && !shoreFailed;
        var refuge = !rain || child != null ? WaterHome.RainRefuge.NONE
                : runningShelter != null && coverReachable ? WaterHome.RainRefuge.SHELTER_AFLOAT
                : landingAshoreNow && (canRow || shoreHopNow) ? WaterHome.RainRefuge.COME_ASHORE
                : WaterHome.chooseRainRefuge(thunder, dryUnderCover, coverReachable, coverDist,
                        canShore, shoreHopNow, bankDist, life.energy(), paddlePace, paddleCost);
        boolean weatherToShore = !rain || child != null || refuge == WaterHome.RainRefuge.COME_ASHORE;
        double nonWeatherPull = Math.max(Math.max(Math.max(verdictPull, kinPull), thirstPull),
                Math.max(Math.max(Math.max(hungerPull, toHave ? num("stick_need", 50) : 0), heavy ? num("load_need", 70) : 0),
                Math.max(Math.max(birthWant, headFeed ? num("head_feed_need", 70) : 0),
                        Math.max(breed, Math.max(nightAshore ? num("night_pull", 60) : 0, youngPull)))));
        double coldPull = child == null ? cold.draw() : 0;
        double pull = Math.max(nonWeatherPull, Math.max(weatherToShore ? weather : 0, coldPull));
        // Which bank she lands on follows what draws her most: food seen on a bank, an unbare bank to search, the child her verdict is for, or the child she left.
        boolean foodLeave = hungerPull > 0 && hungerPull >= pull && foodSpot == null;
        boolean coldPullActive = coldPull > 0 && coldPull >= pull && child == null;
        BlockPos toward = hungerPull > 0 && hungerPull >= pull ? (foodSpot != null ? BlockPos.containing(foodSpot) : unbareBank)
                : verdictPull > 0 && verdictPull >= pull ? LeaveBehind.ashoreAt(body)
                : kinPull > 0 && kinPull >= pull ? BlockPos.containing(hurtKin)
                : youngPull > 0 && youngPull >= pull ? fetch : null;
        Supplier<String> why = () -> String.format(Locale.ROOT, "kin=" + Math.round(kinPull) + " hunger=%.0f food_aboard=%b land_food=%b unbare=%b stick=%b stick_ashore=%b weather=%.0f cold=%.0f cold_wake=%b breed=%.0f birth=%.0f young_ashore=%d ids=%s dusk=%b rain=%b heavy=%b head_feed=%b refuge=%s",
                hunger, food, landFood, unbareBank != null, stick, toHave, weather, coldPull, cold.wokenEscape(), breed, birthWant, ashore, pulling.keySet(), dusk, rain, heavy, headFeed, refuge);
        // The weather pull is an urgent retreat like the land goal's shelter run: it starts on the evaluation that notices it, no sustain;
        // labour's shore requirement is urgent unless saving a drowning child (a child held in her mouth is carry_ashore's: that
        // landing keeps its own commitment and is not preempted).
        boolean weatherPull = weatherToShore && weather > 0 && pull == weather && child == null;
        boolean endVoyage = WaterHome.voyageMustEnd(life.nutrition(), life.energy(), bankDist, paddlePace, paddleCost, fed, heavy);
        boolean starvingFood = life.nutrition() < HungerDrive.STARVING && hungerPull > 0 && hungerPull >= pull;
        double shoreOffer = floor(pull);
        if (shoreOffer == 0 && landingAshoreNow && (canRow || shoreHopNow) && !shoreFailed && runner.intent().progress() >= 0.5)
            shoreOffer = floor(num("cruise_want", 30) + 5);
        var ashoreDesire = Desire.of(DOMAIN, "come_ashore", shoreOffer, world, this::liveAfloatWorld, why, () -> {
            if (heavy) {
                // she feels it sit low and wallow with her young aboard: a worried cry before she turns for the bank
                Performances.play(body, "sad.hat_load_heavy", Facts.of(Behaviors.BOAT_ROCK_STARTLE));
                var read = hat.loadRead(body);
                GameplayLog.event(body, "aquatic", "load heavy hat={} ratio={} est={} limit={} riders={} reason=unload_ashore", hat.getUUID(),
                        String.format(Locale.ROOT, "%.3f", hat.loadRatio()), String.format(Locale.ROOT, "%.3f", read.perceived()),
                        String.format(Locale.ROOT, "%.3f", read.limit()), hat.getPassengers().size() - 1);
            } else if (soaked && pull == weather) {
                // the rain she has taken is what turns her: the same worried face and line her young show on the brim, then the bank
                String face = RainShelter.face(body), line = RainShelter.line();
                body.forceReaction(face, line, FaceRules.Tier.MEDIUM);
                body.beat("rain_hide", line);
                GameplayLog.event(body, "aquatic", "rain reaction face={} line={} wetness={} boldness={} hat={} reason=ashore",
                        face, line, Math.round(life.wetness()), personality.boldness(), hat.getUUID());
            } else if (coldPullActive) {
                GameplayLog.limited(body, "temperature", "boat.cold_want", 600,
                        "boat warmth wanted felt={} exposure={} urgent={} woken={} bank={} energy={}",
                        String.format(Locale.ROOT, "%.2f", life.temperature().feltReading()),
                        Math.round(cold.share() * 100), cold.urgent(), cold.wokenEscape(),
                        String.format(Locale.ROOT, "%.1f", bankDist), Math.round(life.energy()));
            }
            var dest = toward != null ? toward : coldPullActive ? warmLandTarget() : null;
            return Ashore.come(body, dest, foodLeave);
        }).as(birth && !saving || weatherPull && input.weatherUrgent() || coldPullActive && cold.urgent() || starvingFood || endVoyage ? Tier.URGENT : Tier.ORDINARY);
        // Going back for one young she left on the bank: at its bank she stays aboard the hull she is already sitting in and calls it
        // over (the shared family call; the hull's own boarding checks bring it aboard), and only the call is offered here, the landing
        // below stays the way on when the call fails or the trip is for something else. One already walking beside her is not called
        // from the water: she waits for it where it stands.
        var callWorld = List.of(region(hat), hat.getPassengers().size(), headcount.summary());
        var picked = pulls.entrySet().stream()
                .filter(e -> callable(e.getKey(), hat, callWorld))
                .max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
        // The call she is making stays on the table while the child comes (it is no longer "callable" once it walks beside her), until
        // the call's own patience runs out or the child is aboard.
        var making = runner != null && runner.intent() instanceof Ashore a && a.calling() ? a.callee() : null;
        var callChild = picked != null ? picked : making != null && pulls.containsKey(making) ? making : null;
        if (callChild != null) {
            var callAt = headcount.lastSeen(callChild);
            double want = num("young_ashore_need", 60) * pulls.get(callChild);
            out.add(Desire.of(DOMAIN, "call_aboard", floor(want), callWorld,
                    () -> { var h = AquaticLife.hat(body); return List.of(regionOrEmpty(h), h == null ? 0 : h.getPassengers().size(), body.family().headcount().summary()); },
                    () -> "child=" + callChild + " at=" + (callAt == null ? "none" : GameplayLog.at(Vec3.atCenterOf(callAt))),
                    () -> Ashore.call(body, callAt, callChild)).on(callChild));
        }
        if (refuge == WaterHome.RainRefuge.SHELTER_AFLOAT && coverReachable) {
            double coverStrength = Math.max(input.weather(), floor(num("cruise_want", 30) + 10));
            out.add(Desire.of(DOMAIN, "shelter_afloat", coverStrength, shelterWorld,
                    () -> { var h = AquaticLife.hat(body); return List.of(regionOrEmpty(h), coverWater, h != null && Paddle.canRow(body, h).ok()); },
                    () -> "cover=" + coverWater.toShortString() + " dist=" + String.format(Locale.ROOT, "%.1f", coverDist)
                            + " bank=" + String.format(Locale.ROOT, "%.1f", bankDist) + (dryUnderCover ? " dry" : ""),
                    () -> runningShelter != null ? runningShelter : new ShelterAfloat(body, coverWater))
                    .on(coverWater)
                    .as(input.weatherUrgent() ? Tier.URGENT : Tier.ORDINARY));
        }
        if (canRow || shoreHopNow) out.add(ashoreDesire);
        double cruiseWant = dusk || life.carrierRestOpen() || !canRow || BodyAbility.frail(body) ? 0
                : floor(WaterHome.cruiseWant(num("cruise_want", 30), life.energy(), 0, cruiseReserve));
        out.add(Desire.of(DOMAIN, "cruise", cruiseWant, world, this::liveAfloatWorld, () -> "energy=" + Math.round(life.energy()), () -> new Cruise(body)));
        // The water is where she rests: tired by day (or spent at energy 0 with no way ashore) she lies down on calm or gently drifting water.
        boolean coldEscapeNow = life.coldWakeEscapeActive() && (canRow || shoreHopNow) && !shoreFailed;
        boolean stranded = shoreFailed || !shoreHopNow || foodNeed > 0 && !fed && !landFood && unbareBank == null;
        if (!coldEscapeNow && (spentStranded || !dusk && life.drowsy()) && life.mayLieDown() && !life.carrierRestOpen() && Waters.restable(hat)
                && life.readyForCarrierRest(stranded)) {
            boolean restUrgent = spentStranded && !(food && eat > 0);
            double restWant = num("rest_aboard_want", 40);
            double shoreWant = canRow || shoreHopNow ? floor(pull) : 0;
            if (!restUrgent && !shoreFailed && shoreWant > 0) restWant = Math.min(restWant, Math.max(0, shoreWant - 1));
            if (restUrgent) restWant = Math.max(floor(pull) + 10, 105);
            out.add(Desire.of(DOMAIN, "rest_aboard", restUrgent ? restWant : floor(restWant), () -> List.of(regionOrEmpty(AquaticLife.hat(body))),
                    () -> "energy=" + Math.round(life.energy()) + (spentStranded ? " spent" : ""), () -> new RestAboard(body, stranded))
                    .as(restUrgent ? Tier.URGENT : Tier.ORDINARY));
        }
        // The night is slept in the hull on still water (R6); she settles once her body is drowsy, after what pulls her ashore (young left
        // there, hunger, load) and the care of the young aboard (feed_want 55) outrank it.

        if (dusk && !nightAshore && life.drowsy() && life.mayLieDown() && !life.carrierRestOpen() && Waters.restable(hat)
                && life.readyForCarrierRest())
            out.add(Desire.of(DOMAIN, "night_rest", floor(num("night_rest_want", 50)),
                    () -> List.of(regionOrEmpty(AquaticLife.hat(body)), Math.floorDiv(body.level().getDayTime(), 24000L), body.family().headcount().perceivedNow().size()),
                    () -> "dusk energy=" + Math.round(life.energy()) + " young=" + young.size(), () -> new NightRest(body, true)));
    }

    /** A child she misses, hears crying or has decided to find is dealt with before the rest of her day. A departure's own count needs no
     *  offer beside it, and one she decided to go to is gone to from the bank (afloat the shore pull brings her there). */
    private void offerCount(List<Desire> out, Headcount headcount, boolean held) {
        var running = runner != null && runner.innermost().intent() instanceof Count c && !c.satisfied() ? c : null;
        if (running != null && running != runner.intent()) return;
        var due = held ? null : headcount.due();
        if (due != null && due.basis() == Headcount.Basis.SEEK && !AquaticLife.ashore(body)) due = null;
        if (due == null && running != null) due = new Headcount.Due(running.target(), running.basis());
        if (due == null) return;
        var d = due;
        out.add(Desire.of(DOMAIN, "count_young", num("count_want", 75),
                () -> List.of(d, headcount.summary()),
                () -> "child=" + d.child() + " basis=" + d.basis(),
                () -> new Count(body, d.child(), d.basis(), () -> pressure)).on(d.child()));
    }

    /** Her own read of her hull says it cannot take the children she has with her, so an outing for leisure would leave one
     *  alone on the bank and she stays with them. One that paddles its own hat or whose other parent stands here is not left alone;
     *  going back for one she left is an errand; and a parent whose patience with a child can end goes without it.
     *  A departure under way was decided on when it began. */
    private boolean noRoom() {
        if (runner != null && runner.intent() instanceof SetOut) return false;
        var headcount = body.family().headcount();
        var kids = headcount.company().stream().filter(y -> !y.childhood().canSail() && !SetOut.otherParentAshore(body, y)).toList();
        return headcount.away().isEmpty() && !hullTakes(body, kids)
                && kids.stream().noneMatch(y -> LeaveBehind.leftAshoreLimit(body, y) > 0);
    }

    private record BoatFood(ItemEntity catchable, BlockPos plant) {}

    /** Shared afloat foraging and surface-plant grazing for both owners and sailing young aboard their own hat. */
    private BoatFood offerBoatForage(List<Desire> out, PlacedHatEntity hat, HullLarder larder, double eat, boolean canRow, boolean stock,
                                     double foodPressure, double shoreReserve) {
        var life = body.life();
        var catchable = (eat > 0 || stock && larder != null && larder.count() < num("stock_portions", 2) && larder.room(hat))
                ? Waters.food(hat, body, 12) : null;
        if (catchable != null && !canRow && hat.distanceToSqr(catchable) > Waters.GRAZE_REACH * Waters.GRAZE_REACH) catchable = null;
        if (catchable != null) {
            double forageWant = floor(WaterHome.boatFoodDesire(Math.max(eat, num("forage_want", 35)), life.nutrition(), true, foodPressure, life.energy(), shoreReserve));
            if (forageWant > 0) {
                var catchId = catchable.getUUID();
                var targetFood = catchable;
                var forageWorld = List.of(region(hat), catchId);
                out.add(Desire.of(DOMAIN, "forage", forageWant, forageWorld,
                        () -> List.of(regionOrEmpty(AquaticLife.hat(body)), catchId),
                        () -> "item=" + targetFood.getItem().getItem() + " at=" + GameplayLog.at(targetFood.position()), () -> Provision.forage(body, targetFood)).on(catchId));
            }
        }
        var waterPlant = eat > 0 && catchable == null ? Waters.waterPlant(hat, body, 12) : null;
        if (waterPlant != null) {
            double grazeWant = floor(WaterHome.boatFoodDesire(eat + num("eat_bonus", 15), life.nutrition(), true, foodPressure, life.energy(), shoreReserve));
            if (grazeWant > 0) {
                var plantWorld = List.of(region(hat), waterPlant, canRow);
                var grazeDesire = Desire.of(DOMAIN, "graze_aboard", grazeWant, plantWorld,
                        () -> { var h = AquaticLife.hat(body); return List.of(regionOrEmpty(h), waterPlant, h != null && Paddle.canRow(body, h).ok()); },
                        () -> "plant=" + waterPlant.toShortString() + " nutrition=" + Math.round(life.nutrition()),
                        () -> Provision.graze(body, waterPlant));
                out.add(life.nutrition() < HungerDrive.STARVING ? grazeDesire.as(Tier.URGENT) : grazeDesire);
            }
        }
        return new BoatFood(catchable, waterPlant);
    }

    /** Where she and her hull are, four cells wide each: a way aboard that failed is not tried again for a step or two. */
    private static List<Object> setOutFacts(BlockPos at, List<Integer> hull, boolean stick, boolean nearStick, int youngCount,
                                            boolean noRoom, boolean searching, boolean birth, boolean nursery, boolean overladen,
                                            boolean landFood, boolean hereEmpty, boolean elsewhere, boolean feedDue) {
        return List.of(at.getX() >> 2, at.getY(), at.getZ() >> 2, hull, stick, nearStick, youngCount, noRoom, searching, birth, nursery, overladen, landFood, hereEmpty, elsewhere, feedDue);
    }

    /** Pure live fact reader for {@code set_out}, sampled once at refusal independent of offer eligibility. */
    private Object liveSetOutWorld() {
        var hat = AquaticLife.hat(body);
        var life = body.life();
        boolean rain = AquaticLife.rain(body), dusk = AquaticLife.dusk(body.level()), stick = AquaticLife.stick(body);
        var young = body.family().headcount().perceivedNow();
        boolean nearStick = !stick && Waters.stick(body, 10, true) != null;
        boolean noRoom = noRoom();
        boolean searching = body.family().searchingChild();
        boolean birth = body.family().shoreBirthDue();
        boolean nursery = !body.family().headcount().nursing().isEmpty();
        boolean overladen = overladen(body, hat);
        boolean hasLarderFood = hat != null && HullLarder.of(hat) != null && HullLarder.of(hat).has(life::seeksFood);
        double foodNeed = Math.max(hunger(life.nutrition()), youngHunger(hat, young, rain, dusk, hasLarderFood, false));
        boolean landFood = foodNeed > 0 && foodAshore(body, true) != null;
        long now = body.level().getGameTime();
        boolean hereEmpty = body.forage().fruitlessSearch() || body.forageTrip().pilfer().isBare(body.blockPosition(), now);
        boolean usable = hat == null ? life.custody().worn() : AquaticLife.afloat(hat);
        boolean reclaimFailed = hat != null && drive().refused(key("resolve_own_hat"), List.of(cell(hat), form(hat)));
        boolean canLaunch = hat != null || !usable || Waters.berth(body) != null
                || Waters.farShore(body, Set.of(), p -> body.forageTrip().pilfer().isBare(p, now)) != null;
        boolean boardable = hat == null ? canLaunch : !usable || reclaimFailed || Ferry.canBoard(body, hat);
        boolean elsewhere = foodNeed > 0 && !landFood && hereEmpty && usable && boardable && canLaunch
                && (hasLarderFood || (hat != null && AquaticLife.afloat(hat)
                        ? Waters.unbareBank(hat, body, p -> body.forageTrip().pilfer().isBare(p, now)) != null
                        : Waters.unbareShore(body, p -> body.forageTrip().pilfer().isBare(p, now))));
        boolean feedDue = feedDue(body, hat);
        return setOutFacts(body.blockPosition(), regionOrEmpty(hat), stick, nearStick, young.size(), noRoom, searching, birth, nursery,
                overladen, landFood, hereEmpty, elsewhere, feedDue);
    }

    private static List<Object> afloatFacts(List<Integer> region, boolean stick, int youngCount, long ashore, boolean birth,
                                            boolean heavy, boolean nightAshore, boolean landFood, boolean hasUnbare,
                                            boolean headFeed, boolean verdictAshore, boolean kinPull, boolean waterlessThirst,
                                            boolean canRow, int coldBand, int energyBand, Object summary) {
        return List.of(region, stick, youngCount, ashore, birth, heavy, nightAshore, landFood, hasUnbare, headFeed, verdictAshore, kinPull, waterlessThirst, canRow, coldBand, energyBand, summary);
    }

    /** Pure live fact reader for owner afloat {@code come_ashore}/{@code cruise}, sampled once at refusal independent of offer eligibility. */
    private Object liveAfloatWorld() {
        var hat = AquaticLife.hat(body);
        var life = body.life();
        boolean dusk = AquaticLife.dusk(body.level()), rain = AquaticLife.rain(body), stick = AquaticLife.stick(body);
        var young = body.family().headcount().perceivedNow();
        long night = Math.floorDiv(body.level().getDayTime(), 24000L);
        boolean nightAshore = dusk && (rain || shoreNight == night);
        boolean hasLarderFood = hat != null && HullLarder.of(hat) != null && HullLarder.of(hat).has(life::seeksFood);
        double foodNeed = Math.max(hunger(life.nutrition()), youngHunger(hat, young, rain, dusk, hasLarderFood, true));
        boolean landFood = foodNeed > 0 && foodAshore(body, false) != null;
        double eat = eat(body);
        boolean canRow = hat != null && Paddle.canRow(body, hat).ok();
        var larder = hat == null ? null : HullLarder.of(hat);
        var eatWorld = hasLarderFood ? List.of(cell(hat), larder.count()) : null;
        var catchable = hat != null && (eat > 0 || larder != null && larder.count() < num("stock_portions", 2) && larder.room(hat))
                ? Waters.food(hat, body, 12) : null;
        if (catchable != null && !canRow && hat.distanceToSqr(catchable) > Waters.GRAZE_REACH * Waters.GRAZE_REACH) catchable = null;
        var forageWorld = catchable == null ? null : List.of(region(hat), catchable.getUUID());
        var waterPlant = hat != null && eat > 0 && catchable == null ? Waters.waterPlant(hat, body, 12) : null;
        var plantWorld = waterPlant == null ? null : List.of(region(hat), waterPlant, canRow);
        boolean fed = hasLarderFood && !drive().refused(key("eat_aboard"), eatWorld)
                || catchable != null && !drive().refused(key("forage", catchable.getUUID()), forageWorld)
                || waterPlant != null && !drive().refused(key("graze_aboard"), plantWorld);
        long now = body.level().getGameTime();
        boolean hasUnbare = hat != null && foodNeed > 0 && !fed && !landFood
                && Waters.unbareBank(hat, body, p -> body.forageTrip().pilfer().isBare(p, now)) != null;
        var headcount = body.family().headcount();
        long ashore = hat == null ? 0 : ashorePulls(hat, headcount.pulls()).size();
        boolean birth = body.family().shoreBirthDue();
        boolean heavy = overladen(body, hat);
        boolean headFeed = hat != null && young.stream().anyMatch(y -> y.getVehicle() == body
                && ParentCarry.hold(body, y) == ParentCarry.Hold.HEAD
                && hungryYoung(body, y, hat) && hat.places(y, SeatTarget.Kind.CABIN, 1).isEmpty());
        boolean verdictAshore = !saving(AquaticLife.splashing(body)) && LeaveBehind.wantsAshore(body);
        boolean kinPull = hat != null && hurtKinAshore(hat) != null;
        return afloatFacts(regionOrEmpty(hat), stick, young.size(), ashore, birth, heavy, nightAshore,
                landFood, hasUnbare, headFeed, verdictAshore, kinPull, DrinkAboard.waterless(body, hat), canRow,
                coldBandNow(hat), WaterHome.energyBand(life.energy()), headcount.summary());
    }

    /** A hungry young she has food for (her hull's stores or her mouth) and whose feeding her care decision accepted. A head rider is out of
     *  mouth reach, so it is fed on dry ground; set on the ground, it is fed there before she sets out again. */
    static boolean hungryYoung(YukkuriEntity parent, YukkuriEntity y, PlacedHatEntity hat) {
        return canFeed(parent, y, hat) && parent.family().careDecisions().accepted(y, CareDecisionLedger.Need.FEED);
    }

    private static boolean canFeed(YukkuriEntity parent, YukkuriEntity y, PlacedHatEntity hat) {
        if (!Care.hungry(parent, y) || parent.family().careDecisions().refused(y, CareDecisionLedger.Need.FEED)) return false;
        var larder = HullLarder.of(hat);
        var held = parent.family().carrying();
        boolean food = larder != null && larder.has(one -> y.life().canReceiveCareFood(one)) || !held.isEmpty() && y.life().canReceiveCareFood(held);
        return food;
    }

    /** One of her young is hungry on dry ground (or on her head, to be set down there) with food in her hull's stores: it is fed beside the
     *  bank before she takes her hat up (the stores spill when the hat is taken up) or sets out again. */
    static boolean feedDue(YukkuriEntity parent, PlacedHatEntity hat) {
        return parent.family().headcount().perceivedNow().stream().anyMatch(y -> (!y.isPassenger() && AquaticLife.ashore(y) || y.getVehicle() == parent)
                && hungryYoung(parent, y, hat));
    }

    /** Her read of her hull's load ({@code LoadSense}: what she sees of the sink and sway, with an error that shrinks with her
     *  intelligence, against her limit): aboard, it is past what she accepts; ashore, it would be once she boarded with the young she
     *  carries (on her head, in her braid or mouth). */
    static boolean overladen(YukkuriEntity body, PlacedHatEntity hat) {
        if (hat != null) return AquaticLife.aboard(body, hat) ? !hat.loadRead(body).accepts()
                : AquaticLife.onWater(hat) && hat.boardingRefusal(body) != null;
        var carried = body.getPassengers().stream().filter(p -> p instanceof YukkuriEntity).map(p -> (YukkuriEntity) p).toList();
        return !carried.isEmpty() && !hullTakes(body, carried);
    }

    /** A remembered return survives unload. Only an observed child can be newly stranded or seen setting off on its own. */
    private Map<UUID, Double> ashorePulls(PlacedHatEntity hat, Map<UUID, Double> pulls) {
        var level = (ServerLevel) body.level();
        var headcount = body.family().headcount();
        var pulling = new LinkedHashMap<UUID, Double>(pulls);
        pulling.keySet().removeIf(id -> boarding(level.getEntity(id), hat));
        for (var id : headcount.stranded())
            if (level.getEntity(id) instanceof YukkuriEntity y && AquaticLife.ashore(y) && !boarding(y, hat)
                    && !headcount.heardConvoyFor(id, hat.getUUID())
                    && (AquaticLife.hat(y) == null || AquaticLife.hat(y) == hat))
                pulling.put(id, 1.0);
        return pulling;
    }

    /** The young is aboard her hull, or she sees it (or heard it answer her call) visibly heading onto this hull. */
    private boolean boarding(Entity e, PlacedHatEntity hat) {
        return e instanceof YukkuriEntity y && (y.getVehicle() == hat
                || AquaticLife.headingTo(y, hat) && (Senses.sees(body, y) || body.family().beckonAnswered(y.getUUID())));
    }

    /** Turning away to tell a sibling to stay does not cancel the trip to a remembered berth.
     *  Only current sight supplies a child's readiness. The child's own boarding checks still decide the hop. */
    private boolean callable(UUID id, PlacedHatEntity hat, Object callWorld) {
        if (drive().refused(key("call_aboard", id), callWorld)) return false;
        var count = body.family().headcount();
        if (((ServerLevel) body.level()).getEntity(id) instanceof YukkuriEntity child && count.perceivesNow(child))
            return AquaticLife.ashore(child) && !child.isPassenger() && AquaticLife.jumper(child)
                    && !child.childhood().needsNewbornCare() && !child.life().isSleeping() && !child.isPanicking()
                    && !child.family().withinFollowDistance(body) && hat.boardingRefusal(child) == null;
        return count.waitingAcrossWater(id) && hat.canFetch(body, id, count.knownSize(id));
    }

    /** Where the hurt kin lies when it is ashore (null while staying away, or if aboard her hull or seen on the water). */
    private Vec3 hurtKinAshore(PlacedHatEntity hat) {
        var at = body.kinWitness().goesBackTo();
        if (at == null) return null;
        var kin = body.kinWitness().awayKin();
        if (kin != null && (kin.getRootVehicle() == hat || Senses.sees(body, kin) && onTheWater(kin))) return null;
        return at;
    }

    /** No energy to paddle away from a pressing person or predator: react/cower in place without offering an unpayable stroke. */
    private void corneredWithoutEnergy() {
        var threat = body.status().reactions().threat().evidence();
        if (body.person().fix() != null && body.person().press() > 0) cornered();
        else if (threat != null && threat.predator()) predatorCornered();
    }

    /** Unable to paddle away from a pressing person (tired or pond too small): watch or cower in place once per stir. */
    private void cornered() {
        long stirred = body.person().stirredAt();
        if (corneredFor == stirred) return;
        corneredFor = stirred;
        var fix = body.person().fix();
        var target = fix == null ? null : fix.live();
        String semantic = body.person().wariness() >= PersonMath.FEARED ? "fear.cower" : "fear.human_watch";
        Performances.play(body, semantic, target == null ? Facts.of("") : Facts.of("").to(target));
    }

    /** Unable to paddle away from a predator (pond too small or cornered): call kin for help, cower, and try the bank. */
    private void predatorCornered() {
        long now = body.level().getGameTime();
        predatorCorneredAt = now;
        if (now - corneredCriedAt < 400) return;
        corneredCriedAt = now;
        var threat = body.status().reactions().threat().evidence();
        var live = threat == null ? null : threat.live();
        if (live != null) body.status().reactions().threat().cryForHelp(live);
        Performances.play(body, "fear.cower", live == null ? Facts.of("predator_cornered") : Facts.of("predator_cornered").to(live));
    }

    /** On the water: in it, or aboard (or carried by one aboard) a hull on the water. */
    private static boolean onTheWater(YukkuriEntity y) {
        return y.isInWaterOrBubble() || y.getRootVehicle() instanceof PlacedHatEntity hat && AquaticLife.onWater(hat);
    }

    /** Food of hers lying on dry ground within her meal search (the life meal's own reach and acceptance, which is what feeds her
     *  ashore): what landing, or staying on the bank, can really give her. */
    static Vec3 foodAshore(YukkuriEntity body, boolean walkable) {
        if (walkable) {
            var chosen = body.forage().perceivedFoodSpot();
            if (chosen != null) return chosen;
        }
        int reach = (int) Math.round(TravelRange.search(body, 8));
        var spots = new ArrayList<Vec3>();
        for (var item : body.level().getEntitiesOfClass(ItemEntity.class, body.getBoundingBox().inflate(reach),
                item -> item.isAlive() && !item.isInWater() && body.life().acceptsFood(item.getItem())
                        && Senses.sees(body, item, Cue.Need.FOOD))) spots.add(item.position());
        // Her own water plants at the edge of a bank are food ashore as much as what lies on it: she picks them standing above them.
        var diet = body.profile().diet();
        if (diet.picks() && body.life().seeksFood(diet.sample())) {
            var level = body.level();
            var centre = body.blockPosition();
            for (int dx = -reach; dx <= reach; dx++) for (int dz = -reach; dz <= reach; dz++) {
                int x = centre.getX() + dx, z = centre.getZ() + dz;
                if (!level.hasChunkAt(x, z)) continue;
                diet.column(level, x, z, level.getSeaLevel(), plant -> {
                    if (!Senses.sees(body, plant, Cue.Need.FOOD)) return;
                    var stand = diet.stand(body, plant);
                    if (stand != null) spots.add(Vec3.atBottomCenterOf(stand));
                });
            }
        }
        spots.sort(Comparator.comparingDouble(body::distanceToSqr));
        if (!walkable) return spots.isEmpty() ? null : spots.getFirst();
        // standing on a bank, food across the water is not food ashore: she can see it, and cannot walk to it (the nearest few asked)
        for (int i = 0; i < spots.size() && i < 3; i++) {
            var at = SurfaceApproach.floor(body, spots.get(i));
            if (at != null && SurfaceApproach.canApproach(body, at)) return spots.get(i);
        }
        return null;
    }

    /** Whether her hull takes these children together, by her own read of its load (the same read as her limit when she loads them). */
    static boolean hullTakes(YukkuriEntity body, List<YukkuriEntity> kids) {
        return PlacedHatEntity.read(body, body.getUUID(), HullPresentation.number("load_warning"), HatScale.of(body) / HullBounds.SCALE, kids).accepts();
    }

    /** How much a body that can eat wants to now (0 when it cannot or is not hungry). */
    private static double eat(YukkuriEntity y) {
        return y.life().canEat() ? Math.max(0, num("eat_from", 70) - y.life().nutrition()) * num("eat_slope", 3) : 0;
    }

    /** Her decided help: a young of hers in the water whose incident she accepted (one decision each; a rescue under way
     *  keeps its desire). A young that cannot sail is always accepted for rescue; a protecting parent watches an
     *  independent young with tears. Rescue is offered before retaining a running watch. She decides only from steady footing:
     *  while her own hull rocks hard, goes over or is being righted, or she is in the water herself, she sees to herself first,
     *  and no answer is drawn that she could not act on (it would spend her one answer to that incident). */
    private record Help(YukkuriEntity faller, String incident, Ask ask, boolean watch, long until) {}

    private Help observeHelp(List<YukkuriEntity> splashing) {
        var ledger = AskLedger.server();
        if (runner != null && runner.intent() instanceof Rescue r) return new Help(r.faller(), r.incident(), null, false, 0);
        else {
            YukkuriEntity watching = null;
            String watched = null;
            long graceUntil = 0;
            boolean steady = steadyFooting();
            // Non-sailing young are prioritized by perceived need (not exact unseen air reserves): visibly weak/exhausted first, then
            // whoever is already within immediate braid reach (so a stickless parent pulls up the child beside her before paddling off),
            // then whoever has been in the water longer (earlier open incident), then nearest first.
            var byNeed = splashing.stream().sorted(Comparator.comparing((YukkuriEntity y) -> y.childhood().canSail())
                    .thenComparing(y -> !y.body().condition().weak() && y.waterDistress().phase() != io.github.longshou.mcyukkuri.life.WaterDistress.Phase.EXHAUSTED)
                    .thenComparing(y -> !io.github.longshou.mcyukkuri.family.BraidFetch.withinReach(body, y))
                    .thenComparingLong(y -> {
                        String openId = y.isInWaterOrBubble() ? ledger.openOf(y.getUUID(), "water") : null;
                        return openId == null ? Long.MAX_VALUE : ledger.openedAt(openId);
                    })
                    .thenComparingDouble(body::distanceToSqr)).toList();
            for (var y : byNeed) {
                String id = y.isInWaterOrBubble() ? ledger.openOf(y.getUUID(), "water") : null;
                if (id == null) continue;
                if (!steady) {
                    GameplayLog.limited(body, "aquatic", "help.unsteady", 200, "rescue decision deferred faller={} incident={} reason=unsteady_footing",
                            y.getUUID(), id);
                    continue;
                }
                // a young that sails but is still a family child tries its own way out first: she watches for a grace (an attached
                // parent a short one) and only then takes up its rescue
                if (y.childhood().canSail() && !AquaticLife.selfReliant(y)) {
                    long until = grace(id);
                    if (body.level().getGameTime() < until) {
                        if (watching == null) { watching = y; watched = id; graceUntil = until; }
                        continue;
                    }
                }
                var ask = new Ask(y.getUUID(), body.getUUID(), h -> new Rescue(h, y, id), id);
                String refusal = Rescue.refusal(body, y);
                if (refusal == null && !Rescue.hasMeans(body, y)) {
                    GameplayLog.limited(body, "aquatic", "help.no_means", 200, "rescue decision deferred faller={} incident={} reason=no_means",
                            y.getUUID(), id);
                    continue;
                }
                boolean[] fresh = {false};
                var decision = ledger.decide(ask, refusal == null ? 1 : 0,
                        () -> { fresh[0] = true; return body.getRandom().nextDouble(); }, body);
                boolean kindly = body.life().personality().temperament().is(Gate.KINDLY);
                if (fresh[0] && decision != null && decision.accepted()) drive().urgent();
                if (fresh[0] && decision != null && !decision.accepted()) {
                    GameplayLog.event(body, "aquatic", "rescue refused faller={} incident={} reason={} protected={}",
                            y.getUUID(), id, refusal, kindly);
                }
                // A rescue that ran out of ways while the faller is still in the water is offered again only for a changed approach or
                // footing (the ledger keeps the facts of each failed run and bounds the runs), never the same try twice.
                // (a failed faller whose facts are unchanged is passed over, so a second one she can reach still competes)
                if (ledger.helping(id, body.getUUID()) || ledger.retryable(id, body.getUUID(), Rescue.approach(body, y))) return new Help(y, id, ask, false, 0);
                if ("can_sail".equals(refusal) && watching == null && kindly) { watching = y; watched = id; graceUntil = 0; }
            }
            if (runner != null && runner.intent() instanceof Rescue.Watch w) return new Help(w.faller(), w.incident(), null, true, w.graceUntil());
            return watching == null ? null : new Help(watching, watched, null, true, graceUntil);
        }
    }

    /** One of her young is in the water with its incident open, or her rescue of it is running: saving it comes before any verdict, which
     *  is neither pulled ashore for nor played out until it is safe. */
    private boolean saving(List<YukkuriEntity> splashing) {
        if (runner != null && (runner.intent() instanceof Rescue || runner.intent() instanceof Rescue.Watch)) return true;
        var ledger = AskLedger.server();
        return splashing.stream().anyMatch(y -> ledger.openOf(y.getUUID(), "water") != null);
    }

    /** Footing she can act from: dry ground, or a seat on a hull lying upright and still (not rocking hard, going over or being
     *  righted); never while she is in the water. */
    private boolean steadyFooting() {
        if (body.isInWaterOrBubble()) return false;
        return body.getVehicle() instanceof PlacedHatEntity hat ? hat.steady() : AquaticLife.ashore(body);
    }

    /** One urgent offer for the accepted incident, kept until its performance ends. */
    private Desire rescue(YukkuriEntity faller, String incident, Ask ask) {
        return Desire.urgent(DOMAIN, "rescue", num("rescue_want", 95),
                () -> List.of(incident, AquaticLife.riding(body) != null, faller.blockPosition(), Rescue.approach(body, faller)),
                () -> "faller=" + faller.getUUID() + " incident=" + incident, () -> ask == null ? null : ask.intent(body)).on(incident);
    }

    private Desire watch(YukkuriEntity faller, String incident, long graceUntil) {
        return Desire.urgent(DOMAIN, "watch_water", num("rescue_want", 95), () -> List.of(incident, faller.blockPosition()),
                () -> "faller=" + faller.getUUID() + " incident=" + incident, () -> new Rescue.Watch(body, faller, incident, graceUntil)).on(incident);
    }

    /** The tick until which she lets a child of hers that sails try its own way out of this fall before she steps in: 20 to 80 ticks, the
     *  shorter the more attached she is (set when she first sees the fall; kept per incident). */
    private long grace(String incident) {
        if (graces.size() >= GRACES) graces.clear();
        return graces.computeIfAbsent(incident, id -> body.level().getGameTime()
                + 20 + Math.round(.6 * (100 - body.life().personality().attachment())));
    }

    /** Care for her young aboard: the hungriest that cannot eat by itself and has food aboard for it, her decision accepted (the
     *  care ledger's one draw, kept 1200 ticks); one gasping after the water or cold. */
    private void care(List<Desire> out, PlacedHatEntity hat, List<YukkuriEntity> young) {
        if (!ParentCarry.braidBusy(body)) for (var child : young) if (Care.needsShelter(child, hat)) {
            var childId = child.getUUID();
            out.add(Desire.urgent(DOMAIN, "shelter_young", PlayAboard.number("hide_want"),
                    () -> List.of(cellOrZero(AquaticLife.hat(body)), childId),
                    () -> "frightened_brim child=" + childId, () -> new Care.Transfer(body, child, hat)).on(childId));
            break;
        }
        var held = body.family().carrying();
        var larder = HullLarder.of(hat);
        YukkuriEntity hungry = null, gasping = null;
        for (var y : young) {
            if (y.getVehicle() == body && ParentCarry.hold(body, y) == ParentCarry.Hold.HEAD) {
                var yId = y.getUUID();
                // Rain on a head rider the cabin has a place for: she lowers it in (the one that cannot fit huddles on the brim instead).
                if (!ParentCarry.braidBusy(body) && Care.canLowerToFeed(body, y, hat) && PlayAboard.fear(y, hat).equals("rain"))
                    out.add(Desire.urgent(DOMAIN, "lower_young", PlayAboard.number("hide_want"),
                            () -> List.of(cellOrZero(AquaticLife.hat(body)), yId, "rain"),
                            () -> "rain on head rider child=" + yId, () -> new Care.Transfer(body, y, hat)).on(yId));
                // A hungry head rider is out of mouth reach: once her feeding decision is accepted she lowers it to the cabin floor or the
                // brim (her braid is free), and the feed_young above is offered at once.
                else if (!ParentCarry.braidBusy(body) && Care.canLowerToFeed(body, y, hat) && hungryYoung(body, y, hat))
                    out.add(Desire.of(DOMAIN, "lower_young", floor(num("feed_want", 55) + Math.max(0, 50 - y.life().nutrition())),
                            () -> List.of(cellOrZero(AquaticLife.hat(body)), yId),
                            () -> "hungry head rider child=" + yId, () -> new Care.Transfer(body, y, hat)).on(yId));
                continue;
            }
            if (y.getVehicle() != hat) continue;
            if (Care.upset(y) && gasping == null && !recently(y)
                    && body.careApproach().canMeet(y, io.github.longshou.mcyukkuri.family.CareAct.Work.RUB)) gasping = y;
            if (!hungryYoung(body, y, hat)) continue;
            boolean food = !held.isEmpty() ? y.life().canReceiveCareFood(held) : larder != null && larder.has(one -> y.life().canReceiveCareFood(one));
            if (food && (hungry == null || y.life().nutrition() < hungry.life().nutrition())) hungry = y;
        }
        var fed = hungry;
        if (fed != null) {
            var fedId = fed.getUUID();
            out.add(Desire.of(DOMAIN, "feed_young", floor(num("feed_want", 55) + Math.max(0, 50 - fed.life().nutrition())),
                    () -> List.of(cellOrZero(AquaticLife.hat(body)), fedId),
                    () -> "child=" + fedId + " nutrition=" + Math.round(fed.life().nutrition()), () -> Care.feed(body, fed)).on(fedId));
        }
        var calmed = gasping;
        if (calmed != null) {
            var calmedId = calmed.getUUID();
            out.add(Desire.of(DOMAIN, "comfort_young", floor(num("comfort_want", 45)),
                    () -> List.of(cellOrZero(AquaticLife.hat(body)), calmedId),
                    () -> "child=" + calmedId, () -> Care.comfort(body, calmed, () -> comforted(calmed))).on(calmedId));
        }
    }

    private boolean recently(YukkuriEntity young) {
        return comforted != null && comforted.getOrDefault(young.getUUID(), 0L) > body.level().getGameTime();
    }

    private void comforted(YukkuriEntity young) {
        if (comforted == null) comforted = new HashMap<>();
        if (comforted.size() < COMFORT_MAX) comforted.put(young.getUUID(), body.level().getGameTime() + (long) num("comfort_again", 600));
    }

    /** The nearest of her own young still riding {@code hat} afloat, or null. */
    static YukkuriEntity youngAboard(YukkuriEntity parent, PlacedHatEntity hat) {
        if (!AquaticLife.afloat(hat)) return null;
        return AquaticLife.riders(parent, hat).stream().findFirst().orElse(null);
    }

    /** The captain of the hull it got off counts here, whichever parent it would go to now: seen ashore or calling it back, she opens her
     *  hull to it again. */
    private void observeRodeHat() {
        if (rodeHat == null || !(((ServerLevel) body.level()).getEntity(rodeHat) instanceof PlacedHatEntity hat) || AquaticLife.aboard(body, hat)) return;
        var captain = hat.owner();
        if (captain != null && (body.family().heardBeckonAfter(captain, lastAboard)
                || !AquaticLife.aboard(captain, hat) && Senses.sees(body, captain))) rodeHat = null;
    }

    private boolean observeBoarding(YukkuriEntity parent, PlacedHatEntity hat) {
        if (!AquaticLife.afloat(hat)) return false;
        boolean on = AquaticLife.aboard(body, hat), parentOn = AquaticLife.aboard(parent, hat);
        if (on) {
            rodeHat = hat.getUUID();
            lastAboard = body.level().getGameTime();
        }
        var running = IntentRunner.running(parent);
        boolean sailing = body.childhood().canSail();
        ConvoyChoice.Choice pick = sailing && parentOn && !on
                ? Convoy.decide(body, hat) : null;
        // a young that chose its own hat but can no longer paddle it (hungry, tired, rain, dusk) is on the bank: it squeezes aboard like the others
        boolean squeezes = !sailing || pick == ConvoyChoice.Choice.SQUEEZE || pick == ConvoyChoice.Choice.CONVOY && !Convoy.able(body);
        if (!on && squeezes && !hat.getUUID().equals(rodeHat) && AquaticLife.ashore(body) && AquaticLife.jumper(body) && body.distanceTo(hat) < AquaticLife.FAMILY_RANGE
                && !body.childhood().needsNewbornCare()
                // one she told to wait where it stands (at the food, while she goes for its sibling) does not hop after her hull on its
                // own; once she comes back for it aboard the hull and it heard her call, it boards from its spot
                && (!body.family().waitingForParent() || body.family().heardBeckon(parent))
                // a landing takes her off the hull soon; a call from the hull is her asking this young aboard
                && !(running != null && running.intent() instanceof Ashore ashore && !ashore.calling())
                // it boards a hull it perceives her on (its own sight of her, or a call it heard), not one it only knows of
                && parentOn && (Senses.sees(body, parent) || body.family().heardBeckon(parent))) {
            double size = body.growthScale() * body.getScale();
            var snap = hat.boardingSnapshot(parent, body);
            var load = new BoardingLoad(hat.getUUID(), snap.loadRatio(), size / hat.hullScale(),
                    hat.loadRead(parent).limit(), snap.seed());
            var standWorld = youngParentWorld(parent, hat);
            if ((refusedBoarding == null || !refusedBoarding.stillFull(load)) && !standWorld.equals(noBoardingStand)) {
                var full = hat.boardingRefusal(body);
                refusedBoarding = full == null ? null : load;
                boolean reaches = full == null && Ferry.canBoard(body, hat);
                noBoardingStand = full == null && !reaches ? standWorld : null;
                if (reaches) return true;
                GameplayLog.limited(body, "aquatic", "board refused hat=" + hat.getUUID(), 1200,
                        "board refused hat={} reason={} size={}", () -> new Object[]{hat.getUUID(), full == null ? "no_boarding_stand" : "hull_full " + full, size});
            }
        }
        return false;
    }

    /** Paddles the hull off from the nearer perceived danger: a pressing person or a tracked predator (urgent). */
    private void paddleOff(List<Desire> out, PlacedHatEntity hat) {
        if (!hat.steady()) return;
        var person = body.person().fix();
        double press = body.person().press();
        boolean getsAway = runner != null && runner.intent() instanceof Cruise c && c.getsAway();
        boolean personActive = person != null && (press > 0 || getsAway);
        var threat = body.status().reactions().threat().evidence();
        boolean predatorActive = threat != null && threat.predator();
        var source = WatersKeys.escapeSource(personActive, personActive ? person.distanceSqr(body) : Double.POSITIVE_INFINITY,
                predatorActive, predatorActive ? threat.distanceSqr(body) : Double.POSITIVE_INFINITY);
        if (source == WatersKeys.EscapeSource.PREDATOR) {
            var from = threat.at();
            long now = body.level().getGameTime();
            // Once she makes for the bank she keeps to it: a landing broken off in the middle is worse than either.
            boolean landing = key("ashore_flee", threat.id()).equals(drive().activeKey());
            if (landing || now - predatorCorneredAt < 120) {
                var shoreWorld = List.of(cell(hat), threat.id());
                if (!drive().refused(key("ashore_flee", threat.id()), shoreWorld))
                    out.add(Desire.of(DOMAIN, "ashore_flee", PersonMath.keepOffWant(1.0) + 5, shoreWorld,
                            () -> List.of(cellOrZero(AquaticLife.hat(body)), threat.id()),
                            () -> "cornered_predator=" + threat.id(), () -> Ashore.come(body))
                            .on(threat.id()).aside(0).as(Tier.URGENT));
            }
            out.add(Desire.of(DOMAIN, "paddle_off", Math.max(getsAway ? 60 : 0, PersonMath.keepOffWant(1.0)),
                    () -> List.of(regionOrEmpty(AquaticLife.hat(body)), BlockPos.containing(from)),
                    () -> "predator=" + threat.id() + " d=" + Math.round(threat.distance(body)), () -> Cruise.off(body, from, this::predatorCornered))
                    .on(threat.id()).aside(0).as(Tier.URGENT));
        } else if (source == WatersKeys.EscapeSource.PERSON) {
            var from = person.at();
            out.add(Desire.of(DOMAIN, "paddle_off", Math.max(getsAway ? 60 : 0, PersonMath.keepOffWant(press)),
                    () -> List.of(regionOrEmpty(AquaticLife.hat(body)), BlockPos.containing(from)),
                    () -> body.person().describe(), () -> Cruise.off(body, from, this::cornered))
                    .on(person.id()).aside(press > 0 ? 1 - press : 1).as(press >= PersonMath.URGENT_PRESS ? Tier.URGENT : Tier.ORDINARY));
        }
    }

    private void young(List<Desire> out) {
        var parent = AquaticLife.parent(body);
        var hat = parent == null ? null : AquaticLife.hat(parent);
        var pick = hat == null ? null : Convoy.picked(body, hat);
        var own = AquaticLife.hat(body);
        boolean ownAfloat = own != null && AquaticLife.aboard(body, own) && AquaticLife.afloat(own);
        var convoyWorld = hat == null ? null : List.of(hat.getUUID(), ownAfloat);
        Supplier<Object> convoyReader = () -> {
            var p = AquaticLife.parent(body);
            var ph = p == null ? null : AquaticLife.hat(p);
            var o = AquaticLife.hat(body);
            return List.of(ph == null ? "" : ph.getUUID(), o != null && AquaticLife.aboard(body, o) && AquaticLife.afloat(o));
        };
        boolean convoying = pick == ConvoyChoice.Choice.CONVOY && Convoy.wanted(body, parent, hat)
                && !drive().refused(key("convoy"), convoyWorld);
        boolean youngResting = runner != null && runner.intent() instanceof RestAboard;
        boolean dusk = AquaticLife.dusk(body.level());
        if (ownAfloat) {
            paddleOff(out, own);
            boolean ownCanRow = Paddle.canRow(body, own).ok();
            boolean ownShoreHop = Waters.brimAshore(own, body) != null;
            boolean ownSpentStranded = body.life().energy() <= 0 && !ownCanRow && !ownShoreHop;
            double ownBankDist = Waters.nearestBankDist(own, body, own.position());
            double ownPace = Paddle.pace(body, own), ownCost = Paddle.cost(body, own);
            double ownReserve = WaterHome.shoreReserve(ownBankDist, ownPace, ownCost);
            var ownCold = coldNow(own, ownBankDist, ownPace, ownCost);
            double ownWeather = weatherNow().draw();
            double ownRainPressure = AquaticLife.rain(body) && (ownWeather > 0 || body.life().wetPastTolerance())
                    ? Math.max(ownWeather, floor(num("cruise_want", 30) + 10)) : 0;
            double ownPressure = Math.max(ownRainPressure, ownCold.draw());
            var ownLarder = HullLarder.of(own);
            boolean ownHasFood = ownLarder != null && ownLarder.has(body.life()::seeksFood);
            double ownEat = eat(body);
            if (ownEat > 0) offerBoatForage(out, own, ownLarder, ownEat, ownCanRow, false, ownPressure, ownReserve);
            long night = Math.floorDiv(body.level().getDayTime(), 24000L);
            boolean stayWithParent = dusk && !AquaticLife.rain(body) && hat != null && AquaticLife.afloat(hat) && AquaticLife.aboard(parent, hat);
            var nightWorld = List.of(region(own), night);
            boolean noNightWater = stayWithParent && drive().refused(key("night_rest"), nightWorld);
            boolean nightReady = stayWithParent && !noNightWater && body.life().drowsy() && !body.life().carrierRestOpen()
                    && Waters.restable(hat) && body.life().readyForCarrierRest();
            double ownHunger = hunger(body.life().nutrition());
            boolean ownHungry = ownHunger > 0 && !ownHasFood;
            boolean ownStarving = body.life().nutrition() < HungerDrive.STARVING && !ownHasFood;
            var ownFoodSpot = ownHungry ? foodAshore(body, false) : null;
            long now = body.level().getGameTime();
            var ownUnbare = ownHungry && ownFoodSpot == null
                    ? Waters.unbareBank(own, body, p -> body.forageTrip().pilfer().isBare(p, now)) : null;
            BlockPos youngToward = ownFoodSpot != null ? BlockPos.containing(ownFoodSpot) : ownUnbare;
            boolean youngLeaveBare = ownHungry && ownFoodSpot == null && ownUnbare != null;
            double shoreWant = Math.max(WaterHome.youngAfloatShoreWant(num("young_return", 60), ownHunger, ownHasFood, ownFoodSpot != null || ownUnbare != null),
                    ownCold.draw());
            var ownShoreWorld = List.of(cell(own), WaterHome.energyBand(body.life().energy()),
                    WaterHome.coldBand(ownCold.cold(), ownCold.freezing(), ownCold.share()), ownUnbare != null);
            boolean ownShoreFailed = drive().refused(key("come_ashore"), ownShoreWorld);
            if (ownHungry && (ownShoreFailed || ownSpentStranded || !ownCanRow && !ownShoreHop))
                AquaticLife.callForHelp(body);
            if (nightReady && !ownStarving && !ownCold.urgent()) out.add(Desire.of(DOMAIN, "night_rest", floor(num("night_rest_want", 50)),
                    () -> List.of(regionOrEmpty(AquaticLife.hat(body)), Math.floorDiv(body.level().getDayTime(), 24000L)),
                    () -> "convoy dusk energy=" + Math.round(body.life().energy()), () -> new NightRest(body, true)));
            else if (convoying && !noNightWater && ownCanRow && !ownStarving && !ownCold.urgent()) out.add(Desire.of(DOMAIN, "convoy", num("convoy_want", 65), convoyWorld, convoyReader, () -> "parent=" + parent.getUUID() + " own_hat=afloat",
                    () -> new Convoy(body, parent)));
            else {
                boolean youngColdUrgent = ownCold.urgent() && ownCold.draw() >= shoreWant;
                if (ownCanRow || ownShoreHop) out.add(Desire.of(DOMAIN, "come_ashore", ownStarving || youngColdUrgent ? shoreWant : floor(shoreWant), ownShoreWorld,
                        () -> {
                            var cur = AquaticLife.hat(body);
                            var curTemp = body.life().temperature();
                            return List.of(cellOrZero(cur), WaterHome.energyBand(body.life().energy()),
                                    WaterHome.coldBand(curTemp.cold(), curTemp.freezing(), curTemp.exposureShare()),
                                    ownHungry && ownFoodSpot == null && cur != null
                                            && Waters.unbareBank(cur, body, p -> body.forageTrip().pilfer().isBare(p, body.level().getGameTime())) != null);
                        },
                        () -> "own_hat=afloat hunger=" + Math.round(ownHunger) + " cold=" + Math.round(ownCold.draw()),
                        () -> Ashore.come(body, youngToward != null ? youngToward : youngColdUrgent ? warmLandTarget() : null, youngLeaveBare))
                        .as(ownStarving || youngColdUrgent ? Tier.URGENT : Tier.ORDINARY));
                boolean ownColdEscape = body.life().coldWakeEscapeActive() && (ownCanRow || ownShoreHop) && !ownShoreFailed;
                boolean ownRestUrgent = ownSpentStranded && !(ownHasFood && ownEat > 0);
                boolean ownStranded = ownShoreFailed || !ownShoreHop || ownHungry && ownFoodSpot == null && ownUnbare == null;
                if (!ownColdEscape && (ownSpentStranded || !dusk && body.life().drowsy()) && !body.life().carrierRestOpen() && Waters.restable(own)
                        && (ownSpentStranded || youngResting || ownShoreFailed || !ownShoreHop)
                        && body.life().readyForCarrierRest(ownStranded)) {
                    double restWant = ownRestUrgent ? 105 : num("rest_aboard_want", 40);
                    if (!ownRestUrgent && !ownShoreFailed && shoreWant > 0) restWant = Math.min(restWant, Math.max(0, shoreWant - 1));
                    out.add(Desire.of(DOMAIN, "rest_aboard", ownRestUrgent ? restWant : floor(restWant), () -> List.of(regionOrEmpty(AquaticLife.hat(body))),
                            () -> "own_hat energy=" + Math.round(body.life().energy()), () -> new RestAboard(body, ownStranded))
                            .as(ownRestUrgent ? Tier.URGENT : Tier.ORDINARY));
                }
            }
        } else if (convoying && AquaticLife.ashore(body)) {
            out.add(Desire.of(DOMAIN, "convoy", num("convoy_want", 65), convoyWorld, convoyReader, () -> "parent=" + parent.getUUID() + " own_hat=" + (own == null ? "worn" : form(own)),
                    () -> new Convoy(body, parent)));
        } else if (own != null && AquaticLife.ashore(body) && Ashore.canReclaim(body, own)) {
            double ownReclaimScore = floor(reclaimWant(own));
            if (ownReclaimScore > 0) out.add(Desire.of(DOMAIN, "resolve_own_hat", ownReclaimScore,
                    () -> { var o = AquaticLife.hat(body); return List.of(cellOrZero(o), formOrNone(o), body.blockPosition()); },
                    () -> "hat=" + form(own) + " streak=" + reclaimStreak, () -> Ashore.reclaim(body)));
        }
        var ride = AquaticLife.riding(body);
        var larder = HullLarder.of(ride);
        double eat = eat(body);
        if (eat > 0 && larder != null && larder.has(body.life()::seeksFood)) {
            double ridePressure = 0;
            if (ride != null && AquaticLife.afloat(ride)) {
                var rt = body.life().temperature();
                double rideCold = rt.cold() ? NeedDesire.warmth(true, true, rt.freezing(), rt.exposureShare(), rt.urgentWarmthTier()) : 0;
                ridePressure = Math.max(weatherNow().draw(), rideCold);
            }
            double rideEatWant = floor(WaterHome.boatFoodDesire(eat + num("eat_bonus", 15), body.life().nutrition(), false, ridePressure, body.life().energy(), 0));
            if (rideEatWant > 0) out.add(Desire.of(DOMAIN, "eat_aboard", rideEatWant,
                    () -> { var r = AquaticLife.riding(body); var l = r == null ? null : HullLarder.of(r); return List.of(cellOrZero(r), l == null ? 0 : l.count()); },
                    () -> "nutrition=" + Math.round(body.life().nutrition()), () -> Provision.eat(body)));
        }
        if (ride != null && AquaticLife.afloat(ride)) DrinkAboard.offer(out, body, ride);
        if (!AquaticLife.afloat(hat)) return;
        boolean on = AquaticLife.aboard(body, hat), parentOn = AquaticLife.aboard(parent, hat);

        var running = IntentRunner.running(parent);
        Supplier<String> why = () -> "parent=" + parent.getUUID() + " parent_aboard=" + parentOn
                + " doing=" + (running == null ? "none" : running.intent().id());
        // What a failed offer was read from: aboard, the hull, which part of it the young is on, how many ride it and whether the
        // captain is paddling (hull-local, so drift never retries a failed hop out, while finishing a paddle turn reopens it);
        // ashore, where it stands, where the hull lies and how many ride it (so a hull that emptied after a full-hull refusal reopens boarding).
        Object world = youngParentWorld(parent, hat);
        Supplier<Object> parentWorldReader = () -> youngParentWorld(parent, AquaticLife.hat(parent));
        if (on && parentOn) play(out, parent, hat, world, parentWorldReader, body.family().stage() == FamilyLife.Stage.BABY);
        if (on) BoatToilet.offer(out, body, hat, false, () -> {});
        // At night a young in the hold sleeps once the hull lies still and its body is ready (the parent moors first, then lies down herself).
        // The night is part of what a failed rest was read from, as in the parent's own desire: without it a young that could not lie down
        // one evening would not be offered the rest again while it rode the same hull place.
        if (on && parentOn && dusk && !AquaticLife.rain(body) && !PlayAboard.onBrim(body, hat)
                && Waters.restable(hat) && !body.life().carrierRestOpen() && body.life().readyForCarrierRest())
            out.add(Desire.of(DOMAIN, "night_rest", floor(num("night_rest_want", 50)),
                    List.of(world, Math.floorDiv(body.level().getDayTime(), 24000L)),
                    () -> List.of(parentWorldReader.get(), Math.floorDiv(body.level().getDayTime(), 24000L)),
                    () -> "dusk parent=" + parent.getUUID(), () -> new NightRest(body, false)));
        // A young whose energy is spent aboard its parent's calm/gently drifting hull rests on its seat by day instead of seeking a land bed.
        if (on && parentOn && !dusk && !AquaticLife.rain(body) && !PlayAboard.onBrim(body, hat)
                && Waters.restable(hat) && !body.life().carrierRestOpen() && !body.life().coldWakeEscapeActive()
                && (youngResting || body.life().energy() <= 10) && body.life().readyForCarrierRest(true))
            out.add(Desire.of(DOMAIN, "rest_aboard", floor(num("rest_aboard_want", 40)),
                    List.of(world, region(hat)),
                    () -> List.of(parentWorldReader.get(), regionOrEmpty(AquaticLife.hat(parent))),
                    () -> "parent=" + parent.getUUID() + " energy=" + Math.round(body.life().energy()), () -> new RestAboard(body, true)));
        var rest = TakeSeat.offer(body, hat);
        if (rest != null)
            out.add(Desire.of(DOMAIN, "take_seat", num("take_seat_want", 70), rest::world, rest::why, () -> rest));
        voyage(out, parent, hat);
        if (boardingHat == hat && !parent.family().headcount().heldForFull(body.getUUID(), parent.blockPosition(), SetOut.fullLoadKey(parent, hat)))
            out.add(Desire.of(DOMAIN, "board_parent", num("follow", 65), world, parentWorldReader, why, () -> Follow.board(body, hat)));
        // A young standing on the hull leaves it by itself; one her braid carries on her head goes with her and is set down there.
        // A hull with no dry stand in this young's hop reach has no way off for it, so nothing is offered: the young waits where it
        // stands (the hop's own search reports why) instead of failing the same jump over and over. The riders leave one after the other:
        // two that hop off together make for the same place on the brim, refuse each other there and one is squeezed into the water.
        if (body.getVehicle() == hat && AquaticLife.jumper(body)
                && (!Fetch.prefersLift(body) || !Fetch.hasCapableParent(body, hat))
                && (body.motor().current() instanceof Hop || hat.getPassengers().stream()
                        .noneMatch(p -> p instanceof YukkuriEntity other && other.motor().current() instanceof Hop))
                && (AquaticLife.ashore(parent) && !(running != null && running.intent() instanceof SetOut)
                || running != null && running.intent() instanceof Ashore ashore && !ashore.calling())
                && Waters.moored(hat)) {
            var exit = Waters.brimAshore(hat, body);
            if (exit != null) out.add(Desire.of(DOMAIN, "follow_ashore", num("follow", 65), List.of(world, exit),
                    () -> { var h = AquaticLife.hat(parent); var ex = h == null ? null : Waters.brimAshore(h, body); return List.of(parentWorldReader.get(), ex == null ? "none" : ex); },
                    why, () -> Follow.ashore(body, hat)));
        }
    }

    /** Pure live fact tuple for a young relative to its parent's hull. */
    private Object youngParentWorld(YukkuriEntity parent, PlacedHatEntity hat) {
        if (parent == null || hat == null || hat.isRemoved()) return List.of(body.blockPosition());
        boolean on = AquaticLife.aboard(body, hat), parentOn = AquaticLife.aboard(parent, hat);
        boolean parentPaddling = parent.motor().current() instanceof Paddle;
        return body.getVehicle() == hat
                ? List.of(hat.getUUID(), Objects.requireNonNullElse(PlayAboard.place(body, hat), ""), hat.getPassengers().size(), parentOn, parentPaddling)
                : on ? List.of(hat.getUUID(), "head", parentOn) : List.of(cell(hat), body.blockPosition(), parentOn, hat.getPassengers().size());
    }

    private void play(List<Desire> out, YukkuriEntity parent, PlacedHatEntity hat, Object world, Supplier<Object> worldReader, boolean allowPlay) {
        String fear = fear(hat);
        if (PlayAboard.leavesWithParent(body, hat, fear)) return;
        if (!fear.equals("none")) {
            out.add(Desire.of(DOMAIN, "hide_aboard", PlayAboard.number("hide_want"), List.of(world, fear),
                    () -> { var h = AquaticLife.hat(parent); return List.of(worldReader.get(), h == null ? "none" : PlayAboard.fear(body, h)); },
                    () -> "fear=" + fear, () -> PlayAboard.shrink(body, hat, () -> fear(hat))).as(Tier.URGENT));
            return;
        }
        if (allowPlay && PlayAboard.canPlay(body, hat)) out.add(Desire.of(DOMAIN, "play_aboard", PlayAboard.number("play_want"), world, worldReader,
                () -> "spot=" + PlayAboard.place(body, hat), () -> PlayAboard.create(body, hat, () -> fear(hat))));
    }

    private String fear(PlacedHatEntity hat) {
        return PlayAboard.fear(body, hat);
    }

    /**
     * A young able to handle its own hat that has not yet (solid food, hopping, learning), wearing it with a stick for it (tucked in
     * it, or loose near), not tired, its parent aboard her own hat afloat on a calm day, and it on the bank or standing on her hat by one
     * or with calm water beside her hull to set its hat down on from her brim (a young her braid carries on her head has no way off by
     * itself, so it does not try): its readiness grows with size relative to the
     * shared young-seat limit, shifted earlier by boldness. Kept while it runs.
     */
    private void voyage(List<Desire> out, YukkuriEntity parent, PlacedHatEntity hat) {
        var life = body.life();
        var child = body.childhood();
        boolean running = runner != null && runner.intent() instanceof FirstVoyage;
        if (!running && (child.canSail() || !AbilityModifier.flag(body, AbilityModifier.HAT_BOAT)
                || body.level().getGameTime() < voyageAfter || !child.canEatSolid() || !child.canLearn() || !AquaticLife.jumper(body)
                || !HatProp.usable(body) || !life.custody().worn()
                || life.energy() < num("voyage_energy", 30) || AquaticLife.dusk(body.level()) || AquaticLife.rain(body) || !AquaticLife.aboard(parent, hat)
                || !(AquaticLife.ashore(body) || body.getVehicle() == hat
                        && (!Waters.edges(body, body.position(), 2, false).isEmpty() || Waters.brimLaunch(body, hat) != null))
                || !AquaticLife.stick(body) && Waters.stick(body, 10, true) == null)) return;
        double size = body.growthScale() * body.getScale();
        double ratio = size / HullBounds.youngLimit(hat.hullScale() / HullBounds.SCALE);
        double want = VoyageReadiness.desire(ratio, life.personality().boldness(), DriveWeights.of(DOMAIN, "first_voyage_from"),
                DriveWeights.of(DOMAIN, "first_voyage_to"), DriveWeights.of(DOMAIN, "first_voyage_bold_shift"),
                DriveWeights.of(DOMAIN, "first_voyage_want"));
        if (want <= 0) return;
        out.add(Desire.of(DOMAIN, "first_voyage", want,
                () -> List.of(body.blockPosition(), cellOrZero(AquaticLife.hat(parent)), AquaticLife.stick(body)),
                () -> "parent=" + parent.getUUID() + " boldness=" + life.personality().boldness() + " size=" + size + " ratio=" + ratio,
                () -> new FirstVoyage(body, parent, () -> runner, this::voyageFailed)));
    }

    /** An unfinished first voyage: the young tries again from the next morning. */
    private void voyageFailed() {
        long day = Math.floorMod(body.level().getDayTime(), 24000L);
        voyageAfter = body.level().getGameTime() + 24000 - day;
        GameplayLog.event(body, "aquatic", "first_voyage cooldown until={} in={}", voyageAfter, 24000 - day);
    }

    /** The hat's form for the reclaim line: upright afloat, turned over, on the ground. */
    static String form(PlacedHatEntity hat) {
        return hat.upsideDown() ? "capsized" : AquaticLife.afloat(hat) ? "afloat" : "ground";
    }
}
