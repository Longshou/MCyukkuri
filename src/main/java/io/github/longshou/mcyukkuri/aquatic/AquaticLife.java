package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.DomainHooks;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.motor.Braid;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.SeveranceVerdict;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.headwear.HatGeometry;
import io.github.longshou.mcyukkuri.headwear.HatProp;
import io.github.longshou.mcyukkuri.headwear.HatScale;
import io.github.longshou.mcyukkuri.headwear.HullBounds;
import io.github.longshou.mcyukkuri.headwear.LoadSense;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.action.HeadLeap;
import io.github.longshou.mcyukkuri.motor.surface.SeatTarget;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.Sight;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.registry.ModEntities;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Sky;
import io.github.longshou.mcyukkuri.settlement.VillageStrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The aquatic life on the water: registers its goals and the natural-spawn hook with the
 * base, and holds the reads every aquatic intent shares (her own hat afloat, aboard, her stick, her young and their parent, dusk
 * and rain). Reads only, apart from the spawn seating.
 */
public final class AquaticLife {
    /** How near (blocks) her hull she is at home on the bank. */
    private static final double AT_BOAT = 3;
    /** The last tick each grown aquatic body was on its water or at its boat (not saved: a reload counts afresh). */
    private static final Map<YukkuriEntity, Long> HOME_AT = Collections.synchronizedMap(new WeakHashMap<>());
    /** When a grown aquatic body first had no way back and tried/asked for water (drives longing and owner requests; not saved). */
    private static final Map<YukkuriEntity, Long> STRANDED_AT = Collections.synchronizedMap(new WeakHashMap<>());
    /** Last unobstructed position where she saw her own afloat boat or a water edge beside her (not saved). */
    private static final Map<YukkuriEntity, BlockPos> KNOWN_BOAT = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<YukkuriEntity, BlockPos> KNOWN_WATER = Collections.synchronizedMap(new WeakHashMap<>());
    /** Per-observer watch of a boat's captain (resets on stale gaps, different hats/captains or changed issues) and call cooldown (not saved). */
    private record CaptainWatch(UUID hatId, UUID captainId, WaterHome.CaptainIssue issue, long since, long lastAsked, float energySeen) {}
    private static final Map<YukkuriEntity, Map<UUID, CaptainWatch>> CAPTAIN_WATCH = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<YukkuriEntity, Long> STRANDED_CALL_AT = Collections.synchronizedMap(new WeakHashMap<>());
    private record CachedStranded(long tick, UUID id) {}
    private static final Map<YukkuriEntity, CachedStranded> STRANDED_SEEN = Collections.synchronizedMap(new WeakHashMap<>());
    /** How far (blocks) a parent looks for her young and a young for its parent's hat. */
    static final double FAMILY_RANGE = 16;

    private AquaticLife() {}

    /** The registration entry calls this once, after {@link HullAfloat#register}. */
    public static void register() {
        DomainHooks.goal(AquaticGoal::bound);
        DomainHooks.reflex(1, (body, presentation) -> new BrimPerformance(body));
        DomainHooks.spawn(AquaticLife::spawned);
        DomainHooks.seatedLeisure(BoatDance::seat);
        DomainHooks.wayOut(AquaticGoal::leadsOut);
        DomainHooks.escape(y -> { var hat = hat(y); return aboard(y, hat) && afloat(hat); });
        DomainHooks.severanceCues(LeaveBehind::activeVerdict, LeaveBehind::siblingAnswer);
        DomainHooks.homing(new DomainHooks.Homing() {
            @Override public boolean away(YukkuriEntity y) { return homesick(y) && !atHome(y) && !(y.profile().amphibious() && besideWater(y)); }
            @Override public boolean longAway(YukkuriEntity y) { return ticksStranded(y) > WaterHome.TELLS; }
            @Override public float longing(YukkuriEntity y) {
                long ticks = ticksStranded(y);
                return ticks <= WaterHome.GRACE ? 0 : WaterHome.longing(ticks, y.life().personality().temperament(), besideWater(y));
            }
        });
    }

