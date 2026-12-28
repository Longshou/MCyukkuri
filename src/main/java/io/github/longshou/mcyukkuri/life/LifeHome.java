package io.github.longshou.mcyukkuri.life;
import io.github.longshou.mcyukkuri.event.HomeClaim;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Knowledge;
import io.github.longshou.mcyukkuri.perception.Senses;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import io.github.longshou.mcyukkuri.family.FamilyNest;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Sky;
import io.github.longshou.mcyukkuri.status.WeatherReaction;
import io.github.longshou.mcyukkuri.settlement.FoundShelter;
import io.github.longshou.mcyukkuri.settlement.ShelterBlock;
import io.github.longshou.mcyukkuri.settlement.SiteLife;
import io.github.longshou.mcyukkuri.shop.ShopKind;
import io.github.longshou.mcyukkuri.shop.ShopRegistry;
import io.github.longshou.mcyukkuri.social.Departure;
import io.github.longshou.mcyukkuri.world.SearchBudget;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Delegated life state; persistence stays in the original YukkuriLife compound. */
final class LifeHome {
    private final YukkuriLife o;
    LifeHome(YukkuriLife o) { this.o = o; }

    private GlobalPos home;
    private boolean naturalHome;
    private boolean humanCareBed;
    GlobalPos home() { return home; }

    boolean naturalHome() { return naturalHome; }
    boolean hasHumanCareBed() { return humanCareBed; }

    boolean dryStand(BlockPos pos) {
        if(!o.level().hasChunkAt(pos))return false;
        if(o.level().getBlockEntity(pos) instanceof CareBlockEntity care&&care.kind()==CareBlock.Kind.NEST){
            var at=FamilyNest.restPosition(o.entity(),care);
            return at!=null&&o.level().getFluidState(pos).isEmpty()&&SurfaceApproach.supported(o.entity(),at);
        }
        return groundStand(pos);
    }

    /** Valid standing place for this body: dry ground for everyone, plus sturdy submerged floor for amphibious bodies. */
    boolean foothold(BlockPos pos) {
        return dryStand(pos) || o.entity().profile().amphibious() && submergedStand(pos);
    }

    private boolean submergedStand(BlockPos pos) {
        return o.level().hasChunkAt(pos) && o.level().getFluidState(pos).is(FluidTags.WATER)
                && clearBodyAt(pos)
                && o.level().getBlockState(pos.below()).isFaceSturdy(o.level(), pos.below(), Direction.UP);
    }

