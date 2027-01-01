package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.family.BraidFetch;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.headwear.HatGeometry;
import io.github.longshou.mcyukkuri.headwear.HatProp;
import io.github.longshou.mcyukkuri.headwear.HatScale;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.AskLedger;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.motor.AbilityModifier;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.action.Await;
import io.github.longshou.mcyukkuri.motor.action.Beckon;
import io.github.longshou.mcyukkuri.motor.action.Climb;
import io.github.longshou.mcyukkuri.motor.action.PlaceProp;
import io.github.longshou.mcyukkuri.motor.action.Right;
import io.github.longshou.mcyukkuri.motor.action.Swim;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.motor.geom.AbilityMath;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.phys.Vec3;

/**
 * Out of the water by one's own means, the ways in order: its own hat floating upright in reach (stride into it with a braid
 * stroke when it lies within a beckoning reach, swim to the brim otherwise, climb in); its own hat lying capsized (the same closing, right it, let it settle, climb in); its own hat still worn, for a
 * species that uses its hat as a boat (set it down on the open water beside it, climb in); the nearest bank edge it can climb
 * (rise within its climb rise, or, while no shallower stand it can step onto is in reach, a higher edge within its strained
 * scramble rise for a body with the energy to spare; an open landing, open water in front), approached head-on (swim out in front of the edge, then
 * to it, climb); else pressing toward the nearest bank, aimed again every few seconds and given up for a better way as soon as
 * one applies. An edge whose climb slipped or found no room is avoided for a while ({@link #AVOID_TICKS}), so the next try uses
 * another. The three own-hat ways are only for a body that sails ({@code ChildhoodLife.canSail}: an adult, or a young whose first
 * voyage came back); one that does not sail struggles toward the bank or toward a rescuer coming to lift it out.
 * Satisfied once the body stands on a stand it
 * really rests on out of the water with its own footprint clear of it (a rim level with the water is no stand) and its own climb,
 * if one is running, has finished; failing costs what the water costs.
 */
public final class EscapeWater implements Intent {
    /** One run's ticks; a swim to the hat longer than this turns to the bank (AQUATIC rules); how long one press lasts before it
     *  aims again; how long an edge that failed a climb is avoided; the old shore search box (blocks out, down, up). */
    private static final int DEADLINE = 1200, HAT_SWIM = 600, PRESS = 100, AVOID_TICKS = 400, OUT = 6, FAR_OUT = 20, FAR_STANDS = 8, DOWN = 1, UP = 3;
    /** How far (blocks) its own hat is swum to; clearance (blocks) of the landing box. */
    private static final double WEAK_ENERGY = 30, HAT_RANGE = 16, CLEAR = .05;
    private static final Set<Reason> AT_HAT = Set.of(Reason.SLIPPED, Reason.NO_CONTACT, Reason.NO_PROGRESS),
            SWIM_HAT = Set.of(Reason.NO_PROGRESS, Reason.TOO_FAR, Reason.EXHAUSTED, Reason.NO_CONTACT, Reason.SLIPPED),
            AT_BANK = Set.of(Reason.TOO_FAR, Reason.SLIPPED, Reason.NO_CONTACT, Reason.NO_PROGRESS, Reason.NO_ROOM, Reason.NO_SUPPORT),
            PRESSING = Set.of(Reason.TOO_HIGH);
    /** The ways that approach a hat already on the water. */
    private static final Set<String> AFLOAT_HAT = Set.of("own_hat", "swim_own_hat", "right_own_hat", "swim_right_own_hat");

    /** A bank edge: its stand, the middle of the stand's face toward open water, the water point in front of it, the landing. */
    private record Edge(BlockPos stand, Vec3 edge, Vec3 front, Vec3 land) {}