    /** Whether the water is this body's own home now: an aquatic or amphibious one past the family's care (a dependent young is at home with its family). */
    static boolean homesick(YukkuriEntity y) {
        return y.level() instanceof ServerLevel && (y.profile().aquatic() || y.profile().amphibious()) && selfReliant(y);
    }

    /** Clear physical line of sight (blocked by solid walls and glass alike) from {@code y}'s eye to {@code point}. */
    static boolean clearRay(YukkuriEntity y, Vec3 point) {
        return y.level().clip(new ClipContext(y.getEyePosition(), point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, y)).getType()
                == HitResult.Type.MISS;
    }

    /** On the water (in it or aboard a hull there), or on the bank at its own afloat boat that it sees or remembers unobstructed. */
    static boolean atHome(YukkuriEntity y) {
        if (y.profile().amphibious()) {
            KNOWN_BOAT.remove(y);
            return y.isInWaterOrBubble();
        }
        if (y.isInWaterOrBubble() || y.getRootVehicle() instanceof PlacedHatEntity ride && onWater(ride)) {
            KNOWN_BOAT.remove(y);
            return true;
        }
        var own = hat(y);
        if (!afloat(own) || y.distanceToSqr(own) > AT_BOAT * AT_BOAT || !clearRay(y, own.getBoundingBox().getCenter())) {
            KNOWN_BOAT.remove(y);
            return false;
        }
        if (Senses.awake(y) && Senses.sight(y, own, null) == Sight.Line.CLEAR) {
            KNOWN_BOAT.put(y, own.blockPosition());
            return true;
        }
        var seen = KNOWN_BOAT.get(y);
        return seen != null && seen.distSqr(own.blockPosition()) <= 4;
    }

    /** Next to open water that she sees or remembers without a wall or glass between. */
    static boolean besideWater(YukkuriEntity y) {
        var remembered = KNOWN_WATER.get(y);
        for (var e : Waters.edges(y, y.position(), 2, false)) {
            if (!Waters.edgeSeen(y, e)) continue;
            if (Senses.awake(y) && Senses.sees(y, e.edge().add(0, .15, 0), e.stand(), null)) {
                KNOWN_WATER.put(y, e.water());
                return true;
            }
            if (remembered != null && remembered.equals(e.water())) return true;
        }
        KNOWN_WATER.remove(y);
        return false;
    }

    /** Records that this grown body has no usable way back and has tried or asked for water. */
    static void noteStranded(YukkuriEntity y) {
        if (!homesick(y) || atHome(y)) return;
        STRANDED_AT.computeIfAbsent(y, body -> y.level().getGameTime());
    }

    /** Clears the stranded clock once she has regained a usable way back or is home. */
    static void clearStranded(YukkuriEntity y) { STRANDED_AT.remove(y); }

    /** Loaded ticks since this grown body first had no way back and tried/asked for water (0 otherwise). */
    static long ticksStranded(YukkuriEntity y) {
        if (!homesick(y)) return 0;
        long now = y.level().getGameTime();
        if (atHome(y)) {
            HOME_AT.put(y, now);
            STRANDED_AT.remove(y);
            return 0;
        }
        var since = STRANDED_AT.get(y);
        return since == null ? 0 : now - since;
    }

    /** Loaded ticks since this grown body was last on its water or at its boat (0 while it is, and for anyone else). */
    static long ticksAway(YukkuriEntity y) {
        if (!homesick(y)) return 0;
        long now = y.level().getGameTime();
        if (atHome(y)) {
            HOME_AT.put(y, now);
            STRANDED_AT.remove(y);
            return 0;
        }
        return now - HOME_AT.computeIfAbsent(y, body -> now);
    }

    /** Her own hat while it is set down (ridden or not), else null. */
    static PlacedHatEntity hat(YukkuriEntity y) { return PlacedHatEntity.find(y); }

