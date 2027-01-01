package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.rare.KotatsuRules;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Sky;
import io.github.longshou.mcyukkuri.status.Sneeze;
import io.github.longshou.mcyukkuri.status.SneezeRules;
import io.github.longshou.mcyukkuri.status.WeatherReaction;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.SceneHold;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.component.Interrupt;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.AttachState;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Knowledge;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.CompanionMemory;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.family.FamilyNest;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.geom.SweptBody.Box;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.season.SeasonClimate;
import io.github.longshou.mcyukkuri.settlement.ShelterBlock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import io.github.longshou.mcyukkuri.house.HouseNestBlockEntity;
import io.github.longshou.mcyukkuri.rare.RareForms;

/** Loaded-time thermal exposure and interruptible refuge seeking. All numbers are MC adaptation. */
public final class TemperatureLife {
    /** {@code sun}: the felt temperature counts the winter sun on a body basking flat in it ({@link #SUN_BASK}). */
    public record Conditions(double felt, boolean shade, boolean insulated, double warmth, boolean sun, double uncoveredFelt,
                             BlockPos fire) {}
    private record Refuge(BlockPos pos, double score, Conditions at, boolean shielding, boolean huddle, UUID heater, BlockPos heaterPos) {}
    /** What pressing against another body takes off the cold felt. */
    private static final double HUDDLE_WARMTH = .25;
    /** Felt-temperature bonus of a swaddle in the cold and the largest combined bonus of swaddle and nest (project-original numbers). */
    public static final double SWADDLE_WARMTH = .5, SWADDLE_CAP = 1.5;
    /** Warmth the direct sun of a clear cold day gives a chilled body that holds still and flat in it (project design). */
    public static final double SUN_BASK = .3;
    /** After a whole bask it waits this long before seeking the sun again; other thermal refuges remain available (project design). */
    static final int BASK_REST = 1200;
    /** A bask lasts the authored sunbathe clip: settle, soak, round up. */
    static final int BASK_TICKS = ClipMarkers.of("sunbathe").length();
    private final YukkuriEntity entity;
    private Conditions current = new Conditions(.8, false, false, 0, false, .8, null);
    private boolean initialSample = true;
    /** Sampling is staggered; exposure keeps its legacy 20 loaded-and-AI-enabled tick cadence. */
    private int sampleTicks, temperatureSampleTicks, coldTicks, hotTicks, cooldown, baskCooldown, taskTicks, restTicks, lastHeatSources = -1;
    private double coldExposure, departureFelt;
    /** Cold stiffening: while {@code stiff} the body is {@link YukkuriEntity#inert} and only this layer runs; {@code stiffLeft} is its window in
     *  ticks, {@code stiffMax} the window it entered with (see {@link ColdStiffness}). The exposure stays where it was until the thaw. */
    private boolean stiff;
    private double stiffLeft, stiffMax;
    /** Chisel progress on the shell and the tick of the last swing; not saved: the cracks mend by themselves ({@link ColdStiffness#CHISEL_IDLE}). */
    private double chisel;
    private long chiselAt;
    /** Presentation-only clocks for the R5 ice shell growth (40 ticks) and post-thaw recovery clip; never alter cold-stiff logic. */
    private long stiffStartTick;
    private int thawTicks;
    private BlockPos target, targetFire, temporarySleepSite, checkedTarget, noRefugeAt, heaterOrigin;
    private UUID targetHeater;
    private int heaterFollows;
    private static final int MAX_HEATER_FOLLOWS = 2;
    private int noRefugeHeat = -1, noRefugeHuddle = -1, noRefugeChill;
    /** The last place this body stood comfortably: its own memory of somewhere to go back to. Not saved. */
    private BlockPos warmAt;
    /** The refuge walked to is a place it knows (nest, remembered or seen warmth), so it may lie beyond one route's reach. */
    private boolean farTarget;
    /** How far a lit fire or torch is seen across the cold (project design). */
    private static final int FIRE_SIGHT = 32;
    private final GoTo.Travel walk = new GoTo.Travel();
    private boolean seekingWarmth, basking, urgentWarmth, planningUrgentWarmth, wasUrgentCold, retryingRefuge, targetRequiresHeatOrNest;
    private boolean targetHuddle, hunkered;
    /** Ticks a body waits at a warming target that still chills before looking for a genuinely warmer refuge. */
    static final int NON_WARMING_GRACE = 60;
    private int refugeRetries;
    private static final int MAX_REFUGE_RETRIES = 3;