    private final YukkuriEntity body;
    private final long started;
    private final String incident;
    private final boolean allowBeckon;
    /** Edges whose climb ended SLIPPED or NO_ROOM, until when (game tick); kept by the escape goal across runs. */
    private final Map<BlockPos, Long> avoid;
    /** Water routes already asked of the pathfinder in this run, and the stands scanned this tick. */
    private final Map<BlockPos, Boolean> routes = new HashMap<>();
    private List<Vec3> stands = List.of();
    private long scanned = Long.MIN_VALUE, farScanned = Long.MIN_VALUE / 2;
    private List<Vec3> farStands = List.of();
    private Edge climbing;
    /** Bank edge currently being swum toward, avoided for a while if that swim stalls before climbing. */
    private Edge swimmingBank;
    /** Number of failed bank swim/climb attempts in this escape; once both bank and bank_alt fail, fall through to struggle. */
    private int bankFailures;
    private static final int MAX_BANK_FAILURES = 2;
    /** A wet beckon stroke started in this escape ended blocked (stalled, too far, exhausted): swim straight to the hat instead. */
    private boolean beckoning, beckonFailed;
    /** Hat ways, bank edges and final dry steps already tried during this escape. */
    private final Set<Object> tried = new HashSet<>();

    public EscapeWater(YukkuriEntity body, Map<BlockPos, Long> avoid) {
        this(body, avoid, true);
    }

    public EscapeWater(YukkuriEntity body, Map<BlockPos, Long> avoid, boolean allowBeckon) {
        this.body = body;
        this.started = body.level().getGameTime();
        this.incident = body.childhood().canSail() ? null : AskLedger.server().openOf(body.getUUID(), "water");
        this.allowBeckon = allowBeckon;
        this.avoid = avoid;
        GameplayLog.event(body, "water", "escape start at={} support={}", GameplayLog.at(body.position()), support());
        var hat = PlacedHatEntity.find(body);
        var nearest = stands();
        GameplayLog.event(body, "water", "own hat ways own_hat={} right_own_hat={} hat_boat={} hat_distance={} bank_distance={} air={}/{}",
                readout(hat(hat, false)), readout(hat(hat, true)),
                boatSpot() == null ? readout(boatRefusal()) : "available",
                hat == null ? "none" : String.format(Locale.ROOT, "%.1f", hat.distanceTo(body)),
                nearest.isEmpty() ? "none" : String.format(Locale.ROOT, "%.1f", Math.sqrt(body.distanceToSqr(nearest.getFirst()))),
                body.getAirSupply(), body.getMaxAirSupply());
    }

    /** The world its runs are keyed on: where the body and its own hat are, and nearby bodies that could block a landing. */
    public static IntentRunner.Target target(YukkuriEntity body) {
        var hat = PlacedHatEntity.find(body);
        return new IntentRunner.Target(body.position(), hat == null ? null : hat.position(), Encounter.hostBlockers(body, hat));
    }

    @Override public String id() { return "escape_water"; }

    @Override public IntentRunner.Target worldFacts() { return target(body); }

    @Override public boolean satisfied() { return safe(body); }

    /** The Goal and intent finish on the same completed climb or a support that really holds the body: a settled rest place on the
     *  hull it rides, a carrier's braid or head, or a dry stand of its own. The mount a failed climb left behind is no support. */
    public static boolean safe(YukkuriEntity body) {
        if (body.motor().current() instanceof Climb) return false;
        var vehicle = body.getVehicle();
        if (vehicle instanceof SurfaceHost host) return host.settled(body);
        if (vehicle instanceof YukkuriEntity) return true;
        return !body.isInWaterOrBubble()
                && (body.waterDistress().phase() == WaterDistress.Phase.RECOVER || body.waterDistress().phase() == WaterDistress.Phase.IDLE)
                && body.waterDistress().bankFooting() == WaterDistress.BankFooting.STAND;
    }

    /** One line per escape, with the stand it ended on (or none): the whole run's outcome in the water log. */
    @Override public void ended(IntentRunner.Result result) {
        GameplayLog.event(body, "water", "escape {} at={} support={}", result.name().toLowerCase(Locale.ROOT),
                GameplayLog.at(body.position()), support());
    }

    /** The stand the body rests on now: aboard a host, on a stand of its own out of the water, or {@code none}. */
    private String support() {
        if (body.isPassenger()) return "aboard=" + body.getVehicle().getId();
        return safe(body) ? "stand=" + GameplayLog.at(body.position()) : "none";
    }

    @Override public long deadline() { return started + DEADLINE; }