    /** On the water: its afloat behaviour carries it, upright or turned over. */
    static boolean onWater(PlacedHatEntity hat) {
        return hat != null && !hat.isRemoved() && hat.behavior() instanceof HullAfloat;
    }

    /** Floating upright on the water (its afloat behaviour, not turned over). */
    static boolean afloat(PlacedHatEntity hat) { return onWater(hat) && !hat.upsideDown(); }

    static boolean aboard(YukkuriEntity y, PlacedHatEntity hat) {
        // a young in the air between its parent's head and this hull's brim (its huddle leap) is still aboard this hull
        return hat != null && (y.getVehicle() == hat || y.motor().current() instanceof HeadLeap leap && leap.forHost(hat)
                || y.getVehicle() instanceof YukkuriEntity parent
                && parent.getVehicle() == hat && ParentCarry.hold(parent, y) == ParentCarry.Hold.HEAD);
    }

    /** On dry footing, not riding anything and not in the water. */
    static boolean ashore(YukkuriEntity y) { return !y.isPassenger() && !y.isInWaterOrBubble() && y.onGround(); }

    /** Her stick: the kit stack she holds, in the worn hat or in the hat she set down. */
    static boolean stick(YukkuriEntity y) { return y.hatKit().is(Items.STICK); }

    /** Keeps one picked-up stick where her hat is: the set-down hat, else the worn one. */
    static boolean stow(YukkuriEntity y, ItemStack one) {
        if (!Braid.mouthFree(y)) return false;
        var hat = hat(y);
        return hat != null ? hat.stow(one) : y.life().custody().stow(one);
    }

    /** The body this one carries in its mouth, or null. */
    static YukkuriEntity carried(YukkuriEntity y) {
        for (var p : y.getPassengers()) if (p instanceof YukkuriEntity held && held.isAlive() && ParentCarry.hold(y, held) != ParentCarry.Hold.HEAD) return held;
        return null;
    }

    /** Physical seat checks use the actual riders even while the captain is on the bank. */
    static List<YukkuriEntity> riders(YukkuriEntity parent, net.minecraft.world.entity.Entity host) {
        return host.getPassengers().stream().filter(YukkuriEntity.class::isInstance).map(YukkuriEntity.class::cast)
                .filter(y -> y != parent && y.isAlive() && !y.family().adult() && parent.family().careParentOf(y)).toList();
    }

    /** Every alive passenger aboard {@code hat} (including adult mates and head riders of {@code captain}) except {@code captain}. */
    static List<YukkuriEntity> ridersOn(PlacedHatEntity hat, YukkuriEntity captain) {
        if (hat == null) return List.of();
        var out = new ArrayList<YukkuriEntity>();
        for (var p : hat.getPassengers()) {
            if (p instanceof YukkuriEntity y && y.isAlive() && y != captain) out.add(y);
            if (p instanceof YukkuriEntity carrier && carrier.isAlive()) {
                for (var head : carrier.getPassengers())
                    if (head instanceof YukkuriEntity y && y.isAlive() && y != captain) out.add(y);
            }
        }
        return out;
    }

