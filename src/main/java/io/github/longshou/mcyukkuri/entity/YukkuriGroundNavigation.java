package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.family.FamilyNest;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.motor.surface.BedContainer;
import io.github.longshou.mcyukkuri.motor.geom.Detour;
import io.github.longshou.mcyukkuri.motor.geom.NestApproach;
import io.github.longshou.mcyukkuri.motor.geom.YieldRule;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.rules.HouseRule;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath;
import io.github.longshou.mcyukkuri.settlement.GroupPits;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.WakeMath;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.WeatherReaction;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.NestDoorway;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.Passage;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Comparator;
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
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Dry-area routines may route around an exposed gap; hunger and danger can release the preference.
 * Placed hats and standing bodies are footprints ({@link Detour}): a search keeps the foot off a hat's brim and prefers to
 * miss standing bodies, never closer than the start and the goal leave them; every step heads round the first footprint on
 * the way, on the side it took. The body a walk's goal belongs to and bodies walking themselves are not steered round. A
 * walker held up by one plans round it (solid for a while), then gives way once (an idle blocker is asked to move), and plans again when
 * the mark lapses. Two bodies walking into each other are an {@link Encounter}, not a stall. Bodies never close the path finder for good.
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
    /** A blocker planned round, solid until {@code until}; {@code asked}: this round's give-way step is done. */
    private record Blocker(Obstacle obstacle, long until, boolean asked) {}
    /** The last stall sample, where the last step was aimed, the surface approach's exact goal, and the goal of a search running. */
    private Vec3 sample, sampleAim, aimed, goal, planGoal;
    private double sampleLeft;
    /** The entity this walk is explicitly approaching for contact (null for non-contact walks to a place/cover/food). */
    private UUID contactPeer;
    private boolean entityMove;
    private Vec3 observedGround; // Crossing observation only; never drives movement.
    /** The length of the way round to where the last step was aimed. */
    private double way;
    private long gaveUpAt = -1000;
    private long sampleTick, turnId, turnTick = -1000, steerTick = -1000, stallTick = -1000, goalTick = -1000, scanTick = -1000, encounterScan = -1000;
    private int blockedWindows, turnSide, solidPlanned;
    private final Map<Long, Blocker> blockers = new LinkedHashMap<>();
    /** The encounter this walker is in (as keeper or yielder), the body it waits for, and whether it holds for it now. */
    Encounter encounter;
    public boolean inEncounterWith(YukkuriEntity peer) { return encounter != null && encounter.involves(peer); }
    private Entity waitFor;
    private boolean holding;
    /** Back on its own walk after giving way, or newly off a planted face-off ({@link #armFaceFirst}): the body turns on the
     *  spot first ({@link #aim}); the ticks it has been turning. */
    private boolean faceFirst;
    private int faceFirstTicks;
    /** Set by {@link #armFaceFirst} when a planted stance (a contest face-off) ends; consumed by the very next fresh route
     *  within {@link #FACE_FIRST_ARM_WINDOW} ticks, so a stale arm never reaches an unrelated later walk. */
    private long faceFirstArmedAt = Long.MIN_VALUE;
    private static final int FACE_FIRST_ARM_WINDOW = 10;
    /** The body whose encounter with this one failed: not met again by encounter until their lines stop crossing. */
    Entity shunned;
    /** A walk given up for a body holding it up: not made again until the walk or that body changes ({@link #giveUp}). */
    private record Declined(Vec3 errand, int blocker, Vec3 at) {}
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
        if(!retreat){
            ((YukkuriEntity)mob).resumeTrip();
            // Only a route that was explicitly armed (just off a planted face-off) turns fully to its first heading before it
            // steps; an ordinary fresh route (a chase re-issue, a changed target) keeps walking exactly as before.
            if(faceFirstArmedAt!=Long.MIN_VALUE&&level.getGameTime()-faceFirstArmedAt<=FACE_FIRST_ARM_WINDOW){faceFirst=true;faceFirstTicks=0;}
            faceFirstArmedAt=Long.MIN_VALUE;
        }
        walkingTarget=requested.getTarget();walkingQuery=planned==null?query(0):planned;gaitCheckPos=null;gaitCheckTick=0;
        timeoutCachedNode=Vec3i.ZERO;timeoutTimer=0;timeoutLimit=0;lastTimeoutCheck=level.getGameTime();
        hasDelayedRecomputation=false;stalled=false;
        return true;
    }

    @Override public void stop(){
        leaveRoute();
        contactPeer=null;faceFirst=false;faceFirstTicks=0;faceFirstArmedAt=Long.MIN_VALUE;
    }

    /** A straight step takes over from the route in hand; the walk goes on, with the partner it walks to and the turn it starts with. */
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
            double pace = walker.isCrawling() ? walker.crawlSpeed() : BodyAbility.of(walker).walkSpeed() * BodyAbility.carrying(walker) * speedModifier;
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
        followingNode=path.getNextNodeIndex();
        try{super.followThePath();}finally{followingNode=-1;}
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
        var body = mob.getBoundingBox().move(from.subtract(mob.position())).deflate(1.0E-7);
        double half = body.getXsize() * .5;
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
            private boolean keepDry, keepHome;
            private List<BlockPos> avoidedPit;
            private final Long2ObjectOpenHashMap<PathType> pathTypes = new Long2ObjectOpenHashMap<>();
            @Override public void prepare(PathNavigationRegion region, Mob mob) {
                // PathFinder can return before done() if its start node is missing.
                pathTypes.clear();
                super.prepare(region, mob);
                keepDry = mob instanceof YukkuriEntity animal && WeatherReaction.keepDry(animal);
                keepHome = mob instanceof YukkuriEntity animal && TravelRange.keepBabyHome(animal)
                        && (planGoal == null || !TravelRange.toBed(animal, planGoal));
                setCanPassDoors(!(mob instanceof YukkuriEntity animal && TravelRange.staysBehindDoors(animal)));
                avoidedPit = mob instanceof YukkuriEntity animal ? GroupPits.avoidedCells(animal) : List.of();
            }
            @Override public void done() {
                pathTypes.clear();
                super.done();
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
                if (type == PathType.DOOR_OPEN && GroundDoorway.at(mob, x, y, z) == null) return PathType.BLOCKED;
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
                return type;
            }
            @Override public int getNeighbors(Node[] neighbors,Node node){
                int count=super.getNeighbors(neighbors,node);
                var from=new Vec3(node.x+entityWidth*.5,node.y,node.z+entityDepth*.5);
                // An actor already in the dip can walk across its floor to an exit; a route outside cannot enter.
                boolean outsidePit = !avoidedPit.isEmpty() && !GroupPits.inCells(avoidedPit, BlockPos.containing(from));
                int kept=0;
                for(int i=0;i<count;i++){
                    var next=neighbors[i];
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
            if (passage != null) tickPassage(actor);
            if(observedGround!=null&&actor.onGround()&&!actor.isPassenger())
                NestDoorway.observe(actor,observedGround,actor.position(),level.getGameTime()-steerTick<=1?aimed:null);
            observedGround=actor.onGround()&&!actor.isPassenger()?actor.position():null;
            if(!isDone()&&exitBed(speedModifier)){
                ++tick;doStuckDetection(actor.position());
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
            if (doorStep != null) {
                wanted = new Vec3(doorStep.x, wanted.y, doorStep.z);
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
                step(wanted, control.getSpeedModifier());
        }
    }

    /** Every route leaves the bed before vanilla follows its first outside node. Direct goal walks use the same exit. */
    public boolean exitBed(double speed) {
        var actor=(YukkuriEntity)mob;var bed=NestDoorway.leaving(actor);
        if(bed==null)return false;
        var door=NestDoorway.stand(actor,bed);
        if(door==null){stop();GameplayLog.limited(actor,"home","exit_blocked",200,"nest exit stopped reason=doorway_unreachable nest={}",bed.getBlockPos());return true;}
        if(SurfaceApproach.at(actor,door))return false;
        bedStep(NestDoorway.rim(actor,bed),door,speed);
        return true;
    }

    /** A step over a bed's floor and its low lip, outside the block route: round the bodies that lie or stand still there and inside its
     *  {@code rim}. With no way among them it presses on. True at {@code to}. */
    public boolean bedStep(List<Detour.Box> rim, Vec3 to, double speed) {
        var walker = (YukkuriEntity) mob;
        var aim = aim(to, true, rim);
        Motor.step(walker, aim == null ? to : aim, speed);
        return SurfaceApproach.at(walker, to);
    }

    /** A fixed straight step, outside the block route; retains the same walk's progress/watchdog. */
    public boolean step(Vec3 to,double speed) {
        steerTick=level.getGameTime();aimed=to;way=mob.position().distanceTo(to);
        return Motor.step((YukkuriEntity)mob,to,speed);
    }

    /** The footprint of a placed hat (its brim on its yaw, solid), remains lying on the ground (its box, solid) or a free body (its box). */
    private static Obstacle footprint(Entity e) {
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
        return (e instanceof PlacedHatEntity || e instanceof RemainsEntity || e instanceof YukkuriEntity) && e != walker && e.isAlive() && !e.isPassenger()
                && walker.getVehicle() != e && !(Math.abs(e.getY() - y) >= 1);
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

    /** Placed hats, remains on the ground and, unless {@code solidOnly}, other free bodies in {@code area}. */
    public static List<Obstacle> obstacles(YukkuriEntity walker, AABB area, double y, boolean solidOnly) {
        return obstacles(walker, area, y, solidOnly, null);
    }

    private static List<Obstacle> obstacles(YukkuriEntity walker, AABB area, double y, boolean solidOnly, Vec3 end) {
        var out = new ArrayList<Obstacle>();
        for (var e : walker.level().getEntities(walker, area.inflate(1), x -> x instanceof PlacedHatEntity || x instanceof RemainsEntity || !solidOnly && x instanceof YukkuriEntity))
            if (meets(walker, e, y, end)) out.add(footprint(e));
        return out;
    }

    /** The hats and bodies round this walker, scanned once every SCAN_TICKS ticks; their footprints are read live. */
    private List<Entity> near() {
        long now = level.getGameTime();
        if (now - scanTick >= SCAN_TICKS) {
            scanTick = now;
            scan = level.getEntities(mob, mob.getBoundingBox().inflate(SCAN), x -> x instanceof PlacedHatEntity || x instanceof RemainsEntity || x instanceof YukkuriEntity);
        }
        return scan;
    }

    /** A body walking now (a route or a steer in hand, or carried along at speed): met by collision and give-way, not steered round. */
    private static boolean moving(Entity e) {
        return e.getDeltaMovement().horizontalDistanceSqr() > 1e-4 || e instanceof Mob m && m.getNavigation() instanceof YukkuriGroundNavigation g && g.walking();
    }

    /** Walking now: a route or a direct steer in hand, and not a yielder (it drives itself, see {@link Encounter}). */
    public boolean walking() {
        long now = level.getGameTime();
        return !yielding() && (path != null && !path.isDone() || now - steerTick <= 2);
    }

    /** The encounter drives this body to a passing place under its own deadline. */
    public boolean yielding() { return encounter != null && encounter.yielder() == mob && encounter.drives(); }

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

    /** True while this body is a party of a {@code make_room} encounter (the arrival asking, or the occupant making room): a rain runner holds only for that. */
    public boolean makingRoom() { return encounter != null && encounter.makesRoom(); }

    /** True while an encounter is open on this body: it owns the face (a beat of its own shows) until it ends. */
    public boolean encountering() { return encounter != null; }

    /** Forwards the arbiter's actual published face so an active encounter logs the face its beat showed. */
    public void observeFace(String shown) { if (encounter != null) encounter.observeFace((YukkuriEntity) mob, shown); }

    /** An encounter beat of this body waits for its face, so the arbiter shows a new beat's face at once. */
    public boolean beatPending() { return encounter != null && encounter.beatPending((YukkuriEntity) mob); }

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
        declined = errand == null ? null : new Declined(errand, blocker.getId(), blocker.position());
        gaveUpAt = level.getGameTime();
        declinedTold = false;
        GameplayLog.event(mob, "move", "gave up walk target={} blocker=#{} at={}",
                errand == null ? "none" : GameplayLog.at(errand), blocker.getId(), GameplayLog.at(blocker.position()));
    }

    /** The sleeper this body last tried to wake and when: one try per sleeper per {@link WakeMath#RETRY}, whether or not it woke. */
    private UUID wakeTried;
    private long wakeTriedAt;
    boolean triedWakeRecently(Entity sleeper) { return sleeper.getUUID().equals(wakeTried) && level.getGameTime() - wakeTriedAt < WakeMath.RETRY; }
    void triedWake(Entity sleeper) { wakeTried = sleeper.getUUID(); wakeTriedAt = level.getGameTime(); }

    /** Gave up a walk within the last {@code ticks}. */
    boolean gaveUpWithin(int ticks) { return level.getGameTime() - gaveUpAt <= ticks; }

    /**
     * The walk given up, while the body that held it up is alive and on the spot where it stood (a goal within 2 blocks is the same
     * walk). A walk to another place goes without lifting the refusal, so coming back to the refused target is still refused.
     */
    public boolean refuses(Vec3 walk) { return declines(walk); }
    /** Same refusal check as {@link #moveTo}, logging once per given-up walk so callers never steer straight in or replan. */
    public boolean declineIfRefused(Vec3 walk) {
        if (!declines(walk)) return false;
        stop();
        refusedStart = true;
        // Said once per given-up walk: the owning goal asks again every few ticks while the same blocker stays.
        if (!declinedTold) GameplayLog.event(mob, "move", "walk refused target={} reason=given_up blocker=#{} at={}",
                GameplayLog.at(declined.errand()), declined.blocker(), GameplayLog.at(declined.at()));
        declinedTold = true;
        return true;
    }
    private boolean declines(Vec3 walk) {
        var d = declined;
        if (d == null) return false;
        if (walk.subtract(d.errand()).multiply(1, 0, 1).lengthSqr() > 4) return false;
        var blocker = level.getEntity(d.blocker());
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
        faceFirst = true;
        faceFirstTicks = 0;
        if (path != null && !path.isDone()) recomputePath();
    }

    /** A body just stood planted in a face-off (a contest) and is about to walk off: the very next fresh route within
     *  {@link #FACE_FIRST_ARM_WINDOW} ticks turns fully to its heading before stepping, instead of chasing a noisy near-zero
     *  heading while it barely moves. One-shot; stale if nothing walks it off in time. */
    public void armFaceFirst() { faceFirstArmedAt = level.getGameTime(); }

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
        if (!(mob instanceof YukkuriEntity walker)) return to;
        var at = mob.position();
        long now = level.getGameTime();
        if (moving) {
            steerTick = now; aimed = to; way = at.distanceTo(to);
            if (holds(walker)) return at;
            // A body back on its own walk after giving way turns to its route first and only then steps (never a slide against its facing).
            if (faceFirst) {
                double away = Math.hypot(to.x - at.x, to.z - at.z);
                float toward = SurfaceApproach.yaw(at, to);
                if (away < .05 || Math.abs(Mth.wrapDegrees(toward - walker.yBodyRot)) <= Encounter.TURN_FIRST) faceFirst = false;
                else if (++faceFirstTicks > Math.ceil(180 / BodyAbility.of(walker).turnRate()) + 10) {
                    // A half turn at the body's own rate is all the turn can take: a longer one is something else holding the body's yaw.
                    faceFirst = false;
                    GameplayLog.event(walker, "move", "turn first given up ticks={} at={} toward={}", faceFirstTicks, GameplayLog.at(at), Math.round(toward));
                } else { SurfaceApproach.faceHold(walker, toward); return at; }
            }
        }
        double clear = Occupancy.foot(mob.getBbWidth());
        var end = moving ? goal(to) : to;
        var boxes = new ArrayList<>(walls);
        for (var e : near()) {
            if (!meets(walker, e, at.y, null) || clearingForUs(e)) continue;
            var o = footprint(e);
            if (o.solid() || !moving(e) && !partner(o, end, clear)) boxes.add(o.box());
        }
        if (boxes.isEmpty()) return to;
        var turn = !walls.isEmpty() ? Detour.through(at.x, at.z, to.x, to.z, clear, boxes)
                : Detour.steer(at.x, at.z, to.x, to.z, clear, boxes, turnId, now - turnTick <= KEEP_TICKS ? turnSide : 0);
        if (turn.shut()) return null;
        if (turn.side() == 0) return to;
        if (moving) {
            way = turn.way();
            if ((turn.id() != turnId || turn.side() != turnSide) && level.getEntity((int) turn.id()) instanceof Entity e) {
                int suppressed = GameplayLog.admit(mob, "move", "detour", 100);
                if (suppressed >= 0) GameplayLog.limitedEvent(mob, "move", suppressed, "walking round {} {} #{} side={} at={} to={}",
                        kind(e), e.getUUID(), e.getId(), turn.side(), GameplayLog.at(at), GameplayLog.at(to));
            }
            turnId = turn.id(); turnSide = turn.side(); turnTick = now;
        }
        return new Vec3(turn.x(), to.y, turn.z());
    }

    /** A direct steer stalled against a footprint just now: the surface approach then plans a route round it. */
    public boolean takeStall() { boolean recent = level.getGameTime() - stallTick <= 2; stallTick = -1000; return recent; }

    /** The way left to {@code to} by the turn just taken (a walk's honest metric while it steers round a footprint), or NaN when it is not being steered there. */
    public double way(Vec3 to) { return aimed != null && aimed.distanceToSqr(to) < 1e-6 && level.getGameTime() - steerTick <= 2 ? way : Double.NaN; }

    /** The rounds {@link #watch} spends on one body in the way: plan round it, ask it to move, settle the pair. */
    private static final int PASS_ROUNDS = 3;
    /** Whether this walker is getting round a body in its way: an {@link Encounter} (with its own deadline) or the rounds of {@link #watch}.
     *  A walk does not count that time as standing still. The count belongs to the walk, not to its route: a new route is one of the rounds. */
    public boolean passing() { return encounter != null || blockedWindows > 0 && blockedWindows <= PASS_ROUNDS; }
    /** Whether those rounds are over and the body in its way still holds it up. */
    public boolean stuckBehind() { return encounter == null && blockedWindows > PASS_ROUNDS; }

    private static String kind(Entity e) { return e instanceof PlacedHatEntity ? "hat" : e instanceof RemainsEntity ? "remains" : "yukkuri"; }

    private void resetBlock() { sample = null; blockedWindows = 0; }

    /**
     * Samples progress every WINDOW ticks while walking (a path or a direct steer); only a walker held up by a footprint ahead
     * escalates, so nothing runs per tick. A body walking into it is an {@link Encounter}, decided once; otherwise the round is: plan
     * round it (solid SOLID_TICKS), ask an idle one to move, when it cannot or will not {@link Encounter#settle} the pair (one turns round
     * and goes elsewhere, dropping the walk), else wait, and plan again once the mark lapses.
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
        if (moved >= (animal.isCrawling() ? .02 : .12) || animal.position().distanceTo(target) < ARRIVING) {
            blockedWindows = 0;
            return;
        }
        Vec3 heading = new Vec3(target.x - animal.getX(), 0, target.z - animal.getZ()).normalize();
        var blocker = blocker(animal, heading, now, goal(target));
        if (blocker == null) { blockedWindows = 0; return; }
        int stage = ++blockedWindows;
        var other = blocker.entity();
        // Two bodies walking into each other are one encounter, decided once (a pair in contact before the scan saw it starts here).
        if (other instanceof YukkuriEntity peer && moving(other) && Encounter.consider(this, animal, peer)) return;
        long id = blocker.box().id();
        var round = blockers.get(id);
        boolean marked = round != null && round.until() > now;
        String action;
        if (!marked) action = replan(blocker, now) ? "replanned" : "no_alternative";
        else if (round.asked()) action = other instanceof YukkuriEntity body && Encounter.settle(this, animal, body) ? "locked" : "waiting";
        else {
            blockers.put(id, new Blocker(round.obstacle(), round.until(), true));
            if (other instanceof YukkuriEntity body) action = yieldRequest(animal, body, target) ? "blocker_yields" : "blocker_busy";
            else action = "waiting";
        }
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
        blockers.put(blocker.box().id(), new Blocker(new Obstacle(blocker.entity(), blocker.box(), blocker.y(), true), now + SOLID_TICKS, false));
        if (path == null || path.isDone()) { stallTick = now; return true; }
        BlockPos target = getTargetPos();
        if (target == null) return false;
        var detour = rebuildPath(target);
        return detour != null && detour.canReach() && !detour.sameAs(path)
                && (!retreating || SurfaceApproach.safeRetreatPath((YukkuriEntity)mob,detour,null))
                && moveTo(detour, speedModifier, retreating, null);
    }

    private static Vec3 right(Vec3 heading) { return new Vec3(-heading.z, 0, heading.x); }
    public static final int YIELD_LIMIT = 20;
    /** Ticks a finished (or roomless) give-way is not repeated: two step durations, so a pass gets one step and a walker still blocked later is asked again. */
    private static final int REASK_TICKS = 2 * YIELD_LIMIT;
    private static final int MAX_YIELD_NOTICE = 3;
    private static final double STAFF_PASSAGE_RANGE = 1.75;
    // Keep at least .2 blocks beyond both hitboxes. An eager sidestep leaves up to .6 blocks of breathing room.
    public static final double YIELD_MARGIN = Passage.MARGIN;
    private static final double PASSAGE_RANGE = 4;
    /** A person is noticed this far out, so a body can turn first and take its whole step before the person arrives. */
    private static final double PERSON_PASSAGE_RANGE = 8;
    /** A person gets one small sidestep, never a walk round them: the far-side fallback would cross their line. */
    private static final double GIVE_WAY_STEP = 1.5;
    private record PlayerPosition(Level level, Vec3 position) {}
    private static final Map<ServerPlayer, PlayerPosition> PLAYER_POSITIONS = new WeakHashMap<>();
    private static final class Yield {
        final UUID walker;
        final Vec3 start, stand;
        final long began;
        final int notice, limit;
        final double pace;
        final boolean mayInterruptWalk;
        /** A player or human NPC, not a fellow yukkuri: it gets the awe gate and a real small walk. */
        final boolean person;
        /** This body's awe of the person, or its eagerness to clear a peer's line. */
        final double deference;
        /** The walker's way at the ask (a unit vector), and whether it has since gone by the place this body stood in. */
        final Vec3 heading;
        boolean stepped, done, passed;
        Vec3 last;
        double maxStep;

        Yield(UUID walker, Vec3 start, Vec3 stand, long began, int notice, int limit, double pace, boolean mayInterruptWalk,
              boolean person, double deference, Vec3 heading) {
            this.walker = walker;
            this.start = start;
            this.stand = stand;
            this.began = began;
            this.notice = notice;
            this.limit = limit;
            this.pace = pace;
            this.mayInterruptWalk = mayInterruptWalk;
            this.person = person;
            this.deference = deference;
            this.heading = heading;
            this.done = stand == null;
        }
    }
    private Yield passage;

    /** Whether this body is stepping aside for {@code walker} now, as it was asked. */
    boolean makingRoomFor(YukkuriEntity walker) { return passage != null && !passage.done && passage.walker.equals(walker.getUUID()); }
    /** Whether this body has stepped aside for {@code walker}, which has not gone on yet. */
    boolean madeRoomFor(YukkuriEntity walker) { return passage != null && passage.done && passage.stepped && !passage.passed && passage.walker.equals(walker.getUUID()); }

    /** The server player moves via packets. Sample actual positions instead of using server velocity. */
    public static void playerPassage(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || (player.tickCount & 1) != 0) return;
        var before = PLAYER_POSITIONS.put(player, new PlayerPosition(player.level(), player.position()));
        if (before != null && before.level() == player.level() && !player.isSpectator() && !player.getAbilities().flying)
            noticePassage(player, before.position(), 2);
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
                y -> Senses.sees(y, walker) && idleForPassage(y));
        blockers.sort(Comparator.comparingDouble(walker::distanceToSqr));
        for (var y : blockers) if (giveWay(y, walker, heading, pace, false)) return;
    }

    private static boolean idleForPassage(YukkuriEntity body) {
        return body.getNavigation().isDone() && !body.getMoveControl().hasWanted();
    }

    private static boolean canGiveWay(YukkuriEntity body) {
        return body.isAlive() && !body.inert() && !body.isCommandPlaying() && !body.operations().active()
                && !body.life().isSleeping() && body.nudgeable() && !body.isPanicking() && !body.pet().busy()
                && !body.life().holdingPaperCover() && !(body.life().restingInPlainGap() && body.life().temperature().cold())
                && !body.life().protectsStep() && !body.pairedContact() && body.motor().current() == null;
    }

    /** A kin on its way to comfort a body walks to it, not past it: that body keeps its place and the kin goes round it. */
    private static boolean comesTo(Entity walker, YukkuriEntity body) {
        return walker instanceof YukkuriEntity kin && kin.woundComfort().helping(body);
    }

    /** Where a walker is going next: the step its route is taking now (a corner or an opening lies off the straight line to where
     *  the walk ends), else {@code toward}. */
    public static Vec3 nextStep(Entity walker, Vec3 toward) {
        var step = walker instanceof YukkuriEntity body && body.directNavigation() instanceof YukkuriGroundNavigation nav ? nav.aimed() : null;
        return step != null && step.subtract(walker.position()).horizontalDistanceSqr() > .01 ? step : toward;
    }

    /** Staff can also ask for a sidestep when a body is blocking their next waypoint. */
    public static boolean giveWay(YukkuriEntity blocker, Entity walker, Vec3 toward) {
        var line = nextStep(walker, toward).subtract(walker.position()).multiply(1, 0, 1);
        return line.lengthSqr() >= 1e-6 && blocker.distanceToSqr(walker) <= STAFF_PASSAGE_RANGE * STAFF_PASSAGE_RANGE
                && giveWay(blocker, walker, line.normalize(), 0, true);
    }

    /** The pair keeps its line. A passer-by can take the same step aside from both bodies' contact space. */
    public static void giveWayForContact(YukkuriEntity blocker, YukkuriEntity anchor, YukkuriEntity mover, Vec3 feet) {
        var heading = feet.subtract(anchor.position()).multiply(1, 0, 1).normalize();
        var side = right(heading);
        double width = Math.max(Passage.halfWidth(anchor, side), Passage.halfWidth(mover, side));
        giveWay(blocker, anchor, heading, 0, true, width);
    }

    /** Leave room for noticing the pair and for the walker to start its sidestep. */
    public static AABB approachingFootprint(YukkuriEntity walker) {
        int lead = MAX_YIELD_NOTICE + 2;
        return walker.getBoundingBox().expandTowards(walker.getDeltaMovement().multiply(lead, 0, lead));
    }

    private static boolean giveWay(YukkuriEntity blocker, Entity walker, Vec3 heading, double walkerPace, boolean mayInterruptWalk) {
        return giveWay(blocker, walker, heading, walkerPace, mayInterruptWalk, Passage.halfWidth(walker, right(heading)));
    }

    private static boolean giveWay(YukkuriEntity blocker, Entity walker, Vec3 heading, double walkerPace,
                                   boolean mayInterruptWalk, double walkerHalfWidth) {
        if (!(blocker.directNavigation() instanceof YukkuriGroundNavigation nav) || !(blocker.level() instanceof ServerLevel)
                || !canGiveWay(blocker) || comesTo(walker, blocker)) return false;
        if (nav.passage != null) {
            // A step in progress is the walker's alone; a finished one (or one that found no room) is not asked again for
            // REASK_TICKS, so one pass gets one sidestep and no walker can repeat an ask another walker already made.
            if (!nav.passage.done) return nav.passage.walker.equals(walker.getUUID());
            if (blocker.level().getGameTime() - nav.passage.began < REASK_TICKS) return false;
        }
        var side = right(heading);
        var offset = blocker.position().subtract(walker.position());
        if (offset.dot(side) < 0) side = side.reverse();
        double width = Passage.halfWidth(blocker, side) + walkerHalfWidth;
        double lateral = offset.dot(side);
        // A body asked in words is in the way only while it overlaps that way: one already clear of it would answer with a step of a
        // few hundredths that opens nothing. A person's approach keeps a margin round itself.
        if (lateral >= width + (mayInterruptWalk ? 0 : YIELD_MARGIN)) return false;
        var temperament = blocker.life().personality();
        double confidence = SocialDisposition.confidence(SocialDisposition.selfEsteem(blocker));
        double deference = ((100 - temperament.boldness()) / 100.0 + 1 - confidence) / 2;
        // An incidental approach (noticePassage) is a person's; staff and owner asks are explicit requests that interrupt.
        boolean person = !mayInterruptWalk;
        if (person) deference = SocialDisposition.humanAwe(blocker, walker, temperament.relation(walker.getUUID()));
        double margin = YIELD_MARGIN + (person ? .2 : .4) * deference;
        // A person gets the body's ordinary walk, or its crawl when weak or burned (a tenth of the walk attribute); a peer keeps the quicker direct step.
        double stepPace = !person ? .18 + .12 * deference
                : blocker.crawler() ? blocker.crawlSpeed() : BodyAbility.of(blocker).walkSpeed() * BodyAbility.carrying(blocker);
        int notice = (int)Math.round(MAX_YIELD_NOTICE * (1 - deference));
        // The turn comes before the step, so a person's lead also covers a body turning from facing them to facing its stand.
        int turn = person ? (int)Math.ceil(180 / BodyAbility.of(blocker).turnRate()) : 0;
        if (!mayInterruptWalk) {
            double ahead = offset.dot(heading);
            // Allow the whole turn and step before the front edges meet, including the two-tick player sampling interval.
            double lead = width + walkerPace * (notice + turn + Math.ceil((width + margin - lateral) / stepPace) + 2);
            // Asked inside the passage it will be held to, with a block to spare at the near end.
            lead = Math.min(lead, PERSON_PASSAGE_RANGE - 1);
            if (ahead < -.1 || ahead > lead) return false;
        }
        if (person) {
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
        Vec3 stand = Passage.aside(start, offset, side, width, margin, at -> Encounter.standFree(blocker, at));
        // No room to either side (a bank spit one cell wide): an asked body that stands ahead of the walker steps on along its line, clear of the stand.
        if (stand == null && !person && offset.dot(heading) > 0) {
            var onward = start.add(heading.scale(Passage.halfWidth(blocker, heading) + Passage.halfWidth(walker, heading) + margin));
            if (Encounter.standFree(blocker, onward)) stand = onward;
        }
        if (person && stand != null && stand.distanceTo(start) > GIVE_WAY_STEP) stand = null;
        if (stand != null) {
            blocker.getLookControl().setLookAt(walker, 30, 30);
            var lookFacts = Facts.of("").band(deference > .5 ? "deferent" : "plain");
            String face = Performances.face("fear.give_way_notice", lookFacts);
            // A body a peer has just woken already showed how it takes it: no second, startled-looking notice over its answer.
            boolean shown = !blocker.life().wokenByPeer() && !blocker.hasReaction() && Performances.play(blocker, "fear.give_way_notice", lookFacts);
            if (shown) blocker.beat("give_way_notice", "");
            GameplayLog.event(blocker, "move", "action=give_way_notice walker={} walker_type={} beat=notice face={} line=none person={} deference={}",
                    walker.getUUID(), walker.getType(), shown ? face : "none", person, deference);
        }
        // A hurt or heavy body walks its step slower than a peer's quick step; the cap ends only a step that cannot finish.
        int limit = YIELD_LIMIT;
        if (person && stand != null) limit = (int)Math.ceil(notice + turn + 2 * stand.distanceTo(start) / stepPace) + 20;
        nav.passage = new Yield(walker.getUUID(), start, stand, blocker.level().getGameTime(), notice, limit, stepPace, mayInterruptWalk, person, deference, heading);
        return stand != null;
    }

    /** A person was noticed but does not awe this body (or the pet chose not to obey): no step, and the pass is remembered. */
    private static void refuse(YukkuriGroundNavigation nav, YukkuriEntity body, Entity walker, double deference,
                               String cause, RulesMath.Choice choice) {
        nav.passage = new Yield(walker.getUUID(), body.position(), null, body.level().getGameTime(), 0, YIELD_LIMIT, 0, false, true, deference, Vec3.ZERO);
        GameplayLog.event(body, "move", "action=give_way_refused walker={} walker_type={} beat=refused face=none line=none cause={} choice={} deference={}",
                walker.getUUID(), walker.getType(), cause, choice == null ? "none" : choice, deference);
    }

    private void tickPassage(YukkuriEntity body) {
        if (!(level instanceof ServerLevel server)) return;
        var walker = server.getEntity(passage.walker);
        double range = passage.person ? PERSON_PASSAGE_RANGE : PASSAGE_RANGE;
        if (walker == null || !walker.isAlive() || body.distanceToSqr(walker) > range * range) {
            passage = null;
            return;
        }
        if (walker.position().subtract(passage.start).dot(passage.heading)
                > Passage.halfWidth(body, passage.heading) + Passage.halfWidth(walker, passage.heading)) passage.passed = true;
        if (passage.done) return;
        long elapsed = level.getGameTime() - passage.began;
        // A person's step is this drive's own ordinary walk, so the idle check (meant for a body that has started its own
        // walk) would stop it on its second tick; the peer's direct step never sets a walk and keeps the check.
        if (!canGiveWay(body) || !passage.mayInterruptWalk && !passage.person && !idleForPassage(body)
                || elapsed > passage.limit) {
            passage.done = true;
            return;
        }
        if (elapsed < passage.notice || !body.onGround()) return;
        var delta = passage.stand.subtract(body.position()).multiply(1, 0, 1);
        if (!Encounter.standFree(body, passage.stand)) {
            passage.done = true;
            return;
        }
        var left = passage.stand.subtract(body.position()).multiply(1, 0, 1);
        boolean arrived = passage.person ? left.length() < .05 || left.dot(passage.stand.subtract(passage.start)) <= 0
                : body.position().subtract(passage.stand).horizontalDistanceSqr() < .0001;
        if (arrived) {
            passage.done = true;
            if (passage.stepped) {
                var side = passage.stand.subtract(passage.start).normalize();
                double distance = body.position().subtract(passage.start).dot(side);
                double gap = body.position().subtract(walker.position()).dot(side)
                        - Passage.halfWidth(body, side) - Passage.halfWidth(walker, side);
                GameplayLog.event(body, "move", "action=give_way_done walker={} distance={} gap={} max_step={} beat=done face=none line=none",
                        walker.getUUID(), distance, gap, passage.person ? passage.maxStep : -1);
            }
            return;
        }
        // Actual per-tick travel while the step runs, so the log proves there was no slide.
        if (passage.last != null)
            passage.maxStep = Math.max(passage.maxStep, passage.last.subtract(body.position()).multiply(1, 0, 1).length());
        passage.last = body.position();
        SurfaceApproach.stopWalking(body);
        if (passage.person) {
            float yaw = SurfaceApproach.yaw(body.position(), passage.stand);
            body.getLookControl().setLookAt(passage.stand.x, body.getEyeY(), passage.stand.z);
            // The body turns to its stand first (never walking backwards), then walks there at its ordinary pace.
            if (Math.abs(Mth.wrapDegrees(yaw - body.yBodyRot)) > Encounter.TURN_FIRST) {
                SurfaceApproach.haltInput(body);
                Motor.face(body, yaw);
                return;
            }
            Motor.step(body, passage.stand, 1);
        } else {
            var step = delta.normalize().scale(Math.min(delta.length(), passage.pace));
            if (Motor.move(body, step, "give_way").dot(step) < step.lengthSqr() * .5) {
                passage.done = true;
                return;
            }
        }
        if (!passage.stepped) {
            passage.stepped = true;
            GameplayLog.event(body, "move", "action=give_way walker={} walker_type={} beat=step face=none line=none stand={}",
                    walker.getUUID(), walker.getType(), GameplayLog.at(passage.stand));
        }
    }

    /** An idle, awake blocker steps out of the way ({@link #giveWay}); sleeping, busy or boarded ones keep their place, as does one that just answered this walker's wake by keeping it. */
    private static boolean yieldRequest(YukkuriEntity animal, YukkuriEntity blocker, Vec3 toward) {
        return idleForPassage(blocker) && !blocker.life().holdsPlaceAgainst(animal) && giveWay(blocker, animal, toward);
    }
}