    @Override public List<Method> methods() {
        remember();
        var hat = PlacedHatEntity.find(body);
        Vec3 boat = boatSpot();
        boolean assisted = rescueApproach() != null;
        Edge bank = assisted ? null : climbable();
        boolean refuge = assisted || nearest() != null;
        double swimSpeed = Math.max(1e-4, BodyAbility.of(body).swimSpeed());
        int climbTicks = ClipMarkers.of("water_hat_climb").ticks("pull_end", 31);
        var beckonMarkers = ClipMarkers.of(YukkuriAction.WATER_BECKON.id());
        int beckonLen = Math.max(1, beckonMarkers.length());
        double beckonDuty = Math.clamp((beckonMarkers.ticks("stroke", beckonLen) - beckonMarkers.ticks("contact", 0)) / (double) beckonLen, 0.1, 1.0);
        int rightTicks = ClipMarkers.of("water_hat_right").length();
        double hatDist = hat == null ? Double.POSITIVE_INFINITY : hat.distanceTo(body);
        double beckonTicks = hat == null ? Double.POSITIVE_INFINITY
                : WaterEscapeTime.hatTicks(hatDist, swimSpeed, true, hat.capsized(), beckonDuty, climbTicks, rightTicks, 60);
        double swimHatTicks = hat == null ? Double.POSITIVE_INFINITY
                : WaterEscapeTime.hatTicks(hatDist, swimSpeed, false, hat.capsized(), beckonDuty, climbTicks, rightTicks, 60);
        double bankTicks = bank == null ? Double.POSITIVE_INFINITY
                : WaterEscapeTime.bankTicks(body.position().distanceTo(bank.front()), bank.front().distanceTo(bank.edge()), swimSpeed, climbTicks);
        int air = body.getAirSupply(), maxAir = body.getMaxAirSupply();
        // Its own hat afloat within a braid's beckoning reach: one paddling session draws it in before the last stretch is swum.
        // If that session stalls, ends without bringing the hat in, or air runs too short for it, swim straight to it instead.
        boolean canBeckon = allowBeckon && !beckonFailed && hat != null && new Beckon(hat).check(body).ok();
        boolean skipBeckonForAir = canBeckon && WaterEscapeTime.preferFaster(swimHatTicks, beckonTicks, air, maxAir);
        int stroke = canBeckon && !skipBeckonForAir ? 1 : 0;
        Feasibility swimUpright = beckonFailed || skipBeckonForAir ? hat(hat, false) : Feasibility.of(Reason.NO_CONTACT, 0, "beckon_first");
        Feasibility swimCapsized = beckonFailed || skipBeckonForAir ? hat(hat, true) : Feasibility.of(Reason.NO_CONTACT, 0, "beckon_first");
        boolean hatUsable = hat(hat, false).ok() || hat(hat, true).ok();
        double preferredHatTicks = stroke > 0 ? beckonTicks : swimHatTicks;
        boolean bankFirst = bank != null && hatUsable && WaterEscapeTime.preferFaster(bankTicks, preferredHatTicks, air, maxAir);
        Method ownHat = new Way("own_hat", hat(hat, false), AT_HAT, toHat(hat, false, stroke));
        Method swimOwnHat = new Way("swim_own_hat", swimUpright, SWIM_HAT, toHat(hat, false, 0));
        Method rightOwnHat = new Way("right_own_hat", hat(hat, true), AT_HAT, toHat(hat, true, stroke));
        Method swimRightOwnHat = new Way("swim_right_own_hat", swimCapsized, SWIM_HAT, toHat(hat, true, 0));
        Method hatBoat = new Way("hat_boat", boat == null ? boatRefusal() : Feasibility.pass(), AT_HAT, i -> {
                    var placed = i == 0 ? null : PlacedHatEntity.find(body);
                    return i == 0 ? new Step.Do(new PlaceProp(new HatProp(body, true, true), boat, body.getYRot()))
                            : placed == null ? null
                            : i == 1 ? new Step.Do(Swim.to(() -> placed.isRemoved() ? null : ContactGeometry.nearestRim(body, placed).orElse(null), HAT_SWIM))
                            : i == 2 ? new Step.Do(Climb.onto(placed)) : null;
                });
        Method bankWay = new BankWay("bank", bank);
        Method bankAlt = new BankWay("bank_alt", null);
        Method struggle = new Way("struggle", refuge ? Feasibility.pass() : Feasibility.of(Reason.NO_PATH, 0, "no_bank"), PRESSING,
                        i -> i > 0 && body.isInWaterOrBubble() && better(hat) ? null : press());
        return bankFirst
                ? List.of(bankWay, bankAlt, ownHat, swimOwnHat, rightOwnHat, swimRightOwnHat, hatBoat, struggle)
                : List.of(ownHat, swimOwnHat, rightOwnHat, swimRightOwnHat, hatBoat, bankWay, bankAlt, struggle);
    }