    /** The perceived disability of {@code hat}'s captain as {@code observer} has seen it over {@link WaterHome#captainGrace}, else {@code NONE}. */
    static WaterHome.CaptainIssue disabledCaptainIssue(YukkuriEntity observer, YukkuriEntity rider, PlacedHatEntity hat) {
        if (hat == null || !afloat(hat) || rider.getVehicle() != hat) return WaterHome.CaptainIssue.NONE;
        var captain = hat.owner();
        if (captain == rider) return WaterHome.CaptainIssue.NONE;
        long now = observer.level().getGameTime();
        UUID hatId = hat.getUUID();
        UUID captainId = captain == null ? null : captain.getUUID();
        boolean sameHull = captain != null && captain.getVehicle() == hat && observer.getVehicle() == hat;
        boolean seesCaptain = captain != null && (sameHull || Senses.sees(observer, captain));
        float energy = captain == null ? 0f : captain.life().energy();
        WaterHome.CaptainIssue issue;
        if (captain == null || !seesCaptain) issue = WaterHome.CaptainIssue.OUT_OF_REACH;
        else if (!captain.isAlive()) issue = WaterHome.CaptainIssue.DEAD;
        else if (captain.mind().nonYukkuri()) issue = WaterHome.CaptainIssue.MAD;
        else if (captain.life().isSleeping()) issue = WaterHome.CaptainIssue.NONE;
        else if (energy <= 0f) issue = WaterHome.CaptainIssue.SPENT;
        else issue = WaterHome.CaptainIssue.NONE;
        long since = now;
        synchronized (CAPTAIN_WATCH) {
            var map = CAPTAIN_WATCH.computeIfAbsent(observer, k -> new java.util.HashMap<>());
            map.values().removeIf(w -> now - w.lastAsked() > WaterHome.WATCH_STALE_TICKS);
            var prev = map.get(hatId);
            // A corpse vanishes after 20 death ticks: keep a witnessed DEAD issue instead of downgrading it to OUT_OF_REACH.
            if (captain == null && prev != null && prev.issue() == WaterHome.CaptainIssue.DEAD
                    && hatId.equals(prev.hatId()) && now - prev.lastAsked() <= WaterHome.WATCH_STALE_TICKS) {
                issue = WaterHome.CaptainIssue.DEAD;
                captainId = prev.captainId();
            }
            boolean sameCap = java.util.Objects.equals(captainId, prev == null ? null : prev.captainId());
            boolean recovering = issue == WaterHome.CaptainIssue.SPENT && prev != null && energy > prev.energySeen() + 1e-3f;
            if (!recovering && prev != null && WaterHome.watchContinues(hatId.equals(prev.hatId()), sameCap, issue == prev.issue(), now - prev.lastAsked()))
                since = prev.since();
            map.put(hatId, new CaptainWatch(hatId, captainId, issue, since, now, energy));
        }
        return WaterHome.captainDisabled(issue, now - since, observer.life().personality().boldness(), observer.family().adult())
                ? issue : WaterHome.CaptainIssue.NONE;
    }

    /** True when {@code observer} has continuously perceived {@code hat}'s captain as disabled beyond its courage/age interval. */
    static boolean captainDisabled(YukkuriEntity observer, YukkuriEntity rider, PlacedHatEntity hat) {
        return disabledCaptainIssue(observer, rider, hat) != WaterHome.CaptainIssue.NONE;
    }

    /** Stranded passenger calls periodically using the shared lost cry so kin who see or hear it can fetch it. */
    static void callForHelp(YukkuriEntity rider) {
        if (!(rider.level() instanceof ServerLevel)) return;
        long now = rider.level().getGameTime();
        Long last = STRANDED_CALL_AT.get(rider);
        if (last != null && now - last < 300) return;
        STRANDED_CALL_AT.put(rider, now);
        io.github.longshou.mcyukkuri.family.Headcount.cry(rider);
        if (!rider.family().adult()) rider.speakCue("child_lost_brave_water");
    }