    public TemperatureLife(YukkuriEntity entity) { this.entity = entity; }
    private ServerLevel level() { return (ServerLevel) entity.level(); }
    double felt() { return current.felt(); }
    double coldLimit() { return YukkuriConfig.COLD_THRESHOLD.get(); }
    private double freezeLimit() { return Math.min(coldLimit(), YukkuriConfig.FREEZE_THRESHOLD.get()); }
    /** Felt temperature required before an open cold complaint closes (prevents repeat lines from jitter around {@link #coldLimit}). */
    double coldClearLimit() { return coldLimit() + Math.max(0.15, (coldLimit() - freezeLimit()) * 0.75); }
    int coldSeverity() { return curlingCold() ? 3 : shivering() ? 2 : cold() ? 1 : 0; }
    double hotLimit() { return Math.max(coldLimit() + .5, YukkuriConfig.HOT_THRESHOLD.get()); }
    public int coldExposure() { return (int)coldExposure; }
    /** Controlled write for the status registry (scenarios, commands): the chill the body starts from. */
    public void setColdExposure(int exposure) { coldExposure = Math.clamp(exposure, 0, 1_728_000); }
    /** Actual reached-refuge rest counter, read without evaluating a thermal task. */
    public int observedRestTicks() { return restTicks; }
    private boolean freezing(double felt) { return ThermalComfort.isFreezing(felt, freezeLimit()); }
    private int kotatsuFeeling;
    private double kotatsuDeficit;
    /** How far below mild the body stands here after nest, swaddle and fire: what its own kotatsu has to make up. */
    double kotatsuDeficit() { return kotatsuDeficit; }
    private static final double KOTATSU_MARGIN = 1.0;
    private boolean tooCold(double felt) { return ThermalComfort.isCold(felt, coldLimit(), freezeLimit()); }
    private boolean comfortable(double felt) { return !tooCold(felt) && felt < hotLimit(); }
    public double exposureShare() { return Math.max(0.0, coldExposure / Math.max(1, YukkuriConfig.COLD_EXPOSURE_TICKS.get())); }
    public double feltReading() { return current.felt(); }
    public double coldThreshold() { return coldLimit(); }
    public double stiffensAt() { return YukkuriConfig.COLD_EXPOSURE_TICKS.get(); }
    public double chillAgeRate() { return ageRate(); }
    public boolean freezing() { return freezing(current.felt()); }
    public boolean coldAt(BlockPos pos) { return pos != null && level().hasChunkAt(pos) && tooCold(sample(pos).felt()); }
    public boolean freezingAt(BlockPos pos) { return pos != null && level().hasChunkAt(pos) && freezing(sample(pos).felt()); }
    private List<BlockPos> homeRefugeCandidates() {
        var shelter = entity.habitat().shelter();
        if (shelter == null || !shelter.owns(entity.getUUID()) || !shelter.usable(entity)) return List.of();
        var out = new ArrayList<BlockPos>(3);
        var bed = shelter.bed(entity.getUUID());
        if (bed != null && level().hasChunkAt(bed)) out.add(bed.immutable());
        var root = shelter.getBlockPos();
        if (root != null && level().hasChunkAt(root) && !out.contains(root)) out.add(root.immutable());
        var door = shelter.entrance();
        if (door != null && level().hasChunkAt(door) && !out.contains(door)) out.add(door.immutable());
        return out;
    }
    /**
     * Warm places beyond the search box this body knows or sees: its own nest stand, the last spot it was comfortable at, a fire in sight
     * and warmer land a march away. Only those it can still walk to before the cold stiffens it.
     */
    private List<BlockPos> knownWarmPlaces(BlockPos center) {
        var out = new ArrayList<BlockPos>(4);
        for (var pos : new BlockPos[] {entity.life().homeStand(), warmAt, seenFire(center), warmerLand(center)})
            if (pos != null && !pos.equals(center) && !out.contains(pos) && level().hasChunkAt(pos)) out.add(pos.immutable());
        double ticksLeft = weakestColdTicksLeft(current.felt());
        out.removeIf(pos -> ThermalComfort.walkTicks(Math.sqrt(pos.distSqr(center))) >= ticksLeft);
        return out;
    }
    /** The nearest stand by a fire or torch whose light this body can see from where it is. */
    private BlockPos seenFire(BlockPos center) {
        BlockPos best = null;
        for (var source : ThermalSourceCache.sources(level(), center, FIRE_SIGHT, 2 * ThermalComfort.HEAT_HEIGHT)) {
            var at = source.pos();
            if (best != null && at.distSqr(center) >= best.distSqr(center)) continue;
            if (!level().hasChunksAt(center, at)) continue;
            var hit = level().clip(new ClipContext(entity.getEyePosition(), Vec3.atCenterOf(at), ClipContext.Block.VISUAL,
                    ClipContext.Fluid.NONE, entity));
            if (hit.getType() != HitResult.Type.MISS && !hit.getBlockPos().equals(at)) continue;
            for (var pos : BlockPos.betweenClosed(at.offset(-2, -1, -2), at.offset(2, 1, 2)))
                if ((best == null || pos.distSqr(center) < best.distSqr(center)) && safeStand(pos)) best = pos.immutable();
        }
        return best;
    }
    /** The nearest open ground around that is clearly warmer land than this, one or two marches away. */
    private BlockPos warmerLand(BlockPos center) {
        double here = openAir(center);
        for (int distance : new int[] {24, 48}) {
            BlockPos best = null;
            double warmest = here + .3;
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
                var column = center.offset(x * distance, 0, z * distance);
                if (x == 0 && z == 0 || !level().hasChunkAt(column)) continue;
                var pos = new BlockPos(column.getX(),
                        level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ()), column.getZ());
                double there = openAir(pos);
                if (there >= warmest && safeStand(pos)) { best = pos; warmest = there; }
            }
            if (best != null) return best;
        }
        return null;
    }
    /** The weather's temperature over open ground there, before wetness, roofs and heat sources. */
    private double openAir(BlockPos pos) {
        return SeasonClimate.ambient(level().getBiome(pos).value().getBaseTemperature(), SeasonClimate.offset(level(), pos),
                level().dimensionType().hasSkyLight(), level().isNight(), false, level().isRaining());
    }
    /** 0 (bold) to 1 (cautious): how early this temper answers the cold. */
    public double caution() { return (coldMargin() - 160) / 240; }
    /** A freezing body that has lain long enough where there is neither heat nor insulation gives the cover up: lying there only stiffens it. */
    public boolean coverFails() {
        return freezing(current.felt()) && !current.insulated() && current.warmth() <= 0 && exposureShare() >= .5 - .25 * caution();
    }
    /** Character-shifted margin (ticks) before stiffening: cautious/timid turn sooner, bold cut closer. */
    public double coldMargin() {
        var p = entity.life().personality();
        return ThermalComfort.characterMargin(p.boldness(), p.selfControl());
    }
    /** Remaining ticks to stiffen for the weakest of this body and any perceived following dependent young. */
    public double weakestColdTicksLeft(double feltOnWay) {
        double stiffens = YukkuriConfig.COLD_EXPOSURE_TICKS.get();
        double limit = coldLimit();
        double min = ThermalComfort.timeToStiffen(current.felt(), feltOnWay, limit, coldExposure, stiffens, ageRate());
        if (!entity.family().adult()) return min;
        for (var child : level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(12, 4, 12),
                c -> c != entity && c.isAlive() && entity.family().caresFor(c)
                        && c.childhood().shouldStayWithParents() && !c.coldStiff() && !c.life().isSleeping()
                        && (c.isPassenger() && c.getVehicle() == entity || Senses.sees(entity, c)))) {
            var ct = child.life().temperature();
            double childTicks = ThermalComfort.timeToStiffen(ct.current.felt(), feltOnWay, limit,
                    ct.coldExposure, stiffens, ct.ageRate());
            if (childTicks < min) min = childTicks;
        }
        return min;
    }
    /** Distance from {@code from} back to the known warm shelter bed, else the distance from {@code from} back to here. */
    public double distBackToWarmth(BlockPos from) {
        var bed = homeShelterBed();
        if (bed != null) return Math.sqrt(from.distSqr(bed));
        return from.equals(entity.blockPosition()) ? 6.0 : Math.sqrt(from.distSqr(entity.blockPosition()));
    }
    /** True when an urgent warmth trip is under way and exposure has not yet dropped below recovery (25%). */
    public boolean recoveringWarmth() {
        return active() && seekingWarmth && urgentWarmth && exposureShare() >= 0.25;
    }
    /** True when remaining time to stiffen only just covers returning to known warmth plus character margin (before starvation). */
    public boolean shouldHeadHomeForWarmth() {
        if (!cold()) return false;
        double ticksLeft = weakestColdTicksLeft(current.felt());
        return ThermalComfort.mustBreakOffForWarmth(ticksLeft, distBackToWarmth(entity.blockPosition()),
                coldMargin(), entity.life().starveTicksLeft());
    }
    private BlockPos homeShelterBed() {
        var list = homeRefugeCandidates();
        return list.isEmpty() ? null : list.getFirst();
    }
    /** True when an active food-gathering trip or visible target should finish unless cold breaks it off. */
    boolean activeFoodTrip() {
        return entity.forage().perceivedFood() || entity.life().mouthHasFood() || entity.forageTrip().outing();
    }
    /** True when remaining cold margin forces breaking off to seek warmth (or holding warmth until recovery completes). */
    public boolean urgentWarmthTier() {
        if (recoveringWarmth()) return true;
        if (!cold() || noRefugeBlocked() || marchGoesOn()) return false;
        double ticksLeft = weakestColdTicksLeft(current.felt());
        double distBack = distBackToWarmth(entity.blockPosition());
        double starve = entity.life().starveTicksLeft();
        if (!ThermalComfort.mustBreakOffForWarmth(ticksLeft, distBack, coldMargin(), starve)) return false;
        // Food within two steps finishes first when reaching it, eating, and returning still fits physically before stiffening.
        double foodDist = entity.forage().targetDistance();
        if (foodDist <= 2.5 && ThermalComfort.tripFits(ticksLeft, foodDist, entity.forage().targetDistBack(),
                ThermalComfort.EAT_TICKS, 0.0, starve)) return false;
        return true;
    }
    /** True when a failed refuge search stands unchanged: same spot, no new heat source or welcoming companion, and not chilled deeper. */
    private boolean noRefugeBlocked() {
        if (noRefugeAt == null) return false;
        if (entity.blockPosition().distSqr(noRefugeAt) >= 9
                || chillQuarter() > noRefugeChill
                || heatSourceCount() != noRefugeHeat
                || welcomingCompanionCount(freezing()) > noRefugeHuddle) {
            noRefugeAt = null;
            return false;
        }
        return true;
    }
    /** True when continuing the migration march is a faster way out of the cold than turning back to a refuge. */
    private boolean marchGoesOn() {
        if (!tooCold(current.felt()) || !entity.settlement().underway()) return false;
        BlockPos goal = entity.settlement().migrationForageTarget();
        if (goal == null || !level().hasChunkAt(goal)) return false;
        double distToGoal = Math.sqrt(entity.blockPosition().distSqr(goal));
        double ticksLeft = weakestColdTicksLeft(current.felt());
        var bed = homeShelterBed();
        boolean hasBed = bed != null && !walk.failedNear(entity, Vec3.atBottomCenterOf(bed), 4.0);
        double distToRefuge = hasBed ? Math.sqrt(entity.blockPosition().distSqr(bed)) : Double.POSITIVE_INFINITY;
        double hereAmb = SeasonClimate.ambient(level().getBiome(entity.blockPosition()).value().getBaseTemperature(),
                SeasonClimate.offset(level(), entity.blockPosition()), level().dimensionType().hasSkyLight(), false, false, false);
        double goalAmb = SeasonClimate.ambient(level().getBiome(goal).value().getBaseTemperature(),
                SeasonClimate.offset(level(), goal), level().dimensionType().hasSkyLight(), false, false, false);
        return ThermalComfort.marchBeatsRefuge(ticksLeft, distToGoal, distToRefuge, hereAmb, goalAmb, hasBed, coldMargin());
    }
    private int welcomingCompanionCount(boolean freezingNow) {
        int count = 0;
        for (var o : level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(8, 2, 8),
                other -> other != entity && other.isAlive() && other.onGround() && !other.isInWaterOrBubble()
                        && !other.isPanicking() && !other.isPassenger() && Senses.sees(entity, other))) {
            if (WeatherReaction.welcomesColdHuddle(entity, o, true, freezingNow)
                    && (o.coldStiff() || WeatherReaction.welcomesColdHuddle(o, entity, true, freezingNow))) count++;
        }
        return count;
    }
    /** Pure read-only lookup for a warm stand within {@code reach} of a stiffened baby (own insulated bed first, then heat/shelter). */
    public BlockPos warmRescueStand(BlockPos childPos, int reach) {
        if (childPos == null || !level().hasChunkAt(childPos)) return null;
        double childFelt = sample(childPos).felt();
        var homeBed = homeShelterBed();
        if (homeBed != null && homeBed.distSqr(childPos) <= reach * reach && safeStand(homeBed)) {
            var home = entity.habitat().shelter();
            if (home != null && home.insulated() && ThermalComfort.warmerRefuge(childFelt, sample(homeBed).felt(), hotLimit()))
                return homeBed.immutable();
        }
        var sources = heatSources(childPos, reach, 2);
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (var pos : BlockPos.betweenClosed(childPos.offset(-reach, -2, -reach), childPos.offset(reach, 2, reach))) {
            if (pos.distSqr(childPos) > reach * reach || !safeStand(pos)) continue;
            var at = sample(pos, sources, false);
            if (!at.insulated() && at.warmth() <= 0) continue;
            if (tooCold(at.felt()) && !ThermalComfort.warmerRefuge(childFelt, at.felt(), hotLimit())) continue;
            double score = ThermalComfort.refugeScore(Math.sqrt(pos.distSqr(childPos)), childFelt, at.felt(),
                    coldLimit(), freezeLimit(), at.insulated(), at.warmth() > 0, false);
            if (score < bestScore) { bestScore = score; best = pos.immutable(); }
        }
        return best;
    }
    private double ageRate() { return entity.family().stage() == FamilyLife.Stage.BABY ? 2 : entity.family().adult() ? 1 : 1.5; }
    private double exposureRate(double felt) { return ThermalComfort.exposureRate(felt, coldLimit(), ageRate()); }
    /** Frozen stiff by the cold; the body is inert and cannot be fed, tended or moved by its own will until it thaws or the window is spent. */
    public boolean stiff() { return stiff; }
    /** Seconds the window has left, for the observation card. */
    public int stiffSeconds() { return (int) Math.ceil(stiffLeft / 20); }
    /** Crack level 0-3 on the shell, for the observation card and the scenes. */
    public int crack() { return ColdStiffness.crackLevel(chisel); }
    /** A stiff body is rewarming when it stands in a place that is no longer cold. */
    public boolean rewarming() { return stiff && !tooCold(current.felt()); }
    /** Game tick when the current stiffening began (0 after reload so the shell is already full height). */
    public long stiffStartTick() { return stiffStartTick; }
    /** Packed client display bits: bit 0 stiff, bits 1-2 crack level 0..3, bit 3 rewarming. */
    public int packedStiffDisplay() { return stiff ? (1 | ((crack() & 3) << 1) | (rewarming() ? 8 : 0)) : 0; }
    /** Pre-stiffening curl stage (design section 1, f >= 0.75 while freezing) for presentation only. */
    public boolean curlingCold() { return !stiff && freezing(current.felt()) && coldExposure >= .75 * YukkuriConfig.COLD_EXPOSURE_TICKS.get(); }
    /**
     * Chilled through: still freezing or too cold, past {@link #SHIVER_FROM} of the exposure that stiffens it. The face shivers from
     * here (the cold face), the body curls from .75 ({@link #curlingCold}) and freezes at the end, so the stages show in order.
     */
    public boolean shivering() { return !stiff && tooCold(current.felt()) && coldExposure >= SHIVER_FROM * YukkuriConfig.COLD_EXPOSURE_TICKS.get(); }
    /** Half the exposure that stiffens: the second half shivers, the last quarter of it also curls (curlingCold). */
    static final double SHIVER_FROM = .5;
    /** Playing the post-thaw recovery clip while stationary after the ice shell lets go. */
    public boolean thawingPose() { return !stiff && thawTicks > 0; }
    public boolean cold() { return tooCold(current.felt()); }
    public double coldDeficit() { return Math.max(0, coldLimit() - current.felt()); }
    public boolean needsKinWarmth() {
        return targetFire != null || (initialSample ? tooCold(sample(entity.blockPosition()).felt()) : cold());
    }
    public boolean hot() { return current.felt() >= hotLimit(); }
    public boolean unsafeSleep() { return cold() || hot(); }
    /** True when the body is cold and either shivering or at/below the freezing line (real risk of stiffening). */
    public boolean urgentColdNow() {
        return cold() && ThermalComfort.urgentCold(current.felt(), freezeLimit(), coldExposure, YukkuriConfig.COLD_EXPOSURE_TICKS.get(), SHIVER_FROM);
    }
    /** True only while planning or walking to an urgent-cold refuge, so unrelated baby errands keep their home tether. */
    public boolean seekingUrgentWarmth() { return planningUrgentWarmth || active() && urgentWarmth; }
    /** The felt temperature in 2-degree bands: the fact a refused refuge search waits on. */
    public int feltBand() { return (int) Math.floor(current.felt() / 2); }
    /** Heat sources a refuge search would count: a refused search reopens when one appears or goes. */
    public int heatSourceCount() {
        int reach = TravelRange.warmthSearch(entity, 6, urgentColdNow());
        return ThermalSourceCache.sources(level(), entity.blockPosition(), reach + ThermalComfort.HEAT_RADIUS,
                2 + ThermalComfort.HEAT_HEIGHT).size();
    }
    /** The body is out of its comfort here and could look for a refuge now (the search itself is {@link #plan()}). Reads only. */
    public boolean wantsRefuge() {
        return cooldown <= 0 && !active() && available() && !comfortable(current.felt())
                && !noRefugeBlocked() && !(tooCold(current.felt()) && marchGoesOn());
    }
    public boolean comfortableAt(BlockPos pos) { return pos != null && level().hasChunkAt(pos) && comfortable(sample(pos).felt()); }
    public boolean active() { return target != null; }
    public String activity() {
        if (restTicks == 0) return seekingWarmth ? Behaviors.SEEK_WARMTH : Behaviors.SEEK_SHADE;
        if (!seekingWarmth) return Behaviors.SHADE_REST;
        if (basking) return Behaviors.SUNBATHE;
        return cold() ? (curlingCold() ? Behaviors.COLD_CURL : Behaviors.COLD_SHIVER) : Behaviors.WARM_UP;
    }

    /** The one layer that runs in a stiff body: {@code inert()} also holds a stiff body, so it is asked of the scene hold and NoAI alone. */
    public void tick() {
        if (entity.level().isClientSide || !entity.isAlive() || SceneHold.inert(entity)) return;
        if (stiff) { tickStiff(); return; }
        if (thawTicks > 0) {
            if (entity.isPanicking() || entity.isOnFire() || entity.isInWaterOrBubble() || entity.body().dying()) thawTicks = 0;
            else if (--thawTicks == 0 && !tooCold(current.felt())) {
                // The thaw clip ends on the cold face; a body that is warm again settles into a quiet content look instead of snapping
                // to its plain face (T5: cold -> warm, then whatever its spent body does next).
                boolean shown = Performances.play(entity, "joy.thaw_warm", Facts.of(""));
                GameplayLog.event(entity, "temperature", "thaw settled face={} shown={} felt={} energy={}",
                        Performances.face("joy.thaw_warm", Facts.of("")), shown, current.felt(), entity.life().energy());
            }
        }
        if (cooldown > 0) cooldown--;
        if (baskCooldown > 0) baskCooldown--;
        if (initialSample) {
            // A loaded entity has a useful current reading at once, without advancing exposure.
            sampleHere();
            lastHeatSources = tooCold(current.felt()) ? heatSourceCount() : -1;
            initialSample = false;
            temperatureSampleTicks = Math.floorMod(entity.getUUID().hashCode(), 20);
        } else if (++temperatureSampleTicks >= 20) {
            temperatureSampleTicks = 0;
            sampleHere();
            boolean urgentNow = urgentColdNow();
            if (urgentNow && !wasUrgentCold) cooldown = 0;
            wasUrgentCold = urgentNow;
            if (tooCold(current.felt())) {
                int seenHeat = heatSourceCount();
                if (lastHeatSources >= 0 && seenHeat > lastHeatSources) cooldown = 0;
                lastHeatSources = seenHeat;
            } else {
                lastHeatSources = -1;
            }
        }
        if (++sampleTicks < 20) return;
        sampleTicks = 0;
        kotatsuRemark();
        if (entity.life().usingPaperCoverAt(entity.blockPosition()) && !tooCold(current.uncoveredFelt()))
            entity.life().releasePaperCover("warmed");
        double rate = exposureRate(current.felt());
        if (rate > 0 && entity.kotatsu().broken()) rate *= KotatsuRules.BROKEN_EXPOSURE;
        coldExposure = Math.clamp(coldExposure + 20 * rate, 0, 1_728_000);
        int stiffens = YukkuriConfig.COLD_EXPOSURE_TICKS.get();
        if (freezing(current.felt()) && coldExposure >= stiffens) {
            double share = windowShare();
            if (canStiffen()) { beginStiff(share); return; }
            // A body that cannot stiffen yet (swimming, riding, in labour) keeps chilling: past the window it freezes outright.
            if (coldExposure >= ColdStiffness.deathExposure(stiffens, share)) { freezeToDeath("unable_to_stiffen"); return; }
        }
        if (cold()) {
            coldTicks += 20;
            if (coldTicks >= 100) {
                coldTicks = 0;
                entity.life().applyEnvironment(0, 0, entity.family().adult() ? 1 : 2);
            }
        } else coldTicks = 0;
        double coldSneeze = SneezeRules.coldIntensity(cold(), coldDeficit(), current.felt(), coldLimit(), entity.life().wetness());
        if (coldSneeze > 0) Sneeze.consider(entity, SneezeRules.Trigger.COLD, coldSneeze);
        if (hot()) {
            hotTicks += 20;
            if (hotTicks >= YukkuriConfig.HEAT_DRYNESS_INTERVAL.get()) {
                hotTicks = 0;
                entity.life().addDryness(1);
            }
        } else hotTicks = 0;
    }

    /** A kotatsu Marisa remarks on what she feels: snug when the kotatsu is what keeps her warm, too hot when she is. Once per change of feeling. */
    private void kotatsuRemark() {
        // A felt temperature hovering at a boundary does not flip the feeling back and forth: the feeling held leaves at a margin past it.
        double felt = current.felt(), held = KOTATSU_MARGIN;
        int feeling = !RareForms.kotatsu(entity) || !entity.kotatsu().fuelled() || entity.life().isSleeping() || entity.isPanicking() ? 0
                : felt >= hotLimit() - (kotatsuFeeling == 2 ? held : 0) ? 2
                : felt <= RareForms.KOTATSU_MILD + (kotatsuFeeling == 1 ? held : 0)
                        && felt < coldLimit() + RareForms.KOTATSU_WARMTH + (kotatsuFeeling == 1 ? held : 0) ? 1 : 0;
        if (feeling == kotatsuFeeling) return;
        kotatsuFeeling = feeling;
        if (feeling == 2) Performances.play(entity, "body.kotatsu_hot", Facts.of("kotatsu_hot"));
        else if (feeling == 1) Performances.play(entity, "joy.kotatsu_warm", Facts.of("kotatsu_warm"));
    }

    private double windowShare() {
        return ColdStiffness.windowShare(YukkuriConfig.STIFF_WINDOW_FACTOR.get(), entity.life().nutrition(),
                entity.growthScale() * entity.getScale(), entity.body().healthRatio());
    }

    /**
     * A body stiffens only where it can stand still for good: on the ground, dry, not in a performance, an operation, the water, on a
     * ride, a hat, or in the last stretch of a birth. Otherwise the exposure keeps rising ({@link ColdStiffness#deathExposure}).
     */
    private boolean canStiffen() {
        var brood = entity.family().brood();
        return Attach.of(entity) instanceof AttachState.Free free && !free.inWater() && entity.onGround()
                && !entity.isInWaterOrBubble() && !entity.isOnFire() && !entity.isPassenger() && !entity.isPanicking()
                && !entity.isCommandPlaying() && !entity.operations().active() && !entity.pet().busy()
                && !entity.family().awaitingLanding() && !entity.family().flying() && !entity.predatorFlying() && !entity.family().birthDuty()
                && (brood == null || brood.cancelled || brood.complete() || brood.progress() < .9f)
                && !entity.body().dying() && entity.life().mealTicks() == 0;
    }

    /**
     * The body takes in all the cold it can and freezes where it stands. The interrupt ends everything it held or was doing (mouth, young
     * on the head or in the arms, errands, tables, the warmth walk); from here the body is inert and only {@link #tickStiff} runs.
     */
    private void beginStiff(double share) {
        double deficit = coldLimit() - current.felt();
        stiffMax = stiffLeft = ColdStiffness.windowTicks(YukkuriConfig.COLD_EXPOSURE_TICKS.get(), share, ageRate(), deficit);
        entity.interrupt(Interrupt.COMMAND);
        // The frozen body cannot finish a reaction or carry its expression into the rigid pose.
        entity.cancelReaction();
        // A young the interrupt could not set down (no support under it) must not stay aboard a body that can never set it down.
        for (var child : entity.family().carry().riders()) {
            ParentCarry.released(entity, child, "stiff");
            Motor.dismount(child, child.position(), Vec3.ZERO, "stiff");
            CompanionMemory.changedCompany(child, false, entity);
        }
        stop();
        stiff = true;
        stiffStartTick = level().getGameTime();
        thawTicks = 0;
        entity.clearSpeechMatter("cold");
        entity.getNavigation().stop();
        // It freezes where it stands: the walk's last step is not left for the body to glide on after it can no longer correct it.
        Motor.velocity(entity, Vec3.ZERO, "stiff");
        var at = entity.position().add(0, entity.getBbHeight() / 2, 0);
        level().sendParticles(ParticleTypes.SNOWFLAKE, at.x, at.y, at.z, 10, entity.getBbWidth() / 2, entity.getBbHeight() / 2, entity.getBbWidth() / 2, .02);
        level().playSound(null, entity.blockPosition(), SoundType.GLASS.getPlaceSound(), SoundSource.NEUTRAL, .65f, 1.25f);
        GameplayLog.event(entity, "temperature", "stiff begin felt={} deficit={} exposure={} window={} share={} ageRate={} nutrition={} health={}",
                current.felt(), deficit, coldExposure(), stiffLeft, share, ageRate(), entity.life().nutrition(), entity.getHealth());
        entity.beat("stiff_enter", "");
        entity.settlement().noteFrostbite();
    }

    /** The window drains in the cold, refills in the warm; fire thaws at once. Nothing else of the body advances. */
    private void tickStiff() {
        if (entity.isOnFire()) { thaw("fire"); return; }
        if (chisel > 0 && level().getGameTime() - chiselAt >= ColdStiffness.CHISEL_IDLE) {
            double was = chisel;
            chisel = ColdStiffness.mended(chisel);
            chiselAt = level().getGameTime();
            GameplayLog.event(entity, "temperature", "chisel mended progress={} -> {} crack={}", was, chisel, crack());
        }
        if (initialSample) { current = sample(entity.blockPosition()); initialSample = false; }
        if (++sampleTicks < ColdStiffness.SAMPLE) return;
        sampleTicks = 0;
        current = sample(entity.blockPosition());
        double before = stiffLeft;
        stiffLeft = ColdStiffness.advance(stiffLeft, stiffMax, ColdStiffness.change(current.felt(), coldLimit(), freezeLimit(), YukkuriConfig.THAW_RATE.get()));
        if (rewarming()) {
            var at = entity.position().add(0, entity.getBbHeight() * .65, 0);
            level().sendParticles(ParticleTypes.FALLING_WATER, at.x, at.y, at.z, 3, entity.getBbWidth() * .4, entity.getBbHeight() * .25, entity.getBbWidth() * .4, 0);
        }
        GameplayLog.limited(entity, "temperature", "stiff.sample", 200, "stiff window felt={} left={} -> {} of {} rewarming={}",
                current.felt(), before, stiffLeft, stiffMax, rewarming());
        if (ColdStiffness.spent(stiffLeft)) freezeToDeath("window_spent");
        else if (ColdStiffness.thawed(stiffLeft, stiffMax, !tooCold(current.felt()))) thaw("warmed");
    }

    /** The shell lets go: the exposure starts again from just under the stiffening line and the body is spent (project design). */
    private void thaw(String reason) {
        stiff = false;
        double window = stiffLeft;
        stiffLeft = stiffMax = chisel = 0;
        stiffStartTick = 0;
        thawTicks = "fire".equals(reason) ? 0 : YukkuriAction.COLD_THAW.durationTicks();
        coldExposure = ColdStiffness.THAWED_EXPOSURE * YukkuriConfig.COLD_EXPOSURE_TICKS.get();
        cooldown = 0;
        noRefugeAt = null;
        entity.clearSpeechMatter("cold");
        var at = entity.position().add(0, entity.getBbHeight() / 2, 0);
        float w = entity.getBbWidth() / 2, h = entity.getBbHeight() / 2;
        level().sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.ICE.defaultBlockState()), at.x, at.y, at.z, 16, w, h, w, .06);
        level().sendParticles(ParticleTypes.SPLASH, at.x, at.y, at.z, 10, w, h, w, .04);
        level().playSound(null, entity.blockPosition(), SoundType.GLASS.getBreakSound(), SoundSource.NEUTRAL, .6f, 1.35f);
        var life = entity.life();
        life.spendNutrition(Math.min(ColdStiffness.THAW_NUTRITION, life.nutrition()));
        life.applyEnvironment(0, 0, Math.round(ColdStiffness.THAW_ENERGY));
        GameplayLog.event(entity, "temperature", "stiff end reason={} felt={} window={} exposure={} nutrition={} energy={}",
                reason, current.felt(), window, coldExposure(), life.nutrition(), life.energy());
        if (thawTicks > 0) entity.beat("stiff_thaw", "");
        io.github.longshou.mcyukkuri.family.ColdRescueGoal.onChildThawed(level(), entity);
    }

    /** The window ran out (or a body that could not stiffen chilled through): the cold kills it and it leaves frozen remains. */
    private void freezeToDeath(String reason) {
        boolean wasStiff = stiff;
        stiff = false;
        double window = stiffLeft;
        stiffLeft = stiffMax = chisel = 0;
        var freeze = level().damageSources().freeze();
        boolean accepted = entity.hurt(freeze, entity.getMaxHealth() * 2);
        // The cold's kill is unconditional: a hit the damage cooldown refused would leave a live body with no window to re-stiffen on.
        if (entity.isAlive()) { entity.setHealth(0); entity.die(freeze); }
        GameplayLog.event(entity, "temperature", "freeze death reason={} stiff={} felt={} window={} exposure={} accepted={} alive={}",
                reason, wasStiff, current.felt(), window, coldExposure(), accepted, entity.isAlive());
    }

    /**
     * A player's melee on the shell (the one entry: {@code InteractionDispatch#chisel}, after the shop guard): no health damage, only
     * progress by tool speed and how far the attack cooldown has recovered, a creative player in one swing. The kin within earshot are told
     * who it is; at the last step the shell breaks and the body dies without remains, whatever it carried falling as real items.
     */
    public void chiselled(Player player, double toolSpeed, float cooldown) {
        long now = level().getGameTime();
        int before = crack();
        double swing = player.getAbilities().instabuild ? ColdStiffness.CHISEL_FULL : ColdStiffness.chiselHit(toolSpeed, cooldown);
        chisel += swing;
        chiselAt = now;
        entity.status().reactions().threat().chiselled(player);
        GameplayLog.event(entity, "temperature", "chisel hit player={} tool_speed={} cooldown={} swing={} progress={}/{} crack={} window={}",
                player.getUUID(), toolSpeed, cooldown, swing, chisel, ColdStiffness.CHISEL_FULL, crack(), stiffLeft);
        var at = entity.position().add(0, entity.getBbHeight() / 2, 0);
        float width = entity.getBbWidth() / 2, height = entity.getBbHeight() / 2;
        var ice = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.ICE.defaultBlockState());
        if (ColdStiffness.shattered(chisel)) {
            level().sendParticles(ice, at.x, at.y, at.z, 40, width, height, width, .1);
            level().playSound(null, entity.blockPosition(), SoundType.GLASS.getBreakSound(), SoundSource.NEUTRAL, 1, 1);
            entity.beatLast("chisel_shatter", "");
            shatter(player);
            return;
        }
        level().sendParticles(ice, at.x, at.y, at.z, 6 + 6 * crack(), width, height, width, .05);
        level().playSound(null, entity.blockPosition(), SoundType.GLASS.getHitSound(), SoundSource.NEUTRAL, 1, .8f + .1f * crack());
        if (crack() > before) entity.beat("chisel_crack_" + crack(), "");
    }

    /** The shell goes to pieces: no corpse (the carried items fall where it stood), the ordinary death for everything else. */
    private void shatter(Player player) {
        double window = stiffLeft;
        var source = level().damageSources().playerAttack(player);
        // Clear stiff only after dieWithoutRemains so FamilyLife.died still sees the body died silent and frozen.
        try {
            entity.setHealth(0);
            entity.dieWithoutRemains(source);
        } finally {
            stiff = false;
            stiffLeft = stiffMax = chisel = 0;
        }
        GameplayLog.event(entity, "temperature", "chisel shatter player={} window={} alive={}", player.getUUID(), window, entity.isAlive());
    }

    private void sampleHere() {
        current = sample(entity.blockPosition(), baskingNow());
        if (comfortable(current.felt())) warmAt = entity.blockPosition().immutable();
        if (!cold()) {
            noRefugeAt = null;
            if (current.felt() >= coldClearLimit()) entity.clearSpeechMatter("cold");
            return;
        }
        int severity = coldSeverity();
        if (entity.life().isSleeping() || entity.isPanicking() || entity.hasDelayedLine()) return;
        // One complaint per degree of cold: shown once, even while its words still wait their turn or lose it.
        if (entity.speechMatterOpened("cold", severity)) return;
        var parent = entity.family().coldCryParent();
        // Rule 4: the line and its face are one beat (coupled): the complaint row itself speaks the cold line and holds the face for it,
        // cold and shivering; a child addressing a parent keeps the address priority floor (its line waits ahead of ambient chatter).
        // Attach whenSpoken only when a parent may hear the cry, so unaddressed adults still share the group chorus cap.
        // Once it shivers it calls out: that line does not wait behind the chatter of the group.
        var facts = Facts.of("cold").priority(parent == null && severity < 2 ? 0 : 2);
        if (parent != null) facts = facts.whenSpoken(spoken -> { if (spoken) entity.family().coldCry(); });
        boolean shown = Performances.play(entity, "sad.cold_complaint", facts);
        if (!shown) return;
        entity.openSpeechMatter("cold", severity);
        GameplayLog.event(entity, "temperature", "cold complaint felt={} severity={} line={} parent={} shown={}", current.felt(),
                severity, entity.getDialogueKey(), parent == null ? null : parent.getUUID(), shown);
    }

    /** No offline time, pending route or remembered weather is restored. */
    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("Version", 1); tag.putInt("ColdExposure", coldExposure());
        tag.putInt("ColdTicks", coldTicks); tag.putInt("HotTicks", hotTicks);
        if (stiff) { tag.putBoolean("Stiff", true); tag.putDouble("StiffLeft", stiffLeft); tag.putDouble("StiffMax", stiffMax); }
        return tag;
    }
    /** A stiff body keeps its window across a reload; {@code stop()} only ends the warmth walk and leaves the stiffness alone. */
    public void load(CompoundTag tag) {
        coldExposure = Math.clamp(tag.getInt("ColdExposure"), 0, 1_728_000);
        coldTicks = Math.clamp(tag.getInt("ColdTicks"), 0, 99);
        hotTicks = Math.clamp(tag.getInt("HotTicks"), 0, 23_999);
        stiff = tag.getBoolean("Stiff");
        stiffMax = stiff ? Math.clamp(tag.getDouble("StiffMax"), 1, ColdStiffness.MAX_LEFT) : 0;
        stiffLeft = stiff ? Math.clamp(tag.getDouble("StiffLeft"), 1, stiffMax) : 0;
        stiffStartTick = 0; thawTicks = 0;
        initialSample = true; noRefugeAt = null; entity.clearSpeechMatter("cold"); sampleTicks = temperatureSampleTicks = 0; cooldown = 0; stop();
    }

    /** Block heat, and the internal heat of the kotatsu Marisas nearby. */
    private record HeatBody(UUID id, ThermalSourceCache.Source source, int stillTicks) {}
    private record HeatSources(List<ThermalSourceCache.Source> blocks, List<HeatBody> bodies) {}
    /** Public for observation and remote world fixtures; it never generates or loads a chunk. */
    public Conditions sample(BlockPos pos) { return sample(pos, false); }
    /** {@code basking}: as for a body holding still and flat there, which the winter sun warms. */
    private Conditions sample(BlockPos pos, boolean basking) { return sample(pos, heatSources(pos, 0, 0), basking); }
    private Conditions sample(BlockPos pos, HeatSources sources, boolean basking) {
        if (!level().hasChunkAt(pos)) return new Conditions(.8, false, false, 0, false, .8, null);
        boolean shade = shaded(pos), nestInsulated = nestInsulated(pos, shade);
        boolean dryPaper = shade && !Sky.rainOnStand(entity, pos) && entity.life().wetness() < 50;
        double bedding = !nestInsulated && dryPaper && entity.life().usingPaperBedding(pos)
                ? YukkuriConfig.PAPER_BEDDING_INSULATION.get() : 0;
        double cover = !nestInsulated && dryPaper && entity.life().usingPaperCoverAt(pos)
                ? YukkuriConfig.PAPER_COVER_INSULATION.get() : 0;
        boolean insulated = nestInsulated || bedding > 0 || cover > 0;
        double biome = level().getBiome(pos).value().getBaseTemperature();
        double felt = SeasonClimate.ambient(biome, SeasonClimate.offset(level(), pos), level().dimensionType().hasSkyLight(),
                level().isNight(), shade, level().isRaining());
        felt -= entity.life().wetness() / 100.0 * .35;
        // A broken table leaves her colder than others, for as long as nothing else warms her.
        double bare = felt < RareForms.KOTATSU_MILD && entity.kotatsu().broken() ? KotatsuRules.BROKEN_CHILL : 0;
        double bonus = tooCold(felt - bare) ? (nestInsulated ? YukkuriConfig.NEST_INSULATION.get() : bedding) : 0;
        // The swaddle adds a little warmth on top of a nest, up to a combined bonus of 1.5 (docs/FEATURES.md).
        if (entity.pet().care().swaddled() && tooCold(felt - bare + bonus)) bonus = Math.max(bonus, Math.min(bonus + SWADDLE_WARMTH, SWADDLE_CAP));
        felt += bonus;
        var source = heatSourceAt(pos, sources.blocks());
        double warmth = source == null ? 0 : heatAt(pos, source);
        BlockPos fire = source != null && source.fire() ? source.pos() : null;
        // A kotatsu Marisa carries an internal heater like a torch carries fire, but only into a body that is cold:
        // beside her a freezing neighbour gets properly warm, and in summer nobody does (wiki L23 内部发热, L22 耐寒怕热).
        // One whose own heater burns needs none of it (two of them would otherwise take turns paying).
        if (!(RareForms.kotatsu(entity) && entity.kotatsu().fuelled()) && tooCold(felt - bare + warmth)) {
            var heater = heatBodyAt(pos, sources.bodies());
            if (heater != null) warmth = Math.max(warmth, heatAt(pos, heater.source()));
        }
        // Pressed bodies and a parent directly behind a baby reduce heat loss while they are actually together (single non-stacking bonus).
        boolean coldBeforeHuddle = tooCold(felt - bare + warmth);
        // Bodies that went to press together warm each other in the open too.
        boolean coldCrowd = coldBeforeHuddle && (shade || targetHuddle) && pos.equals(entity.blockPosition())
                && hasWarmHuddleNeighbor(freezing(felt - bare + warmth));
        double huddle = coldBeforeHuddle && pos.equals(entity.blockPosition())
                && (entity.status().reactions().weather().huddled() || fire != null && shieldingParent(fire) != null || coldCrowd) ? HUDDLE_WARMTH : 0;
        felt += huddle;
        // Where nothing else warms it enough, a chilled body basking flat in the direct sun of a clear day soaks up the sun.
        boolean sun = basking && tooCold(felt - bare + warmth) && !shade && !level().isNight() && !level().isRaining()
                && level().dimensionType().hasSkyLight() && level().canSeeSky(pos);
        if (sun) felt += SUN_BASK;
        felt -= KotatsuRules.chill(bare, bonus + warmth + huddle + (sun ? SUN_BASK : 0));
        // Her own heater makes up only what is still missing after all of that.
        if (pos.equals(entity.blockPosition())) kotatsuDeficit = Math.max(0, RareForms.KOTATSU_MILD - felt - warmth);
        felt += RareForms.kotatsuWarmth(entity, felt + warmth);
        double uncoveredFelt = felt + warmth;
        return new Conditions(uncoveredFelt + (tooCold(uncoveredFelt) ? cover : 0), shade, insulated, warmth, sun, uncoveredFelt, fire);
    }
    /** Holding still and flat in the sun right now: the reached refuge of a warmth walk that the sun warms. */
    private boolean baskingNow() { return active() && basking && restTicks > 0; }
    private boolean shaded(BlockPos pos) {
        if (!level().hasChunkAt(pos)) return false;
        var shelter = entity.habitat().shelter();
        if (shelter != null && shelter.contains(pos) && shelter.sound() && shelter.rainSheltered(pos)) return true;
        // A rider sitting inside a hull cavity sits below the water surface block, which MOTION_BLOCKING counts as cover.
        var top = pos;
        int limit = Math.min(level().getMaxBuildHeight(), top.getY() + 4);
        while (top.getY() < limit && !level().getFluidState(top).isEmpty()
                && level().getBlockState(top).getCollisionShape(level(), top).isEmpty()) top = top.above();
        return level().getHeight(Heightmap.Types.MOTION_BLOCKING, top.getX(), top.getZ()) > top.getY();
    }
    private boolean nestInsulated(BlockPos pos, boolean shade) {
        if (!shade) return false;
        if (entity.life().ownsStreetCover(pos) && entity.life().usingPaperBedding(pos)) return true;
        var shelter = entity.habitat().shelter();
        if (shelter == null) shelter = entity.life().foundShelter();
        if (shelter != null && shelter.owns(entity.getUUID()) && shelter.contains(pos)
                && shelter.usable(entity) && shelter.insulated()) return true;
        var nest = entity.house().nest();
        if (nest != null && nest.built() && nest.dirt() < 6 && nest.usable(entity)
                && (pos.equals(nest.getBlockPos()) || pos.equals(nest.entrance()))) return true;
        var home = entity.life().home();
        // Any of a 2x2 nest's four cells is the nest (only the origin and the cells beside it counted, so a seat in the far
        // corner cell was cold and the cell beside the nest warm); a single-cell nest keeps its cell and the stands touching it.
        return home != null && !entity.life().naturalHome() && home.dimension().equals(level().dimension())
                && level().hasChunkAt(home.pos())
                && level().getBlockEntity(home.pos()) instanceof CareBlockEntity care && care.kind() == CareBlock.Kind.NEST
                && care.owns(entity.getUUID())
                && (care.largeNest() ? care.footprint().contains(Vec3.atCenterOf(pos))
                        : home.pos().distManhattan(pos) <= 1 && entity.life().dryStand(pos));
    }
    private HeatSources heatSources(BlockPos center, int reach, int climb) {
        int radius = reach + ThermalComfort.HEAT_RADIUS;
        int height = climb + ThermalComfort.HEAT_HEIGHT;
        var bodies = new ArrayList<HeatBody>();
        for (var kotatsu : level().getEntitiesOfClass(YukkuriEntity.class, new AABB(center).inflate(radius),
                other -> other != entity && other.kotatsu().glowing()))
            bodies.add(new HeatBody(kotatsu.getUUID(), new ThermalSourceCache.Source(kotatsu.blockPosition(),
                    KotatsuRules.radiated(kotatsu.kotatsu().output()), false, ThermalComfort.HEAT_RADIUS), kotatsu.kotatsu().stillTicks()));
        return new HeatSources(ThermalSourceCache.sources(level(), center, radius, height), bodies);
    }
    /** Warmth reaching this place from one group of heat sources; a wall blocks it like any other heat. */
    private ThermalSourceCache.Source heatSourceAt(BlockPos pos, List<ThermalSourceCache.Source> sources) {
        ThermalSourceCache.Source best = null;
        double warmth = 0;
        for (var source : sources) {
            double heat = heatAt(pos, source);
            if (heat <= warmth || !level().hasChunkAt(source.pos()) || !clearHeat(pos, source.pos())) continue;
            warmth = heat;
            best = source;
        }
        return best;
    }
    private HeatBody heatBodyAt(BlockPos pos, List<HeatBody> bodies) {
        HeatBody best = null;
        double warmth = 0;
        for (var body : bodies) {
            var source = body.source();
            double heat = heatAt(pos, source);
            if (heat <= warmth || !level().hasChunkAt(source.pos()) || !clearHeat(pos, source.pos())) continue;
            warmth = heat;
            best = body;
        }
        return best;
    }
    private HeatBody heaterAt(BlockPos pos, HeatSources sources, Conditions at) {
        if (!seekingWarmth || at.warmth() <= 0 || at.fire() != null) return null;
        if (RareForms.kotatsu(entity) && entity.kotatsu().fuelled()) return null;
        var block = heatSourceAt(pos, sources.blocks());
        double blockHeat = block == null ? 0 : heatAt(pos, block);
        var heater = heatBodyAt(pos, sources.bodies());
        return heater != null && heatAt(pos, heater.source()) > blockHeat ? heater : null;
    }

    private static double heatAt(BlockPos pos, ThermalSourceCache.Source source) {
        return ThermalComfort.radiantWarmth(source.strength(), source.pos().distSqr(pos),
                source.pos().getY() - pos.getY(), source.verticalReach());
    }
    private boolean clearHeat(BlockPos from, BlockPos source) {
        // A ray may cross a third chunk even when both endpoints are already loaded.
        for (var pos : BlockPos.betweenClosed(from, source)) if (!level().hasChunkAt(pos)) return false;
        Vec3 start = Vec3.atBottomCenterOf(from).add(0, Math.min(.8, entity.getBbHeight() * .5), 0);
        var hit = level().clip(new ClipContext(start, Vec3.atCenterOf(source), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(source);
    }

    private boolean hasWarmHuddleNeighbor(boolean freezingNow) {
        if (!entity.onGround() || entity.isInWaterOrBubble() || entity.isPanicking() || entity.isPassenger()) return false;
        boolean desperate = freezingNow && (active() && seekingWarmth || exposureShare() >= 0.50);
        for (var other : level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(1.8, 1.0, 1.8),
                o -> o != entity && o.isAlive() && o.onGround() && !o.isInWaterOrBubble() && !o.isPanicking() && !o.isPassenger())) {
            if (entity.distanceToSqr(other) > 1.8 * 1.8) continue;
            if (!desperate && !Sky.bodyCovered(other)) continue;
            if (WeatherReaction.welcomesColdHuddle(entity, other, true, freezingNow)
                    && (other.coldStiff() || WeatherReaction.welcomesColdHuddle(other, entity, true, freezingNow))) return true;
        }
        return false;
    }

    private boolean available() {
        var life = entity.life();
        var brood = entity.family().brood();
        // Once an urgently chilled body steps into a warm doorway, keep warming until chill drops below 25%
        // instead of dropping out with exposure still near freezing and stepping back outside.
        boolean urgentAvail = recoveringWarmth() || urgentWarmthTier();
        return entity.isAlive() && !entity.inert() && !entity.isPanicking() && !entity.isCommandPlaying()
                && !entity.operations().active() && !entity.isInWaterOrBubble() && !entity.isOnFire()
                && !entity.isPassenger()
                && !entity.family().active() && !entity.family().awaitingLanding()
                && (brood == null || brood.cancelled || brood.complete() || brood.progress() < .9f)
                && life.mealTicks() == 0 && life.drugSleep() == 0 && life.sprayDelay() == 0
                && ThermalComfort.warmthAvailable(life.nutrition(), urgentAvail,
                        life.mouthHasFood() || entity.forage().perceivedFood())
                && life.toiletPressure() < (urgentAvail ? 95 : 70);
    }
    public boolean plan() { return plan(false); }
    /** Preempts an active wind-gap shelter only for a real heat source, insulated nest, or winter sun — never bare biome-edge ground. */
    public boolean planRealWarmth() { return plan(true); }
    private boolean plan(boolean requireHeatOrNest) {
        if (active()) return canContinue();
        if (cooldown > 0 || !available()) return false;
        if (!retryingRefuge) refugeRetries = 0;
        cooldown = 100;
        var here = sample(entity.blockPosition());
        if (comfortable(here.felt())) return false;
        seekingWarmth = tooCold(here.felt());
        boolean urgent = seekingWarmth && (ThermalComfort.urgentCold(here.felt(), freezeLimit(), coldExposure,
                YukkuriConfig.COLD_EXPOSURE_TICKS.get(), SHIVER_FROM) || shouldHeadHomeForWarmth());
        departureFelt = here.felt();
        // A chilled body counts the sun it could bask in, its own sunny spot included (it then just settles where it is).
        var center = entity.blockPosition();
        int reach = TravelRange.warmthSearch(entity, 6, urgent);
        var sources = heatSources(center, reach, 2);
        var candidates = new ArrayList<Refuge>();
        var baby = seekingWarmth ? entity.family().coldChildNearby() : null;
        var babyFire = baby == null ? null : baby.life().temperature().targetFire;
        var parent = seekingWarmth ? entity.family().coldCryParent() : null;
        for (var pos : BlockPos.betweenClosed(center.offset(-reach, -2, -reach), center.offset(reach, 2, reach))) {
            if (!safeStand(pos)) continue;
            if (!mayUse(pos, urgent)) continue;
            var at = sample(pos, sources, seekingWarmth && baskCooldown == 0);
            boolean shieldBaby = seekingWarmth && babyFire != null && babyFire.equals(at.fire())
                    && !center.equals(pos) && ThermalComfort.warmerRefuge(here.uncoveredFelt(), at.felt(), hotLimit());
            if (!refuge(at) && !shieldBaby) continue;
            if (!ThermalComfort.refugeAllowed(requireHeatOrNest, seekingWarmth, at.warmth(), at.insulated(), at.sun())) continue;
            if (seekingWarmth && !shieldBaby && at.sun() && !at.insulated() && at.warmth() <= 0
                    && !ThermalComfort.sunBaskAllowed(urgent, at.felt(), freezeLimit())) continue;
            var heater = heaterAt(pos, sources, at);
            double distance = pos.distSqr(center);
            double score = seekingWarmth
                    ? ThermalComfort.refugeScore(Math.sqrt(distance), departureFelt, at.felt(), coldLimit(), freezeLimit(),
                            at.insulated(), at.warmth() > 0, at.sun(),
                            heater == null ? 0.0 : ThermalComfort.movingHeaterPenalty(heater.stillTicks()))
                    : distance;
            // A warm place a sleeper already lies on is taken (a nest with room for more is not): walking at it only ends on top of him.
            if (seekingWarmth && at.warmth() > 0 && FamilyNest.bedOccupancy(entity, pos) == null
                    && !warmStandFree(bodyAt(Vec3.atBottomCenterOf(pos)))) continue;
            if (seekingWarmth && at.fire() != null) score += fireRingScore(pos, at.fire(), baby, parent);
            candidates.add(new Refuge(pos.immutable(), score, at, shieldBaby, false,
                    heater == null ? null : heater.id(), heater == null ? null : heater.source().pos().immutable()));
        }
        var homePositions = new ArrayList<BlockPos>();
        if (seekingWarmth) homePositions.addAll(homeRefugeCandidates());
        if (seekingWarmth && urgent) for (var pos : knownWarmPlaces(center)) if (!homePositions.contains(pos)) homePositions.add(pos);
        for (var homePos : homePositions) {
            if (homePos.distSqr(center) <= reach * reach) continue;
            if (!safeStand(homePos) || !mayUse(homePos, urgent)) {
                if (urgent) GameplayLog.limited(entity, "temperature", "refuge.home_skip", 600,
                        "home refuge skipped pos={} safe={} mayUse={}", homePos.toShortString(), safeStand(homePos), mayUse(homePos, urgent));
                continue;
            }
            var homeSources = heatSources(homePos, 0, 0);
            var at = sample(homePos, homeSources, false);
            if (refuge(at) && ThermalComfort.refugeAllowed(requireHeatOrNest, true, at.warmth(), at.insulated(), false)) {
                var heater = heaterAt(homePos, homeSources, at);
                double score = ThermalComfort.refugeScore(Math.sqrt(homePos.distSqr(center)), departureFelt, at.felt(),
                        coldLimit(), freezeLimit(), at.insulated(), at.warmth() > 0, false,
                        heater == null ? 0.0 : ThermalComfort.movingHeaterPenalty(heater.stillTicks()));
                candidates.add(new Refuge(homePos, score, at, false, false,
                        heater == null ? null : heater.id(), heater == null ? null : heater.source().pos().immutable()));
            }
        }
        // Where no place found ends the cold, lying against a welcoming body (a stiff one too) is weighed with the weak cover:
        // a sleeper on the only warm stand is still warmth to lie beside.
        var beside = seekingWarmth && urgent && !requireHeatOrNest && candidates.stream().allMatch(c -> tooCold(c.at().felt()))
                ? nearestCompanionHuddle(center, freezing(here.felt())) : null;
        if (beside != null) {
            var at = sample(beside, sources, false);
            double score = ThermalComfort.refugeScore(Math.sqrt(beside.distSqr(center)), departureFelt, at.felt() + HUDDLE_WARMTH,
                    coldLimit(), freezeLimit(), at.insulated(), at.warmth() > 0, false);
            candidates.add(new Refuge(beside, score, at, false, true, null, null));
        }
        candidates.sort(Comparator.comparingDouble(Refuge::score));
        for (int i = 0; i < candidates.size(); i++) {
            var candidate = candidates.get(i);
            // The sixteen best places are tried; the body beside is still there when none of them can be walked to.
            if (i >= 16 && !candidate.huddle()) continue;
            var standVec = Vec3.atBottomCenterOf(candidate.pos());
            boolean ownHome = !candidate.huddle() && homePositions.contains(candidate.pos());
            if (!candidate.huddle() && (walk.refusedOrFailed(entity, standVec)
                    || !ownHome && candidate.at().fire() == null && walk.failedNear(entity, standVec, 4.0))) continue;
            boolean farHome = ownHome && candidate.pos().distSqr(center) > reach * reach;
            if (farHome) {
                if (!walk.admits(entity, standVec)) continue;
            } else if (!candidate.huddle()) {
                Path path;
                planningUrgentWarmth = urgent;
                try { path = safePath(candidate.pos()); }
                finally { planningUrgentWarmth = false; }
                if (path == null && (!ownHome || !walk.admits(entity, standVec))) continue;
                if (path == null) farHome = true;
            }
            if (candidate.shielding()) departureFelt = Math.min(departureFelt, here.uncoveredFelt());
            target = candidate.pos(); taskTicks = restTicks = 0; basking = candidate.at().sun(); urgentWarmth = urgent;
            targetHuddle = candidate.huddle(); hunkered = false;
            farTarget = ownHome;
            checkedTarget = farHome ? null : target;
            targetRequiresHeatOrNest = requireHeatOrNest;
            targetFire = seekingWarmth && !targetHuddle ? candidate.at().fire() : null;
            targetHeater = seekingWarmth && !targetHuddle ? candidate.heater() : null;
            heaterOrigin = targetHeater == null ? null : candidate.heaterPos();
            heaterFollows = 0;
            noRefugeAt = null;
            if (targetHeater != null && level().getEntity(targetHeater) instanceof YukkuriEntity h && h.distanceToSqr(entity) <= 36) {
                boolean stayed = h.kotatsu().askWarmth(entity);
                GameplayLog.limited(entity, "temperature", "refuge.ask_heater", 200,
                        "asked kotatsu heater={} to wait stayed={} felt={} stillTicks={}",
                        targetHeater, stayed, departureFelt, h.kotatsu().stillTicks());
            }
            if (targetHuddle) GameplayLog.limited(entity, "temperature", "refuge.huddle", 600,
                    "huddling beside companion stand={} felt={} coldExposure={}", target, here.felt(), coldExposure());
            else GameplayLog.limited(entity, "temperature", "refuge.start", 1200,
                    "refuge route selected warming={} target={} felt={} target_felt={} target_heat={} sun={} coldExposure={} fire={}",
                    seekingWarmth, target, departureFelt, candidate.at().felt(), candidate.at().warmth(), basking, coldExposure(), targetFire);
            return true;
        }
        if (seekingWarmth && urgent && !requireHeatOrNest) {
            // Neither a warm place nor a companion: visibly curl/hunker in place when dangerously cold instead of pacing to and fro.
            if (shouldHeadHomeForWarmth() || exposureShare() >= 0.65) {
                target = center.immutable(); taskTicks = restTicks = 0; basking = false; urgentWarmth = true;
                targetHuddle = false; hunkered = true; checkedTarget = target;
                targetRequiresHeatOrNest = false; targetFire = null; targetHeater = null; heaterOrigin = null; heaterFollows = 0;
                farTarget = false;
                recordNoRefuge(center);
                GameplayLog.limited(entity, "temperature", "refuge.hunker", 600,
                        "no warm refuge or companion; curling out of wind at={} felt={} coldExposure={}",
                        target, here.felt(), coldExposure());
                return true;
            }
        }
        // A search for real warmth only (a sheltering body looking for better) says nothing about lesser refuges.
        if (!requireHeatOrNest) recordNoRefuge(center);
        return false;
    }
    private int chillQuarter() { return (int) (exposureShare() * 4); }
    private void recordNoRefuge(BlockPos at) {
        noRefugeAt = at.immutable();
        noRefugeChill = chillQuarter();
        noRefugeHeat = heatSourceCount();
        noRefugeHuddle = welcomingCompanionCount(freezing());
    }
    private BlockPos nearestCompanionHuddle(BlockPos center, boolean freezingNow) {
        YukkuriEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (var o : level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(8, 2, 8),
                other -> other != entity && other.isAlive() && other.onGround() && !other.isInWaterOrBubble()
                        && !other.isPanicking() && !other.isPassenger() && Senses.sees(entity, other))) {
            if (!WeatherReaction.welcomesColdHuddle(entity, o, true, freezingNow)) continue;
            if (!o.coldStiff() && !WeatherReaction.welcomesColdHuddle(o, entity, true, freezingNow)) continue;
            double d = o.blockPosition().distSqr(center);
            if (d < bestDist) { bestDist = d; best = o; }
        }
        if (best == null) return null;
        var spot = best.blockPosition();
        for (var off : new int[][]{{1,0},{-1,0},{0,1},{0,-1},{0,0}}) {
            var p = spot.offset(off[0], 0, off[1]);
            if (safeStand(p) && !walk.failedNear(entity, Vec3.atBottomCenterOf(p), 2.0)
                    && (p.equals(center) || safePath(p) != null)) return p.immutable();
        }
        return null;
    }
    private boolean refuge(Conditions at) {
        // A place where it is not cold at all serves, however small the gain.
        return seekingWarmth ? ThermalComfort.warmerRefuge(departureFelt, at.felt(), hotLimit())
                || tooCold(departureFelt) && comfortable(at.felt())
                : comfortable(at.felt()) && at.shade();
    }

    private double fireRingScore(BlockPos pos, BlockPos fire, YukkuriEntity baby, YukkuriEntity parent) {
        double bold = entity.life().personality().boldness() / 100.0;
        double preferred = ThermalComfort.preferredFireDistance(bold, entity.getBbWidth(), coldLimit() - departureFelt,
                entity.body().remembersBurn(), baby != null, parent != null);
        double offset = Math.sqrt(fire.distSqr(pos)) - preferred;
        double score = 12 * offset * offset - 3;
        var kin = baby != null ? baby : parent;
        if (kin == null) return score;
        var kinTemperature = kin.life().temperature();
        var anchor = fire.equals(kinTemperature.targetFire) ? kinTemperature.target : kin.blockPosition();
        int dx = anchor.getX() - fire.getX(), dz = anchor.getZ() - fire.getZ();
        double length = Math.hypot(dx, dz);
        if (length == 0) return score;
        // The parent comes up directly outward of the child, between it and the cold; a one-block flank rounds to the
        // child's side instead, where a shielding check fails.
        double x = pos.getX() - fire.getX() - preferred * dx / length;
        double z = pos.getZ() - fire.getZ() - preferred * dz / length;
        return score + x * x + z * z;
    }

    private AABB bodyAt(Vec3 feet) {
        return entity.getBoundingBox().move(feet.subtract(entity.position()));
    }
    private static Box volume(AABB box) {
        return new Box(new Vec(box.minX, box.minY, box.minZ), new Vec(box.maxX, box.maxY, box.maxZ));
    }
    private boolean warmStandFree(AABB box) {
        var footprint = volume(box);
        return level().getEntitiesOfClass(YukkuriEntity.class, box,
                other -> other != entity && other.isAlive() && other.isPushable() && !other.isPassenger()
                        && RefugeSpace.blocksStand(footprint, volume(other.getBoundingBox()), other.life().temperature().resting())).isEmpty();
    }
    private boolean resting() {
        return restTicks > 0 || temporarySleepSite != null || entity.life().restingInFoundCover() || entity.life().isSleeping();
    }

    private YukkuriEntity shieldingParent(BlockPos fire) {
        var parent = entity.family().coldCryParent();
        if (parent == null || !parent.onGround() || parent.distanceToSqr(entity) > 1.65 * 1.65 || !entity.hasLineOfSight(parent)) return null;
        var outward = entity.position().subtract(Vec3.atBottomCenterOf(fire));
        var toParent = parent.position().subtract(entity.position());
        return outward.x * toParent.x + outward.z * toParent.z >= .6 * outward.horizontalDistance() * toParent.horizontalDistance()
                && toParent.horizontalDistanceSqr() > .04 ? parent : null;
    }
    private boolean mayUse(BlockPos pos) { return mayUse(pos, (active() || temporarySleepSite != null) && urgentWarmth); }
    private boolean mayUse(BlockPos pos, boolean urgent) {
        if (!urgent && !TravelRange.babyDestination(entity, pos, TravelRange.search(entity, 6)) || !level().hasChunkAt(pos)) return false;
        var state = level().getBlockState(pos);
        if (state.getBlock() instanceof ShelterBlock && !level().hasChunkAt(ShelterBlock.root(pos, state))) return false;
        var owner = ShelterBlock.shelter(level(), pos);
        if (owner != null && !owner.owns(entity.getUUID())) return false;
        for (var near : BlockPos.betweenClosed(pos.offset(-1, 0, -1), pos.offset(1, 0, 1))) {
            if (!level().hasChunkAt(near)) return false;
            var block = level().getBlockEntity(near);
            if (block instanceof CareBlockEntity care && care.kind() == CareBlock.Kind.NEST && care.resident() != null
                    && !care.owns(entity.getUUID()) && near.distManhattan(pos) <= 1) return false;
            if (block instanceof HouseNestBlockEntity nest
                    && (pos.equals(near) || pos.equals(nest.entrance())) && !near.equals(entity.house().nestPosition())) return false;
        }
        return true;
    }
    private boolean safeStand(BlockPos pos) {
        return safeStand(pos, bodyAt(Vec3.atBottomCenterOf(pos)));
    }
    private boolean safeStand(BlockPos pos, AABB body) {
        if (!entity.life().dryStand(pos)) return false;
        for (var near : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 0, 1))) {
            if (unsafeCell(near)) return false;
        }
        var cell = new BlockPos.MutableBlockPos();
        return !RefugeSpace.touchesHazard(volume(body), (x, y, z) -> unsafeCell(cell.set(x, y, z)));
    }
    private boolean unsafeCell(BlockPos pos) {
        if (!level().hasChunkAt(pos)) return true;
        var state = level().getBlockState(pos);
        return ThermalSourceCache.burning(state) || state.getFluidState().is(FluidTags.LAVA)
                || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CACTUS);
    }
    private Path safePath(BlockPos pos) {
        var path = entity.getNavigation().createPath(pos, 0);
        if (path == null || !path.canReach()) return null;
        // A stand without a bed is walked into: a route ending beside it (a body in the way) would park the body at the neighbour.
        if (FamilyNest.bedOccupancy(entity, pos) == null && !pos.equals(path.getNodePos(path.getNodeCount() - 1))) return null;
        // Permit departure from the starting block; no later node may enter a hazard.
        for (int i = 1; i < path.getNodeCount(); i++) {
            var node = path.getNode(i);
            if (!safeStand(new BlockPos(node.x, node.y, node.z))) return null;
        }
        return path;
    }
    public boolean canContinue() { return continueGate() == null; }
    /** Read-only check for the running warmth drive: holds through a lost/occupied target when the next tick can refresh a moving heater or replan. */
    public boolean canHold() {
        String gate = continueGate();
        if (gate == null) return true;
        return ThermalComfort.replansAfterLoss(gate, seekingWarmth, comfortable(current.felt()), urgentWarmth, waterTakesPriority())
                && (heaterAlive() || refugeRetries < MAX_REFUGE_RETRIES);
    }
    private boolean heaterAlive() {
        return targetHeater != null && seekingWarmth && heaterFollows < MAX_HEATER_FOLLOWS
                && level().getEntity(targetHeater) instanceof YukkuriEntity heater
                && heater.isAlive() && heater.kotatsu().glowing() && level().hasChunkAt(heater.blockPosition())
                && (heaterOrigin == null || heater.blockPosition().distSqr(heaterOrigin) <= 9);
    }
    /** Which admission ends the walk; the stop log alone cannot tell a reached refuge from a lost one. */
    private String continueGate() {
        if (!active()) return "inactive";
        if (!available()) return "unavailable";
        boolean huddleOrHunker = targetHuddle || hunkered;
        boolean stillChilling = ThermalComfort.stillChilling(current.felt(), coldLimit());
        int maxRest = basking ? BASK_TICKS : targetHuddle && current.felt() > departureFelt ? 1200
                : (seekingWarmth && !huddleOrHunker && !stillChilling && (target.equals(homeShelterBed()) || urgentWarmth) && exposureShare() >= 0.25 ? 1200 : 200);
        if (restTicks >= maxRest && !shieldingChildAtFire()) return "rested";
        if (huddleOrHunker) {
            if (!tooCold(current.felt()) || exposureShare() < 0.25) return "rested";
            return null;
        }
        boolean arrived = reached(target, FamilyNest.bedOccupancy(entity, target), targetFire != null);
        if (!safeStand(target, arrived ? entity.getBoundingBox() : bodyAt(Vec3.atBottomCenterOf(target)))) return "unsafe_stand";
        if (!mayUse(target)) return "not_ours";
        // A moving body does not occupy a stand. A new arrival must clear the actual volume of every resting body.
        if (targetFire != null && arrived && !warmStandFree(entity.getBoundingBox())) return "occupied_stand";
        // Reaching unheated, uninsulated, sunless shade in freezing cold ends the walk instead of idling 200 ticks while shelter work waits.
        if (arrived && restTicks == 1 && seekingWarmth && targetFire == null && targetHeater == null && !basking) {
            var at = sample(target, false);
            if (at.warmth() <= 0 && !at.insulated() && !at.sun() && tooCold(at.felt())) return "unwarmed";
        }
        // Resting at a spot where exposure keeps rising is not warming: cut off after a short grace and look for a warmer refuge.
        if (arrived && restTicks >= NON_WARMING_GRACE && seekingWarmth && !basking && !hunkered && !targetHuddle
                && !shieldingChildAtFire() && stillChilling) {
            return "not_warming";
        }
        if (taskTicks % 20 == 0) {
            if (!urgentWarmth && waterTakesPriority()) return "lost_refuge";
            var at = sample(target, basking);
            if (!refuge(at) || targetFire != null && !targetFire.equals(at.fire())) return "lost_refuge";
        }
        return null;
    }
    private boolean shieldingChildAtFire() {
        if (targetFire == null || restTicks >= 380) return false;
        var child = entity.family().coldChildNearby();
        return child != null && targetFire.equals(child.life().temperature().targetFire);
    }
    private boolean waterTakesPriority() {
        var life = entity.life();
        // When there is no reachable water, thirst must not strand an animal in direct sun.
        return (life.dryness() >= 40 || life.spicyTicks() > 0) && life.hasDrink(Knowledge.WORTH_A_LOOK);
    }
    /** Keeps a warmth walk aimed at a moving glowing kotatsu Marisa during small local shifts, without chasing her across the tundra. */
    private boolean refreshMovingHeater() {
        if (!heaterAlive()) {
            targetHeater = null;
            heaterOrigin = null;
            return false;
        }
        var heater = (YukkuriEntity) level().getEntity(targetHeater);
        if (heater.distanceToSqr(entity) <= 36) heater.kotatsu().askWarmth(entity);
        var currentTarget = sample(target, false);
        if (currentTarget.warmth() > 0 && !ThermalComfort.stillChilling(currentTarget.felt(), coldLimit())) return true;
        var center = heater.blockPosition();
        var sources = heatSources(center, 0, 0);
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        int r = ThermalComfort.HEAT_RADIUS;
        for (var pos : BlockPos.betweenClosed(center.offset(-r, -1, -r), center.offset(r, 1, r))) {
            if (!safeStand(pos) || !mayUse(pos, urgentWarmth)) continue;
            var standVec = Vec3.atBottomCenterOf(pos);
            if (walk.refusedOrFailed(entity, standVec)) continue;
            var at = sample(pos, sources, false);
            if (at.warmth() <= 0 || !refuge(at)) continue;
            if (FamilyNest.bedOccupancy(entity, pos) == null && !warmStandFree(bodyAt(standVec))) continue;
            double d = pos.distSqr(entity.blockPosition());
            if (d < bestDist) { bestDist = d; best = pos.immutable(); }
        }
        if (best == null) { targetHeater = null; heaterOrigin = null; return false; }
        target = best;
        checkedTarget = null;
        restTicks = 0;
        heaterFollows++;
        GameplayLog.limited(entity, "temperature", "refuge.follow_heater", 200,
                "updated warmth target to follow moving heater={} stand={} felt={} follows={}", targetHeater, target, current.felt(), heaterFollows);
        return true;
    }
    private boolean replanAfterLoss(boolean needHeat) {
        if (refugeRetries >= MAX_REFUGE_RETRIES) return false;
        walk.stop();
        target = targetFire = checkedTarget = null;
        targetHeater = null;
        heaterOrigin = null;
        heaterFollows = 0;
        targetHuddle = hunkered = false;
        taskTicks = restTicks = 0;
        refugeRetries++;
        cooldown = 0;
        retryingRefuge = true;
        try { return plan(needHeat); }
        finally { retryingRefuge = false; }
    }
    public boolean tickGoal() {
        if (seekingWarmth && targetHeater != null && (taskTicks > 0 && taskTicks % 20 == 0 || restTicks == 1))
            refreshMovingHeater();
        String gate = continueGate();
        if (gate != null) {
            if (ThermalComfort.replansAfterLoss(gate, seekingWarmth, comfortable(current.felt()), urgentWarmth, waterTakesPriority())) {
                GameplayLog.limited(entity, "temperature", "refuge.replan", 200,
                        "replanning warmth after gate={} felt={} retries={}", gate, current.felt(), refugeRetries);
                if (replanAfterLoss(targetRequiresHeatOrNest)) return true;
                recordNoRefuge(entity.blockPosition());
                cooldown = Math.max(cooldown, 60);
            }
            stop();
            return false;
        }
        taskTicks++;
        var occupancy = FamilyNest.bedOccupancy(entity, target);
        if (reached(target, occupancy, targetFire != null)) {
            walk.stop();
            if (occupancy != null) SurfaceApproach.halt(entity); else entity.getNavigation().stop();
            restTicks++;
            if (targetFire != null && (restTicks == 1 || restTicks == 60)) {
                var at = sample(entity.blockPosition());
                var parent = shieldingParent(targetFire);
                GameplayLog.event(entity, "temperature", "fire rest fire={} stand={} ring={} felt={} rate={} shield_parent={} ticks={}",
                        targetFire, entity.blockPosition(), Math.sqrt(entity.blockPosition().distSqr(targetFire)), at.felt(), exposureRate(at.felt()),
                        parent == null ? null : parent.getUUID(), restTicks);
            }
            // A short pause consumes no supplies and grants neither sleep growth nor free hydration.
            return true;
        }
        restTicks = 0;
        if (!target.equals(checkedTarget)) {
            if (!farTarget || target.distSqr(entity.blockPosition()) <= 12 * 12) {
                if (safePath(target) == null) {
                    if (!farTarget || !walk.admits(entity, Vec3.atBottomCenterOf(target))) { stop(); return false; }
                } else {
                    checkedTarget = target;
                }
            }
        }
        // A nest refuge admits only a whole footprint inside it: the last two blocks go onto the place its claim assigned.
        boolean closeNest = occupancy != null && entity.distanceToSqr(Vec3.atBottomCenterOf(target)) <= 4;
        boolean lastStep = occupancy == null && nextToStand(target);
        Vec3 stand = closeNest ? FamilyNest.restPosition(entity, target) : null;
        if (stand == null) stand = Vec3.atBottomCenterOf(target);
        double speed = closeNest || lastStep ? 1.15 : 1.0;
        BlockPos refuge = target;
        boolean atFire = targetFire != null;
        var res = walk.tick("temperature_refuge", entity, stand, speed,
                () -> reached(refuge, FamilyNest.bedOccupancy(entity, refuge), atFire));
        if (res == IntentRunner.Result.EXHAUSTED || res == IntentRunner.Result.LOST) {
            walk.fail(entity, Vec3.atBottomCenterOf(refuge));
            if (replanAfterLoss(targetRequiresHeatOrNest)) return true;
            recordNoRefuge(entity.blockPosition());
            cooldown = Math.max(cooldown, 60);
            stop();
            return false;
        }
        return true;
    }
    /** The stand or a block touching it: the navigation may park a small body at the stand's corner. */
    private boolean nextToStand(BlockPos stand) {
        var at = entity.blockPosition();
        return Math.abs(stand.getX() - at.getX()) <= 1 && Math.abs(stand.getY() - at.getY()) <= 1
                && Math.abs(stand.getZ() - at.getZ()) <= 1;
    }
    /** A refuge is reached on a real bed only inside it; at a fire a body centers on the stand so a shielding parent aligns behind its child. */
    private boolean reached(BlockPos site, Occupancy occupancy, boolean atFire) {
        if (occupancy != null) return occupancy == Occupancy.INSIDE_SUPPORTED;
        if (!entity.blockPosition().equals(site) || !entity.onGround()) return false;
        return !atFire || entity.position().subtract(Vec3.atBottomCenterOf(site)).horizontalDistanceSqr() <= .15 * .15;
    }
    /** Transfers only a physically reached safe place, never home ownership or elapsed sleep. */
    public boolean beginSleepAtRefuge() {
        // A body still chilled stays up warming: asleep it would lose the leave this trip has (hunger and a full bowel wait), so the
        // sleep would end at the first of those and an errand take it back out into the cold.
        if (!active() || recoveringWarmth() || restTicks < 20 || !available() || waterTakesPriority()
                || !reached(target, FamilyNest.bedOccupancy(entity, target), targetFire != null) || !safeStand(target, entity.getBoundingBox()) || !mayUse(target)
                || Sky.rainOnStand(entity, target)) return false;
        var at = sample(entity.blockPosition());
        if (!comfortable(at.felt()) || !refuge(at)) return false;
        temporarySleepSite = target;
        GameplayLog.limited(entity, "temperature", "refuge.sleep", 1200,
                "refuge handed to sleep site={} felt={} restTicks={}", target, at.felt(), restTicks);
        walk.stop();
        target = targetFire = checkedTarget = null; taskTicks = restTicks = 0; basking = false; cooldown = Math.max(cooldown, 60);
        return true;
    }
    public boolean hasTemporarySleepSite() { return temporarySleepSite != null; }
    public boolean canSleepAtRefuge() {
        return temporarySleepSite != null && available()
                && reached(temporarySleepSite, FamilyNest.bedOccupancy(entity, temporarySleepSite), false)
                && safeStand(temporarySleepSite, entity.getBoundingBox()) && mayUse(temporarySleepSite)
                && !Sky.rainOnStand(entity, temporarySleepSite) && comfortable(current.felt())
                && (sampleTicks != 0 || !waterTakesPriority());
    }
    public void stop() {
        String gate = active() ? continueGate() : null;
        if (gate != null) GameplayLog.limited(entity, "temperature", "refuge.gate." + gate, 1200,
                "refuge ended gate={} warming={} target={} felt={} exposure={}", gate, seekingWarmth, target, current.felt(), coldExposure);
        if (target != null) GameplayLog.limited(entity, "temperature", "refuge.stop", 1200,
                "refuge stopped warming={} sun={} target={} elapsed={} restTicks={} felt={}", seekingWarmth, basking, target, taskTicks, restTicks, current.felt());
        // Only another sun bask rests for a minute: a real heat source or shade can still meet a new thermal need.
        if ("rested".equals(gate) && basking) baskCooldown = BASK_REST;
        // Only ending a refuge waits before the next search: every other errand is interrupted through here too, so that a
        // freezing body leaving its meal for warmth would be refused each time.
        if (target != null || temporarySleepSite != null)
            cooldown = "lost_refuge".equals(gate) ? 0 : "unwarmed".equals(gate) ? Math.max(cooldown, 200) : Math.max(cooldown, 60);
        walk.stop();
        target = targetFire = temporarySleepSite = checkedTarget = null; taskTicks = restTicks = refugeRetries = 0;
        targetHeater = null; heaterOrigin = null; heaterFollows = 0;
        basking = urgentWarmth = targetRequiresHeatOrNest = targetHuddle = hunkered = false;
    }

    public Component observation() {
        var at = sample(entity.blockPosition(), baskingNow());
        Component state = stiff
                ? Component.translatable(rewarming() ? "temperature.mcyukkuri.stiff_rewarming" : "temperature.mcyukkuri.stiff", stiffSeconds())
                : Component.translatable("temperature.mcyukkuri." + (freezing(at.felt()) ? "freezing" : tooCold(at.felt()) ? "cold"
                        : at.felt() >= hotLimit() ? "hot" : "comfortable"));
        return Component.translatable("notebook.mcyukkuri.temperature", state,
                String.format(Locale.ROOT, "%.2f", at.felt()), coldExposure(), YukkuriConfig.COLD_EXPOSURE_TICKS.get(),
                at.shade() ? "✓" : "—", at.insulated() ? "✓" : "—", at.warmth() > 0 ? "✓" : "—");
    }
}