    /** The one way onto its own hat: an optional beckon ({@code stroke} 1), the swim to the rim, righting a capsized hat and letting it
     *  settle, then the climb. */
    private IntFunction<Step> toHat(PlacedHatEntity hat, boolean capsized, int stroke) {
        return i -> {
            int k = i - stroke;
            if (k == -1) { beckoning = true; return new Step.Do(new Beckon(hat)); }
            if (k == 0) { beckoning = false; return closeOn(hat); }
            if (!capsized) return k == 1 ? new Step.Do(Climb.onto(hat)) : null;
            return switch (k) {
                case 1 -> new Step.Do(new Right(hat, "self_rescue"));
                case 2 -> new Step.Wait(hat::steady, 60, "hat_settles");
                case 3 -> new Step.Do(Climb.onto(hat));
                default -> null;
            };
        };
    }

    /** The last stretch to its own hat: swum to the nearest rim, which the climb then holds on to. */
    private Step closeOn(PlacedHatEntity hat) {
        return new Step.Do(Swim.to(() -> hat.isRemoved() ? null : ContactGeometry.nearestRim(body, hat).orElse(null), HAT_SWIM));
    }

    /** One way out: whether it applies, what it shrinks, and its i-th step (null once it has no more). */
    private final class Way implements Method {
        private final String id;
        private final Feasibility applicable;
        private final Set<Reason> reduces;
        private final IntFunction<Step> steps;
        private int next;

        private Way(String id, Feasibility applicable, Set<Reason> reduces, IntFunction<Step> steps) {
            this.id = id;
            this.applicable = applicable;
            this.reduces = reduces;
            this.steps = steps;
        }

        @Override public String id() { return id; }
        @Override public Feasibility applicable() { return applicable; }
        @Override public Set<Reason> reduces() { return reduces; }
        @Override public Step next() {
            // Vanilla can step up with just the front of the body on the bank. Finish that step on dry ground
            // — except in flowing water, where Walk gets swept over drops; keep swimming/leaping out instead.
            if (body.onGround() && !body.isPassenger() && WaterDistress.BankFooting.walkOutAllowed(body.isInWaterOrBubble(), stillWater())
                    && (body.isInWaterOrBubble() ? id.equals("struggle") || id.equals("bank")
                    : body.waterDistress().bankFooting() == WaterDistress.BankFooting.EDGE)) {
                Vec3 land = bankStep(stands());
                if (land != null) {
                    tried.add(land);
                    return new Step.Do(new Walk(land));
                }
                if (!body.isInWaterOrBubble()) return null;
            }
            if (body.isInWaterOrBubble() && id.equals("bank") && next <= 2 && rescueApproach() != null)
                return press(() -> rescueApproach() == null);
            Step step = steps.apply(next);
            // Swimming ends at water exit; keep the intent while the body falls back or reaches dry support.
            if (step instanceof Step.Do action && action.action() instanceof Swim && !body.isInWaterOrBubble())
                return new Step.Do(new Await(() -> body.isInWaterOrBubble() || satisfied()
                        || !body.isPassenger() && body.waterDistress().bankFooting() == WaterDistress.BankFooting.EDGE,
                        20, "", "water_contact"));
            if (next == 0) {
                boolean afloatHat = AFLOAT_HAT.contains(id);
                if (afloatHat || id.equals("hat_boat")) Performances.play(body, "sad.water_self_rescue", Facts.of(""));
                if (afloatHat && AFLOAT_HAT.stream().noneMatch(tried::contains))
                    body.speakCue("self_rescue_hat_seek");
                if (!id.equals("bank")) tried.add(id);
            }
            next++;
            return step;
        }
    }

    /** A press gives way when a way not tried in this run has opened: its own hat in reach, or another climbable edge. */
    private boolean better(PlacedHatEntity hat) {
        if (!tried.contains("own_hat") && hat(hat, false).ok() || !tried.contains("right_own_hat") && hat(hat, true).ok()
                || !tried.contains("hat_boat") && boatSpot() != null) return true;
        if (rescueApproach() != null) return false;
        Edge edge = climbable();
        return edge != null && !tried.contains(edge.stand());
    }