    private boolean boutHazard(BlockPos pos) {
        if (!o.level().hasChunkAt(pos)) return true;
        var state = o.level().getBlockState(pos);
        return ThermalSourceCache.burning(state) || state.getFluidState().is(FluidTags.LAVA)
                || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CACTUS);
    }

    /** True when {@code pos} and its 3x3 ring hold no fire, lit campfire, lava, magma block, or cactus. */
    boolean boutHazardFree(BlockPos pos) {
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                BlockPos cell = pos.offset(x, 0, z);
                if (boutHazard(cell) || boutHazard(cell.below())) return false;
            }
        }
        return true;
    }

    /** A 3x3 ring of dry, supported ground allowing ±1-block natural slopes around {@code pos} (rejects water, hazards and steeper drops/walls). */
    boolean gentleRoom(BlockPos pos) {
        if (!dryStand(pos) || boutHazard(pos) || boutHazard(pos.below())) return false;
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                if (x == 0 && z == 0) continue;
                BlockPos cell = pos.offset(x, 0, z);
                if (boutHazard(cell) || boutHazard(cell.below())) return false;
                if (dryStand(cell)) continue;
                if (!o.level().hasChunkAt(cell) || !o.level().getFluidState(cell).isEmpty()) return false;
                if (dryStand(cell.above()) && !boutHazard(cell.above())) continue;
                if (clearBodyAt(cell) && dryStand(cell.below()) && !boutHazard(cell.below(2))) continue;
                return false;
            }
        }
        return true;
    }

    private boolean clearBodyAt(BlockPos pos) {
        return o.level().noCollision(o.entity(), new AABB(pos.getX() + .5 - o.entity().getBbWidth() / 2,
                pos.getY(), pos.getZ() + .5 - o.entity().getBbWidth() / 2, pos.getX() + .5 + o.entity().getBbWidth() / 2,
                pos.getY() + o.entity().getBbHeight(), pos.getZ() + .5 + o.entity().getBbWidth() / 2));
    }

    private boolean groundStand(BlockPos pos) {
        return o.level().getFluidState(pos).isEmpty() && o.level().getFluidState(pos.below()).isEmpty()
                && clearBodyAt(pos)
                && (o.level().getBlockState(pos.below()).isFaceSturdy(o.level(), pos.below(), Direction.UP)
                    || o.homeProvider().standsOnLeaves(o.entity(), pos.below()));
    }

    boolean restable(BlockPos pos) {
        if (!o.quietSite(pos)) return false;
        if(covered(pos))return true;
        if(o.level().getBlockState(pos).is(ModBlocks.LARGE_WILD_NEST.get()) && !Sky.rainOnStand(o.entity(),pos))return true;
        var home=o.entity().habitat().shelter();
        return home!=null&&home.owns(o.entity().getUUID())&&home.contains(pos)&&home.sound()&&!home.leaking()&&!Sky.rainOnStand(o.entity(),pos);
    }

    /** Distinct unreachable spots (a roof is one spot, not each of its cells) one search tests before giving up until its next turn. */
    private static final int REFUSED_AREAS=4;
    /** The nearest candidate with a walkable route, testing from the nearest outward (not every cell in scan order). */
    private BlockPos nearestReachable(List<BlockPos> candidates){
        var from=o.entity().position();
        candidates.sort(Comparator.comparingDouble(pos->Vec3.atBottomCenterOf(pos).distanceToSqr(from)));
        var refused=new ArrayList<BlockPos>();
        for(var pos:candidates){
            if(refused.stream().anyMatch(r->r.distSqr(pos)<=9))continue;
            if(o.reachable(pos,false))return pos;
            if(refused.size()>=REFUSED_AREAS)break;
            refused.add(pos);
        }
        return null;
    }

    boolean covered(BlockPos pos) {
        // Skylight propagation can lag behind a removed roof; shelter follows actual blocks, moisture and whole-body footprint immediately.
        return o.level().hasChunkAt(pos) && Sky.standCovered(o.entity(), pos);
    }

    boolean rainOutside() {
        return Sky.open(o.level(),o.entity().blockPosition()).wet();
    }

    Vec3 entrance(BlockPos nest) {
        var bed = NestDoorway.bed(o.entity(), nest);
        if (bed != null) {
            var stand = NestDoorway.stand(o.entity(), bed);
            return stand != null && (covered(BlockPos.containing(stand)) || o.level().getBlockState(nest).is(ModBlocks.LARGE_WILD_NEST.get())) ? stand : null;
        }
        var state = o.level().getBlockState(nest);
        if (state.getBlock() instanceof LargeNestBlock) {
            var northWest = LargeNestBlock.northWest(state, nest);
            return NestDoorway.openPerimeter2x2(northWest, pos -> o.level().hasChunkAt(pos) && groundStand(pos)
                    && covered(pos) && SurfaceApproach.supported(o.entity(), Vec3.atBottomCenterOf(pos)));
        }
        // Wide soft burrow bedding: find a real covered approach beyond that edge; never ignore its collision.
        return NestDoorway.openSide(nest, pos -> o.level().hasChunkAt(pos) && groundStand(pos) && covered(pos));
    }

    boolean assignHome(GlobalPos selected) {
        if (!selected.dimension().equals(o.level().dimension()) || !o.level().hasChunkAt(selected.pos())
                || !Departure.allowsAddress(o.entity(), selected.pos())
                || o.entity().distanceToSqr(Vec3.atCenterOf(selected.pos())) > 64 * 64) return false;
        var wild=ShelterBlock.shelter(o.level(),selected.pos());
        if(wild!=null&&!(o.level().getBlockEntity(selected.pos()) instanceof CareBlockEntity))return o.entity().habitat().choose(wild);
        if (!(o.level().getBlockEntity(selected.pos()) instanceof CareBlockEntity care) || care.kind() != CareBlock.Kind.NEST) return false;
        var bed=o.level().getBlockState(selected.pos());
        if (bed.is(ModBlocks.PREDATOR_NEST.get()) && !o.homeProvider().acceptsPredatorNest()) return false;
        Vec3 stand = entrance(selected.pos());
        if (stand == null) {
            GameplayLog.limited(o.entity(),"home","no_nest_approach",200,
                    "assignment refused reason=no_covered_collision_free_approach nest={} bodyWidth={}",selected.pos(),o.entity().getBbWidth());
            return false;
        }
        SearchBudget.path(o.entity());
        boolean reachable = SurfaceApproach.canApproach(o.entity(), stand)
                || o.homeProvider().canFlyTo(o.entity(), BlockPos.containing(stand));
        boolean occupied = !care.canClaim(o.entity());
        if (!reachable || occupied) {
            GameplayLog.limited(o.entity(),"home","nest_access_refused",200,
                    "assignment refused nest={} approach={} reachable={} occupied={}",selected.pos(),stand,reachable,occupied);
            return false;
        }
        var previous=home;
        if (!care.claim(o.entity())) {
            GameplayLog.limited(o.entity(),"home","claim_refused",200,"assignment refused reason=claim_failed old={} target={}",previous,selected);
            return false;
        }
        if(previous!=null&&!previous.equals(selected))releaseHome(false);
        o.entity().habitat().release();
        home = selected; naturalHome = false; o.deferHomeMaintenance(); o.entity().setPersistenceRequired();
        humanCareBed = bed.getBlock() instanceof PetNestBlock || bed.is(ModBlocks.LARGE_NEST.get());
        if (!selected.equals(previous)) {
            GameplayLog.event(o.entity(),"home","assigned kind=care old={} home={} overflow={}",previous,home,!care.hasRoomFor(o.entity()));
            if (care.canopyNest() && o.entity().family().adult()) {
                var partner = o.entity().family().mutualPartner();
                if (partner != null && o.level().getEntity(partner) instanceof YukkuriEntity mate
                        && mate.isAlive() && mate.family().adult()
                        && !selected.equals(mate.life().home())) mate.life().assignHome(selected);
            }
        }
        return true;
    }

    boolean assignNaturalHome(BlockPos selected) {
        if(!canAssignNaturalHome(selected))return false;
        commitNaturalHome(selected);
        return true;
    }

    boolean canAssignNaturalHome(BlockPos selected) {
        if (!o.quietSite(selected) || !Departure.allowsAddress(o.entity(), selected)) return false;
        if (o.level() instanceof ServerLevel server) {
            var shop = ShopRegistry.get(server).shopAt(server, selected.getCenter());
            if (shop != null && shop.kind == ShopKind.PET && shop.familyNest(selected)) return false;
        }
        var shelter=ShelterBlock.shelter(o.level(),selected);
        if(shelter!=null&&!shelter.owns(o.entity().getUUID()))return false;
        return o.entity().distanceToSqr(Vec3.atBottomCenterOf(selected)) <= 64 * 64 && dryStand(selected)
                && (shelter!=null&&shelter.sound()||covered(selected)) && o.reachable(selected, false);
    }

    void commitNaturalHome(BlockPos selected) {
        var previous=home;
        releaseHome(false); home = GlobalPos.of(o.level().dimension(), selected.immutable()); naturalHome = true;
        if(!home.equals(previous)&&ShelterBlock.shelter(o.level(),selected)==null)
            GameplayLog.event(o.entity(),"home","assigned kind=roof old={} home={}",previous,home);
        o.deferHomeMaintenance(); o.entity().setPersistenceRequired();
    }

    void releaseHome() {
        releaseHome(true);
    }
    private void releaseHome(boolean log) {
        if (home != null && !naturalHome) {
            var level = o.level().getServer().getLevel(home.dimension());
            if (level != null && level.getBlockEntity(home.pos()) instanceof CareBlockEntity care) care.release(o.entity().getUUID());
        }
        if(log&&home!=null)GameplayLog.event(o.entity(),"home","released home={} natural={}",home,naturalHome);
        home = null; naturalHome = false; humanCareBed = false;
    }

    BlockPos homeStand() {
        if(o.entity().habitat().hasMemory())return o.entity().habitat().homeStand();
        var provider=o.homeProvider();
        if(provider.homeStand(o.entity())!=null)return provider.homeStand(o.entity());
        if (home == null || !home.dimension().equals(o.level().dimension()) || !o.level().hasChunkAt(home.pos())) return null;
        if (naturalHome) return ShelterBlock.shelter(o.level(),home.pos())==null
                && Departure.allowsAddress(o.entity(), home.pos())
                && o.quietSite(home.pos()) && dryStand(home.pos()) && covered(home.pos()) ? home.pos() : null;
        if (o.level().getBlockEntity(home.pos()) instanceof CareBlockEntity care && care.owns(o.entity().getUUID())) return home.pos();
        return null;
    }

    /** True only for budget deferral: the caller retries in 20 ticks instead of the ordinary 200. */
    boolean maintainHome() {
        if (o.homeProvider().homeStand(o.entity()) != null) return false;
        if(o.entity().habitat().hasMemory()) {
            if(o.entity().habitat().unavailable()||o.entity().habitat().homeStand()!=null||o.entity().habitat().handlesLostHome())return false;
            o.entity().habitat().release();
        }
        if (home != null) {
            // Unloaded or other-dimension homes remain memories, not destroyed homes.
            if (!home.dimension().equals(o.level().dimension()) || !o.level().hasChunkAt(home.pos())) return false;
            if (homeStand() != null) return false;
            if (!naturalHome) o.homeProvider().lostHome(o.entity(), home.pos());
            releaseHome();
        }
        if (o.entity().habitat().roaming() || o.entity().habitat().digging() || o.entity().mind().feeling().mourning() || o.entity().outing().onOuting()) return false;
        var search=o.homeProvider().findHome(o.entity());
        if(search==HomeProvider.SearchResult.DEFERRED)return true;
        if(search==HomeProvider.SearchResult.FOUND)return false;
        if (!HomeClaim.holds(o.entity()) && !o.entity().childhood().shouldStayWithParents() && claimNearestNest()) return false;
        // A wild individual without a recognised home is a vagrant: any dry roof is only a refuge for the night, never an address.
        if (o.entity().habitat().wildLiver()) return false;
        var found = new ArrayList<BlockPos>();
        var centre = o.entity().blockPosition();
        int radius = TravelRange.search(o.entity(),8);
        var allowed = o.quietSites(centre, radius);
        for (BlockPos scan : BlockPos.betweenClosed(centre.offset(-radius,-2,-radius), centre.offset(radius,2,radius))) {
            if (!allowed.test(scan) || !Departure.allowsAddress(o.entity(), scan) || !dryStand(scan) || !covered(scan) || ShelterBlock.shelter(o.level(),scan)!=null) continue;
            found.add(scan.immutable());
        }
        BlockPos best = nearestReachable(found);
        if (best != null) {
            home = GlobalPos.of(o.level().dimension(), best); naturalHome = true;
            GameplayLog.event(o.entity(),"home","assigned kind=roof home={}",home);
        }
        return false;
    }

    /** The nearest nest this stage and body fit that no one holds yet, taken through the ordinary care-nest assignment. */
    boolean claimNearestNest() {
        if (HomeClaim.cooling(o.entity())) return false; // A just-driven-off claimant stays out of the nests it was evicted from.
        BlockPos nest = nearestCare(CareBlock.Kind.NEST, false);
        return nest != null && !walkToClaim(nest) && assignHome(GlobalPos.of(o.level().dimension(), nest));
    }

    private boolean walkToClaim(BlockPos pos) {
        return o.entity().family().adult() && o.level().getBlockState(pos).getBlock() instanceof PetNestBlock;
    }

    private long nextNestSearch;
    /** Whether it may look for a bed of its own now (the search itself is {@link #unclaimedSingleBed}). Reads only. */
    boolean mayLookForBed() {
        return !(home != null && !naturalHome || o.entity().habitat().hasMemory() || o.entity().habitat().roaming() || !o.entity().family().adult()
                || o.homeProvider() != HomeProvider.ORDINARY || o.entity().outing().onOuting() || o.entity().mind().feeling().mourning()
                || o.level().getGameTime() < nextNestSearch || HomeClaim.holds(o.entity()) || HomeClaim.cooling(o.entity()));
    }
    /** Read-only check for an unclaimed nest this body can reach and wants to claim now (never updates {@link #nextNestSearch}). */
    BlockPos claimableBed(boolean wantsShelter) {
        if (!mayLookForBed()) return null;
        var bed = nearestCare(CareBlock.Kind.NEST, false);
        if (bed == null || !walkToClaim(bed)) return null;
        return BedClaimDrive.prefersBed(o.energy(), o.personality().boldness(), o.socialWait() == 0,
                wantsShelter, o.entity().distanceToSqr(Vec3.atCenterOf(bed))) ? bed : null;
    }
    BlockPos unclaimedSingleBed(boolean wantsShelter) {
        long now = o.level().getGameTime();
        if (!mayLookForBed()) return null;
        var bed = nearestCare(CareBlock.Kind.NEST, false);
        boolean claimable = bed != null && walkToClaim(bed);
        boolean deferred = claimable && !BedClaimDrive.prefersBed(o.energy(), o.personality().boldness(), o.socialWait() == 0,
                wantsShelter, o.entity().distanceToSqr(Vec3.atCenterOf(bed)));
        nextNestSearch = BedClaimDrive.nextSearchAfter(now, deferred);
        return claimable && !deferred ? bed : null;
    }

    void yieldedBed() { nextNestSearch = o.level().getGameTime() + 1200; }

    private static final Comparator<BlockPos> CARE_SCAN_ORDER = Comparator.comparingInt((BlockPos pos) -> pos.getZ())
            .thenComparingInt(BlockPos::getY).thenComparingInt(BlockPos::getX);

    BlockPos nearestCare(CareBlock.Kind kind, boolean requireFood) {
        return nearestCare(kind, requireFood, Knowledge.WORTH_A_LOOK);
    }

    /** Waterers and food bowls count by what the body believes they hold, not by what they hold. */
    BlockPos nearestCare(CareBlock.Kind kind, boolean requireFood, Knowledge knowledge) {
        return nearestCare(kind, requireFood, TravelRange.search(o.entity(), 8), kind == CareBlock.Kind.TOILET ? o.leadingToiletNeed() : null, knowledge);
    }

    /** A bowl with food in it, by what the body believes. */
    BlockPos nearestBowl(int radius) { return nearestCare(CareBlock.Kind.BOWL, true, radius, null, Knowledge.WORTH_A_LOOK); }

    BlockPos nearestToilet(ToiletNeeds.Kind need) {
        return nearestCare(CareBlock.Kind.TOILET, false, TravelRange.search(o.entity(), 8), need, Knowledge.WORTH_A_LOOK);
    }

    private BlockPos nearestCare(CareBlock.Kind kind, boolean requireFood, int radius, ToiletNeeds.Kind need, Knowledge knowledge) {
        var level = o.level();
        var entity = o.entity();
        var here = entity.blockPosition();
        var min = here.offset(-radius, -2, -radius);
        var max = here.offset(radius, 2, radius);
        var candidates = new ArrayList<BlockPos>();
        for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++) {
            for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++) {
                var chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                for (var pos : chunk.getBlockEntitiesPos()) {
                    if (pos.getX() >= min.getX() && pos.getX() <= max.getX()
                            && pos.getY() >= min.getY() && pos.getY() <= max.getY()
                            && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ()) candidates.add(pos);
                }
            }
        }
        // Keep the cell scan's tie order and order of route tests, including pending block entities.
        candidates.sort(CARE_SCAN_ORDER);
        // A fixture the body has looked at comes before one it has only not ruled out: it goes to a known site, and explores only without one.
        BlockPos best = null, unlooked = null; double distance = Double.MAX_VALUE, unlookedDistance = Double.MAX_VALUE;
        for (BlockPos scan : candidates) {
            if (!TravelRange.babyDestination(entity, scan) || !level.hasChunkAt(scan)
                    || !(level.getBlockEntity(scan) instanceof CareBlockEntity care) || care.kind() != kind) continue;
            if (requireFood && o.avoidsField(scan) || kind == CareBlock.Kind.NEST && !care.canClaim(o.entity())) continue;
            double candidate = o.entity().distanceToSqr(Vec3.atCenterOf(scan));
            boolean supply = kind == CareBlock.Kind.WATERER || kind == CareBlock.Kind.BOWL && requireFood;
            var belief = supply ? entity.component(YukkuriComponents.FIXTURE_BELIEF) : null;
            if (candidate < (best != null ? distance : Double.MAX_VALUE)) {
                if (supply && !belief.counts(care, knowledge)) continue;
                boolean known = !supply || belief.knows(care);
                if (candidate >= (known ? distance : unlookedDistance)) continue;
                boolean access = switch (kind) {
                    case BOWL, WATERER -> o.servingRouteAvailable(Vec3.atBottomCenterOf(scan)) && ItemContact.bowlStand(entity, scan) != null;
                    case TOILET -> ToiletContact.facilitySeat(o.entity(), scan, need) != null && o.reachable(scan.above(), false);
                    case NEST -> {
                        Vec3 stand = entrance(scan);
                        yield stand != null && o.walkable(stand) && SurfaceApproach.canApproach(o.entity(), stand);
                    }
                };
                if (!access) continue;
                if (known) { best = scan.immutable(); distance = candidate; }
                else { unlooked = scan.immutable(); unlookedDistance = candidate; }
            }
        }
        return best != null ? best : unlooked;
    }

    boolean seesWater(BlockPos water){
        var surface=new Vec3(water.getX()+.5,water.getY()+o.level().getFluidState(water).getHeight(o.level(),water)+.05,water.getZ()+.5);
        return GlassSight.clearTo(o.entity(),surface,water);
    }

    private boolean safeDrinkEdge(BlockPos water) {
        var level = o.level();
        var fluid = level.getFluidState(water);
        if (!fluid.is(FluidTags.WATER)) return false;
        var below = water.below();
        boolean solidFloor = level.getFluidState(below).isEmpty()
                && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
        boolean dropsDown = false;
        for (var side : Direction.Plane.HORIZONTAL) {
            var next = water.relative(side);
            if (!level.hasChunkAt(next)) continue;
            var nf = level.getFluidState(next);
            if (nf.is(FluidTags.WATER) && !nf.isSource() && !level.getFluidState(next.below()).isEmpty()) {
                dropsDown = true;
                break;
            }
        }
        return WaterDistress.BankFooting.safeDrinkWater(solidFloor, dropsDown);
    }

    BlockPos drinkStand(BlockPos water){
        // A rider has no stand to walk to: afloat it drinks over its own rim (aquatic/DrinkAboard), and no bank drink wakes it.
        var weather = o.entity().status().reactions().weather();
        if(o.entity().isPassenger() || !safeDrinkEdge(water) || weather.avoidsFloodWater(water))return null;
        BlockPos best=null;double distance=Double.MAX_VALUE;
        for(var side:Direction.Plane.HORIZONTAL)for(int rise=0;rise<=1;rise++){
            var stand=water.relative(side).above(rise);double d=o.entity().distanceToSqr(Vec3.atBottomCenterOf(stand));
            if(d<distance&&TravelRange.babyDestination(o.entity(),stand)&&dryStand(stand)&&!weather.avoidsFloodWater(stand)
                    &&WeatherReaction.approachingWaterAt(o.level(),stand,3)==null&&o.reachable(stand,false)){best=stand;distance=d;}
        }
        return best;
    }

    /** An uncontained source has neither fixture. A depleted fixture remains identifiable until it is removed. */
    record DrinkSource(CareBlockEntity waterer) {
        boolean empty() { return waterer != null && waterer.water() == 0; }
        boolean spendWater() { return waterer == null || waterer.spendWater(); }
    }

    DrinkSource drinkSource(BlockPos pos) {
        var level = o.level();
        if (!level.hasChunkAt(pos)) return null;
        if (level.getBlockEntity(pos) instanceof CareBlockEntity care && care.kind() == CareBlock.Kind.WATERER)
            return new DrinkSource(care);
        return drinkableWater(pos) ? new DrinkSource(null) : null;
    }

    private boolean drinkableWater(BlockPos pos) {
        var water = o.level().getFluidState(pos);
        return water.is(FluidTags.WATER) && (!FoundShelter.streetUser(o.entity()) || water.isSource());
    }

    /** A known settlement pool extends the search for water to this many blocks. */
    private static final int POOL_REACH = 32;

    BlockPos nearestDrink(boolean includeWaterers) { return nearestDrink(includeWaterers, Knowledge.WORTH_A_LOOK); }

    /** A waterer counts by belief; open water is geography and always a place to drink, except that a known one must be in sight. */
    BlockPos nearestDrink(boolean includeWaterers, Knowledge knowledge) { return nearestDrink(includeWaterers, POOL_REACH, knowledge); }

    BlockPos nearestDrink(boolean includeWaterers, int reach, Knowledge knowledge) {
        var here = o.entity().blockPosition();
        int radius = Math.min(reach, TravelRange.search(o.entity(), 6));
        BlockPos best = includeWaterers ? nearestCare(CareBlock.Kind.WATERER, false, radius, null, knowledge) : null;
        double distance = best == null ? Double.POSITIVE_INFINITY : o.entity().distanceToSqr(Vec3.atCenterOf(best));
        for(var water:BlockPos.betweenClosed(here.offset(-radius,-2,-radius),here.offset(radius,1,radius))){
            if(!TravelRange.babyDestination(o.entity(),water)||!o.level().hasChunkAt(water)||!drinkableWater(water))continue;
            double d=o.entity().distanceToSqr(Vec3.atCenterOf(water));
            if(d<distance&&drinkStand(water)!=null&&inSight(water,knowledge)){best=water.immutable();distance=d;}
        }
        // Under the same drinking rules.
        var site = SiteLife.of(o.entity());
        var water = site == null ? null : SiteLife.water(site, here);
        if (water != null && water.distSqr(here) <= reach * reach && o.entity().distanceToSqr(Vec3.atCenterOf(water)) < distance
                && TravelRange.babyDestination(o.entity(), water) && o.level().hasChunkAt(water)
                && drinkableWater(water) && drinkStand(water) != null && inSight(water, knowledge)) return water;
        return best;
    }

    private boolean inSight(BlockPos water, Knowledge knowledge) {
        return knowledge != Knowledge.KNOWN_STOCKED || Senses.sees(o.entity(), water, Cue.Need.WATER);
    }
    void save(CompoundTag tag) {
        tag.putLong("NestSearchAfter", nextNestSearch); if (home != null) { tag.putString("HomeDimension", home.dimension().location().toString()); tag.putLong("HomePos",
            home.pos().asLong()); tag.putBoolean("NaturalHome", naturalHome); tag.putBoolean("HumanCareBed",humanCareBed); } }
    void load(CompoundTag tag) {
        nextNestSearch = tag.getLong("NestSearchAfter");
        home = null;
        ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("HomeDimension"));
        if (dimension!=null && tag.contains("HomePos")) home=GlobalPos.of(ResourceKey.create(Registries.DIMENSION,dimension),BlockPos.of(tag.getLong("HomePos")));
        naturalHome=tag.getBoolean("NaturalHome");
        humanCareBed=home!=null&&tag.getBoolean("HumanCareBed");
    }

}
