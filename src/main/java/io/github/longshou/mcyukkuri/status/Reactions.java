package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.headwear.Recognition;
import io.github.longshou.mcyukkuri.life.NeedWarnings.Need;
import io.github.longshou.mcyukkuri.life.WaterDistress;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.random.ModRandom;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.EcologyPresentation;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Perception and reaction arbitration for ordinary (prey) individuals.
 *
 * <p>Why this exists: before, a yukkuri only reacted to a predator once that predator had already started a hunt
 * (PredatorLife.alertPrey), and weather only touched the wetness number. Nothing looked at the world. Here every
 * eligible individual perceives (a visible predator, a warning from kin, an attacker, rain/storm/snow on its own
 * block) and a single arbiter decides what to do, by the order the goals are registered in
 * {@code YukkuriEntity.registerGoals}:
 * <pre>
 *   0 water / operation / house exit            (survival, owner contact)
 *   1 panic flee, shell, THREAT (ThreatReaction)    (emergency)
 *   2 WEATHER (WeatherReaction)                      (needs: get out of the rain)
 *   3 life (food, sleep, toilet, temperature) ... 4-6 family, settlement, social ... 7 stroll
 * </pre>
 * Threat outranks weather; both outrank every social and idle goal; real emergencies of the body (starving, a full
 * bowel) outrank the weather goal because it yields to them.
 */
public final class Reactions {
    /** A meal keeps a body from complaining of hunger this long (ticks): one apple takes it back into the warning band within
     *  half a minute, where a hungry line would contradict the meal just eaten. */
    private static final int HUNGER_QUIET_AFTER_MEAL = 1200;
    private final YukkuriEntity entity;
    private long nextNeedTell;
    private int toldNeeds;
    private final ThreatReaction threat;
    private final WeatherReaction weather;

    Reactions(YukkuriEntity entity) { this.entity = entity; threat = new ThreatReaction(entity); weather = new WeatherReaction(entity); }

    public ThreatReaction threat() { return threat; }
    public WeatherReaction weather() { return weather; }
    /** Actual running counters for stationary responses, not a new waiting clock. */
    public Integer observedWaitElapsed() {
        if (threat.stage == ThreatReaction.Stage.HIDE) return threat.ticks;
        if (weather.stage == WeatherReaction.Stage.SHAKE || weather.stage == WeatherReaction.Stage.HUDDLE
                && (weather.partner == null || weather.pressedAt >= 0 || !weather.leads)) return weather.ticks;
        return null;
    }
    public boolean active() { return threat.stage != ThreatReaction.Stage.NONE || weather.stage != WeatherReaction.Stage.NONE; }
    /** Behavior id for the shared presentation chain (see EcologyPresentation). */
    public String activity() { return threat.stage != ThreatReaction.Stage.NONE ? threat.activity() : weather.activity(); }
    public String describe() {
        return threat.stage != ThreatReaction.Stage.NONE ? threat.describe() : weather.stage != WeatherReaction.Stage.NONE ? weather.describe()
                : threat.seal.active() ? "den seal=" + threat.seal.describe() : "none";
    }
    void scanWeatherAndNeeds() {
        weather.scan();
        long now = entity.level().getGameTime();
        int requested = switch (entity.pet().care().requests().pending()) {
            case FOOD -> Need.HUNGER.bit();
            case WATER -> Need.THIRST.bit();
            case WARM -> Need.COLD.bit();
            case null -> 0;
            case NUZZLE, PLAY, SNACK, WALK, HOME_WATER, TOILET, UNCOAT -> 0;
        };
        var needs = entity.life().needWarnings(toldNeeds | requested);
        toldNeeds &= needs.mask();
        if (now < nextNeedTell || entity.hasReaction() || entity.speechEnd() > now || !allowsNeedTell()) return;
        if (needs.leading() != null) {
            if (needs.leading() == Need.HUNGER && entity.species().recentlyAte(HUNGER_QUIET_AFTER_MEAL)) {
                GameplayLog.limited(entity, "needs", "tell_hunger_recent_meal", 600,
                        "need tell deferred reason=recent_meal need={} nutrition={}", needs.leading(), entity.life().nutrition());
                return;
            }
            EcologyPresentation.tell(entity, needs);
            toldNeeds |= needs.leading().bit();
            nextNeedTell = now + 160; // A short cue, then eight seconds for the underlying activity.
        }
    }