    /** Nearest visible or recently heard kin stranded aboard a boat whose captain is incapacitated, or null (cached 20t per rescuer). */
    static YukkuriEntity seenStrandedPassenger(YukkuriEntity rescuer) {
        if (!(rescuer.level() instanceof ServerLevel level)) return null;
        long now = level.getGameTime();
        var cached = STRANDED_SEEN.get(rescuer);
        if (cached != null && now >= cached.tick() && now - cached.tick() < 20) {
            if (cached.id() == null) return null;
            if (level.getEntity(cached.id()) instanceof YukkuriEntity y && y.isAlive()
                    && y.getVehicle() instanceof PlacedHatEntity ride && captainDisabled(rescuer, y, ride)) return y;
        }
        var mem = rescuer.component(io.github.longshou.mcyukkuri.entity.YukkuriComponents.COMPANION_MEMORY);
        var ownHat = hat(rescuer);
        YukkuriEntity best = null;
        double bestDist = Double.POSITIVE_INFINITY;
        for (var y : level.getEntitiesOfClass(YukkuriEntity.class, rescuer.getBoundingBox().inflate(FAMILY_RANGE * 1.5, 6, FAMILY_RANGE * 1.5))) {
            if (y == rescuer || !y.isAlive() || !(y.getVehicle() instanceof PlacedHatEntity ride) || ride == ownHat) continue;
            boolean kin = rescuer.family().careParentOf(y) || y.getUUID().equals(rescuer.family().partner());
            if (!kin || !captainDisabled(rescuer, y, ride)) continue;
            var entry = mem.entry(y.getUUID());
            boolean heardCry = entry != null && entry.cry() > 0 && now - entry.cry() <= 400;
            if (!Senses.sees(rescuer, y) && !heardCry) continue;
            double d = rescuer.distanceToSqr(y);
            if (d < bestDist) { bestDist = d; best = y; }
        }
        STRANDED_SEEN.put(rescuer, new CachedStranded(now, best == null ? null : best.getUUID()));
        return best;
    }

    /** A splash can be heard outside the view cone, including during sleep. */
    static List<YukkuriEntity> splashing(YukkuriEntity parent) {
        return Senses.withinReach((ServerLevel) parent.level(), parent.getEyePosition(), Cue.WATER_SPLASH, parent).stream()
                .filter(y -> y.isAlive() && y.isInWaterOrBubble() && !y.family().adult() && parent.family().careParentOf(y)
                        && parent.life().canRecognize(y)
                        && (Senses.sees(parent, y) || Senses.hears(parent, y.getEyePosition(), null, Cue.WATER_SPLASH)))
                .sorted(Comparator.comparingDouble(parent::distanceToSqr)).toList();
    }

    /** A young that hops by itself (the others are carried). */
    static boolean jumper(YukkuriEntity y) { return BodyAbility.of(y).canJump(); }

    /** The young's parent whose own hat is set down near it, or null: always the parent whose hat it is already riding;
     *  otherwise preferring a perceived parent aboard an afloat hat that accepts it (so an unseen captain never suppresses a
     *  visible ready boat, and a child whose first parent's hull is full takes its other parent's ready boat), then a perceived
     *  caregiver with a hat down. Never returns an unseen parent. */
    static YukkuriEntity parent(YukkuriEntity young) {
        if (young.family().adult() || !(young.level() instanceof ServerLevel level)) return null;
        YukkuriEntity ready = null, fallback = null;
        boolean called = false;
        for (UUID id : young.family().caregiverIds()) {
            if (id == null || !(level.getEntity(id) instanceof YukkuriEntity p) || !p.isAlive()
                    || !p.family().careParentOf(young)) continue;
            var h = hat(p);
            if (h == null) continue;
            if (aboard(young, h)) return p;
            if (p.distanceTo(young) > FAMILY_RANGE) continue;
            boolean calls = young.family().heardBeckon(p);
            // One it set out beside on its own hat it knows to be near, whether or not it happens to be looking her way.
            if (!calls && !Senses.sees(young, p) && Convoy.picked(young, h) != ConvoyChoice.Choice.CONVOY) continue;
            // Whom it heard call it goes before one it only sees, who may be sailing off.
            if (fallback == null || calls && !called) {
                fallback = p;
                called = calls;
            }
            if (ready == null && afloat(h) && aboard(p, h)
                    && Waters.beside(h, young) != null && h.boardingRefusal(young) == null) ready = p;
        }
        return ready != null ? ready : fallback;
    }

    /** Observable approach to {@code hat}: hopping onto it or walking ashore beside it (never reads another actor's Drive). */
    static boolean headingTo(YukkuriEntity y, PlacedHatEntity hat) {
        var action = y.motor().current();
        if (action instanceof io.github.longshou.mcyukkuri.motor.action.Hop hop && hop.targets(hat)) return true;
        return action instanceof io.github.longshou.mcyukkuri.motor.action.Walk && !y.isPassenger() && y.distanceToSqr(hat) <= 36;
    }