    private boolean canGripNow(Edge bank) {
        return bank != null && Climb.onto(bank.edge(), bank.land()).check(body).ok();
    }

    /** Bank escape method: skips swimming straight to Climb when already within grip reach of the edge, and retries another edge on bank_alt. */
    private final class BankWay implements Method {
        private final String id;
        private Edge active;
        private int next;

        private BankWay(String id, Edge initial) {
            this.id = id;
            this.active = initial;
        }

        @Override public String id() { return id; }
        @Override public Feasibility applicable() {
            if (next > 0) return active != null ? Feasibility.pass() : Feasibility.of(Reason.TOO_HIGH, 0, "no_climbable_edge");
            if (bankFailures >= MAX_BANK_FAILURES) return Feasibility.of(Reason.NO_PROGRESS, 0, "bank_stalled");
            Edge cand = active != null ? active : rescueApproach() != null ? null : climbableSkippingTried();
            return cand == null ? Feasibility.of(Reason.TOO_HIGH, 0, "no_climbable_edge") : Feasibility.pass();
        }
        @Override public Set<Reason> reduces() { return AT_BANK; }
        @Override public Step next() {
            if (body.onGround() && !body.isPassenger() && WaterDistress.BankFooting.walkOutAllowed(body.isInWaterOrBubble(), stillWater())
                    && body.isInWaterOrBubble()) {
                Vec3 land = bankStep(stands());
                if (land != null) {
                    tried.add(land);
                    return new Step.Do(new Walk(land));
                }
            }
            if (active == null) active = rescueApproach() != null ? null : climbableSkippingTried();
            if (active == null) return null;
            if (body.isInWaterOrBubble() && next <= 2 && rescueApproach() != null)
                return press(() -> rescueApproach() == null);
            if (next <= 1 && canGripNow(active)) {
                tried.add(active.stand());
                next = 2;
            }
            Step step = switch (next) {
                case 0 -> {
                    tried.add(active.stand());
                    swimmingBank = active;
                    yield new Step.Do(Swim.to(active::front, 0, () -> rescueApproach() != null || canGripNow(active)));
                }
                case 1 -> {
                    swimmingBank = active;
                    yield new Step.Do(Swim.to(active::edge, 40, () -> rescueApproach() != null || canGripNow(active)));
                }
                case 2 -> {
                    swimmingBank = null;
                    climbing = active;
                    yield new Step.Do(Climb.onto(active.edge(), active.land()));
                }
                case 3 -> new Step.Wait(() -> body.isInWaterOrBubble() || satisfied(), 20, "water_contact");
                default -> null;
            };
            if (step instanceof Step.Do action && action.action() instanceof Swim && !body.isInWaterOrBubble())
                return new Step.Do(new Await(() -> body.isInWaterOrBubble() || satisfied()
                        || !body.isPassenger() && body.waterDistress().bankFooting() == WaterDistress.BankFooting.EDGE,
                        20, "", "water_contact"));
            next++;
            return step;
        }
    }

    /** The edge of the last climb or stalled bank swim, avoided for a while when it failed. */
    private void remember() {
        long now = body.level().getGameTime();
        avoid.values().removeIf(until -> until <= now);
        var last = body.motor().last();
        if (beckoning && body.motor().current() == null && last != null && !(last instanceof Outcome.Done))
            beckonFailed = true;
        beckoning = false;
        if (climbing != null && body.motor().current() == null && last != null
                && (last.reason() == Reason.SLIPPED || last.reason() == Reason.NO_ROOM || last.reason() == Reason.NO_SUPPORT)
                && avoid.size() < 16) {
            avoid.put(climbing.stand(), now + AVOID_TICKS);
            bankFailures++;
        }
        if (swimmingBank != null && body.motor().current() == null && last != null
                && (last.reason() == Reason.NO_PROGRESS || last.reason() == Reason.TOO_FAR
                        || last.reason() == Reason.NO_CONTACT || last.reason() == Reason.NO_SUPPORT)
                && avoid.size() < 16) {
            avoid.put(swimmingBank.stand(), now + AVOID_TICKS);
            bankFailures++;
        }
        climbing = null;
        swimmingBank = null;
    }