    public boolean allowsNeedTell() {
        // An ambient need tell never cuts a held reaction face short (it would rewrite the hold with its own short one).
        return freeToReact(entity) && !active() && !entity.isPanicking() && entity.hurtTime == 0 && !entity.faceHeld()
                && !entity.body().dying() && !entity.body().condition().needsPainExpression()
                && !entity.life().protectsStep() && !entity.life().isSleeping() && !entity.life().temperature().active()
                && !entity.family().active() && !entity.childhood().active() && !entity.agitation().active()
                && !entity.mind().leaking()
                && (entity.getBehaviorId().equals(Behaviors.IDLE)
                || entity.getBehaviorId().equals(Behaviors.SEEK_WATER) || entity.getBehaviorId().equals(Behaviors.SEEK_FOOD));
    }
    /** The body died: a lead it was running ends here, since a dead body ticks nothing. */
    void died() { threat.response.clear("died"); }
    void stop() { threat.response.clear("stopped"); threat.seal.abort("response_stopped"); threat.seal.reset(); threat.stage = ThreatReaction.Stage.NONE; weather.stage = WeatherReaction.Stage.NONE; }

    // ---- shared predicates -------------------------------------------------------------------------------------

    /** A living prey individual that can hear a thunder clap (on land or riding a host; not held by SceneHold). */
    static boolean thunderListener(YukkuriEntity y) {
        return y.isAlive() && !y.level().isClientSide && !y.profile().dangerToYukkuri() && !y.profile().houseBody()
                && !y.inert();
    }
    /** An ordinary free-living or kept individual: not a predator, not a house yukkuri. */
    static boolean prey(YukkuriEntity y) {
        return thunderListener(y) && !y.isPassenger();
    }
    /** Any free-living individual that soaking rain hurts (including predators, which still yield while actively hunting). */
    static boolean weatherListener(YukkuriEntity y) {
        return y.isAlive() && !y.level().isClientSide && !y.profile().houseBody() && !y.inert() && !y.isPassenger();
    }
    static boolean freeForWeather(YukkuriEntity y) {
        return weatherListener(y) && !y.predator().active() && freeToReact(y)
                && (!y.mind().nonYukkuri() || y.status().reactions().weather().urgentShelterInFrenzy());
    }
    /** Just ashore and still in the recovery after the water: not yet free for the weather, but its own shake may end the breath. A water
     *  dweller minds no wetting and finishes its recovery. */
    static boolean freeOnBreath(YukkuriEntity y) {
        return weatherListener(y) && !y.predator().active() && y.life().mealTicks() == 0 && composed(y) && !y.mind().nonYukkuri()
                && !y.profile().aquatic() && y.waterDistress().phase() == WaterDistress.Phase.RECOVER;
    }
    /** Whether this individual may be steered right now (not mid-contact, birth, rescue, water). */
    public static boolean free(YukkuriEntity y) {
        // A broken mind no longer steers: no flight from sight, no weather huddle.
        return prey(y) && freeToReact(y) && !y.mind().nonYukkuri();
    }
    /** The same for one that sits in a hat on the water: it looks and shows what it feels from its seat, and the hull does the moving. */
    public static boolean freeInHat(YukkuriEntity y) {
        return thunderListener(y) && y.getVehicle() instanceof PlacedHatEntity && awareOfItself(y) && !y.mind().nonYukkuri();
    }
    static boolean freeToReact(YukkuriEntity y) { return !y.isPassenger() && awareOfItself(y); }
    /** Same as {@link #free(YukkuriEntity)} except chewing food does not prevent a struck retreat home. */
    static boolean freeToInterruptMeal(YukkuriEntity y) {
        return prey(y) && !y.isPassenger() && awareCore(y) && !y.mind().nonYukkuri();
    }
    private static boolean awareOfItself(YukkuriEntity y) {
        return awareCore(y) && y.life().mealTicks() == 0;
    }
    private static boolean awareCore(YukkuriEntity y) { return composed(y) && !y.waterDistress().active(); }
    private static boolean composed(YukkuriEntity y) {
        return !y.inert() && !y.isCommandPlaying() && !y.operations().active() && !y.pet().busy()
                && !y.isInWaterOrBubble() && !y.isOnFire()
                && !y.family().laboring() && !y.family().birthDuty()
                && !y.family().awaitingLanding();
    }
    /** Feeding does not hide danger; sleeping, water-distressed, burning, broken, or labouring bodies do not raise a new alarm. */
    static boolean alarmable(YukkuriEntity y) {
        return prey(y) && !y.life().isSleeping() && !y.isCommandPlaying() && !y.operations().active()
                && !y.pet().busy() && !y.isInWaterOrBubble() && !y.waterDistress().active()
                && !y.isOnFire() && !y.mind().nonYukkuri()
                && !y.family().laboring() && !y.family().birthDuty() && !y.family().awaitingLanding();
    }
    static boolean kin(YukkuriEntity a, YukkuriEntity b) {
        if (!Recognition.recognizes(a, b)) return false;
        if (Bonds.currentCarePair(a, b)) return true;
        if (Bonds.eitherMate(a, b)) return true;
        if (Bonds.sameGroupId(a, b)) return true;
        var level = (ServerLevel) a.level();
        return Bonds.careKin(a, b)
                || YukkuriWorldData.get(level).affinity(a.getUUID(), b.getUUID()) >= BondLevels.AFFINITY_CLOSE;
    }