    /** Its parents who still acknowledge it, while loaded and alive, near or far. */
    static List<YukkuriEntity> parents(YukkuriEntity young) {
        var out = new ArrayList<YukkuriEntity>(2);
        if (!(young.level() instanceof ServerLevel level)) return out;
        for (UUID id : young.family().caregiverIds())
            if (id != null && level.getEntity(id) instanceof YukkuriEntity p && p.isAlive() && p.family().careParentOf(young)) out.add(p);
        return out;
    }

    /** Grown past the family's care: an adult, one that left its parents' nest ({@code IndependenceLife}, the shared life stage), or one
     *  no loaded parent acknowledges (orphaned, severed). A young that sails (its first voyage taught it) is a family child until
     *  then: the first voyage only teaches sailing. */
    static boolean selfReliant(YukkuriEntity y) {
        if (y.family().adult() || y.independence().independent()) return true;
        if (!parents(y).isEmpty()) return false;
        if (!(y.level() instanceof ServerLevel level)) return true;
        var data = FamilyData.get(level);
        for (UUID id : y.family().caregiverIds()) {
            if (id == null || level.getEntity(id) != null) continue;
            var person = data.person(id);
            if (person != null && person.status == FamilyData.Status.ALIVE && !data.severed(id, y.getUUID())) return false;
        }
        return true;
    }

    /** An overload draw her hull survived: she looks down at it, worried, and reads her hull twice as accurately from now on
     *  ({@link LoadSense#nearMiss}: the next read is a new one, and she keeps it when she puts her hat down again), so a hull she carried over its limit by mistake is unloaded. */
    static void nearMiss(PlacedHatEntity hat, double ratio) {
        var parent = hat.owner();
        // she learns only from a scare she felt: aboard and awake
        if (parent == null || !parent.isAlive() || parent.life().isSleeping() || parent.getVehicle() != hat) return;
        var p = parent.life().personality();
        int misses = LoadSense.nearMiss(parent), intelligence = p.intelligence();
        GameplayLog.event(parent, "aquatic", "hull feels heavy hat={} ratio={} near_misses={}", hat.getUUID(),
                String.format(Locale.ROOT, "%.3f", ratio), misses);
        // the first scare, and each one that still sharpens her read or lowers her accepted risk margin
        boolean tighter = LoadSense.sigma(intelligence, misses - 1) > LoadSense.sigma(intelligence, misses) + 1e-9
                || LoadSense.margin(intelligence, p.boldness(), p.attachment(), misses - 1)
                    > LoadSense.margin(intelligence, p.boldness(), p.attachment(), misses) + 1e-9;
        if (misses > 1 && !tighter) return;
        parent.getLookControl().setLookAt(hat, 30, 30);
        // a warm parent worries for the young aboard, a cold one (harsh, not attached) for her hull and herself
        var t = parent.life().personality().temperament();
        boolean cold = !t.is(Temperament.Gate.ATTACHED) && t.is(Temperament.Gate.HARSH);
        Performances.play(parent, "sad.hull_overloaded", Facts.of(cold ? "hull_feels_heavy_cold" : "hull_feels_heavy_warm"));
    }

    /** Her young a hull that cannot carry the family may cost her: alive, still acknowledged, no helpless newborn. */
    static List<YukkuriEntity> severable(YukkuriEntity parent) {
        return parent.family().headcount().perceivedNow().stream()
                .filter(y -> Bonds.parentOf(parent, y) && !y.childhood().needsNewbornCare()).toList();
    }

