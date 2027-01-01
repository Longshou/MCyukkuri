package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.body.GraveBlock;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.family.FamilyNest;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.motor.surface.BedContainer;
import io.github.longshou.mcyukkuri.motor.geom.CellEscape;
import io.github.longshou.mcyukkuri.motor.geom.Detour;
import io.github.longshou.mcyukkuri.motor.geom.Gait;
import io.github.longshou.mcyukkuri.motor.geom.NestApproach;
import io.github.longshou.mcyukkuri.motor.geom.WayOver;
import io.github.longshou.mcyukkuri.motor.geom.YieldRule;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.play.PlayBlock;
import io.github.longshou.mcyukkuri.pet.CommandMath;
import io.github.longshou.mcyukkuri.pet.rules.HouseRule;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath;
import io.github.longshou.mcyukkuri.settlement.EgressPolicy;
import io.github.longshou.mcyukkuri.settlement.GroupPits;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.WakeMath;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.PunishmentReaction;
import io.github.longshou.mcyukkuri.status.WeatherReaction;
import io.github.longshou.mcyukkuri.life.CareBlockEntity;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.NestDoorway;
import io.github.longshou.mcyukkuri.life.UrinePuddles;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.Passage;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Dry-area routines may route around an exposed gap; hunger and danger can release the preference.
 * Placed hats, standing bodies and people are footprints ({@link Detour}): a search keeps the foot off a hat's brim and prefers to
 * miss standing bodies, never closer than the start and the goal leave them; every step heads round the first footprint on
 * the way, on the side it took. A person is seen from farther off and left room by how wary the walker is of it ({@link #berth}). The body a walk's goal belongs to and bodies walking themselves are not steered round. A
 * walker held up by one asks whoever idles on its next stretch to step aside ({@link #askWay}), plans round one that stays (solid for a
 * while), and plans again when the mark lapses. Two bodies walking into each other are an {@link Encounter}, not a stall. Bodies never
 * close the path finder for good.
 */
public final class YukkuriGroundNavigation extends GroundPathNavigation {
    /** Stall sample window (ticks); how close (blocks) to where it heads a body counts as arriving, not held up; how far past its
     *  foot (blocks) from the walk's goal a body is the one the goal belongs to; how far round the walker the footprint scan reaches. */
    private static final int WINDOW = 15;
    private static final double ARRIVING = .3, CONTACT = .3, SCAN = Encounter.TRIGGER_GAP;
    /** Ticks a blocker stays solid for planning and how many at once; the widest stretch (blocks) a search looks for footprints
     *  over; ticks the footprint scan round a walker is reused, and a side taken round one is kept. */
    private static final int SOLID_TICKS = 100, SOLID_MAX = 8, PLAN_SPAN = 48, SCAN_TICKS = 5, KEEP_TICKS = 40;
    /** A footprint a walker keeps its foot off: plane box, the height it stands at, the hat or body, and whether nothing may stand in it. */
    public record Obstacle(Entity entity, Detour.Box box, double y, boolean solid) {}
    /** A footprint during one search and the clearance it is kept by there ({@link Detour#room} from the start to the goal). */
    private record Footing(Detour.Box box, double y, boolean solid, double clear) {}
    /** A blocker planned round, solid until {@code until}. */
    private record Blocker(Obstacle obstacle, long until) {}
    /** The last stall sample, where the last step was aimed, the surface approach's exact goal, and the goal of a search running. */
    private Vec3 sample, sampleAim, aimed, goal, planGoal;
    /** Where the whole way ends that the leg walked now is part of ({@link #wayEnds}), and when its walk last said so. */
    private Vec3 wayEnd;
    private long wayEndTick = -1000;
    private double sampleLeft;
    /** The entity this walk is explicitly approaching for contact (null for non-contact walks to a place/cover/food). */
    private UUID contactPeer;
    private boolean entityMove;
    private Vec3 observedGround; // Crossing observation only; never drives movement.
    /** The length of the way round to where the last step was aimed. */
    private double way;
    private long gaveUpAt = -1000;
    private long sampleTick, turnId, turnTick = -1000, steerTick = -1000, stallTick = -1000, goalTick = -1000, scanTick = -1000, encounterScan = -1000;
    /** Active peer wake and blocker wait while trying to leave a blocked nest doorway. */
    private PeerWake bedWake;
    private YukkuriEntity bedWakeSleeper;
    private long bedWakeTick = -1000, bedWakeAskTick = -1000, bedWakeDeadline = -1000;
    private boolean tickingBedWake;
    private YukkuriEntity bedBlocker;
    private UUID bedExitOrderPeer;
    private long bedBlockerTick = -1000, bedExitOrderSince = -1000, bedExitOrderTick = -1000;
    private Vec3 bedExitOrderAt = Vec3.ZERO;
    private boolean bedExitOrderWait, bedUrgentHeld;
    private int bedSqueezePeer = -1;
    private long bedSqueezeTick = -1000;
    /** Since when this one has asked to leave its bed without getting anywhere, from where, and the last tick it asked. */
    private long bedHeldSince, bedHeldTick = -1000;
    private Vec3 bedHeldAt = Vec3.ZERO;
    /** How long an urgent walker waits for the way to open before it hops over whoever lies in it. */
    private static final int BED_HELD_PATIENCE = 200;
    private int blockedWindows, turnSide, solidPlanned;
    private final Map<Long, Blocker> blockers = new LinkedHashMap<>();
    /** The encounter this walker is in (as keeper or yielder), the body it waits for, and whether it holds for it now. */
    Encounter encounter;
    public boolean inEncounterWith(YukkuriEntity peer) { return encounter != null && encounter.involves(peer); }
    private Entity waitFor;
    private boolean holding;

    /** The body whose encounter with this one failed: not met again by encounter until their lines stop crossing. */
    Entity shunned;
    /** A walk given up for a body holding it up: not made again until the walk or that body changes ({@link #giveUp}, {@link #giveUpNestExit}). */
    private record Declined(Vec3 errand, int blocker, Vec3 at, BlockPos blockedNest, boolean blockerSleeping,
                            boolean blockerWakeable, boolean blockerAble) {}
    private Declined declined;
    private boolean declinedTold;
    private boolean refusedStart;
    /** Ticks after giving up in which the other party of a locked pair is left to go. */
    static final int GAVE_UP_REST = 100;
    private List<Footing> planning = List.of();
    private List<Entity> scan = List.of();
    /** Assigned by the parent constructor's createPathFinder call: no field initializer. */
    private PathFinder planner;
    private record Query(int accuracy, int width, int height, AABB obstacle, Vec3 approach) {}
    private final Map<Path, Query> queries = new WeakHashMap<>();
    private BlockPos walkingTarget;
    private Query walkingQuery;
    private boolean retreating;
    private boolean forceSearch, stalled;
    /** Progress window and minimum share of expected travel for motion outside vanilla's walking speed. */
    private static final int GAIT_WINDOW=100;
    private static final double GAIT_SHARE=.25;
    private long gaitCheckTick;
    private Vec3 gaitCheckPos;
    private AABB planningObstacle;
    private BlockPos surveyStart;
    private int followingNode=-1;
    private boolean closingCorner;
    private Vec3 doorStep;
    private float searchMultiplier = 1;

    YukkuriGroundNavigation(YukkuriEntity animal, Level level) { super(animal, level); }

    @Override public boolean shouldRecomputePath(BlockPos changed) {
        ((YukkuriEntity)mob).status().reactions().threat().flight().collisionChanged(changed);
        return super.shouldRecomputePath(changed);
    }

    /** A body standing on solid ground may plan even when vanilla's ground flag is clear: an action that moved it without gravity (a grab, a
     *  carry) leaves the flag false until the next physics tick, and a walk planned in that tick was refused as having no route. */
    @Override protected boolean canUpdatePath() {
        return super.canUpdatePath() || mob instanceof YukkuriEntity body && SurfaceApproach.stands(body, body.position());
    }

    @Override protected Path createPath(Set<BlockPos> targets, int margin, boolean above, int accuracy) {
        return createPath(targets, margin, above, accuracy, TravelRange.PATH_RANGE);
    }

    /** Planning must not change the installed route's target or reset its stuck clocks. Vanilla createPath does both. */
    @Override protected Path createPath(Set<BlockPos> targets, int margin, boolean above, int accuracy, float range) {
        if(targets.isEmpty()||surveyStart==null&&(mob.getY()<level.getMinBuildHeight()||!canUpdatePath()))return null;
        if(surveyStart==null&&!forceSearch&&planningObstacle==null&&path!=null&&!path.isDone()&&path.canReach()
                &&walkingQuery!=null&&walkingQuery.obstacle()==null&&walkingQuery.approach()==null
                &&targets.contains(path.getTarget())&&fits(walkingQuery)&&accuracy>=walkingQuery.accuracy())return path;
        long started=System.nanoTime();
        level.getProfiler().push("pathfind");
        Path result;
        try {
            var centre=surveyStart!=null?surveyStart:above?mob.blockPosition().above():mob.blockPosition();
            int span=(int)(range+margin);
            var region=new PathNavigationRegion(level,centre.offset(-span,-span,-span),centre.offset(span,span,span));
            planning=surveyStart==null?planned(targets):List.of();
            result=planner.findPath(region,mob,targets,range,accuracy,searchMultiplier);
        } finally { planning=List.of();level.getProfiler().pop(); }
        if(result!=null){
            if(queries.size()>=128)queries.clear();
            queries.put(result,query(accuracy));
        }
        long millis=(System.nanoTime()-started)/1_000_000;
        if(millis>=50)GameplayLog.limited(mob,"move","path_slow",200,
                "slow ground path search sampleTarget={} candidates={} accuracy={} elapsedMs={} reached={} nodes={} solid={}", () -> new Object[]{
                    targets.iterator().next(),targets.size(),accuracy,millis,result!=null&&result.canReach(),result==null?0:result.getNodeCount(),solidPlanned});
        return result;
    }

    /** Movement readiness is separate from a failed search; this does not calculate a path. */
    public boolean canPlanApproach(){return canUpdatePath();}

    /** A whole route between loaded travel sites, with room to go around terrain beyond the local path range; in the air, from where the body
     *  comes down. */
    public Path createTravelPath(Set<BlockPos> targets) {
        if (canUpdatePath()) return travelPath(mob.blockPosition(), targets);
        if (!(mob instanceof YukkuriEntity body)) return null;
        var landing = SurfaceApproach.landingStand(body);
        var from = landing == null ? null : SurfaceApproach.startCell(body, landing);
        return from == null ? null : surveyTravelPath(from, targets);
    }

    /** Survey terrain with this body's abilities from a known standing cell. */
    public Path surveyTravelPath(BlockPos from, Set<BlockPos> targets) {
        surveyStart = from;
        try { return travelPath(from, targets); }
        finally { surveyStart = null; }
    }

    private Path travelPath(BlockPos from, Set<BlockPos> targets) {
        return createPath(targets, 8, false, 0, detourRange(from, targets));
    }

    /** Vanilla adds up every look at a cell as distance walked, so a winding route spends far more range than its length: the way back
     *  from a trip was refused over the same ground as the way out. The local range comes on top of the straight line; the node budget
     *  bounds the search. */
    private static float detourRange(BlockPos from, Set<BlockPos> targets) {
        double far = 0;
        for (var target : targets) far = Math.max(far, Math.sqrt(target.distSqr(from)));
        return TravelRange.PATH_RANGE + (float)far;
    }

    /** Whole vanilla routes to physically usable last-step nodes, with the interaction partner treated as an obstacle; footprints are kept clear as far as {@code goal} allows. */
    public Path createApproachPath(Set<BlockPos> targets,AABB obstacle,Vec3 goal){
        var previous=planningObstacle;boolean forced=forceSearch;var end=planGoal;
        planningObstacle=obstacle;forceSearch=true;planGoal=goal;
        try{return createPath(targets,8,false,0,detourRange(mob.blockPosition(),targets));}
        finally{planningObstacle=previous;forceSearch=forced;planGoal=end;}
    }

    /** Solid footprints the last search kept clear of (a NO_PATH reason). */
    public int solidPlanned(){return solidPlanned;}

    private Query query(int accuracy){
        return new Query(accuracy,Mth.floor(mob.getBbWidth()+1),Mth.floor(mob.getBbHeight()+1),planningObstacle,planGoal);
    }
    private boolean fits(Query query){return query!=null&&query.width()==Mth.floor(mob.getBbWidth()+1)&&query.height()==Mth.floor(mob.getBbHeight()+1);}
    @Override public void setMaxVisitedNodesMultiplier(float multiplier){super.setMaxVisitedNodesMultiplier(multiplier);searchMultiplier=multiplier;}
    @Override public void resetMaxVisitedNodesMultiplier(){super.resetMaxVisitedNodesMultiplier();searchMultiplier=1;}
    @Override public BlockPos getTargetPos(){return walkingTarget;}
    @Override public boolean isStuck(){return stalled;}

    @Override public boolean moveTo(Entity entity, double speed) {
        contactPeer = entity == null ? null : entity.getUUID();
        entityMove = true;
        try { return super.moveTo(entity, speed); }
        finally { entityMove = false; }
    }

    /** Reissuing a walk is not progress: preserve the node index and timeout when the route is unchanged. */
    @Override public boolean moveTo(Path requested,double speed){
        return moveTo(requested,speed,false,null);
    }

    /** The same, with the walk's goal when the caller knows it: a route cut short by the blocker still goes to the same place. */
    public boolean moveTo(Path requested,double speed,Vec3 errand){
        return moveTo(requested,speed,false,errand);
    }

    /** Whether the last {@code moveTo} was refused because that walk had been given up (the refusal itself was logged once there). */
    public boolean walkRefused(){ return refusedStart; }

    public boolean moveToRetreat(Path requested,double speed){
        refusedStart=false;
        if(requested==null||!requested.canReach()||!SurfaceApproach.safeRetreatPath((YukkuriEntity)mob,requested,null)){
            stop();return false;
        }
        return moveTo(requested,speed,true,null);
    }

    public void retreatSteering(){retreating=true;}
    public boolean retreating(){return retreating;}

    private boolean moveTo(Path requested,double speed,boolean retreat,Vec3 errand){
        refusedStart=false;
        if(requested==null){stop();return false;}
        if(!retreat&&declineIfRefused(errand!=null?errand:requested.getTarget().getCenter()))return false;
        if(!entityMove&&level.getGameTime()-goalTick>2)contactPeer=null;
        retreating=retreat;
        var planned=queries.get(requested);
        if(path!=null&&!path.isDone()&&fits(walkingQuery)&&requested.getTarget().equals(walkingTarget)
                &&requested.sameAs(path)&&requested.canReach()==path.canReach()){
            speedModifier=speed;
            if(planned!=null)walkingQuery=planned;
            return true;
        }
        // Vanilla sameAs compares nodes only, not the requested target or search accuracy.
        path=null;
        if(!super.moveTo(requested,speed)){stop();return false;}
        if(!retreat)((YukkuriEntity)mob).resumeTrip();
        walkingTarget=requested.getTarget();walkingQuery=planned==null?query(0):planned;gaitCheckPos=null;gaitCheckTick=0;
        timeoutCachedNode=Vec3i.ZERO;timeoutTimer=0;timeoutLimit=0;lastTimeoutCheck=level.getGameTime();
        hasDelayedRecomputation=false;stalled=false;
        return true;
    }

    @Override public void stop(){
        if (tickingBedWake) return;
        leaveRoute();
        bedBlocker = null;
        bedExitOrderPeer = null;
        bedBlockerTick = bedExitOrderSince = bedExitOrderTick = -1000;
        bedExitOrderWait = bedUrgentHeld = false;
        contactPeer=null;
    }

    private void clearBedWake() {
        bedWake = null;
        bedWakeSleeper = null;
        bedWakeTick = -1000;
        bedWakeAskTick = -1000;
        bedWakeDeadline = -1000;
    }

    private boolean waitingForBedBlocker() {
        long now = level.getGameTime();
        if (bedBlocker == null || now - bedBlockerTick > 2 || !bedBlocker.isAlive()
                || !(bedBlocker.directNavigation() instanceof YukkuriGroundNavigation bnav)) return false;
        if (bnav.makingRoomFor((YukkuriEntity) mob)) return true;
        if (bedExitOrderWait) {
            return bedExitOrderSince >= 0 && now - bedExitOrderSince < YieldRule.BED_EXIT_WAIT
                    && NestDoorway.leaving(bedBlocker) == NestDoorway.leaving((YukkuriEntity) mob)
                    && !bnav.waitingOn((YukkuriEntity) mob);
        }
        // A non-urgent exit waits politely up to BED_EXIT_WAIT before hopping or giving up, without tripping Walk's 40-tick watchdog.
        return !bedUrgentHeld && now - bedHeldTick <= 2 && now - bedHeldSince < YieldRule.BED_EXIT_WAIT;
    }

    private boolean waitingOn(YukkuriEntity other) {
        return bedBlocker == other && level.getGameTime() - bedBlockerTick <= 2;
    }

    private boolean bedWakeValid(YukkuriEntity actor, long now) {
        return actor.isAlive() && !actor.isRemoved() && !actor.life().isSleeping()
                && !actor.isPassenger() && !actor.isInWaterOrBubble() && !actor.inert() && !actor.isNoAi()
                && !actor.operations().active() && !actor.family().laboring() && !actor.pairedContact()
                && bedWakeSleeper != null && bedWakeSleeper.isAlive() && !bedWakeSleeper.isRemoved()
                && !bedWakeSleeper.isPassenger() && !bedWakeSleeper.isInWaterOrBubble()
                && bedWakeSleeper.level() == actor.level() && actor.distanceToSqr(bedWakeSleeper) <= 16
                && now <= bedWakeDeadline
                && (!isDone() || now - bedWakeAskTick <= 2)
                && NestDoorway.leaving(actor) != null;
    }

    private boolean tickBedWake(YukkuriEntity actor) {
        if (bedWake == null) return false;
        long now = level.getGameTime();
        if (bedWakeTick == now) return true;
        if (!bedWakeValid(actor, now)) {
            clearBedWake();
            return false;
        }
        bedWakeTick = now;
        // PeerWake.tick calls SurfaceApproach.haltInput -> navigation.stop(); preserve the active wake and route while holding still.
        tickingBedWake = true;
        boolean active;
        try { active = bedWake.tick(now); }
        finally { tickingBedWake = false; }
        if (!active) {
            clearBedWake();
            return false;
        }
        return true;
    }

    /** A straight step takes over from the route in hand; the walk goes on, with the partner it walks to. */
    public void leaveRoute(){
        super.stop();gaitCheckPos=null;gaitCheckTick=0;walkingTarget=null;walkingQuery=null;hasDelayedRecomputation=false;stalled=false;
        retreating=false;
    }

    /** Rebuild the installed destination, never the last point inspected by a different goal. */
    @Override public void recomputePath(){
        if(walkingTarget==null||isDone()){hasDelayedRecomputation=false;return;}
        if(!canUpdatePath()||fits(walkingQuery)&&level.getGameTime()-timeLastRecompute<=20){hasDelayedRecomputation=true;return;}
        var replacement = rebuildPath(walkingTarget);
        timeLastRecompute=level.getGameTime();hasDelayedRecomputation=false;
        if(retreating) moveToRetreat(replacement,speedModifier);
        else moveTo(replacement,speedModifier);
    }

    /** Preserve the exact approach and its partner when replacing an installed route. */
    private Path rebuildPath(BlockPos target) {
        var query = walkingQuery;
        forceSearch = true;
        planningObstacle = query == null ? null : query.obstacle();
        planGoal = query == null ? null : query.approach();
        try { return createPath(target, query == null ? 0 : query.accuracy()); }
        finally { forceSearch = false; planningObstacle = null; planGoal = null; }
    }

    @Override protected void doStuckDetection(Vec3 at){
        // This hook runs after vanilla advances, but before it samples node progress and timeout.
        String held=null;
        if(path!=null&&!path.isDone()&&followingNode>=0&&path.getNextNodeIndex()>followingNode&&walkingQuery!=null){
            var next = path.getNextEntityPos(mob);
            held=crossesObstacle(mob.position(),next,walkingQuery.obstacle())?"body"
                    :mob instanceof YukkuriEntity actor&&NestDoorway.blocksLine(actor,mob.position(),next)?"doorway":null;
            if (held == null && walkingQuery.approach() != null && finishesLevelCorner(path.getEntityPosAtNode(mob, followingNode), next)) {
                held = "corner";
                closingCorner = true;
            }
            if(held!=null)path.setNextNodeIndex(followingNode);
        }
        boolean walking=!isDone();
        var target=walkingTarget;
        if (mob instanceof YukkuriEntity walker && (walker.isCrawling() || doorStep != null)) {
            gaitStuckDetection(walker, at, walking, target);
            return;
        }
        // Vanilla drops the path when it gives up. Keep its index for an admitted diagnostic.
        var previousPath = path;
        int index = walking ? path.getNextNodeIndex() : -1;
        gaitCheckPos=null;
        super.doStuckDetection(at);
        if(walking&&isDone()){
            stalled=true;
            int suppressed = GameplayLog.admit(mob, "move", "path_stalled", 200);
            if (suppressed >= 0) {
                var node = previousPath.getNodePos(index);
                GameplayLog.limitedEvent(mob,"move",suppressed,"ground path stopped reason=no_progress target={} at={} node={} index={} held={} nodeBlock={} nodeBelow={} nodeFluid={} collided={} speed={} onGround={} motor={}",
                        target,at,node,index+"/"+previousPath.getNodeCount(),held,level.getBlockState(node).getBlock(),
                        level.getBlockState(node.below()).getBlock(),level.getFluidState(node).getType(),
                        mob.horizontalCollision,mob.getSpeed(),mob.onGround(),mob instanceof YukkuriEntity body?body.motor().current():null);
            }
        }
    }

    /** Crawling travels by strokes, and the straight door step drives the body even though its vanilla speed is zero. */
    private void gaitStuckDetection(YukkuriEntity walker,Vec3 at,boolean walking,BlockPos target){
        long now=level.getGameTime();
        if(gaitCheckPos!=null&&now-gaitCheckTick<=GAIT_WINDOW)return;
        if(walking&&gaitCheckPos!=null){
            double pace = walker.isCrawling() ? walker.crawlSpeed() * walker.species().stride(speedModifier)
                    : BodyAbility.of(walker).walkSpeed() * BodyAbility.carrying(walker) * speedModifier;
            double moved=at.distanceTo(gaitCheckPos),expected=pace*(now-gaitCheckTick);
            if(moved<expected*GAIT_SHARE){
                stop();stalled=true;
                int suppressed = GameplayLog.admit(mob, "move", "path_stalled", 200);
                if (suppressed >= 0) GameplayLog.limitedEvent(mob,"move",suppressed,"ground path stopped reason=no_progress gait={} target={} at={} moved={} expected={}",
                        walker.isCrawling()?"crawl":"door",target,at,String.format(Locale.ROOT,"%.3f",moved),String.format(Locale.ROOT,"%.3f",expected));
            }
        }
        gaitCheckTick=now;gaitCheckPos=at;
    }

    @Override protected void followThePath(){
        if (path.getNextNode().type == PathType.DOOR_OPEN) {
            var pos = path.getNextNodePos();
            var door = GroundDoorway.at(mob, pos.getX(), pos.getY(), pos.getZ());
            if (door == null) { stop(); return; }
            var node = path.getNextEntityPos(mob);
            int next = path.getNextNodeIndex() + 1;
            doorStep = door.aim(mob.position(), node, next < path.getNodeCount() ? path.getEntityPosAtNode(mob, next) : node);
            if (doorStep == null) path.advance();
            doStuckDetection(getTempMobPos());
            return;
        }
        if(mob instanceof YukkuriEntity walker)lookAhead(walker);
        followingNode=path.getNextNodeIndex();
        try{super.followThePath();}finally{followingNode=-1;}
    }

    /** How far (blocks) a walker looks for the farthest point of its route it can go straight to. */
    private static final double LOOK_AHEAD = 6;
    private long lookedAhead = -1000;
    private Path aheadOn;
    /** The walk's own goal, no cell centre, is what it goes straight for now. */
    private boolean seesGoal;

    /**
     * A block route is a staircase of cell centres. Over open level ground a body goes straight for the farthest point of it that it can
     * walk to in one line, or round whoever has come to stand on that line, looking again every few steps and over each new route at once:
     * it does not turn from cell to cell, and bends its way long before it is close to them.
     */
    private void lookAhead(YukkuriEntity walker) {
        long now = level.getGameTime();
        if (path != aheadOn) seesGoal = false;
        if (retreating || !walker.onGround() || path == aheadOn && now - lookedAhead < SCAN_TICKS) return;
        lookedAhead = now;
        aheadOn = path;
        int next = path.getNextNodeIndex();
        for (int i = next + 1; i < path.getNodeCount() && path.getNode(i).type != PathType.DOOR_OPEN; i++) {
            var to = path.getEntityPosAtNode(walker, i);
            // A point somebody stands on is no place to go to, but one beyond may be.
            if (taken(walker, to)) continue;
            var aim = aim(to, false);
            if (aim == null || !opens(walker, walker.position(), aim) || aim != to && !opens(walker, aim, to)) break;
            next = i;
        }
        path.setNextNodeIndex(next);
        var goal = goal(path.getEntityPosAtNode(walker, next));
        var aim = next < path.getNodeCount() - 1 ? null : aim(goal, false);
        seesGoal = aim != null && opens(walker, walker.position(), aim) && (aim == goal || opens(walker, aim, goal));
    }

    private boolean taken(YukkuriEntity walker, Vec3 at) {
        for (var box : footprints(walker, goal(at), List.of())) if (box.gap(at.x, at.z) <= 0) return true;
        return false;
    }

    /** True when the flat straight line to {@code to} is open, level, dry, safe, and clear of {@code obstacle}. */
    public boolean canSteerStraight(YukkuriEntity walker, Vec3 to, AABB obstacle) {
        return opens(walker, walker.position(), to, obstacle);
    }

    /** One straight walk over floor as level, dry, safe and allowed as the route's own cells. */
    private boolean opens(YukkuriEntity walker, Vec3 from, Vec3 to) {
        return opens(walker, from, to, walkingQuery == null ? null : walkingQuery.obstacle());
    }

    private boolean opens(YukkuriEntity walker, Vec3 from, Vec3 to, AABB obstacle) {
        if (Math.abs(to.y - walker.getY()) > 1.0E-3 || to.distanceToSqr(walker.position()) > LOOK_AHEAD * LOOK_AHEAD
                || crossesObstacle(from, to, obstacle) || blocksLevelStep(from, to, 0.12) || !SurfaceApproach.clearWay(walker, from, to)) return false;
        boolean home = TravelRange.keepBabyHome(walker), dry = WeatherReaction.keepDry(walker);
        var pit = GroupPits.avoidedCells(walker);
        if (GroupPits.inCells(pit, walker.blockPosition()) || EgressPolicy.crossPit(walker.life().nutrition(), walker.forage().fruitlessSearch())) pit = List.of();
        var puddles = UrinePuddles.seenCells(walker);
        var seen = new LongOpenHashSet();
        int samples = Math.max(1, Mth.ceil(from.distanceTo(to) / .5));
        for (int i = 0; i <= samples; i++) {
            var body = walker.getBoundingBox().move(from.lerp(to, (double) i / samples).subtract(walker.position())).deflate(.005);
            for (var cell : BlockPos.betweenClosed(Mth.floor(body.minX), walker.getBlockY(), Mth.floor(body.minZ),
                    Mth.floor(body.maxX), walker.getBlockY(), Mth.floor(body.maxZ))) {
                if (!seen.add(cell.asLong())) continue;
                var type = WalkNodeEvaluator.getPathTypeStatic(walker, cell);
                // Level shortcuts must never step across empty air over a drop (PathType.OPEN has malus 0 in vanilla).
                if (type == PathType.OPEN
                        || walker.getPathfindingMalus(type) != 0
                        && !walker.level().getBlockState(cell).is(net.minecraft.world.level.block.Blocks.SWEET_BERRY_BUSH)
                        || home && !TravelRange.babyDestination(walker, cell) || dry && WeatherReaction.rainAt(walker, cell)
                        || GroupPits.inCells(pit, cell) || GroupPits.inCells(puddles, cell)) return false;
            }
        }
        return true;
    }

    /** A shortcut clips a level corner that the two planned legs can clear. */
    private boolean finishesLevelCorner(Vec3 node, Vec3 next) {
        var from = mob.position();
        double sole = getGroundY(node);
        if (!mob.onGround() || Math.abs(from.y - sole) > 1.0E-5 || Math.abs(sole - getGroundY(next)) > 1.0E-5) return false;
        node = new Vec3(node.x, from.y, node.z);
        next = new Vec3(next.x, from.y, next.z);
        return blocksLevelStep(from, next) && !blocksLevelStep(from, node) && !blocksLevelStep(node, next);
    }

    /** Sweep the actual collision box along a flat segment, including the sides of full blocks. */
    private boolean blocksLevelStep(Vec3 from, Vec3 to) {
        return blocksLevelStep(from, to, 0);
    }

    private boolean blocksLevelStep(Vec3 from, Vec3 to, double margin) {
        var body = mob.getBoundingBox().move(from.subtract(mob.position())).deflate(1.0E-7);
        double half = body.getXsize() * .5 + margin;
        for (var shape : level.getBlockCollisions(mob, body.expandTowards(to.subtract(from)))) {
            for (var box : shape.toAabbs()) {
                var blocked = new AABB(box.minX - half, box.minY - mob.getBbHeight() + 1.0E-7, box.minZ - half,
                        box.maxX + half, box.maxY - 1.0E-7, box.maxZ + half);
                if (blocked.contains(from) || blocked.contains(to) || blocked.clip(from, to).isPresent()) return true;
            }
        }
        return false;
    }

    private boolean crossesObstacle(Vec3 from,Vec3 to,AABB obstacle){
        return obstacle!=null&&mob instanceof YukkuriEntity animal&&SurfaceApproach.crossesBody(animal,from,to,obstacle);
    }

    @Override protected PathFinder createPathFinder(int nodes) {
        nodeEvaluator = new WalkNodeEvaluator() {
            private boolean keepDry, keepHome, pitAsDanger;
            private List<BlockPos> avoidedPit, avoidedPuddles;
            private final Long2ObjectOpenHashMap<PathType> pathTypes = new Long2ObjectOpenHashMap<>();
            private final Long2DoubleOpenHashMap escapeCells = new Long2DoubleOpenHashMap();
            @Override public void prepare(PathNavigationRegion region, Mob mob) {
                // PathFinder can return before done() if its start node is missing.
                pathTypes.clear();
                escapeCells.clear();
                super.prepare(region, mob);
                keepDry = mob instanceof YukkuriEntity animal && WeatherReaction.keepDry(animal);
                keepHome = mob instanceof YukkuriEntity animal && TravelRange.keepBabyHome(animal)
                        && (planGoal == null || !TravelRange.toBed(animal, planGoal));
                setCanPassDoors(!(mob instanceof YukkuriEntity animal && TravelRange.staysBehindDoors(animal)));
                avoidedPit = mob instanceof YukkuriEntity animal ? GroupPits.avoidedCells(animal) : List.of();
                pitAsDanger = mob instanceof YukkuriEntity animal && EgressPolicy.crossPit(animal.life().nutrition(), animal.forage().fruitlessSearch());
                avoidedPuddles = mob instanceof YukkuriEntity animal ? UrinePuddles.seenCells(animal) : List.of();
                if (mob instanceof YukkuriEntity animal) prepareEscapeCells(animal);
            }
            @Override public void done() {
                pathTypes.clear();
                escapeCells.clear();
                super.done();
            }
            /** A cell of a prop the route otherwise goes round, in it or on it, that a body can still be in. */
            private boolean nonPathfindablePassable(YukkuriEntity animal, BlockPos cell) {
                if (!animal.level().hasChunkAt(cell)) return false;
                var state = animal.level().getBlockState(cell);
                if (state.isPathfindable(PathComputationType.LAND) && !PlayBlock.carries(animal.level(), cell)
                        || !animal.level().getFluidState(cell).isEmpty()) return false;
                return !state.is(net.minecraft.world.level.block.Blocks.CACTUS)
                        && !state.is(net.minecraft.world.level.block.Blocks.FIRE)
                        && !state.is(net.minecraft.world.level.block.Blocks.SOUL_FIRE)
                        && !state.is(net.minecraft.world.level.block.Blocks.POWDER_SNOW);
            }
            private void prepareEscapeCells(YukkuriEntity animal) {
                var start = animal.blockPosition();
                if (!nonPathfindablePassable(animal, start)) return;
                var baseBox = animal.getBoundingBox();
                var basePos = animal.position();
                var flooded = CellEscape.flood(
                        new WayOver.Cell(start.getX(), start.getY(), start.getZ()),
                        animal.getY(), 16, 3,
                        cell -> nonPathfindablePassable(animal, new BlockPos(cell.x(), cell.y(), cell.z())),
                        (cell, curY) -> {
                            var floor = SurfaceApproach.floor(animal, new Vec3(cell.x() + 0.5, curY, cell.z() + 0.5));
                            if (floor == null)
                                floor = SurfaceApproach.floor(animal, new Vec3(cell.x() + 0.5, cell.y() + 0.5, cell.z() + 0.5));
                            if (floor == null)
                                floor = SurfaceApproach.stepDownFooting(animal, new Vec3(cell.x() + 0.5, curY, cell.z() + 0.5));
                            return floor == null ? Double.NaN : floor.y;
                        },
                        (from, fromY, to, toY) -> {
                            if (toY - fromY > animal.maxUpStep() || fromY - toY > 1.0) return false;
                            var toVec = new Vec3(to.x() + 0.5, toY, to.z() + 0.5);
                            var midVec = new Vec3((from.x() + to.x()) * 0.5 + 0.5, Math.max(fromY, toY), (from.z() + to.z()) * 0.5 + 0.5);
                            return animal.level().noCollision(animal, baseBox.move(toVec.subtract(basePos)).deflate(0.005))
                                    && animal.level().noCollision(animal, baseBox.move(midVec.subtract(basePos)).deflate(0.005));
                        });
                for (var entry : flooded.entrySet()) {
                    var c = entry.getKey();
                    escapeCells.put(BlockPos.asLong(c.x(), c.y(), c.z()), entry.getValue().doubleValue());
                }
            }
            @Override protected double getFloorLevel(BlockPos pos) {
                if (!escapeCells.isEmpty()) {
                    long key = pos.asLong();
                    if (escapeCells.containsKey(key)) return escapeCells.get(key);
                }
                return super.getFloorLevel(pos);
            }
            @Override public Node getStart(){
                if(surveyStart!=null)return getStartNode(surveyStart);
                if(mob instanceof YukkuriEntity actor){
                    var bed=NestDoorway.leaving(actor);
                    var door=bed==null?null:NestDoorway.stand(actor,bed);
                    if(door!=null){
                        // The node on the stand's side of the opening: rounded outward along the entrance axis.
                        var out=NestDoorway.shape(bed).facing();
                        int x=out.getAxis()==Direction.Axis.X?(out.getStepX()>0?Mth.ceil(door.x-entityWidth*.5):Mth.floor(door.x-entityWidth*.5))
                                :Mth.floor(door.x-entityWidth*.5+.5);
                        int z=out.getAxis()==Direction.Axis.Z?(out.getStepZ()>0?Mth.ceil(door.z-entityDepth*.5):Mth.floor(door.z-entityDepth*.5))
                                :Mth.floor(door.z-entityDepth*.5+.5);
                        return getStartNode(new BlockPos(x,Mth.floor(door.y+.5),z));
                    }
                    // A body already inside a non-pathfindable cell (tunnel, nest, tray, shell) starts where it IS.
                    var at = actor.blockPosition();
                    if (!escapeCells.isEmpty() && escapeCells.containsKey(at.asLong())) return getStartNode(at);
                }
                var start=super.getStart();
                if(!forceSearch||!(mob instanceof YukkuriEntity animal)||!animal.onGround())return start;
                var nativeFeet=SurfaceApproach.floor(animal,new Vec3(start.x+entityWidth*.5,start.y,start.z+entityDepth*.5));
                if(start.costMalus>=0&&nativeFeet!=null&&!crossesObstacle(mob.position(),nativeFeet,planningObstacle)
                        &&SurfaceApproach.clearLastStep(animal,nativeFeet))return start;
                // A wide body's vanilla start may sit on a soft rim or across a partner. Enter by a real short step.
                double offset=entityWidth*.5;
                int x=Mth.floor(mob.getX()-offset+.5),z=Mth.floor(mob.getZ()-offset+.5);
                BlockPos best=null;double distance=Double.POSITIVE_INFINITY;
                for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++){
                    var at=SurfaceApproach.floor(animal,new Vec3(x+dx+offset,mob.getY(),z+dz+offset));
                    if(at==null||crossesObstacle(mob.position(),at,planningObstacle)||!SurfaceApproach.clearLastStep(animal,at))continue;
                    var cell=new BlockPos(x+dx,Mth.floor(at.y+.5),z+dz);
                    double travel=mob.position().distanceToSqr(at);
                    if(travel<distance&&canStartAt(cell)){best=cell;distance=travel;}
                }
                return best==null?start:getStartNode(best);
            }
            @Override protected PathType getCachedPathType(int x, int y, int z) {
                long key = BlockPos.asLong(x, y, z);
                var type = pathTypes.get(key);
                if (type != null) return type;
                type = pathType(x, y, z);
                pathTypes.put(key, type);
                return type;
            }

            private PathType pathType(int x, int y, int z) {
                PathType type = super.getCachedPathType(x, y, z);
                if (onFacility(x, y, z)) type = PathType.BLOCKED;
                if (type == PathType.BLOCKED && !escapeCells.isEmpty() && escapeCells.containsKey(BlockPos.asLong(x, y, z)))
                    type = PathType.DANGER_OTHER;
                if (type == PathType.DOOR_OPEN && GroundDoorway.at(mob, x, y, z) == null) return PathType.BLOCKED;
                var cell = new BlockPos(x, y, z);
                var cellState = mob.level().getBlockState(cell);
                if (cellState.is(net.minecraft.world.level.block.Blocks.CACTUS)
                        && !cell.equals(mob.blockPosition())) return PathType.BLOCKED;
                // A berry bush neither hurts nor holds a yukkuri: it is ground to walk on, and to eat from.
                if (type == PathType.DAMAGE_OTHER && cellState.is(net.minecraft.world.level.block.Blocks.SWEET_BERRY_BUSH)) type = PathType.WALKABLE;
                // The cell over a grave is no floor either.
                if(overGrave(x,y-1,z))return PathType.BLOCKED;
                var feet=new Vec3(x+entityWidth*.5,y,z+entityDepth*.5);
                if(mob instanceof YukkuriEntity actor&&NestDoorway.blocksLine(actor,feet,feet))return PathType.FENCE;
                if(planningObstacle!=null&&mob.getDimensions(mob.getPose()).makeBoundingBox(
                        x+entityWidth*.5,y,z+entityDepth*.5).inflate(.02,0,.02).intersects(planningObstacle))return PathType.BLOCKED;
                // A wide mob's node covers several cells, with its centre at node + width/2, not node + .5: a foot there over a
                // solid footprint (a hat's brim, a blocker) is blocked, over a standing body it costs as a danger.
                if(!planning.isEmpty()&&type!=PathType.OPEN&&mob.getPathfindingMalus(type)>=0){
                    double cx=x+entityWidth*.5,cz=z+entityDepth*.5;
                    boolean costly=false;
                    for(var o:planning)if(o.y()>=y-.5&&o.y()<y+1&&o.box().gap(cx,cz)<o.clear()){
                        if(o.solid())return PathType.BLOCKED;
                        costly=true;
                    }
                    if(costly&&type==PathType.WALKABLE)type=PathType.DANGER_OTHER;
                }
                if (keepHome && mob instanceof YukkuriEntity animal
                        && !TravelRange.babyDestination(animal,new BlockPos(x,y,z))) return PathType.BLOCKED;
                if (keepDry && mob instanceof YukkuriEntity animal
                        && WeatherReaction.rainAt(animal, new BlockPos(x, y, z))) return PathType.BLOCKED;
                if (!avoidedPuddles.isEmpty() && GroupPits.inCells(avoidedPuddles, cell)
                        && type == PathType.WALKABLE) type = PathType.DANGER_OTHER;
                if (pitAsDanger && !avoidedPit.isEmpty() && GroupPits.inCells(avoidedPit, cell)
                        && type == PathType.WALKABLE) type = PathType.DANGER_OTHER;
                return type;
            }
            private boolean overGrave(int x, int y, int z) {
                for (var cell : BlockPos.betweenClosed(x, y, z, x + entityWidth - 1, y, z + entityDepth - 1))
                    if (mob.level().getBlockState(cell).getBlock() instanceof GraveBlock) return true;
                return false;
            }
            /** Any column of a node this wide resting on a facility. */
            private boolean onFacility(int x, int y, int z) {
                for (int dx = 0; dx < entityWidth; dx++)
                    for (int dz = 0; dz < entityDepth; dz++)
                        if (PlayBlock.carries(mob.level(), new BlockPos(x + dx, y, z + dz))) return true;
                return false;
            }
            private boolean deepDrop(BlockPos cell, int maxDrop) {
                if (!level.getBlockState(cell).getCollisionShape(level, cell).isEmpty() || !level.getFluidState(cell).isEmpty()) return false;
                for (int d = 1; d <= maxDrop; d++) {
                    var below = cell.below(d);
                    if (!level.hasChunkAt(below)) return false;
                    if (!level.getBlockState(below).getCollisionShape(level, below).isEmpty() || !level.getFluidState(below).isEmpty()) return false;
                }
                return true;
            }
            @Override public int getNeighbors(Node[] neighbors,Node node){
                int count=super.getNeighbors(neighbors,node);
                var from=new Vec3(node.x+entityWidth*.5,node.y,node.z+entityDepth*.5);
                // An actor already in the dip (or desperate for food) can walk across its floor to an exit; otherwise a route outside cannot enter.
                boolean outsidePit = !pitAsDanger && !avoidedPit.isEmpty() && !GroupPits.inCells(avoidedPit, BlockPos.containing(from));
                int maxDrop = Math.max(1, mob.getMaxFallDistance());
                int kept=0;
                for(int i=0;i<count;i++){
                    var next=neighbors[i];
                    if (next.x != node.x && next.z != node.z
                            && (deepDrop(new BlockPos(next.x, node.y, node.z), maxDrop)
                                    || deepDrop(new BlockPos(node.x, node.y, next.z), maxDrop))) continue;
                    var to=new Vec3(next.x+entityWidth*.5,next.y,next.z+entityDepth*.5);
                    if((!outsidePit || !GroupPits.inCells(avoidedPit, BlockPos.containing(to)))
                            &&!crossesObstacle(from,to,planningObstacle)
                            &&!(mob instanceof YukkuriEntity actor&&(NestDoorway.blocksLine(actor,from,to)
                                    ||!SurfaceApproach.dryStep(actor,from,to))))
                        neighbors[kept++]=next;
                }
                return kept;
            }
        };
        nodeEvaluator.setCanPassDoors(true);
        return planner=new PathFinder(nodeEvaluator, Math.max(nodes, TravelRange.PATH_RANGE * 16));
    }

    @Override public void tick() {
        doorStep = null;
        if(mob instanceof YukkuriEntity actor){
            if(observedGround!=null&&actor.onGround()&&!actor.isPassenger())
                NestDoorway.observe(actor,observedGround,actor.position(),level.getGameTime()-steerTick<=1?aimed:null);
            observedGround=actor.onGround()&&!actor.isPassenger()?actor.position():null;
            if (passage != null && tickPassage(actor)) return;
            if (bedWake != null) {
                if (!isDone()) bedWakeAskTick = level.getGameTime();
                if (tickBedWake(actor)) return;
            }
            if(!isDone()&&exitBed(speedModifier)){
                ++tick;
                if (bedWake == null && !waitingForBedBlocker()) doStuckDetection(actor.position());
                return;
            }
            if (!level.isClientSide) {
                long now = level.getGameTime();
                if (encounter == null && now - encounterScan >= SCAN_TICKS) { encounterScan = now; Encounter.scan(this, actor, near()); }
                // A yielder drives itself to its passing place: the route's own step (and its stuck clocks) wait.
                if (encounter != null && encounter.tick(this, actor)) return;
            }
        }
        // Path nodes change their centre offset at whole-block body widths. Never follow an old-width route after growth.
        if(path!=null&&!path.isDone()&&!fits(walkingQuery)){
            recomputePath();
            if(path!=null&&!path.isDone()&&!fits(walkingQuery)){
                mob.getMoveControl().setWantedPosition(mob.getX(),mob.getY(),mob.getZ(),0);mob.setSpeed(0);return;
            }
        }
        if (mob instanceof YukkuriEntity animal && WeatherReaction.keepDry(animal) && path != null && !path.isDone()) {
            var next = path.getNextNodePos();
            if (WeatherReaction.rainAt(animal, next)) stop();
        }
        if (mob instanceof YukkuriEntity animal && !animal.level().isClientSide) watch(animal);
        closingCorner = false;
        super.tick();
        // The route knew the footprints as they were when it was planned: each step to the next node heads round them now,
        // where the way round stands on supported, open ground (never off a ledge or into a wall).
        var control = mob.getMoveControl();
        if (!isDone() && control.hasWanted() && mob instanceof YukkuriEntity walker) {
            var wanted = new Vec3(control.getWantedX(), control.getWantedY(), control.getWantedZ());
            if (doorStep != null || seesGoal && path == aheadOn) {
                var at = doorStep != null ? doorStep : goal(wanted);
                wanted = new Vec3(at.x, wanted.y, at.z);
                control.setWantedPosition(wanted.x, wanted.y, wanted.z, control.getSpeedModifier());
            }
            var aim = aim(wanted, true);
            boolean align = (doorStep != null || closingCorner) && aim == wanted;
            if (aim != null && aim != wanted && !NestDoorway.blocksLine(walker,walker.position(),aim)
                    && SurfaceApproach.supported(walker, aim)) {
                control.setWantedPosition(aim.x, aim.y, aim.z, control.getSpeedModifier());
                wanted = aim;
            }
            // A route's nodes are dry, but the straight step to one can still cross a corner of water: the step stops at the land.
            var dry = SurfaceApproach.shoreAim(walker, wanted);
            if (dry.distanceToSqr(wanted) > 1.0E-8) control.setWantedPosition(dry.x, dry.y, dry.z, control.getSpeedModifier());
            else if (align && (doorStep != null || SurfaceApproach.clearLastStep(walker, wanted)))
                step(wanted, doorStep != null ? control.getSpeedModifier() : Math.min(control.getSpeedModifier(), .45));
        }
    }

    /** Every route leaves the bed before vanilla follows its first outside node. Direct goal walks use the same exit. */
    public boolean exitBed(double speed) {
        var actor=(YukkuriEntity)mob;
        long now = level.getGameTime();
        if (bedWake != null) { bedWakeAskTick = now; return tickBedWake(actor); }
        var bed=NestDoorway.leaving(actor);
        if(bed==null){bedBlocker=null;bedExitOrderPeer=null;bedExitOrderSince=bedExitOrderTick=-1000;bedExitOrderWait=bedUrgentHeld=false;bedSqueezePeer=-1;bedSqueezeTick=-1000;return false;}
        if(declinesNestExit(actor,bed)){bedBlocker=null;bedExitOrderPeer=null;bedExitOrderSince=bedExitOrderTick=-1000;bedExitOrderWait=bedUrgentHeld=false;bedSqueezePeer=-1;bedSqueezeTick=-1000;return false;}
        var doors=NestDoorway.stands(actor,bed,actor.position());
        if(doors.isEmpty()){bedSqueezePeer=-1;bedSqueezeTick=-1000;bedUrgentHeld=false;stop();GameplayLog.limited(actor,"home","exit_blocked",200,"nest exit stopped reason=doorway_unreachable nest={}",bed.getBlockPos());return true;}
        // Where it stands tells, not the route: a way round that the bodies leave no room to walk holds it just as well.
        boolean squeezing = bedSqueezePeer >= 0 && now - bedSqueezeTick <= 2;
        if(!squeezing && (now-bedHeldTick>BED_HELD_PATIENCE||actor.position().distanceToSqr(bedHeldAt)>.25)){bedHeldSince=now;bedHeldAt=actor.position();}
        bedHeldTick=now;
        boolean urgentHeld=urgentNestExit(actor);
        boolean birthHeld=birthInNest(actor,bed);
        bedUrgentHeld=urgentHeld&&!birthHeld;
        long held=now-bedHeldSince;
        if(held>=BED_HELD_PATIENCE&&urgentHeld&&!birthHeld){
            for(var door:doors){
                var doorBlockers=bedBlockers(actor,bed,door);
                if(hopOut(actor,door,doorBlockers)){bedSqueezePeer=-1;bedSqueezeTick=-1000;return true;}
            }
            var squeezeDoor=centerDoor(bed,doors);
            var squeezeBlockers=bedBlockers(actor,bed,squeezeDoor);
            boolean aheadBlocked=!squeezeBlockers.isEmpty();
            var first=aheadBlocked?squeezeBlockers.getFirst():touchingNestMate(actor,bed);
            if(first!=null&&!first.life().isSleeping()&&NestDoorway.leaving(first)!=bed){
                var mate=touchingNestMate(actor,bed);
                if(mate!=null&&!mate.life().isSleeping())first=mate;
            }
            if(first!=null){
                boolean wakeRetryReady=aheadBlocked&&YieldRule.shouldRetryBedWake(urgentHeld,birthHeld,canWakeForNestExit(first,urgentHeld),
                        wakeTriedAgo(first),WakeMath.RETRY);
                boolean squeeze=first.life().isSleeping()
                        ?YieldRule.shouldSqueezeBedExit(urgentHeld,held,birthHeld,true)
                        :YieldRule.shouldSqueezeAwakeNestMate(urgentHeld,held,birthHeld,NestDoorway.leaving(first)==bed);
                if(!wakeRetryReady&&squeeze){
                    bedSqueezePeer=first.getId();
                    bedSqueezeTick=now;
                    GameplayLog.limited(actor,"home","exit_squeeze",200,
                            "nest exit squeezing past blocker=#{} held={} sleeping={} wakeable={} nest={}",
                            first.getId(),held,first.life().isSleeping(),canWakeForNestExit(first,urgentHeld),bed.getBlockPos());
                    if(SurfaceApproach.at(actor,squeezeDoor))return false;
                    Motor.step(actor,squeezeDoor,speed);
                    return true;
                }
            }
            if(aheadBlocked&&!canWakeForNestExit(first,urgentHeld))
                GameplayLog.limited(actor,"home","exit_hop_failed",400,
                        "nest exit stalled held={} at={} doors={} nest={}",held,GameplayLog.at(actor.position()),doors.size(),bed.getBlockPos());
        }
        var rim=NestDoorway.rim(actor,bed);
        for(var door:doors){
            if(aim(door,false,rim)!=null&&!goalOccupiedByPeer(actor,door)){
                bedBlocker=null;
                bedSqueezePeer=-1;
                bedSqueezeTick=-1000;
                if(SurfaceApproach.at(actor,door))return false;
                bedStep(rim,door,speed);
                return true;
            }
        }
        var targetDoor=doors.getFirst();
        if(SurfaceApproach.at(actor,targetDoor))return false;
        var candidates=bedBlockers(actor,bed,targetDoor);
        if(!candidates.isEmpty()){
            for(var blocker:candidates){
                if(!blocker.life().isSleeping()&&blocker.directNavigation() instanceof YukkuriGroundNavigation bnav&&bnav.makingRoomFor(actor)){
                    noteBedBlocker(blocker,now,false);
                    Motor.waitOnFoot(actor);
                    return true;
                }
            }
            for(var blocker:candidates){
                if(!blocker.life().isSleeping()&&!blocker.life().holdsPlaceAgainst(actor)&&giveWay(blocker,actor,targetDoor,true)){
                    noteBedBlocker(blocker,now,false);
                    Motor.waitOnFoot(actor);
                    return true;
                }
            }
            // Two walkers leaving the same nest at once: chosen once and held (life-threat > urgent hunger > ordinary; hungrier then nearer the door, tie by id), capped once at BED_EXIT_WAIT.
            // The spent wait stays spent until it has got somewhere (or this crowd is long over): else it would wait, push for a moment and wait again.
            if(bedExitOrderSince>=0&&(now-bedExitOrderTick>BED_HELD_PATIENCE||actor.position().distanceToSqr(bedExitOrderAt)>.25)){
                bedExitOrderPeer=null;
                bedExitOrderSince=bedExitOrderTick=-1000;
            }
            boolean lifeThreat=lifeThreatNestExit(actor);
            if(!lifeThreat){
                int myTier=nestExitTier(actor);
                double myNut=actor.life().nutrition();
                double myDist=actor.position().distanceToSqr(targetDoor);
                boolean heldOrder=bedExitOrderPeer!=null&&bedExitOrderSince>=0&&now-bedExitOrderSince<YieldRule.BED_EXIT_WAIT;
                for(var blocker:candidates){
                    if(blocker.life().isSleeping()||NestDoorway.leaving(blocker)!=bed||!(blocker.directNavigation() instanceof YukkuriGroundNavigation bnav))continue;
                    boolean exitingNow=bnav.walking()||bnav.bedWake!=null||now-bnav.bedHeldTick<=2;
                    if(!exitingNow||bnav.waitingOn(actor)||now-bnav.bedHeldSince>=BED_HELD_PATIENCE)continue;
                    double bDist=blocker.position().distanceToSqr(targetDoor);
                    boolean ahead=heldOrder&&blocker.getUUID().equals(bedExitOrderPeer)
                            ||!heldOrder&&YieldRule.nestExitAhead(nestExitTier(blocker),blocker.life().nutrition(),bDist,blocker.getId(),
                                    myTier,myNut,myDist,actor.getId());
                    if(YieldRule.shouldWaitNestExitOrder(false,bedExitOrderSince,now,ahead)){
                        if(bedExitOrderSince<0){bedExitOrderSince=now;bedExitOrderAt=actor.position();}
                        bedExitOrderPeer=blocker.getUUID();
                        bedExitOrderTick=now;
                        noteBedBlocker(blocker,now,true);
                        Motor.waitOnFoot(actor);
                        return true;
                    }
                }
            }
            if(!birthHeld){
                for(var blocker:candidates){
                    boolean wakeable=canWakeForNestExit(blocker,urgentHeld);
                    if(!YieldRule.shouldRetryBedWake(urgentHeld,birthHeld,wakeable,wakeTriedAgo(blocker),WakeMath.RETRY))continue;
                    boolean overrideNone=urgentHeld||!blocker.life().inSleepTime()&&actor.life().nutrition()<40;
                    if(overrideNone||!declinedWakeRecently(blocker)){
                        var style=PeerWake.choose(actor,blocker);
                        if(style==WakeMath.Style.NONE&&overrideNone){
                            style=WakeMath.Style.GENTLE;
                            GameplayLog.event(actor,"home","nest exit waking sleeper overridden style=GENTLE nest={} sleeper=#{} nutrition={}",
                                    bed.getBlockPos(),blocker.getId(),actor.life().nutrition());
                        }
                        if(style!=WakeMath.Style.NONE){
                            triedWake(blocker);
                            bedWake=new PeerWake(actor,blocker,style,targetDoor,true);
                            bedWakeSleeper=blocker;
                            bedWakeAskTick=now;
                            bedWakeDeadline=now+bedWake.total()+120L;
                            GameplayLog.event(actor,"home","nest exit waking sleeper nest={} sleeper=#{} style={}",
                                    bed.getBlockPos(),blocker.getId(),style);
                            return tickBedWake(actor);
                        }
                        wakeDeclined=blocker.getUUID();
                        wakeDeclinedAt=now;
                    }
                }
            }
            var first=candidates.getFirst();
            boolean urgentNow=urgentNestExit(actor);
            if(!birthHeld&&held>=YieldRule.BED_EXIT_WAIT){
                if(!actor.onGround()&&!actor.isInWaterOrBubble())return true;
                if(urgentNow||YieldRule.shouldHopOrdinaryNestExit(urgentNow,held,birthHeld)){
                    for(var door:doors){
                        var doorBlockers=bedBlockers(actor,bed,door);
                        if(hopOut(actor,door,doorBlockers)){
                            bedBlocker=null;bedSqueezePeer=-1;bedSqueezeTick=-1000;
                            return true;
                        }
                    }
                    if(!urgentNow){
                        giveUpNestExit(actor,bed,first,targetDoor);
                        return false;
                    }
                }
            }
            if(!urgentNow&&!birthHeld){
                if(!actor.onGround()&&!actor.isInWaterOrBubble())return true;
                noteBedBlocker(first,now,false);
                GameplayLog.limited(actor,"home","exit_blocked_by",200,"nest exit blocked nest={} blocker=#{} sleeping={} door={} urgent={} wakeable={} tried={} weak={} sick={}",
                        ()->new Object[]{bed.getBlockPos(),first.getId(),first.life().isSleeping(),GameplayLog.at(targetDoor),urgentNow,
                                canWakeForNestExit(first,urgentNow),triedWakeRecently(first),first.body().weak(),first.body().sick()});
                Motor.waitOnFoot(actor);
                return true;
            }
            GameplayLog.limited(actor,"home","exit_blocked_by",200,"nest exit blocked nest={} blocker=#{} sleeping={} door={} urgent={} wakeable={} tried={} weak={} sick={}",
                    ()->new Object[]{bed.getBlockPos(),first.getId(),first.life().isSleeping(),GameplayLog.at(targetDoor),urgentNow,
                            canWakeForNestExit(first,urgentNow),triedWakeRecently(first),first.body().weak(),first.body().sick()});
            if(!urgentNow){Motor.waitOnFoot(actor);return true;}
        }
        bedStep(rim,targetDoor,speed);
        return true;
    }

    /** Neither woken nor moving aside in time: over them, to the nearest clear ground beyond the one in the way. */
    private boolean hopOut(YukkuriEntity actor, Vec3 door, List<YukkuriEntity> blockers) {
        if (blockers.isEmpty()) return false;
        var out = door.subtract(actor.position()).multiply(1, 0, 1).normalize();
        double doorway = door.subtract(actor.position()).horizontalDistance();
        for (double far = .75; far <= doorway + 1.5; far += .25) {
            var at = actor.position().add(out.scale(far));
            var to = SurfaceApproach.restingFloor(actor, new Vec3(at.x, far < doorway ? actor.getY() : door.y, at.z));
            if (to == null) continue;
            var landing = actor.getBoundingBox().move(to.subtract(actor.position()));
            if (to.subtract(blockers.getFirst().position()).dot(out) <= .3 || !SurfaceApproach.supported(actor, to)
                    || !actor.level().getEntitiesOfClass(YukkuriEntity.class, landing,
                            y -> y != actor && y.isAlive() && !y.isPassenger()).isEmpty()) continue;
            if (!Motor.hopOver(actor, to, "bed_hop_over")) continue;
            GameplayLog.event(actor, "home", "nest exit hopped over blocker=#{} to={}", blockers.getFirst().getId(), GameplayLog.at(to));
            return true;
        }
        return false;
    }

    private void noteBedBlocker(YukkuriEntity blocker, long now, boolean exitOrder) {
        bedBlocker = blocker;
        bedBlockerTick = now;
        bedExitOrderWait = exitOrder;
    }

    private static boolean lifeThreatNestExit(YukkuriEntity actor) {
        return actor.isPanicking() || actor.isOnFire() || actor.inHostileWater();
    }

    private static int nestExitTier(YukkuriEntity actor) {
        return lifeThreatNestExit(actor) ? 2 : urgentNestExit(actor) ? 1 : 0;
    }

    /** Door stand closest to the opening's middle lateral coordinate (widest clearance past both shoulders). */
    private static Vec3 centerDoor(CareBlockEntity bed, List<Vec3> doors) {
        var shape = NestDoorway.shape(bed);
        var centre = bed.centre();
        return doors.stream().min(Comparator.comparingDouble(d -> Math.abs(shape.lateral(d.subtract(centre))))).orElse(doors.getFirst());
    }

    /** Nearest living peer inside the same nest touching or overlapping {@code actor} (for squeezing free when pinned diagonally behind). */
    private static YukkuriEntity touchingNestMate(YukkuriEntity actor, CareBlockEntity bed) {
        var box = actor.getBoundingBox().inflate(0.08, 0.0, 0.08);
        var peers = actor.level().getEntitiesOfClass(YukkuriEntity.class, box,
                y -> y != actor && y.isAlive() && !y.isPassenger() && Math.abs(y.getY() - actor.getY()) < 1
                        && NestDoorway.leaving(y) == bed);
        if (peers.isEmpty()) return null;
        peers.sort(Comparator.comparingDouble(y -> y.position().distanceToSqr(actor.position())));
        return peers.getFirst();
    }

    private boolean mustPressThrough() {
        if (yielding()) return true;
        long now = level.getGameTime();
        return bedUrgentHeld && now - bedHeldTick <= 2 && now - bedHeldSince >= BED_HELD_PATIENCE;
    }

    /** Urgent reasons to leave a blocked nest (excludes low energy so a tired, fed body does not disturb night rest). */
    private static boolean urgentNestExit(YukkuriEntity actor) {
        var life = actor.life();
        return life.nutrition() < HungerDrive.URGENT || lifeThreatNestExit(actor)
                || life.toiletPressure() >= 90 || life.wetness() > 40 || actor.family().stemFoodUrgent();
    }

    /** True while a birth or landing is underway in this nest or on {@code actor}. */
    private static boolean birthInNest(YukkuriEntity actor, CareBlockEntity bed) {
        if (actor.family().laboring() || actor.family().birthDuty() || actor.family().awaitingLanding()) return true;
        return !actor.level().getEntitiesOfClass(YukkuriEntity.class, actor.getBoundingBox().inflate(2.5),
                y -> y.isAlive() && NestDoorway.leaving(y) == bed
                        && (y.family().laboring() || y.family().birthDuty() || y.family().awaitingLanding())).isEmpty();
    }

    /** True while an urgent nest-exit squeeze is actively slipping past {@code peer} (lets BodyContact glide past without bouncing back). */
    public boolean squeezingPast(Entity peer) {
        return peer != null && peer.getId() == bedSqueezePeer && level.getGameTime() - bedSqueezeTick <= 2
                && mob instanceof YukkuriEntity actor && urgentNestExit(actor) && NestDoorway.leaving(actor) != null;
    }

    /** Sleepers that may be woken to clear a blocked nest doorway: never babies still needing newborn care, the ill, birth participants, or night rest for a fed body. */
    private static boolean canWakeForNestExit(YukkuriEntity blocker, boolean urgentExit) {
        return blocker.life().isSleeping() && blocker.life().wakeableByVoice() && !blocker.coldStiff()
                && !blocker.childhood().needsNewbornCare() && !blocker.newbornStage()
                && !blocker.body().dying() && !blocker.body().weak() && !blocker.body().sick() && blocker.body().mold() == 0
                && !blocker.family().laboring() && !blocker.family().birthDuty() && !blocker.family().awaitingLanding()
                && (!blocker.life().inSleepTime() || urgentExit);
    }

    /** Living bodies inside or at the doorway ahead of {@code actor} toward {@code door}, ordered closest to the doorway first. */
    private static List<YukkuriEntity> bedBlockers(YukkuriEntity actor, CareBlockEntity bed, Vec3 door) {
        var toDoor = door.subtract(actor.position()).multiply(1, 0, 1);
        if (toDoor.lengthSqr() < 1e-6) return List.of();
        var dir = toDoor.normalize();
        var list = actor.level().getEntitiesOfClass(YukkuriEntity.class, actor.getBoundingBox().inflate(2.5),
                y -> y != actor && y.isAlive() && !y.isPassenger() && Math.abs(y.getY() - actor.getY()) < 1
                        && (NestDoorway.leaving(y) == bed || y.position().distanceToSqr(door) <= 2.25)
                        && y.position().subtract(actor.position()).multiply(1, 0, 1).dot(dir) >= -0.05);
        list.sort(Comparator.comparingDouble(y -> y.position().distanceToSqr(door)));
        return list;
    }

    /** A step over a bed's floor and its low lip, outside the block route: round the bodies that lie or stand still there and inside its
     *  {@code rim}. With no way among them it pauses quietly between tries, or presses on when yielding or urgently exiting past patience. True at {@code to}. */
    public boolean bedStep(List<Detour.Box> rim, Vec3 to, double speed) {
        return bedStep(rim, to, speed, true);
    }

    private boolean bedStep(List<Detour.Box> rim, Vec3 to, double speed, boolean faceStep) {
        return bedStep(rim, to, speed, faceStep, false);
    }

    private boolean bedStep(List<Detour.Box> rim, Vec3 to, double speed, boolean faceStep, boolean yieldingStep) {
        var walker = (YukkuriEntity) mob;
        var at = walker.position();
        var round = aim(to, true, rim, !yieldingStep);
        // No open way round inside the bed's rim, or a standing non-cooperating peer occupies the target itself:
        // pause quietly between tries instead of hammering, never stalling forever when yielding or urgently exiting past patience.
        if (round == null || round == to && goalOccupiedByPeer(walker, to)) {
            if (round != null) askWay(to);
            if (!mustPressThrough()) {
                Motor.waitOnFoot(walker);
                return SurfaceApproach.at(walker, to);
            }
        }
        var aim = round == null ? to : round;
        if (!faceStep) {
            Motor.step(walker, aim, speed, false);
            return SurfaceApproach.at(walker, to);
        }
        // A body walks the way it faces. Where that leads onto a wall of the bed there is no room for a curve: it shuffles over sideways.
        var ahead = at.add(Vec3.directionFromRotation(0, walker.getYRot()).scale(CURVE));
        double foot = walker.getBbWidth() * .5;
        if (Math.abs(Mth.wrapDegrees(SurfaceApproach.yaw(at, aim) - walker.getYRot())) > BodyAbility.of(walker).turnRate()
                && rim.stream().anyMatch(wall -> wall.gap(ahead.x, ahead.z) < Math.min(foot, wall.gap(at.x, at.z)))) Motor.sidle(walker, aim, speed);
        else Motor.step(walker, aim, speed);
        return SurfaceApproach.at(walker, to);
    }

    private boolean goalOccupiedByPeer(YukkuriEntity walker, Vec3 to) {
        double foot = Occupancy.foot(walker.getBbWidth());
        for (var e : near()) {
            if (!(e instanceof YukkuriEntity peer) || !meets(walker, e, walker.getY(), null) || clearingForUs(e)) continue;
            if (peer.getUUID().equals(contactPeer) || moving(peer)) continue;
            var box = footprint(peer).box();
            if (box.gap(to.x, to.z) < foot && box.gap(walker.getX(), walker.getZ()) <= foot + 0.08) return true;
        }
        return false;
    }

    /** A fixed straight step, outside the block route; retains the same walk's progress/watchdog. */
    public boolean step(Vec3 to,double speed) {
        steerTick=level.getGameTime();aimed=to;way=mob.position().distanceTo(to);
        return Motor.step((YukkuriEntity)mob,to,speed);
    }

    /** The footprint of a placed hat (its brim on its yaw, solid), remains lying on the ground (its box, solid) or a free body (its box). */
    static Obstacle footprint(Entity e) {
        if (e instanceof RemainsEntity) {
            var box = e.getBoundingBox();
            return new Obstacle(e, Detour.Box.aligned(e.getId(), box.minX, box.minZ, box.maxX, box.maxZ), e.getY(), true);
        }
        if (e instanceof PlacedHatEntity hat) {
            float[] brim = hat.profile().brim();
            double unit = hat.unit(), turn = hat.turn();
            return new Obstacle(e, new Detour.Box(e.getId(), e.getX(), e.getZ(), brim[0] * unit, brim[1] * unit, Math.cos(turn), -Math.sin(turn)), e.getY(), true);
        }
        var box = e.getBoundingBox();
        return new Obstacle(e, Detour.Box.aligned(e.getId(), box.minX, box.minZ, box.maxX, box.maxZ), e.getY(), false);
    }

    /** A hat or body a walker can meet: on the ground (not carried, not aboard), not what it rides, within a block of height {@code y} (NaN: any).
     *  {@code end} is the walk's goal when known: a sleeping same-nest mate is soft only on the final approach to the walker's own bed spot. */
    private static boolean meets(YukkuriEntity walker, Entity e, double y, Vec3 end) {
        if (e instanceof PlacedHatEntity hat && !hat.blocksWalking(y)) return false;
        if (passesSleepingMate(walker, e, end)) return false;
        return (e instanceof PlacedHatEntity || e instanceof RemainsEntity || e instanceof YukkuriEntity || person(e)) && e != walker && e.isAlive()
                && !e.isPassenger() && walker.getVehicle() != e && !(Math.abs(e.getY() - y) >= 1);
    }

    private static boolean person(Entity e) { return PunishmentReaction.isHuman(e) && !e.isSpectator(); }

    /** How far (blocks) along its own facing a body gets while it comes about in a curve. */
    private static final double CURVE = .25;

    /** The room (blocks) every walker leaves between itself and a person, and what a wholly wary one leaves on top; how many ticks of a
     *  walking person's way are kept free. */
    private static final double BERTH = .2, WARY_BERTH = .6;
    private static final int STRIDE_AHEAD = 10;

    /** A footprint as this walker keeps off it on the way to {@code end}: a person's reaches on along the way it walks and as far round it as
     *  this walker likes to stay, no farther than the walker and its goal are from it now. */
    private static Obstacle berth(YukkuriEntity walker, Entity e, Vec3 end) {
        var plain = footprint(e);
        if (!person(e)) return plain;
        var at = walker.position();
        var body = e.getBoundingBox();
        var reach = body.expandTowards(pace(e).scale(STRIDE_AHEAD));
        var box = Detour.Box.aligned(e.getId(), reach.minX, reach.minZ, reach.maxX, reach.maxZ);
        // Already on the way it takes: only the body itself is in the way.
        if (box.gap(at.x, at.z) <= 0 || box.gap(end.x, end.z) <= 0) box = plain.box();
        double free = Math.min(box.gap(at.x, at.z), box.gap(end.x, end.z)) - Occupancy.foot(walker.getBbWidth());
        return new Obstacle(e, box.grown(Math.max(0, Math.min(free, room(walker, e)))), e.getY(), false);
    }

    private static double room(YukkuriEntity walker, Entity person) {
        return BERTH + WARY_BERTH * SocialDisposition.humanWariness(walker, person, walker.life().personality().relation(person.getUUID()));
    }

    /** Whether {@code stand} is nearer to a person other than {@code but} than this body likes to pass one, and nearer than it is now. */
    static boolean crowds(YukkuriEntity walker, Vec3 stand, Entity but) {
        var around = walker.getBoundingBox().move(stand.subtract(walker.position())).inflate(BERTH + WARY_BERTH);
        double foot = Occupancy.foot(walker.getBbWidth());
        for (var e : walker.level().getEntitiesOfClass(LivingEntity.class, around, e -> e != but && person(e))) {
            var box = footprint(e).box();
            if (box.gap(stand.x, stand.z) < Math.min(foot + room(walker, e), box.gap(walker.getX(), walker.getZ()))) return true;
        }
        return false;
    }

    /** A person's level travel a tick: a player's as sampled, anybody else's own. */
    private static Vec3 pace(Entity person) {
        var player = PLAYER_POSITIONS.get(person);
        return player != null ? player.pace() : person.getDeltaMovement().multiply(1, 0, 1);
    }

    /** A sleeping nest-mate is soft only while the walker walks into its own bed spot (a cared nest's or a home's) from inside that
     *  bed's floor. */
    private static boolean passesSleepingMate(YukkuriEntity walker, Entity e, Vec3 end) {
        if (end == null || !(e instanceof YukkuriEntity peer) || peer == walker || !peer.life().isSleeping()
                || !FamilyNest.sameNest(walker, peer)) return false;
        var care = FamilyNest.care(walker);
        var bed = care != null ? care.getBlockPos() : walker.habitat().shelter().bed(walker.getUUID());
        var container = BedContainer.of(walker, bed);
        if (container == null) return false;
        var spot = FamilyNest.restPosition(walker, bed);
        if (spot == null) return false;
        var offset = container.toPlane(walker.position());
        return NestApproach.passesSleepingMate(true, true, container.floor(), offset.x, offset.z, Math.hypot(end.x - spot.x, end.z - spot.z));
    }

    /** Placed hats, remains on the ground and, unless {@code solidOnly}, other free bodies and people in {@code area}. */
    public static List<Obstacle> obstacles(YukkuriEntity walker, AABB area, double y, boolean solidOnly) {
        return obstacles(walker, area, y, solidOnly, null);
    }

    private static List<Obstacle> obstacles(YukkuriEntity walker, AABB area, double y, boolean solidOnly, Vec3 end) {
        var out = new ArrayList<Obstacle>();
        for (var e : walker.level().getEntities(walker, area.inflate(1), x -> x instanceof PlacedHatEntity || x instanceof RemainsEntity
                || !solidOnly && (x instanceof YukkuriEntity || person(x))))
            if (meets(walker, e, y, end)) out.add(end == null ? footprint(e) : berth(walker, e, end));
        return out;
    }

    /** The hats, bodies and people round this walker, scanned once every SCAN_TICKS ticks; their footprints are read live. A person is noticed
     *  from as far as it is stepped aside for, once seen. */
    private List<Entity> near() {
        long now = level.getGameTime();
        if (now - scanTick >= SCAN_TICKS) {
            scanTick = now;
            var close = mob.getBoundingBox().inflate(SCAN);
            scan = level.getEntities(mob, mob.getBoundingBox().inflate(PERSON_PASSAGE_RANGE), x -> x.getBoundingBox().intersects(close)
                    ? x instanceof PlacedHatEntity || x instanceof RemainsEntity || x instanceof YukkuriEntity || person(x)
                    : person(x) && mob instanceof YukkuriEntity walker && Senses.sees(walker, x));
        }
        return scan;
    }

    /** A body walking now (a route or a steer in hand, or carried along at speed): met by collision and give-way, not steered round. */
    private static boolean moving(Entity e) {
        return (person(e) ? pace(e) : e.getDeltaMovement()).horizontalDistanceSqr() > 1e-4 || e instanceof Mob m && m.getNavigation() instanceof YukkuriGroundNavigation g && g.walking();
    }

    /** Walking now: a route or a direct steer in hand, and not a yielder (it drives itself, see {@link Encounter}). */
    public boolean walking() {
        long now = level.getGameTime();
        return !yielding() && (path != null && !path.isDone() || now - steerTick <= 2);
    }

    /** An encounter drives this body to a passing place, or it is stepping aside as asked, under a deadline of its own: its walk waits. */
    public boolean yielding() {
        return encounter != null && encounter.yielder() == mob && encounter.drives() || passage != null && !passage.done;
    }

    /** Whether this walker is standing still for the body it waits for right now. */
    boolean holding() { return holding; }

    /** The yielder this walker waits for while it clears the line, including a third party's encounter. */
    void waitFor(Entity other) { if (waitFor != other) holding = false; waitFor = other; }

    /** A dead-end handover can turn a third party's yielder into the keeper before this walker checks again. */
    private Encounter waitedYield() {
        return waitFor instanceof YukkuriEntity other && other.isAlive()
                && other.directNavigation() instanceof YukkuriGroundNavigation peer
                && peer.encounter != null && peer.encounter.yielder() == other ? peer.encounter : null;
    }

    /** The speed the walk asked for last (the yielder gives way at the pace it was hurrying at). */
    double requestedSpeed() { return Math.max(speedModifier, mob.getMoveControl().getSpeedModifier()); }

    /** A finished encounter lets go of its keeper's wait, but not of a wait that belongs to another. */
    void stopWaiting(Entity other) { if (waitFor == other) waitFor(null); }

    boolean waits() { return waitFor != null; }

    /** True while an encounter is open on this body: it owns the face (a beat of its own shows) until it ends. */
    public boolean encountering() { return encounter != null; }

    /** A long way is walked leg by leg: what a body gives up and is refused is the place the way ends at, whichever leg it is on. */
    public void wayEnds(Vec3 at) { wayEnd = at; wayEndTick = level.getGameTime(); }
    /** The end of the whole way in hand, or {@link #errand} when that is all there is of it. */
    Vec3 wayEnd() { return level.getGameTime() - wayEndTick <= 2 ? wayEnd : errand(); }

    /** Where the walk in hand goes (the surface approach's goal, else the route's target), or null when it goes nowhere. */
    Vec3 errand() { return aimed != null ? goal(aimed) : walkingTarget == null ? null : Vec3.atBottomCenterOf(walkingTarget); }

    /**
     * The walk in hand is dropped because {@code blocker} holds it up and the ordinary ways did not clear it: it stops, the owning goal
     * sees a finished walk, and the same target is not routed again (the request fails) until that body is gone, dead or has moved away
     * from where it stood ({@link YieldRule#refusalLifted}); time alone never lifts it, and a walk to another place leaves the refusal
     * standing. A body asked for the same errand again is refused the same way, so it chooses another.
     */
    void giveUp(Vec3 errand, Entity blocker) {
        stop();
        stalled = true;
        declined = errand == null ? null : new Declined(errand, blocker.getId(), blocker.position(), null, false, false, false);
        gaveUpAt = level.getGameTime();
        declinedTold = false;
        GameplayLog.event(mob, "move", "gave up walk target={} blocker=#{} at={}",
                errand == null ? "none" : GameplayLog.at(errand), blocker.getId(), GameplayLog.at(blocker.position()));
    }

    /** A non-urgent exit from {@code bed} found no free doorway, cooperative mate, wakeable sleeper or clear hop: fail honestly until conditions change. */
    private void giveUpNestExit(YukkuriEntity actor, CareBlockEntity bed, YukkuriEntity blocker, Vec3 door) {
        Vec3 errand = wayEnd();
        stop();
        stalled = true;
        boolean sleeping = blocker.life().isSleeping();
        boolean wakeable = canWakeForNestExit(blocker, false);
        boolean able = canGiveWay(blocker);
        declined = new Declined(errand, blocker.getId(), blocker.position(), bed.getBlockPos(), sleeping, wakeable, able);
        gaveUpAt = level.getGameTime();
        declinedTold = false;
        bedSqueezePeer = -1;
        bedSqueezeTick = -1000;
        GameplayLog.event(actor, "home", "nest exit gave up nest={} blocker=#{} sleeping={} wakeable={} able={} door={} target={}",
                bed.getBlockPos(), blocker.getId(), sleeping, wakeable, able,
                GameplayLog.at(door), errand == null ? "none" : GameplayLog.at(errand));
    }

    /** Sleepers this body recently tried to wake: one try per sleeper per {@link WakeMath#RETRY}, preventing waking in a circle across multiple sleepers. */
    private final Map<UUID, Long> wakeTried = new HashMap<>();
    private UUID wakeDeclined;
    private long wakeDeclinedAt = -1000;
    private long wakeTriedAgo(Entity sleeper) {
        long now = level.getGameTime();
        Long at = wakeTried.get(sleeper.getUUID());
        if (at == null) return Long.MAX_VALUE;
        if (now - at >= WakeMath.RETRY) { wakeTried.remove(sleeper.getUUID()); return Long.MAX_VALUE; }
        return now - at;
    }
    boolean triedWakeRecently(Entity sleeper) {
        return wakeTriedAgo(sleeper) < WakeMath.RETRY;
    }
    void triedWake(Entity sleeper) {
        long now = level.getGameTime();
        wakeTried.entrySet().removeIf(e -> now - e.getValue() >= WakeMath.RETRY);
        wakeTried.put(sleeper.getUUID(), now);
    }
    private boolean declinedWakeRecently(Entity sleeper) { return sleeper.getUUID().equals(wakeDeclined) && level.getGameTime() - wakeDeclinedAt < 40; }

    /** Gave up a walk within the last {@code ticks}. */
    boolean gaveUpWithin(int ticks) { return level.getGameTime() - gaveUpAt <= ticks; }

    /**
     * The walk given up, while the body that held it up is alive and on the spot where it stood (a goal within 2 blocks is the same
     * walk). A walk to another place goes without lifting the refusal, so coming back to the refused target is still refused.
     */
    public boolean refuses(Vec3 walk) { return declines(walk); }
    /** Same refusal check as {@link #moveTo}, logging once per given-up walk so callers never steer straight in or replan. */
    public boolean declineIfRefused(Vec3 walk) {
        if (!declines(wayEndTick == level.getGameTime() ? wayEnd : walk)) return false;
        stop();
        refusedStart = true;
        // Said once per given-up walk: the owning goal asks again every few ticks while the same blocker stays.
        if (!declinedTold) GameplayLog.event(mob, "move", "walk refused target={} reason=given_up blocker=#{} at={}",
                declined.errand() == null ? "none" : GameplayLog.at(declined.errand()), declined.blocker(), GameplayLog.at(declined.at()));
        declinedTold = true;
        return true;
    }
    private boolean declinesNestExit(YukkuriEntity actor, CareBlockEntity bed) {
        var d = declined;
        if (d == null || d.blockedNest() == null) return false;
        if (!d.blockedNest().equals(bed.getBlockPos())) {
            declined = null;
            declinedTold = false;
            return false;
        }
        var blocker = level.getEntity(d.blocker());
        if (comeTogether(actor, blocker)) return false;
        boolean present = blocker != null;
        double moved = present ? blocker.position().distanceTo(d.at()) : Double.POSITIVE_INFINITY;
        boolean baseLifted = YieldRule.refusalLifted(present, present && blocker.isAlive(), moved,
                present ? blocker.getBbWidth() + actor.getBbWidth() : 0);
        boolean urgentNow = urgentNestExit(actor);
        boolean sleepingNow = present && blocker instanceof YukkuriEntity y && y.life().isSleeping();
        boolean wakeableNow = present && blocker instanceof YukkuriEntity y && canWakeForNestExit(y, urgentNow);
        boolean ableNow = present && blocker instanceof YukkuriEntity y && canGiveWay(y);
        if (YieldRule.nestExitRefusalLifted(baseLifted, true, urgentNow, d.blockerSleeping(), sleepingNow,
                d.blockerWakeable(), wakeableNow, d.blockerAble(), ableNow)) {
            declined = null;
            declinedTold = false;
            return false;
        }
        return true;
    }
    private boolean declines(Vec3 walk) {
        var d = declined;
        if (d == null) return false;
        if (d.blockedNest() != null && mob instanceof YukkuriEntity actor) {
            var leaving = NestDoorway.leaving(actor);
            if (leaving == null || !leaving.getBlockPos().equals(d.blockedNest())) {
                declined = null;
                declinedTold = false;
                return false;
            }
            if (NestDoorway.at(actor, walk) == leaving) return false;
            return declinesNestExit(actor, leaving);
        }
        if (walk.subtract(d.errand()).multiply(1, 0, 1).lengthSqr() > 4) return false;
        var blocker = level.getEntity(d.blocker());
        // One it now comes to is where the walk goes, not what holds it up; the refusal stands for its other errands.
        if (comeTogether((YukkuriEntity) mob, blocker)) return false;
        boolean present = blocker != null;
        double moved = present ? blocker.position().distanceTo(d.at()) : Double.POSITIVE_INFINITY;
        if (YieldRule.refusalLifted(present, present && blocker.isAlive(), moved,
                present ? blocker.getBbWidth() + mob.getBbWidth() : 0)) {
            declined = null;
            declinedTold = false;
            return false;
        }
        return true;
    }

    /** The yielder is back on its own walk: vanilla's stuck clocks forget the time spent giving way and the route is rebuilt from where it stands. */
    void resumed() {
        timeoutCachedNode = Vec3i.ZERO; timeoutTimer = 0; timeoutLimit = 0; lastTimeoutCheck = level.getGameTime();
        resetBlock();
        if (path != null && !path.isDone()) recomputePath();
    }

    /** The walk is about {@code other}: it stands at the walk's goal (to be fed, met, carried), so the two are not meeting head-on by chance. */
    boolean walksTo(YukkuriEntity other) {
        return aimed != null && partner(footprint(other), goal(aimed), Occupancy.foot(mob.getBbWidth()));
    }

    /** Where the walk is stepping to right now; null when it takes no step. */
    Vec3 aimed() { return level.getGameTime() - steerTick <= 2 ? aimed : null; }

    /** Where the walk's last step heads (unit, level), or the way it is moving; null when it does neither. */
    Vec3 heading() {
        Vec3 to = aimed() != null ? aimed().subtract(mob.position()) : mob.getDeltaMovement();
        double length = Math.hypot(to.x, to.z);
        return length < .02 ? null : new Vec3(to.x / length, 0, to.z / length);
    }

    /**
     * True while this walker holds still for {@link #waitFor}: the yielder always (it drives itself); a waiter once the body ahead on
     * its line is closer than HOLD, until that body leaves the line or is farther than RELEASE (one stop, not stop and go).
     */
    private boolean holds(YukkuriEntity walker) {
        if (yielding()) return true;
        if (waitFor == null) return false;
        var pass = waitedYield();
        if (pass == null) {
            waitFor(null);
            return false;
        }
        // Only a yielder standing still on the way is walked into: one walking away or settled at its place is no reason to stop (a keeper
        // that then does not come is judged by the encounter).
        if (!pass.yielderStill()) { holding = false; return false; }
        var other = pass.yielder();
        Vec3 heading = heading(), offset = other.position().subtract(walker.position()).multiply(1, 0, 1);
        double along = heading == null ? 0 : offset.dot(heading);
        double side = heading == null ? 0 : Math.abs(offset.subtract(heading.scale(along)).length());
        boolean inLine = along > 0 && side < Passage.halfWidth(walker, right(heading)) + Passage.halfWidth(other, right(heading)) + .05;
        boolean was = holding;
        holding = inLine && along - Passage.halfWidth(walker, heading) - Passage.halfWidth(other, heading) < (holding ? Encounter.RELEASE : Encounter.HOLD);
        if (holding && !was && encounter != null) encounter.holdStarted();
        return holding;
    }

    /** The surface approach names the exact point its walk ends at and, for contact walks, the peer it approaches. */
    public void heading(Vec3 at) { heading(at, null); }

    public void heading(Vec3 at, Entity peer) {
        goal = at; goalTick = level.getGameTime();
        contactPeer = peer == null ? null : peer.getUUID();
    }

    /** The point the walk ends at: the surface approach's goal, else the route's target, else where this step heads. */
    private Vec3 goal(Vec3 to) {
        return level.getGameTime() - goalTick <= 2 ? goal : path != null && !path.isDone() ? Vec3.atBottomCenterOf(path.getTarget()) : to;
    }

    /** Only the named peer of a contact walk is exempt from steering; a body standing in a non-contact goal cell is an obstacle. */
    private boolean partner(Obstacle o, Vec3 goal, double clear) {
        return !o.solid() && contactPeer != null && contactPeer.equals(o.entity().getUUID()) && o.box().gap(goal.x, goal.z) < clear + CONTACT;
    }

    /** True while {@code other} is the yielder we wait for and it is still actively clearing out of the way (not yet settled in WATCH). */
    private boolean clearingForUs(Entity other) {
        if (other != waitFor) return false;
        var pass = waitedYield();
        return pass != null && pass.yielderClearing();
    }

    /** What a search plans round: hats, standing bodies but the goal's partner, and the blockers it was held up by lately (solid). */
    private List<Footing> planned(Set<BlockPos> targets) {
        solidPlanned = 0;
        if (!(mob instanceof YukkuriEntity walker)) return List.of();
        var area = new AABB(mob.blockPosition());
        for (var target : targets) area = area.minmax(new AABB(target));
        if (area.getXsize() > PLAN_SPAN || area.getZsize() > PLAN_SPAN) area = mob.getBoundingBox().inflate(PLAN_SPAN / 2.0);
        Vec3 at = mob.position(), end = planGoal != null ? planGoal : Vec3.atBottomCenterOf(targets.iterator().next());
        double clear = Occupancy.foot(mob.getBbWidth());
        var out = new ArrayList<Footing>();
        for (var o : obstacles(walker, area.inflate(2), Double.NaN, false, end))
            if (o.solid() || !moving(o.entity()) && !partner(o, end, clear) && !clearingForUs(o.entity())) footing(out, o, o.solid(), at, end, clear);
        long now = level.getGameTime();
        blockers.values().removeIf(s -> s.until() <= now);
        for (var s : blockers.values()) footing(out, s.obstacle(), true, at, end, clear);
        return out;
    }

    /** Kept clear by no more than the start and the goal leave it ({@link Detour#room}): a walker pressed against it is not sealed in and a
     *  stand beside it is reached; one the start or the goal lies inside does not count (the hat a walk boards, a blocker it overlaps). */
    private void footing(List<Footing> out, Obstacle o, boolean solid, Vec3 at, Vec3 end, double clear) {
        double room = Detour.room(o.box(), at.x, at.z, end.x, end.z, clear);
        if (room < 0) return;
        out.add(new Footing(o.box(), o.y(), solid, room));
        if (solid) solidPlanned++;
    }

    /** Where to head now on the way to {@code to}: past the first footprint the straight line crosses, on the side kept ({@link Detour});
     *  null when no way round is in sight (a planned route must find one). {@code moving}: the step is being taken (it keeps the side,
     *  holds still while giving way and counts for the stall watch); otherwise only a look, with {@code to} as the goal. */
    public Vec3 aim(Vec3 to, boolean moving) { return aim(to, moving, List.of()); }

    private Vec3 aim(Vec3 to, boolean moving, List<Detour.Box> walls) {
        return aim(to, moving, walls, true);
    }

    private Vec3 aim(Vec3 to, boolean moving, List<Detour.Box> walls, boolean checkHolds) {
        if (!(mob instanceof YukkuriEntity walker)) return to;
        var at = mob.position();
        long now = level.getGameTime();
        if (moving) {
            steerTick = now; aimed = to; way = at.distanceTo(to);
            if (checkHolds && holds(walker)) return at;
        }
        double clear = Occupancy.foot(mob.getBbWidth());
        var boxes = footprints(walker, moving ? goal(to) : to, walls);
        if (boxes.isEmpty()) return to;
        var turn = !walls.isEmpty() ? Detour.through(at.x, at.z, to.x, to.z, clear, boxes)
                : Detour.steer(at.x, at.z, to.x, to.z, clear, boxes, turnId, now - turnTick <= KEEP_TICKS ? turnSide : 0);
        if (turn.shut()) return null;
        if (turn.side() == 0) return to;
        if (moving) {
            way = turn.way();
            var obstacle = level.getEntity((int) turn.id());
            if ((turn.id() != turnId || turn.side() != turnSide) && obstacle instanceof Entity e) {
                int suppressed = GameplayLog.admit(mob, "move", "detour", 100);
                if (suppressed >= 0) GameplayLog.limitedEvent(mob, "move", suppressed, "walking round {} {} #{} side={} at={} to={}",
                        kind(e), e.getUUID(), e.getId(), turn.side(), GameplayLog.at(at), GameplayLog.at(to));
            }
            turnId = turn.id(); turnSide = turn.side(); turnTick = now;
            // Ask an idle body in our way to step aside right away instead of rubbing round it for a whole stall window.
            if (obstacle instanceof YukkuriEntity) askWay(to);
        }
        return new Vec3(turn.x(), to.y, turn.z());
    }

    /** Everything round this walker that a step on the way to {@code end} heads round, and {@code walls}. */
    private List<Detour.Box> footprints(YukkuriEntity walker, Vec3 end, List<Detour.Box> walls) {
        double clear = Occupancy.foot(walker.getBbWidth());
        var boxes = new ArrayList<>(walls);
        for (var e : near()) {
            if (!meets(walker, e, walker.getY(), null) || clearingForUs(e)) continue;
            // Two yukkuri walking settle who goes first; a person goes its own way, so it is walked round moving or not.
            var o = berth(walker, e, end);
            if (o.solid() || (person(e) || !moving(e)) && !partner(o, end, clear)) boxes.add(o.box());
        }
        return boxes;
    }

    /** A direct steer stalled against a footprint just now: the surface approach then plans a route round it. */
    public boolean takeStall() { boolean recent = level.getGameTime() - stallTick <= 2; stallTick = -1000; return recent; }

    /** The way left to {@code to} by the turn just taken (a walk's honest metric while it steers round a footprint), or NaN when it is not being steered there. */
    public double way(Vec3 to) { return aimed != null && aimed.distanceToSqr(to) < 1e-6 && level.getGameTime() - steerTick <= 2 ? way : Double.NaN; }

    /** The rounds {@link #watch} spends on one body in the way: ask it to move, plan round it, settle the pair. */
    private static final int PASS_ROUNDS = 3;
    /** Whether this walker is giving way or getting round a body in its way: an {@link Encounter} or the rounds of {@link #watch}.
     *  A walk does not count that time as standing still. The count belongs to the walk, not to its route: a new route is one of the rounds. */
    public boolean passing() {
        return encounter != null || yielding() || bedWake != null || waitingForBedBlocker()
                || blockedWindows > 0 && blockedWindows <= PASS_ROUNDS;
    }

    private static String kind(Entity e) {
        return e instanceof PlacedHatEntity ? "hat" : e instanceof RemainsEntity ? "remains" : e instanceof YukkuriEntity ? "yukkuri" : "person";
    }

    private void resetBlock() { sample = null; blockedWindows = 0; }

    /**
     * Samples progress every WINDOW ticks while walking (a path or a direct steer); only a walker held up by a footprint ahead
     * escalates, so nothing runs per tick. A body walking into it is an {@link Encounter}, decided once; otherwise the round is: ask the
     * idle ones ahead to move, when none does plan round the one in the way (solid SOLID_TICKS), then {@link Encounter#settle} the pair
     * (one turns round and goes elsewhere, dropping the walk), else wait, and plan again once the mark lapses.
     */
    private void watch(YukkuriEntity animal) {
        long now = animal.level().getGameTime();
        boolean walking = path != null && !path.isDone() || now - steerTick <= 2;
        if (!walking || encounter != null || !animal.onGround() || animal.isPassenger() || animal.isCommandPlaying()) {
            resetBlock();
            return;
        }
        if (sample != null && now - sampleTick < WINDOW) return;
        // A route can be held before move control issues its next steer. Do not sample a stale aim from the previous route.
        Vec3 target = now - steerTick <= 2 ? aimed : path.getNextEntityPos(animal), was = sample, aim = sampleAim;
        double steered = way(target), left = Double.isNaN(steered) ? animal.position().distanceTo(target) : steered, leftThen = sampleLeft;
        sample = animal.position(); sampleAim = target; sampleLeft = left; sampleTick = now;
        if (was == null) return;
        // Toward the same point only coming closer counts: neighbours can shove a held-up body to and fro.
        double moved = target.equals(aim) ? leftThen - left : sample.subtract(was).horizontalDistance();
        if (moved >= gait(animal) * WINDOW / 2) {
            blockedWindows = 0;
            return;
        }
        if (animal.position().distanceTo(target) < ARRIVING) {
            askWay(target);
            blockedWindows = 0;
            return;
        }
        Vec3 heading = new Vec3(target.x - animal.getX(), 0, target.z - animal.getZ()).normalize();
        var blocker = blocker(animal, heading, now, goal(target));
        if (blocker == null) { blockedWindows = 0; return; }
        // Getting on by shoving a body along: an idle one goes aside on its own feet, and nothing else needs doing.
        if (moved >= (animal.isCrawling() ? .02 : .12)) { blockedWindows = 0; askWay(target); return; }
        int stage = ++blockedWindows;
        var other = blocker.entity();
        // Two bodies walking into each other are one encounter, decided once (a pair in contact before the scan saw it starts here).
        if (other instanceof YukkuriEntity peer && moving(other) && Encounter.consider(this, animal, peer)) return;
        var round = blockers.get(blocker.box().id());
        String action;
        boolean[] otherYielded = new boolean[1];
        boolean anyYields = askWay(target, other, otherYielded);
        if (otherYielded[0]) action = "blocker_yields";
        else if (anyYields && round == null) action = "waiting";
        else if (round == null || round.until() <= now) action = replan(blocker, now) ? "replanned" : "no_alternative";
        else action = other instanceof YukkuriEntity body && Encounter.settle(this, animal, body) ? "locked" : "waiting";
        int suppressed = GameplayLog.admit(animal, "move", "body_block_" + action, 100);
        if (suppressed >= 0) GameplayLog.limitedEvent(animal, "move", suppressed,
                "blocked by {} {} #{} action={} window={} to={}", kind(other), other.getUUID(), other.getId(), action, stage, GameplayLog.at(target));
    }

    /** What holds the walker up: the footprint it was turning round, if still touching, else the nearest touching one ahead; never a body it is meeting. */
    private Obstacle blocker(YukkuriEntity animal, Vec3 heading, long now, Vec3 end) {
        double clear = Occupancy.foot(animal.getBbWidth()), nearest = Double.MAX_VALUE;
        boolean straight = path == null || path.isDone();
        Obstacle best = null, beside = null;
        double besideGap = clear + .1;
        for (var e : near()) {
            if (!meets(animal, e, animal.getY(), end) || e instanceof YukkuriEntity other && animal.careApproach().cooperatingWith(other)) continue;
            var o = footprint(e);
            // The last straight steps to a partner end against it.
            if (straight && partner(o, end, clear)) continue;
            var b = o.box();
            double gap = b.gap(animal.getX(), animal.getZ());
            boolean ahead = gap < 0 || b.id() == turnId && now - turnTick <= WINDOW
                    || (b.x() - animal.getX()) * heading.x + (b.z() - animal.getZ()) * heading.z > 0;
            if (gap <= clear + .1 && ahead && gap < nearest) { best = o; nearest = gap; }
            // The first node of a detour may turn away without clearing the same touching peer.
            // Continue that round only if no new obstacle ahead explains the stall.
            if (!ahead && gap <= besideGap && e instanceof YukkuriEntity peer && !walksTo(peer)
                    && path != null && !path.isDone() && path.getNextNodeIndex() == 0) {
                var mark = blockers.get(b.id());
                if (mark != null && mark.until() > now) { beside = o; besideGap = gap; }
            }
        }
        return best != null ? best : beside;
    }

    /** Marks the blocker solid for a while and plans round it: false when no other route reaches. A direct steer leaves the route to the surface approach. */
    private boolean replan(Obstacle blocker, long now) {
        blockers.values().removeIf(s -> s.until() <= now);
        if (blockers.size() >= SOLID_MAX) return false;
        blockers.put(blocker.box().id(), new Blocker(new Obstacle(blocker.entity(), blocker.box(), blocker.y(), true), now + SOLID_TICKS));
        if (path == null || path.isDone()) { stallTick = now; return true; }
        BlockPos target = getTargetPos();
        if (target == null) return false;
        var detour = rebuildPath(target);
        boolean round = detour != null && detour.canReach() && !detour.sameAs(path)
                && (!retreating || SurfaceApproach.safeRetreatPath((YukkuriEntity)mob,detour,null))
                && moveTo(detour, speedModifier, retreating, null);
        // A person soon walks on: where there is no way round it, the way it stands in is not closed for that.
        if (!round && person(blocker.entity())) blockers.remove(blocker.box().id());
        return round;
    }

    private static Vec3 right(Vec3 heading) { return new Vec3(-heading.z, 0, heading.x); }
    /** Ticks a finished (or roomless) give-way is not repeated: a pass gets one step, and a walker still blocked later is asked again. */
    private static final int REASK_TICKS = 40;
    private static final int MAX_YIELD_NOTICE = 3;
    /** How near (blocks, centre to centre) the walker stands when it asks, and how near it stays while the asked body makes room. */
    private static final double ASK_RANGE = 1.75, PASSAGE_RANGE = 4;
    /** A person is noticed this far out, so a body can turn first and take its whole step before the person arrives. */
    private static final double PERSON_PASSAGE_RANGE = 8;
    /** A person gets one small sidestep, never a walk round them: the far-side fallback would cross their line. */
    private static final double GIVE_WAY_STEP = 1.5;
    private record PlayerPosition(Level level, Vec3 position, Vec3 pace) {}
    private static final Map<ServerPlayer, PlayerPosition> PLAYER_POSITIONS = new WeakHashMap<>();
    private static final class Yield {
        final UUID walker;
        final Vec3 start;
        /** Its way off the line, the stand last; empty when it keeps its place. */
        List<Vec3> legs;
        final long began;
        final int notice, limit;
        /** A person came near and asked nothing, not a walker held up: noticed from farther off, and answered by awe. */
        final boolean person;
        /** Asked to step out or clear a nest doorway: forage urges must not abort stepping through the door. */
        final boolean nestExit;
        /** This body's awe of the person, or its eagerness to clear a peer's line. */
        final double deference;
        /** The walker's way at the ask (a unit vector), and whether it has since gone by the place this body stood in. */
        final Vec3 heading;
        boolean stepped, done, passed;
        int leg;
        Vec3 legFrom, last;
        double maxStep;

        Yield(UUID walker, Vec3 start, List<Vec3> legs, long began, int notice, int limit, boolean person, boolean nestExit, double deference, Vec3 heading) {
            this.walker = walker;
            this.start = legFrom = start;
            this.legs = legs;
            this.began = began;
            this.notice = notice;
            this.limit = limit;
            this.person = person;
            this.nestExit = nestExit;
            this.deference = deference;
            this.heading = heading;
            this.done = legs.isEmpty();
        }
    }
    private Yield passage;

    /** What it did when a person came walking at it: it stepped aside, or kept its place. */
    private record Encountered(UUID person, long at, boolean stepped) {}
    private Encountered encountered;

    /** Whether this body has stepped aside for that person since then; null when it was not in the way. */
    public static Boolean madeWay(YukkuriEntity body, Entity person, long since) {
        return body.directNavigation() instanceof YukkuriGroundNavigation nav && nav.encountered != null && nav.encountered.at >= since
                && nav.encountered.person.equals(person.getUUID()) ? nav.encountered.stepped : null;
    }

    /** Whether this body is stepping aside for {@code walker} now, as it was asked. */
    boolean makingRoomFor(YukkuriEntity walker) { return passage != null && !passage.done && passage.walker.equals(walker.getUUID()); }
    /** Whether this body has stepped aside for {@code walker}, which has not gone on yet. */
    boolean madeRoomFor(YukkuriEntity walker) { return passage != null && passage.done && passage.stepped && !passage.passed && passage.walker.equals(walker.getUUID()); }

    /** The server player moves via packets. Sample actual positions instead of using server velocity. */
    public static void playerPassage(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || (player.tickCount & 1) != 0) return;
        var before = PLAYER_POSITIONS.get(player);
        boolean walks = before != null && before.level() == player.level();
        var pace = walks ? player.position().subtract(before.position()).multiply(.5, 0, .5) : Vec3.ZERO;
        PLAYER_POSITIONS.put(player, new PlayerPosition(player.level(), player.position(), pace.lengthSqr() > 1 ? Vec3.ZERO : pace));
        if (walks && !player.isSpectator() && !player.getAbilities().flying) noticePassage(player, before.position(), 2);
    }

    /** A moving player or resident asks the first idle body across their line to step aside. */
    public static void noticePassage(LivingEntity walker, Vec3 before) {
        noticePassage(walker, before, 1);
    }

    private static void noticePassage(LivingEntity walker, Vec3 before, int ticks) {
        if (!walker.onGround() || walker.isPassenger() || walker.isInWater() || walker.hurtTime > 0) return;
        var travel = walker.position().subtract(before).multiply(1, 0, 1);
        if (travel.lengthSqr() < .001 || travel.lengthSqr() > 1 || Math.abs(walker.getY() - before.y) > .5) return;
        var heading = travel.normalize();
        var area = walker.getBoundingBox().move(before.subtract(walker.position()))
                .expandTowards(walker.position().subtract(before).add(heading.scale(PERSON_PASSAGE_RANGE))).inflate(.6, 0, .6);
        double pace = travel.length() / ticks;
        var blockers = walker.level().getEntitiesOfClass(YukkuriEntity.class, area,
                y -> Senses.sees(y, walker) && idleForPassage(y) && !y.social().contactWith(walker));
        blockers.sort(Comparator.comparingDouble(walker::distanceToSqr));
        for (var y : blockers) if (giveWay(y, walker, heading, pace, true)) return;
    }

    private static boolean idleForPassage(YukkuriEntity body) {
        return body.getNavigation().isDone() && !body.getMoveControl().hasWanted() && body.motor().current() == null
                && !body.playLife().active() && !body.dailyLife().active() && !body.expedition().openingBeat();
    }

    /** Its feet are its own: a leash, a carry or an order to stay keeps it where it is. */
    private static boolean canGiveWay(YukkuriEntity body) {
        return body.isAlive() && !body.inert() && !body.isCommandPlaying() && !body.operations().active()
                && !body.life().isSleeping() && body.nudgeable() && Encounter.canYield(body) && !body.pet().busy()
                && body.pet().care().commands().current() != CommandMath.Command.STAY
                && body.pet().care().commands().current() != CommandMath.Command.POINT
                && !body.life().holdingPaperCover() && !(body.life().restingInPlainGap() && body.life().temperature().cold())
                && !body.life().protectsStep() && !body.pairedContact() && body.woundComfort().embraceClip() == null
                && !body.component(YukkuriComponents.FAREWELL).acting()
                && !body.family().laboring() && !body.family().birthDuty() && !body.family().awaitingLanding()
                && !body.childhood().needsCare()
                && !(body.directNavigation() instanceof YukkuriGroundNavigation g && g.bedWake != null);
    }

    /** Everybody idle on the stretch this walker is about to take steps aside, but not a body it walks to or acts with, nor one that just
     *  answered its wake by keeping its place. True while one of them does. */
    public boolean askWay(Vec3 toward) {
        return askWay(toward, null, null);
    }

    private boolean askWay(Vec3 toward, Entity watched, boolean[] watchedYielded) {
        var walker = (YukkuriEntity) mob;
        boolean gives = false;
        for (var e : near())
            if (e instanceof YukkuriEntity other && !other.getUUID().equals(contactPeer) && !walker.careApproach().cooperatingWith(other)
                    && !other.life().holdsPlaceAgainst(walker)) {
                boolean yielded = giveWay(other, walker, toward);
                if (e == watched && watchedYielded != null) watchedYielded[0] = yielded;
                gives |= yielded;
            }
        return gives;
    }

    /** {@code blocker} is asked to leave {@code walker} its way {@code toward} the next point: the one way anybody is sent aside. True while it goes. */
    public static boolean giveWay(YukkuriEntity blocker, Entity walker, Vec3 toward) {
        return giveWay(blocker, walker, toward, false);
    }

    static boolean giveWay(YukkuriEntity blocker, Entity walker, Vec3 toward, boolean nestExit) {
        var line = toward.subtract(walker.position()).multiply(1, 0, 1);
        if (line.lengthSqr() < 1e-6 || blocker.distanceToSqr(walker) > ASK_RANGE * ASK_RANGE) return false;
        var heading = line.normalize();
        var offset = blocker.position().subtract(walker.position());
        // Standing beyond the point the walk goes to next, on another floor or behind a wall it is not in the way.
        return offset.dot(heading) < line.length() + Passage.halfWidth(blocker, heading) + Passage.halfWidth(walker, heading)
                && Math.abs(offset.y) < 1 && blocker.hasLineOfSight(walker) && giveWay(blocker, walker, heading, 0, false, nestExit);
    }

    private static boolean giveWay(YukkuriEntity blocker, Entity walker, Vec3 heading, double walkerPace, boolean person) {
        return giveWay(blocker, walker, heading, walkerPace, person, false);
    }

    private static boolean giveWay(YukkuriEntity blocker, Entity walker, Vec3 heading, double walkerPace, boolean person, boolean nestExit) {
        if (!(blocker.directNavigation() instanceof YukkuriGroundNavigation nav) || !(blocker.level() instanceof ServerLevel)) return false;
        // Nobody makes way for one that is coming to it: it keeps its place or turns to it.
        if (comeTogether(blocker, walker)) return false;
        // A step in progress is the walker's alone; a finished one (or one that found no room) is not asked again for
        // REASK_TICKS, so one pass gets one sidestep and no walker can repeat an ask another walker already made.
        if (nav.passage != null && !nav.passage.done) return nav.passage.walker.equals(walker.getUUID());
        boolean defer = !person && walker instanceof YukkuriEntity p && Encounter.parentOnErrand(p, blocker)
                && blocker.motor().current() == null && !blocker.careApproach().hasIncoming();
        if (!canGiveWay(blocker) || !defer && !idleForPassage(blocker)
                || nav.passage != null && blocker.level().getGameTime() - nav.passage.began < REASK_TICKS) return false;
        var side = right(heading);
        var offset = blocker.position().subtract(walker.position());
        double width = Passage.halfWidth(blocker, side) + Passage.halfWidth(walker, side);
        double lateral = Math.abs(offset.dot(side)), ahead = offset.dot(heading);
        var blockerBed = person ? null : NestDoorway.leaving(blocker);
        // A body asked in words is in the way only while it overlaps that way: one already clear of it would answer with a step of a
        // few hundredths that opens nothing. A person's approach keeps a margin round itself. When exitBed already proved every doorway
        // stand is shut, a blocker inside the nest still counts even if only clearance separates it from the exit line; outside ones only get Passage.MARGIN.
        if (ahead < -.1 || lateral >= width + (person || nestExit ? Passage.MARGIN : 0) && !(nestExit && blockerBed != null)) return false;
        double deference = person ? SocialDisposition.humanAwe(blocker, walker, blocker.life().personality().relation(walker.getUUID()))
                : Encounter.eagerness(blocker);
        double pace = gait(blocker);
        int notice = (int)Math.round(MAX_YIELD_NOTICE * (1 - deference)), turn = (int)Math.ceil(180 / BodyAbility.of(blocker).turnRate());
        if (person) {
            // Allow the whole turn and step before the front edges meet, including the two-tick player sampling interval. Asked inside the
            // passage it will be held to, with a block to spare at the near end.
            double lead = width + walkerPace * (notice + turn + Math.ceil((width + Encounter.margin(blocker) - lateral) / pace) + 2);
            if (ahead > Math.min(lead, PERSON_PASSAGE_RANGE - 1)) return false;
            // Only awe moves a body aside for a person: the owner's rule, or its own fear of that person. A bold body that
            // holds neither keeps its place (and the refused pass is not asked again every tick).
            var conscience = blocker.pet().conscience();
            if (conscience.binds(HouseRule.GIVE_WAY)) {
                var choice = conscience.tempted(HouseRule.GIVE_WAY, 1 - deference, 1);
                if (choice != RulesMath.Choice.HOLD) {
                    if (choice == RulesMath.Choice.BREAK) conscience.breach(HouseRule.GIVE_WAY);
                    refuse(nav, blocker, walker, deference, "rule", choice);
                    return false;
                }
            } else if (deference < SocialDisposition.GIVE_WAY_AWE) {
                refuse(nav, blocker, walker, deference, "awe", null);
                return false;
            }
        }
        var start = blocker.position();
        var legs = blockerBed != null ? nestExitLegs(blocker, blockerBed, walker, heading)
                : Encounter.offLine(blocker, heading, walker, !person);
        if (person && !legs.isEmpty() && legs.getLast().distanceTo(start) > GIVE_WAY_STEP) legs = List.of();
        double length = 0;
        for (int i = 0; i < legs.size(); i++) length += legs.get(i).distanceTo(i == 0 ? start : legs.get(i - 1));
        if (!legs.isEmpty()) {
            if (!blocker.activeGoalLook()) blocker.lookAtAddress(walker);
            String lookReason = person
                    ? (blocker.pet().ownedBy(walker.getUUID())
                            || blocker.life().personality().relation(walker.getUUID()).closeness() >= BondLevels.TRUST_AT_20
                            ? "known_near" : "stranger_near")
                    : (walker instanceof YukkuriEntity y && Bonds.careOrMate(blocker, y) ? "peer_known" : "peer_stranger");
            var lookFacts = Facts.of("").band(deference > .5 ? "deferent" : "plain")
                    .reason(lookReason).phase("looked")
                    .tone(SocialDisposition.tone(blocker, walker));
            String face = Performances.face("fear.give_way_notice", lookFacts);
            // A body a peer has just woken already showed how it takes it: no second, startled-looking notice over its answer.
            boolean shown = !blocker.life().wokenByPeer() && !blocker.hasReaction() && Performances.play(blocker, "fear.give_way_notice", lookFacts);
            if (shown) blocker.beat("give_way_notice", "");
            GameplayLog.event(blocker, "move", "action=give_way_notice walker={} walker_type={} beat=notice face={} line=none person={} deference={}",
                    walker.getUUID(), walker.getType(), shown ? face : "none", person, deference);
        }
        // A hurt or heavy body walks its step slower; the cap ends only a step that cannot finish.
        int limit = (int)Math.ceil(notice + turn + 2 * length / pace) + 20;
        nav.passage = new Yield(walker.getUUID(), start, legs, blocker.level().getGameTime(), notice, limit, person, nestExit, deference, heading);
        if (legs.isEmpty()) return false;
        if (person) nav.encountered = new Encountered(walker.getUUID(), blocker.level().getGameTime(), true);
        // Its place is no wall in the walker's plans any more.
        if (walker instanceof YukkuriEntity y && y.directNavigation() instanceof YukkuriGroundNavigation own) own.blockers.remove((long) blocker.getId());
        return true;
    }

    /** A body inside a nest leaves through a free doorway stand and then steps aside off {@code walker}'s exit line, or on out past
     *  the doorway: it never settles in a doorway that lies on that line, which is where the walker is going. */
    private static List<Vec3> nestExitLegs(YukkuriEntity blocker, CareBlockEntity blockerBed, Entity walker, Vec3 heading) {
        if (!(blocker.directNavigation() instanceof YukkuriGroundNavigation bnav)) return List.of();
        var rim = NestDoorway.rim(blocker, blockerBed);
        var side = right(heading);
        double needed = Passage.halfWidth(blocker, side) + Passage.halfWidth(walker, side);
        double clear = needed + Encounter.margin(blocker);
        for (var door : NestDoorway.stands(blocker, blockerBed, blocker.position())) {
            if (Encounter.occupied(blocker, door) || bnav.aim(door, false, rim) == null) continue;
            double lat = door.subtract(walker.position()).multiply(1, 0, 1).dot(side);
            double firstSign = lat >= 0 ? 1 : -1;
            for (double step : new double[]{Math.max(.6, clear), .9, 1.3, 1.7}) {
                for (double sign : new double[]{firstSign, -firstSign}) {
                    var floor = SurfaceApproach.restingFloor(blocker, door.add(side.scale(sign * step)));
                    if (floor != null && Encounter.standFree(blocker, door, floor) && !crowds(blocker, floor, walker)
                            && Math.abs(floor.subtract(walker.position()).multiply(1, 0, 1).dot(side)) >= needed) {
                        return List.of(door, floor);
                    }
                }
            }
            var out = door.subtract(Vec3.atBottomCenterOf(blockerBed.getBlockPos())).multiply(1, 0, 1).normalize();
            for (double step : new double[]{Math.max(.6, clear), 1.3, 1.7}) {
                var floor = SurfaceApproach.restingFloor(blocker, door.add(out.scale(step)));
                if (floor != null && Encounter.standFree(blocker, door, floor) && !crowds(blocker, floor, walker)) return List.of(door, floor);
            }
            if (Math.abs(lat) >= needed) return List.of(door);
        }
        return List.of();
    }

    /** The two are on their way to each other (a comforting, a search): neither is in the other's way. */
    private static boolean comeTogether(YukkuriEntity body, Entity other) {
        return other instanceof YukkuriEntity y && (body.family().comingTogether(y) || body.expedition().with(y));
    }

    /** Blocks a tick of the body's ordinary walk, or its crawl when weak or burned (a tenth of the walk attribute). */
    private static double gait(YukkuriEntity body) {
        return body.crawler() ? body.crawlSpeed() : BodyAbility.of(body).walkSpeed() * BodyAbility.carrying(body);
    }

    /** A person was noticed but does not awe this body (or the pet chose not to obey): no step, and the pass is remembered. */
    private static void refuse(YukkuriGroundNavigation nav, YukkuriEntity body, Entity walker, double deference,
                               String cause, RulesMath.Choice choice) {
        nav.passage = new Yield(walker.getUUID(), body.position(), List.of(), body.level().getGameTime(), 0, 0, true, false, deference, Vec3.ZERO);
        nav.encountered = new Encountered(walker.getUUID(), body.level().getGameTime(), false);
        if ("awe".equals(cause) && SocialDisposition.disposition(body, walker).insolence() >= .38) {
            String tone = SocialDisposition.tone(body, walker);
            Performances.play(body, "anger.territory_warn", Facts.of("person_insolent_stand").to(walker)
                    .reason("insolent_stand").phase("draw_back").tone(tone));
        }
        GameplayLog.event(body, "move", "action=give_way_refused walker={} walker_type={} beat=refused face=none line=none cause={} choice={} deference={}",
                walker.getUUID(), walker.getType(), cause, choice == null ? "none" : choice, deference);
    }

    /** The step aside in hand: once asked for it is finished, and a walk of the body's own waits for it. True while it has the body. */
    private boolean tickPassage(YukkuriEntity body) {
        if (!(level instanceof ServerLevel server)) return false;
        var walker = server.getEntity(passage.walker);
        double range = passage.person ? PERSON_PASSAGE_RANGE : PASSAGE_RANGE;
        if (walker == null || !walker.isAlive() || body.distanceToSqr(walker) > range * range) {
            passage = null;
            return false;
        }
        if (walker.position().subtract(passage.start).dot(passage.heading)
                > Passage.halfWidth(body, passage.heading) + Passage.halfWidth(walker, passage.heading)) passage.passed = true;
        if (passage.done) return false;
        long elapsed = level.getGameTime() - passage.began;
        var act = body.motor().current();
        var held = body.drive().held();
        // Only an urgent act of its own takes the body from its step (forage never aborts clearing a nest doorway it must exit too), or the walker turning out to come to it.
        boolean urgentAbort = (act != null || !isDone()) && held != null && held.tier() != Tier.ORDINARY
                && (!passage.nestExit || held.tier() == Tier.CONTROL || !"forage".equals(held.desire().domain())
                        || body.isPanicking() || body.isOnFire() || body.inHostileWater());
        if (comeTogether(body, walker) || !canGiveWay(body) || elapsed > passage.limit || urgentAbort)
            return endPassage();
        if (act != null && !(act instanceof Walk || act instanceof Face) || !body.onGround()) return true;
        if (elapsed < passage.notice) {
            Motor.waitOnFoot(body);
            return true;
        }
        var stand = passage.legs.get(passage.leg);
        var left = stand.subtract(body.position()).multiply(1, 0, 1);
        if (left.length() < .05 || left.dot(stand.subtract(passage.legFrom)) <= 0) {
            passage.legFrom = body.position();
            if (++passage.leg < passage.legs.size()) return true;
            if (passage.stepped) {
                var side = stand.subtract(passage.start).normalize();
                double distance = body.position().subtract(passage.start).dot(side);
                double gap = body.position().subtract(walker.position()).dot(side)
                        - Passage.halfWidth(body, side) - Passage.halfWidth(walker, side);
                GameplayLog.event(body, "move", "action=give_way_done walker={} distance={} gap={} max_step={} beat=done face=none line=none",
                        walker.getUUID(), distance, gap, passage.maxStep);
            }
            return endPassage();
        }
        var leaving = passage.leg == 0 ? NestDoorway.leaving(body) : null;
        if (leaving != null) {
            if (!SurfaceApproach.supported(body, stand) || Encounter.occupied(body, stand)) {
                passage.legs = nestExitLegs(body, leaving, walker, passage.heading);
                passage.leg = 0;
                passage.legFrom = body.position();
                return !passage.legs.isEmpty() || endPassage();
            }
        } else if (!Encounter.standFree(body, stand)) {
            // Somebody came to stand there: it goes to the next free place.
            passage.legs = Encounter.offLine(body, passage.heading, walker, !passage.person);
            passage.leg = 0;
            passage.legFrom = body.position();
            return !passage.legs.isEmpty() || endPassage();
        }
        // Actual per-tick travel while the step runs, so the log proves there was no slide.
        if (passage.last != null)
            passage.maxStep = Math.max(passage.maxStep, passage.last.subtract(body.position()).multiply(1, 0, 1).length());
        passage.last = body.position();
        boolean shortStep = Gait.isShortSideStep(left.lengthSqr());
        if (!shortStep && !body.activeGoalLook() && !body.holdingAddressLook() && left.lengthSqr() > 0.25 * 0.25) {
            if (body.getLookControl() instanceof YukkuriLookControl look) look.setIdleLookAt(stand.x, body.getEyeY(), stand.z);
            else body.getLookControl().setLookAt(stand.x, body.getEyeY(), stand.z);
        }
        if (leaving != null) bedStep(NestDoorway.rim(body, leaving), stand, 1, !shortStep, true);
        else if (shortStep) Motor.step(body, stand, 1, false);
        else Motor.step(body, stand, 1);
        if (!passage.stepped) {
            passage.stepped = true;
            GameplayLog.event(body, "move", "action=give_way walker={} walker_type={} beat=step face=none line=none stand={}",
                    walker.getUUID(), walker.getType(), GameplayLog.at(stand));
        }
        return true;
    }

    /** A walk that was waiting for the step goes on from where it ended. */
    private boolean endPassage() {
        passage.done = true;
        if (!isDone()) resumed();
        return false;
    }
}