    private static final Map<ResourceKey<Level>, Long> NEXT_THUNDER_CLAP = new ConcurrentHashMap<>();

    /** Dispatches a perceived thunder clap (from a real bolt or an ambient storm roll) through the shared Senses layer. */
    public static void dispatchThunder(ServerLevel level, Vec3 at, String source) {
        long now = level.getGameTime();
        for (var witness : Senses.witnesses(level, at, null, Cue.THUNDER)) {
            var y = witness.body();
            if (!thunderListener(y)) continue;
            boolean muffled = Senses.wallLayers(level, at, null, y) > 0;
            y.status().reactions().weather.clap(now, Math.sqrt(y.distanceToSqr(at)), witness.via(), muffled, source);
        }
    }

    /** Ambient thunder rolls during active rain-bearing storms so thunder fright does not depend solely on direct lightning hits. */
    public static void tickThunder(ServerTickEvent.Post event) {
        for (var level : event.getServer().getAllLevels()) {
            if (!ThunderFear.stormActive(level.isRaining(), level.isThundering(), level.getThunderLevel(1.0f))) {
                NEXT_THUNDER_CLAP.remove(level.dimension());
                continue;
            }
            long now = level.getGameTime();
            if (now % 20 != 0) continue;
            long due = NEXT_THUNDER_CLAP.getOrDefault(level.dimension(), 0L);
            if (now < due) continue;
            var listeners = new ArrayList<YukkuriEntity>();
            for (var entity : level.getAllEntities()) {
                if (entity instanceof YukkuriEntity y && thunderListener(y) && Sky.open(level, y.blockPosition()) == Sky.STORM)
                    listeners.add(y);
            }
            var rng = ModRandom.world(level);
            if (listeners.isEmpty()) {
                NEXT_THUNDER_CLAP.put(level.dimension(), now + 100);
                continue;
            }
            var anchor = listeners.get(rng.nextInt(listeners.size()));
            double angle = rng.nextDouble() * Math.PI * 2.0;
            double dist = 18.0 + rng.nextDouble() * 38.0;
            int bx = (int) Math.round(anchor.getX() + Math.cos(angle) * dist);
            int bz = (int) Math.round(anchor.getZ() + Math.sin(angle) * dist);
            var probe = new BlockPos(bx, anchor.blockPosition().getY(), bz);
            if (level.hasChunkAt(probe) && Sky.open(level, probe) == Sky.STORM) {
                int by = level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                dispatchThunder(level, new Vec3(bx + 0.5, by + 2.0, bz + 0.5), "ambient");
            }
            NEXT_THUNDER_CLAP.put(level.dimension(), now + ThunderFear.nextClapInterval(rng.nextDouble()));
        }
    }

    /** Every yukkuri that sees or hears a lightning strike reacts to the clap (CommonRegistration, shared perception layer). */
    public static void lightning(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() || !(event.getEntity() instanceof LightningBolt bolt) || !(event.getLevel() instanceof ServerLevel level)) return;
        dispatchThunder(level, bolt.position(), "bolt");
    }
}