    /** What she weighs about this child over an overloaded hull of this danger: her temperament, her bond to it, its siblings. */
    static SeveranceVerdict.Inputs weigh(YukkuriEntity parent, YukkuriEntity child, double severity) {
        int bond = YukkuriWorldData.get((ServerLevel) parent.level()).affinity(parent.getUUID(), child.getUUID());
        return new SeveranceVerdict.Inputs(parent.life().personality().temperament(), severity, bond,
                severable(parent).size() > 1, SeveranceVerdict.Cause.OVERLOAD);
    }

    /** The real overload outcome, after the occupants were thrown, at the {@code ratio} (load over capacity) that capsized it: the
     *  parent weighs the largest young that is no helpless newborn ({@link SeveranceVerdict}: the danger of the load
     *  against her temperament, her bond to it and its siblings). The verdict is played out in view by {@link LeaveBehind}, which
     *  makes the cut (a simple kind one, {@code Gate.SIMPLE_KIND}, never cuts); genealogy and the child's recognition stay intact. */
    static void overloadCapsized(PlacedHatEntity hat, double ratio) {
        var parent = hat.owner();
        if (parent == null || !parent.isAlive()) return;
        // Surviving an overload capsize sharpens her load read too (LoadSense), so a dim parent does not keep re-underestimating and looping capsizes.
        int misses = LoadSense.nearMiss(parent);
        GameplayLog.event(parent, "aquatic", "hull capsized heavy hat={} ratio={} near_misses={}", hat.getUUID(),
                String.format(Locale.ROOT, "%.3f", ratio), misses);
        severable(parent).stream().max(Comparator.comparingDouble(y -> y.growthScale() * y.getScale())).ifPresent(child -> {
            var inputs = weigh(parent, child, SeveranceVerdict.overload(ratio));
            var verdict = SeveranceVerdict.decide(inputs);
            GameplayLog.event(parent, "family", "overload verdict child={} verdict={} resolve={} severity={} bond={} siblings={} hat={}",
                    child.getUUID(), verdict, String.format(Locale.ROOT, "%.3f", SeveranceVerdict.resolve(inputs)),
                    String.format(Locale.ROOT, "%.3f", inputs.severity()), inputs.bond(), inputs.siblings(), hat.getUUID());
            LeaveBehind.remember(parent, child, verdict);
        });
    }

    /** From dusk to the end of the night (vanilla's sleep window): the hours the family sleeps on the water (ashore only in rain, thunder or with no still water). */
    static boolean dusk(Level level) {
        long t = Math.floorMod(level.getDayTime(), 24000L);
        return t >= 12000 && t < 23460;
    }

    /** Rain or a thunderstorm falling in the open here (even when this body stands dry under a canopy or roof). */
    static boolean rain(YukkuriEntity y) { return Sky.open(y.level(), y.blockPosition()).wet() || y.level().isThundering(); }

    /** The weather is ending her time on the water for good: the night in rain, rain she has taken past her own tolerance, or thunder
     *  she is frightened by. The hull comes up with her then; a daytime errand ashore leaves it moored. */
    static boolean weatherAshore(YukkuriEntity y) {
        return dusk(y.level()) && rain(y) && y.life().rainOnBody()
                || y.life().rainOnBody() && y.life().wetPastTolerance()
                || y.status().reactions().weather().thunderFrightened(y.level().getGameTime());
    }

    /** The hat this body rides while it floats upright (its own, or its parent's), or null. */
    static PlacedHatEntity riding(YukkuriEntity y) { return y.getVehicle() instanceof PlacedHatEntity hat && afloat(hat) ? hat : null; }

    // ---------------------------------------------------------------- natural spawn (P0-1)
    /** Where a calm cell is looked for around a body joining the world (blocks). */
    private static final int SPAWN_REACH = 5;