    /** A tired or hurt swimmer (energy under a voyage's, aquatic drive {@code voyage_energy}; health at most half) cannot manage a swim
     *  to a hat and a climb aboard, so it makes for the nearest bank or waits to be lifted out. */
    private boolean weak() { return body.life().energy() < WEAK_ENERGY || body.getHealth() <= body.getMaxHealth() / 2; }

    private Feasibility hat(PlacedHatEntity hat, boolean capsized) {
        if (hat == null || hat.isRemoved() || hat.capsized() != capsized) return Feasibility.of(Reason.NO_SUPPORT, 0, "no_hat");
        if (!body.childhood().canSail()) return Feasibility.of(Reason.NO_TOOL, 0, "cannot_sail");
        if (weak()) return Feasibility.of(Reason.EXHAUSTED, 0, "too_weak_for_hat");
        // Boarding a hull its own load would swamp is no way out: the climb would only throw the body back into the water.
        String overload = hat.boardingRefusal(body);
        if (overload != null) return Feasibility.of(Reason.TOO_HEAVY, 0, "overload " + overload);
        double far = hat.distanceTo(body) - HAT_RANGE;
        return far > 0 ? Feasibility.of(Reason.TOO_FAR, far, "hat_far") : Feasibility.pass();
    }

    private static String readout(Feasibility way) { return way.ok() ? "available" : way.detail(); }

    /** Where its worn hat would lie on the open water beside it, set down to climb aboard, or null: a species that uses its hat
     *  as a boat (the {@code hat_boat} ability), the hat worn, able to climb; the spot as far out as the hat reaches, so they do
     *  not overlap, in front of it first and then round it. */
    private Vec3 boatSpot() {
        if (!AbilityModifier.flag(body, AbilityModifier.HAT_BOAT) || !body.childhood().canSail() || weak() || !body.life().custody().worn()
                || BodyAbility.of(body).climbRise() <= 0) return null;
        float[] brim = HatGeometry.wornForm(body).brim();
        double apart = body.getBbWidth() / 2 + Math.max(brim[0], brim[1]) * HatScale.of(body) / 16 + CLEAR;
        var hat = new HatProp(body, true, true);
        for (int i = 0; i < 8; i++) {
            double yaw = Math.toRadians(body.getYRot() + i * 45);
            double x = body.getX() - Math.sin(yaw) * apart, z = body.getZ() + Math.cos(yaw) * apart;
            for (int dy : new int[]{0, 1, -1}) {
                var at = new Vec3(x, body.getBlockY() + dy + .5, z);
                if (hat.fits(at, body.getYRot()).ok()) return at;
            }
        }
        return null;
    }

    /** Why its worn hat is no boat here, in the order {@link #boatSpot} asks. */
    private Feasibility boatRefusal() {
        if (!AbilityModifier.flag(body, AbilityModifier.HAT_BOAT)) return Feasibility.of(Reason.NO_TOOL, 0, "no_hat_boat");
        if (!body.childhood().canSail()) return Feasibility.of(Reason.NO_TOOL, 0, "cannot_sail");
        if (weak()) return Feasibility.of(Reason.EXHAUSTED, 0, "too_weak_for_hat");
        if (!body.life().custody().worn()) return Feasibility.of(Reason.NO_TOOL, 0, "hat_not_worn");
        if (BodyAbility.of(body).climbRise() <= 0) return Feasibility.of(Reason.TOO_HIGH, 0, "cannot_climb");
        return Feasibility.of(Reason.NO_ROOM, 0, "no_open_water_beside");
    }

    /** The nearest edge the body can climb now: within its climb or strained scramble rise, landing clear, not avoided, reached through the water. */
    private Edge climbable() {
        return climbable(false);
    }

    private Edge climbableSkippingTried() {
        return climbable(true);
    }

    private Edge climbable(boolean skipTried) {
        var ability = BodyAbility.of(body);
        double climb = ability.climbRise();
        Edge plain = bankEdge(climb, skipTried);
        if (plain != null) return plain;
        // Failing that, a higher one it can strain over (a hop and a hook of the braid, which costs energy), so a body fallen from
        // a bank does not press against the wall it cannot pull up the plain way — but only while no shallower stand it can step
        // onto out of the water is in reach: that walk-out is the bank.
        boolean plainWay = stands().stream().anyMatch(land -> !tried.contains(land)
                && SurfaceApproach.clearLastStep(body, body.position(), land));
        double rise = AbilityMath.bankRise(ability.hopHeight(), climb, plainWay);
        return rise > climb ? bankEdge(rise, skipTried) : null;
    }

    /** The nearest stand within {@code rise} of the feet, its face on the water, landing clear and reached through it, in the order {@link #stands} gives. */
    private Edge bankEdge(double rise, boolean skipTried) {
        for (var land : stands()) {
            var pos = pathCell(land);
            if (land.y - body.getY() > rise || avoid.containsKey(pos) || skipTried && tried.contains(pos)) continue;
            Edge edge = edge(pos, land);
            if (edge != null && route(pos)) return edge;
        }
        return null;
    }

    private boolean stillWater() {
        var fluid = body.level().getFluidState(body.blockPosition());
        return fluid.is(FluidTags.WATER) && fluid.isSource();
    }

    /** Re-aim during the swim as help becomes available or leaves. */
    private Step press() {
        return press(() -> body.onGround() && WaterDistress.BankFooting.walkOutAllowed(body.isInWaterOrBubble(), stillWater()) && bankStep(stands) != null);
    }

    private Step press(java.util.function.BooleanSupplier stop) {
        Vec3 shore = nearest();
        if (shore == null && rescueApproach() == null) return null;
        return new Step.Do(Swim.toward(() -> {
            Vec3 help = rescueApproach();
            return help == null ? shore : help;
        }, PRESS, stop));
    }

    private Vec3 bankStep(List<Vec3> candidates) {
        for (var land : candidates)
            if (!tried.contains(land) && SurfaceApproach.clearLastStep(body, land)) return land;
        return null;
    }

    /**
     * Where this body can meet a rescuer it perceives coming, else null (seek its own way out). It reads only what it sees or hears of
     * the helper: how far her braid, leaning low over the water as it does to lift, still has to reach and how fast the helper is
     * really closing (its own displacement this tick plus this body's own swim), and it holds still once it is within that reach, even
     * while she stops there to reach for it. It presses toward the helper only while its breath outlasts that gap.
     */
    private Vec3 rescueApproach() {
        if (incident == null || !(body.level() instanceof ServerLevel level)) return null;
        var ledger = AskLedger.server();
        for (var id : ledger.helpers(incident)) {
            // only a helper whose run is for this body is coming to it: one busy with another faller first is not waited for
            if (!ledger.answering(incident, id) || !(level.getEntity(id) instanceof YukkuriEntity helper) || !helper.isAlive()
                    || helper.isInWaterOrBubble() || !perceives(helper)) continue;
            double gap = ContactGeometry.braidGap(helper, body, true);
            if (gap <= 0) return body.position();
            var mover = helper.getVehicle() != null ? helper.getVehicle() : helper;
            double dx = body.getX() - helper.getX(), dz = body.getZ() - helper.getZ(), length = Math.hypot(dx, dz);
            if (length < 1e-6) continue;
            double coming = comingSpeed(id, mover, dx / length, dz / length);
            double closing = coming + BodyAbility.of(body).swimSpeed();
            int grip = BraidFetch.marker(BraidFetch.REACH, "contact") + BraidFetch.marker(BraidFetch.HOLD, "grip");
            if (coming <= 0 || gap / closing + grip >= body.getAirSupply()) continue;
            return helper.position();
        }
        return null;
    }

    /** It sees the helper, or hears her voice while she speaks on her way to it (the call her run for this incident opens with):
     *  a helper behind it is found by her call, and the turn toward the voice brings her into sight. */
    private boolean perceives(YukkuriEntity helper) {
        return Senses.sees(body, helper) || helper.speechEnd() > body.level().getGameTime()
                && Senses.hears(body, helper.getEyePosition(), null, Cue.FAMILY_CALL);
    }

    /** What the swimmer has seen of one helper: where it was and when, and how fast it was coming over the last window. */
    private record Seen(Vec3 at, long tick, double coming) {}
    private static final int SEEN_WINDOW = 8;
    private final Map<java.util.UUID, Seen> seen = new HashMap<>();