    /** A natural spawn's cause handed over to the body's own join (weak: a body whose join is cancelled leaves, nothing placed). */
    private static final Map<YukkuriEntity, String> JOINING = Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * P0-1: an aquatic marisa joining the world by nature does so riding her own hat afloat on calm water beside her (a young one
     * aboard its parent's hat); with no such water she stays ashore and says why. A body handed over before it joined the level
     * (a natural spawn from finalizeSpawn) is seated in its own join, after every listener that may refuse it; one that already
     * joined (a generated settlement member) at once. Either way it rides from its first tick (the hat places it on its own first
     * tick, as it places every rider).
     */
    static void spawned(YukkuriEntity body, String cause) {
        if (body.level().isClientSide || !body.profile().aquatic() || body.isPassenger()) return;
        if (cause.equals("chunk_generation")) refuse(body, "chunk_generation", cause);
        else if (body.isAddedToLevel()) place(body, cause);
        else JOINING.put(body, cause);
    }

    /** The lowest-priority join listener (registration entry): a fresh body handed over by {@link #spawned} is seated now. */
    public static void joined(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() || event.getLevel().isClientSide() || !(event.getEntity() instanceof YukkuriEntity body)) return;
        var cause = JOINING.remove(body);
        if (cause != null) {
            var refusal = place(body, cause);
            if ("visible_arrival".equals(refusal) || "population_limit".equals(refusal)) event.setCanceled(true);
        }
    }

    private static String place(YukkuriEntity body, String cause) {
        String refused = seat(body, cause);
        if (refused != null) refuse(body, refused, cause);
        return refused;
    }

    private static void refuse(YukkuriEntity body, String reason, String cause) {
        GameplayLog.event(body, "aquatic", "spawn refused reason={} cause={} at={}", reason, cause, GameplayLog.at(body.position()));
    }

    private static String seat(YukkuriEntity body, String cause) {
        if (!body.family().adult()) {
            var parent = parent(body);
            var hat = parent == null ? null : hat(parent);
            if (!afloat(hat)) return "no_parent_hat";
            Motor.placementFacing(body, hat.getYRot());
            var seat = hat.restSpot(body);
            return seat == null ? "no_room" : board(body, hat, seat, cause, false);
        }
        if (!HatProp.usable(body) || !body.life().custody().worn()) return "no_hat";
        var water = Waters.edges(body, body.position(), SPAWN_REACH, true).stream().filter(e -> Waters.floats(e, body)).findFirst().orElse(null);
        if (water == null) return "no_water";
        var at = Waters.hatAt(water, body);
        if (body.pet().townRoots() && !body.isAddedToLevel()) {
            var level = (ServerLevel)body.level();
            if (!VillageStrays.hasLocalRoom(level, BlockPos.containing(at), false)) return "population_limit";
            double scale = HatScale.of(body) / HullBounds.SCALE;
            double r = HullBounds.RADIUS * scale + body.getBbWidth();
            var box = new AABB(at.x-r, at.y-1+HullBounds.KEEL*scale, at.z-r,
                    at.x+r, at.y+1+HullBounds.BRIM*scale+body.getBbHeight(), at.z+r);
            int trackingChunks = Math.max(body.getType().clientTrackingRange(), ModEntities.PLACED_HAT.get().clientTrackingRange());
            if (!VillageStrays.hidden(level, box, trackingChunks)) return "visible_arrival";
        }
        var hat = PlacedHatEntity.setDown(body, at, water.yaw() + 90, HatGeometry.Role.SELF);
        if (hat == null) return "set_down_refused";
        Motor.placementFacing(body, hat.getYRot());
        return board(body, hat, hat.restSpot(body), cause, true);
    }


    private static String board(YukkuriEntity body, PlacedHatEntity hat, SeatTarget seat, String cause, boolean own) {
        Motor.relocate(body, seat.world(), hat.getYRot(), "spawn_initial_seat");
        if (!seat.land(body, "spawn")) {
            if (own) { body.life().returnAccessory(body.getUUID(), hat.launchToken(), null); hat.state(PlacedHatEntity.State.RESCUED); }
            return "mount_refused";
        }
        GameplayLog.event(body, "aquatic", "spawn afloat hat={} own={} at={} local={} cause={}", hat.getUUID(), own,
                GameplayLog.at(hat.position()), GameplayLog.at(seat.local()), cause);
        return null;
    }
}