    /** The helper's speed toward this body, observed as its displacement over a short window so one paused tick does not turn the swimmer away. */
    private double comingSpeed(java.util.UUID id, net.minecraft.world.entity.Entity mover, double towardX, double towardZ) {
        long now = body.level().getGameTime();
        var last = seen.get(id);
        if (last == null) {
            double first = (mover.getX() - mover.xo) * towardX + (mover.getZ() - mover.zo) * towardZ;
            seen.put(id, new Seen(mover.position(), now, first));
            return first;
        }
        if (now - last.tick() < SEEN_WINDOW) return last.coming();
        var moved = mover.position().subtract(last.at());
        double coming = (moved.x * towardX + moved.z * towardZ) / (now - last.tick());
        seen.put(id, new Seen(mover.position(), now, coming));
        return coming;
    }

    /** Prefer a routed stand, an avoided one last; only without a route does a weak struggle press toward an unrouted stand. */
    private Vec3 nearest() {
        Vec3 routed = null, unrouted = null;
        for (var land : stands()) {
            var pos = pathCell(land);
            if (route(pos)) {
                if (!avoid.containsKey(pos)) return land;
                if (routed == null) routed = land;
            } else if (unrouted == null || avoid.containsKey(pathCell(unrouted)) && !avoid.containsKey(pos)) unrouted = land;
        }
        return routed != null ? routed : unrouted;
    }

    private boolean route(BlockPos pos) { return routes.computeIfAbsent(pos, p -> body.life().reachable(p, true)); }

    /** Navigation addresses the air cell above the supporting block; the motor uses the actual top. */
    private static BlockPos pathCell(Vec3 land) { return BlockPos.containing(land.x, Math.ceil(land.y), land.z); }

    /** The stand's face toward open water nearest the body, with room to land behind it, or null. */
    private Edge edge(BlockPos stand, Vec3 land) {
        Edge best = null;
        var level = body.level();
        var block = stand.below();
        var shape = level.getBlockState(block).getCollisionShape(level, block);
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos out = stand.relative(d);
            if (!level.getFluidState(out.below()).is(FluidTags.WATER) || !level.getBlockState(out).getCollisionShape(level, out).isEmpty()) continue;
            Vec3 n = new Vec3(d.getStepX(), 0, d.getStepZ());
            double x = n.x == 0 ? land.x - block.getX() : .5 + n.x * .5;
            double z = n.z == 0 ? land.z - block.getZ() : .5 + n.z * .5;
            double lip = shape.max(Direction.Axis.Y, Math.nextAfter(z, .5), Math.nextAfter(x, .5));
            if (!Double.isFinite(lip)) continue;
            Vec3 edge = new Vec3(block.getX() + x, block.getY() + lip, block.getZ() + z);
            Vec3 front = edge.add(n.scale(body.getBbWidth() / 2 + .2));
            if (best == null || front.distanceToSqr(body.position()) < best.front().distanceToSqr(body.position())) best = new Edge(stand, edge, front, land);
        }
        return best;
    }

    /** Every dry stand of the search box, nearest first; scanned once a tick. With none close, the
     *  nearest few of a wide box, so a body in open water still swims for the nearest bank rather than having no way out. */
    private List<Vec3> stands() {
        long now = body.level().getGameTime();
        if (scanned == now) return stands;
        scanned = now;
        var out = scan(OUT);
        if (out.isEmpty()) {
            // the wide box is costly: rescanned only every few seconds, and only the nearest few are kept
            if (now - farScanned >= PRESS / 4) {
                farScanned = now;
                var far = scan(FAR_OUT);
                far.sort(Comparator.comparingDouble(body::distanceToSqr));
                farStands = far.size() > FAR_STANDS ? List.copyOf(far.subList(0, FAR_STANDS)) : far;
            }
            return stands = farStands;
        }
        out.sort(Comparator.comparingDouble(body::distanceToSqr));
        return stands = out;
    }

    private List<Vec3> scan(int radius) {
        var out = new ArrayList<Vec3>();
        var at = body.blockPosition().below();
        for (var pos : BlockPos.betweenClosed(at.offset(-radius, -DOWN, -radius), at.offset(radius, UP, radius))) {
            if (!body.level().hasChunkAt(pos)) continue;
            // Skip fragile non-sturdy pads floating over water (e.g. lily pads) so escape never maroons a body on an unwalkable island.
            if (body.level().getFluidState(pos.below()).is(FluidTags.WATER)
                    && !body.level().getBlockState(pos).isFaceSturdy(body.level(), pos, Direction.UP)) continue;
            SurfaceApproach.collectStands(body, pos, out);
        }
        return out;
    }
}
