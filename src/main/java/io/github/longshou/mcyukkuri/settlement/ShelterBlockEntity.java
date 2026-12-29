package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.random.ModRandom;

import io.github.longshou.mcyukkuri.status.GameplayLog;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.motor.surface.BedContainer;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.season.Season;
import io.github.longshou.mcyukkuri.season.Seasons;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.Departure;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import io.github.longshou.mcyukkuri.headwear.Recognition;
import io.github.longshou.mcyukkuri.headwear.HeadTop;
import io.github.longshou.mcyukkuri.life.NestOccupancy;
import io.github.longshou.mcyukkuri.life.NestResting;
import io.github.longshou.mcyukkuri.life.NestSupport;
import io.github.longshou.mcyukkuri.house.SupplyPiles;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Objects;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Finite household stores, assigned sleeping places and weathering, advanced only in loaded chunks. */
public final class ShelterBlockEntity extends BlockEntity {
    /** Food lives only in the forage pile block beside the entrance. */
    private BlockPos pilePos;
    private CompoundTag lastSent;
    private long nextPileTry;
    private final Map<UUID,Integer> residents=new LinkedHashMap<>();
    /** Residents that have spent real bedding to make a small, personal nest in this natural burrow. */
    private final Set<UUID> privateNests=new LinkedHashSet<>();
    private final Set<BlockPos> largeBeds=new LinkedHashSet<>();
    public NestResting.Bed hollow(BlockPos bed){return largeBed(bed)?NestResting.LARGE:NestResting.LEAF_BED;}
    private final Map<BlockPos,Integer> largeBedWork=new LinkedHashMap<>();
    private static final class NestProject {
        final List<ItemStack> materials=new ArrayList<>();
        int work;
    }
    private final Map<UUID,NestProject> nestProjects=new LinkedHashMap<>();
    public record NestConstruction(BlockPos bed,int portions,int work) {}
    public List<NestConstruction> nestConstructions(){
        return nestProjects.entrySet().stream().filter(e->owns(e.getKey()))
                .map(e->new NestConstruction(bed(e.getKey()),e.getValue().materials.size(),e.getValue().work)).toList();
    }
    public int nestPortions(UUID id){var p=nestProjects.get(id);return p==null?0:p.materials.size();}
    public int nestWork(UUID id){var p=nestProjects.get(id);return p==null?0:p.work;}
    public boolean layNestPortion(YukkuriEntity entity,ItemStack portion){
        if(level==null||level.isClientSide||!owns(entity.getUUID())||privateNest(entity.getUUID())||sharesBed(entity.getUUID())||!usable(entity)
                ||portion.getCount()!=1||!bedding(portion)||entity.distanceToSqr(Vec3.atBottomCenterOf(bed(entity.getUUID())))>.16)return false;
        var project=nestProjects.computeIfAbsent(entity.getUUID(),id->new NestProject());
        if(project.materials.size()>=2)return false;
        project.materials.add(portion.copy());changed();return true;
    }
    public boolean workOnNest(YukkuriEntity entity){
        var project=nestProjects.get(entity.getUUID());
        if(level==null||level.isClientSide||project==null||!owns(entity.getUUID())||!usable(entity)
                ||entity.distanceToSqr(Vec3.atBottomCenterOf(bed(entity.getUUID())))>.16||project.work>=project.materials.size()*60)return false;
        project.work++;setChanged();if(project.work%10==0)changed();
        return project.work>=120&&completePrivateNest(entity);
    }
    private int condition=100, moisture, lining, dirt, ticks;
    private int emptyTicks, rainStage;
    private final BurrowBedding<BlockPos,ItemStack> bedding = new BurrowBedding<>();
    private boolean firstFloorCheck = true;
    private boolean dismantling;
    /** Residential cells of a natural home, deepest first. The doorway cell (this core) and the store cell are not among them. */
    private List<BlockPos> naturalBeds=List.of();
    private final EnclosureCache enclosure = new EnclosureCache();
    private BlockPos naturalEntrance;
    /** The cell inside the cavity where the forage pile goes, and the cell beside it the mouth touches it from; null in old or tiny homes. */
    private BlockPos naturalPile,naturalPileStand;
    private int branches;
    /** Loaded ticks a natural burrow has stayed soaked; transient, a restart resets the worry. */
    private int soaked;
    private ShelterBlockEntity(BlockPos pos,BlockState state) { super(ModBlocks.SHELTER_ENTITY.get(),pos,state); }
    public static ShelterBlockEntity create(BlockPos pos,BlockState state) {
        // Saved tags enter through the type's factory, including stale attachments on old shell parts.
        return state.getBlock() instanceof ShelterBlock&&state.getValue(ShelterBlock.PART)==ShelterBlock.CORE
                ? new ShelterBlockEntity(pos,state) : null;
    }
    /**
     * Only the core part holds the shelter. Every part is the same block, so a cell that changes from one shelter's core to
     * another shelter's wall in one tick would otherwise keep this entity, and the client would draw a second shell there.
     */
    @Override public boolean isValidBlockState(BlockState state) {
        return super.isValidBlockState(state)&&state.getValue(ShelterBlock.PART)==ShelterBlock.CORE;
    }
    @Override public void onLoad() {
        super.onLoad();
        if(level instanceof ServerLevel server){
            Homes.registerLoaded(server,this);
            if(kind()==ShelterBlock.Kind.BURROW)watchFloors(server);
        }
    }
    @Override public void onChunkUnloaded() {
        if(level instanceof ServerLevel server)LoadedShelters.unregister(server,this);
        super.onChunkUnloaded();
    }
    @Override public void setRemoved() {
        if(level instanceof ServerLevel server)LoadedShelters.unregister(server,this);
        super.setRemoved();
    }
    public ShelterBlock.Kind kind() { return ((ShelterBlock)getBlockState().getBlock()).kind(); }
    public int condition() { return condition; }
    public int moisture() { return moisture; }
    public int lining() { return lining; }
    public int dirt() { return dirt; }
    public int rainStage() { return rainStage; }
    public int emptyTicks() { return emptyTicks; }
    public int occupants() { return residents.size(); }
    public List<UUID> residentIds() { return List.copyOf(residents.keySet()); }
    public int capacity() { return kind()==ShelterBlock.Kind.BURROW?naturalBeds.size():kind().capacity; }
    public int food() { var pile=pile();return pile==null?0:pile.food(); }
    public Direction facing() { return getBlockState().getValue(ShelterBlock.FACING); }
    public BlockPos entrance() { return kind()==ShelterBlock.Kind.BURROW&&naturalEntrance!=null?naturalEntrance:
            worldPosition.relative(facing()); }
    public AABB interior() {
        if (kind()==ShelterBlock.Kind.CARDBOARD) return ShelterBlock.cartonBounds(worldPosition,facing());
        var bounds=new AABB(worldPosition);for(var pos:beds())bounds=bounds.minmax(new AABB(pos));
        if(naturalPile!=null)bounds=bounds.minmax(new AABB(naturalPile));return bounds.expandTowards(0,.5,0);
    }
    /** Inside the home: a residential cell, the doorway cell just inside the mouth, or the store cell. */
    public boolean contains(BlockPos pos) {
        if (kind()==ShelterBlock.Kind.CARDBOARD) return pos.getY()==worldPosition.getY()&&ShelterBlock.cartonPart(pos.subtract(worldPosition),facing());
        return beds().contains(pos)||pos.equals(worldPosition)||pos.equals(naturalPile);
    }
    /** {@code body} is inside the home: in one of its cells ({@link #contains}), or anywhere within the bounds they span. The floor between
     *  the beds and beside the doorway lane belongs to no cell, and a body that lets another pass stands there. */
    public boolean holds(LivingEntity body) { return contains(body.blockPosition())||interior().contains(body.position()); }
    /** The planned store cell inside the cavity, or null. */
    public BlockPos pileCell() { return naturalPile; }
    public boolean owns(UUID id) { return residents.containsKey(id); }
    /** True when this burrow is sound, unboarded, not owned by {@code seeker}, and not shared with {@code seeker}'s kin. */
    public boolean canInspectAsEmpty(YukkuriEntity seeker) {
        return kind() == ShelterBlock.Kind.BURROW && !owns(seeker.getUUID()) && sound()
                && moisture < 85 && dirt < 90 && !DenBarrier.sealed(this)
                && Departure.allowsAddress(seeker, worldPosition)
                && residents.keySet().stream().noneMatch(id -> related(seeker.getUUID(), id));
    }
    /** True when bedding, private nests, or enlarged family beds suggest occupants live here even while absent. */
    public boolean hasWarmBed() {
        return lining >= 2 || !privateNests.isEmpty() || !largeBeds.isEmpty() || !nestProjects.isEmpty();
    }
    /**
     * Atomically hands a sound unboarded burrow to {@code winner} (and any fitting {@code joining} members).
     * Never wipes an absent owner's {@link HabitatLife} address (sight rule); previous residents' personal nest
     * materials and unfinished nest projects drop as real items while shared stores, lining, large beds, and twigs stay.
     */
    public boolean takeOver(YukkuriEntity winner, List<YukkuriEntity> joining) {
        return takeOver(winner, joining, false, false);
    }
    /**
     * Atomically hands a sound unboarded burrow to {@code winner} (and any fitting {@code joining} members).
     * Never removes an unrelated resident who is physically lying inside {@code this} den unless {@code allowEvict}
     * (contest verdict) or {@code allowWithBabies} (scoundrel taking a nest with only babies inside).
     */
    public boolean takeOver(YukkuriEntity winner, List<YukkuriEntity> joining, boolean allowEvict, boolean allowWithBabies) {
        if (!(level instanceof ServerLevel server) || kind() != ShelterBlock.Kind.BURROW || !sound() || DenBarrier.sealed(this))
            return false;
        if (beds().isEmpty() || capacity() <= 0 || beds().stream().noneMatch(b -> winner.life().dryStand(b)))
            return false;
        var removedBabies = new ArrayList<YukkuriEntity>();
        if (!allowEvict) {
            for (var id : residents.keySet()) {
                if (id.equals(winner.getUUID()) || related(winner.getUUID(), id)) continue;
                if (server.getEntity(id) instanceof YukkuriEntity occupant && occupant.isAlive() && holds(occupant)) {
                    if (occupant.family().adult() || !allowWithBabies) return false;
                    removedBabies.add(occupant);
                }
            }
        }
        var savedResidents = new LinkedHashMap<>(residents);
        residents.clear();
        for (var entry : savedResidents.entrySet()) {
            var prevId = entry.getKey();
            int slot = entry.getValue();
            boolean knownDead = server.getEntity(prevId) instanceof YukkuriEntity prev && !prev.isAlive();
            if (EmptyNestBalance.keepResidentOnTakeOver(
                    prevId.equals(winner.getUUID()), related(winner.getUUID(), prevId), knownDead, slot >= 0 && slot < beds().size())) {
                residents.put(prevId, slot);
            }
        }
        if (!winner.habitat().choose(this)) {
            residents.clear();
            residents.putAll(savedResidents);
            return false;
        }
        for (var entry : savedResidents.entrySet()) {
            var prevId = entry.getKey();
            if (owns(prevId)) continue;
            dropNestProject(prevId);
            if (privateNests.remove(prevId)) {
                int slot = entry.getValue();
                if (slot >= 0 && slot < beds().size()) dropBedMaterials(beds().get(slot));
            }
        }
        for (var member : joining) {
            if (member == null || member == winner || !member.isAlive() || owns(member.getUUID())) continue;
            if (!member.habitat().choose(this)) break;
        }
        // Unrelated babies cannot be carried out by a non-parent scoundrel; frighten them so they cry for returning kin (address stays).
        for (var baby : removedBabies) {
            if (baby.isAlive() && !owns(baby.getUUID())) baby.mind().felt(EmotionEvent.FRIGHTENED);
        }
        changed();
        return true;
    }
    /** The carton's two sleeping cells are left and right of the core. */
    public List<BlockPos> beds() {
        if(kind()==ShelterBlock.Kind.CARDBOARD)return List.of(worldPosition.relative(facing().getClockWise()),worldPosition.relative(facing().getCounterClockWise()));
        return naturalBeds;
    }
    /** Where a body lies in this bed. The carton spreads its spots sideways (cardboard.py). */
    public Vec3 restSpot(BlockPos bed) {
        if(kind()!=ShelterBlock.Kind.CARDBOARD)return Vec3.atBottomCenterOf(bed);
        return cartonRestSpot(bed,6/16.);
    }
    Vec3 cartonRestSpot(BlockPos bed, double across) {
        var side=bed.subtract(worldPosition);
        // At five texels toward the mouth there are twelve texels behind the head to turn.
        return Vec3.atBottomCenterOf(worldPosition).add(side.getX()*across,0,side.getZ()*across)
                .add(facing().getStepX()*5/16.,0,facing().getStepZ()*5/16.);
    }
    double cartonAcross(Vec3 at) {
        return at.subtract(Vec3.atBottomCenterOf(worldPosition)).dot(Vec3.atLowerCornerOf(facing().getClockWise().getNormal()));
    }
    boolean cartonTouches(LivingEntity entity) {
        return interior().intersects(entity instanceof YukkuriEntity y
                ? FoundShelter.turnBounds(y.position(), HeadTop.reach(y), HeadTop.height(y)) : entity.getBoundingBox());
    }
    boolean overlapsCartonShell(AABB body) {
        var shape = Shapes.create(body);
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(body.minX, body.minY, body.minZ),
                BlockPos.containing(body.maxX, body.maxY, body.maxZ))) {
            if (!ShelterBlock.cartonPart(pos.subtract(worldPosition), facing()) || !level.hasChunkAt(pos)) continue;
            var state = level.getBlockState(pos);
            if (state.is(getBlockState().getBlock()) && state.getValue(ShelterBlock.FACING) == facing()
                    && ShelterBlock.root(pos,state).equals(worldPosition)
                    && Shapes.joinIsNotEmpty(shape, state.getCollisionShape(level,pos).move(pos.getX(),pos.getY(),pos.getZ()), BooleanOp.AND)) return true;
        }
        return false;
    }
    public boolean privateNest(UUID id) { return owns(id)&&privateNests.contains(id); }
    /** Occupied common nest cells, ordered by their surveyed sleeping slot for client-side grouping. */
    public List<BlockPos> sharedBeds() {
        var result=new ArrayList<>(residentBeds(false));
        for(var extra:nestExtras(sharers()))if(!result.contains(extra))result.add(extra);
        return result;
    }
    /** Occupied cells whose resident has made a personal leaf nest, ordered by sleeping slot. */
    public List<BlockPos> privateBeds() { return residentBeds(true); }
    private List<BlockPos> residentBeds(boolean personal) {
        var beds=beds();
        return residents.entrySet().stream().filter(entry->privateNests.contains(entry.getKey())==personal)
                .sorted(Map.Entry.comparingByValue()).map(entry->entry.getValue()<beds.size()?beds.get(entry.getValue()):null)
                .filter(Objects::nonNull).distinct().toList();
    }
    public int branches() { return branches; }
    /** The owner lays a mouth-screen twig from the doorway stock (project design: {@link DenSeal}); false when none is left. */
    boolean takeBranch() { if(branches<=0)return false;branches--;changed();return true; }
    /** A twig of a taken-down screen goes back to the doorway stock. */
    boolean returnBranch() {
        if (branches >= 3) return false;
        branches++; changed();
        return true;
    }
    public void setNaturalSite(NaturalShelter.Site site) {
        naturalBeds=site==null?List.of():site.sleeping();naturalEntrance=site==null?null:site.entrance();
        naturalPile=site==null?null:site.pile();naturalPileStand=site==null?null:site.pileStand();
        if(level instanceof ServerLevel server)watchFloors(server);
        changed();
    }
    /** The cavity was enlarged (or re-surveyed): keep every resident on the cell it already sleeps on. */
    public void refreshSite(NaturalShelter.Site site) {
        if(site==null||kind()!=ShelterBlock.Kind.BURROW)return;
        var server=(ServerLevel)level;
        reconcileFloors(server);
        var cellOf=new LinkedHashMap<UUID,BlockPos>();
        for(var entry:residents.entrySet())cellOf.put(entry.getKey(),entry.getValue()<naturalBeds.size()?naturalBeds.get(entry.getValue()):null);
        var next=new ArrayList<BlockPos>();
        for(var bed:naturalBeds)if(site.sleeping().contains(bed))next.add(bed);
        for(var bed:site.sleeping())if(!next.contains(bed))next.add(bed);
        naturalBeds=List.copyOf(next);naturalEntrance=site.entrance();naturalPile=site.pile();naturalPileStand=site.pileStand();
        residents.clear();
        for(var entry:cellOf.entrySet()) {
            int slot=entry.getValue()==null?-1:naturalBeds.indexOf(entry.getValue());
            if(slot<0)slot=firstFreeSlot();
            if(slot>=0)residents.put(entry.getKey(),slot);
        }
        watchFloors(server);
        changed();
    }
    private int firstFreeSlot() {
        for(int slot=0;slot<naturalBeds.size();slot++)if(!residents.containsValue(slot)&&!reservedByLargeBed(naturalBeds.get(slot)))return slot;
        return -1;
    }
    public boolean leaking() { return moisture >= 60; }
    public boolean rainSheltered(BlockPos pos) {
        return kind()==ShelterBlock.Kind.CARDBOARD?sound()&&!leaking():
                sound()&&!leaking()&&level.getHeight(Heightmap.Types.MOTION_BLOCKING,pos.getX(),pos.getZ())>pos.getY();
    }
    public BlockPos bed(UUID id) { Integer slot=residents.get(id);return slot==null||slot>=beds().size()?null:beds().get(slot); }
    // ---- cells, family nest and personal nests
    /** Cells that hold at least one resident. Young children sleep in a parent's cell, so this is smaller than {@link #occupants()}. */
    public int usedSlots() { return (int)residents.values().stream().distinct().count(); }
    /** Residents who share a cell with someone else: the young of the family nest. */
    public int sharers() { return residents.size()-usedSlots(); }
    public boolean sharesBed(UUID id) {
        Integer slot=residents.get(id);
        return slot!=null&&residents.values().stream().filter(slot::equals).count()>1;
    }
    /** The family nest is bigger than one cell: one extra cell for every three young that sleep in it. */
    public static int extraCells(int young) { return (young+2)/3; }
    private boolean fitsResident(boolean sharesSlot, int reservedYoung) {
        return usedSlots() + (sharesSlot ? 0 : 1) + extraCells(sharers() + reservedYoung + (sharesSlot ? 1 : 0)) <= capacity();
    }
    /** Free cells next to the occupied family nest that the nest keeps for its young; nobody else takes them. */
    private List<BlockPos> nestExtras(int young) {
        int want=extraCells(young);
        if(want<=0||kind()!=ShelterBlock.Kind.BURROW)return List.of();
        var beds=beds();var cluster=new ArrayList<BlockPos>();
        for(var entry:residents.entrySet())if(!privateNests.contains(entry.getKey())&&entry.getValue()<beds.size()
                &&!cluster.contains(beds.get(entry.getValue())))cluster.add(beds.get(entry.getValue()));
        if(cluster.isEmpty())return List.of();
        var free=new ArrayList<BlockPos>();
        // A large bed already hosts the whole family and its mesh covers its 3x3 footprint: no extra cell there.
        for(int slot=0;slot<beds.size();slot++)if(!residents.containsValue(slot)&&!ShelterGeometry.inLargeFootprint(largeBeds,beds.get(slot)))free.add(beds.get(slot));
        free.sort(Comparator.comparingDouble(cell->cluster.stream().mapToDouble(cell::distSqr).min().orElse(0)));
        return List.copyOf(free.subList(0,Math.min(want,free.size())));
    }
    public boolean largeBed(UUID id){return largeBed(bed(id));}
    public boolean largeBed(BlockPos bed){return largeBeds.contains(bed);}
    public List<BlockPos> largeBeds(){return List.copyOf(largeBeds);}
    private boolean reservedByLargeBed(BlockPos at){return largeBeds.stream().anyMatch(pos->!pos.equals(at)&&pos.distSqr(at)<4);}
    private boolean acceptsAt(int slot,YukkuriEntity entity){
        var members=new LinkedHashMap<UUID,Integer>();
        var data = level instanceof ServerLevel server ? FamilyData.get(server) : null;
        residents.forEach((id,place)->{
            if(place!=slot)return;
            var person = data == null ? null : data.person(id);
            if(person != null && person.status != FamilyData.Status.ALIVE)return;
            members.put(id,level instanceof ServerLevel server&&server.getEntity(id) instanceof YukkuriEntity y?NestOccupancy.stage(y):2);
        });
        return NestOccupancy.accepts(slot<beds().size()&&largeBeds.contains(beds().get(slot)),members,entity);
    }
    private Integer parentSlot(YukkuriEntity entity, YukkuriEntity foster) {
        for(int slot=0;slot<beds().size();slot++)if(residents.containsValue(slot)&&acceptsAt(slot,entity)){
            boolean kin=false;for(var entry:residents.entrySet())if(entry.getValue()==slot
                    &&(FamilyData.get((ServerLevel)level).socialKin(entity.getUUID(),entry.getKey())||entry.getKey().equals(entity.family().partner())
                    || foster != null && entry.getKey().equals(foster.getUUID())))kin=true;
            if(kin)return slot;
        }
        return null;
    }
    /** Growth frees an invalid bed; lack of room remains a real housing failure. */
    public void enforceBedCapacity(YukkuriEntity entity){
        Integer slot=residents.get(entity.getUUID());if(slot==null)return;
        if(entity.family().partner()!=null&&residents.containsKey(entity.family().partner())){
            int mateSlot=residents.get(entity.family().partner());
            if(mateSlot!=slot&&entity.tickCount%20==0&&largeBeds.contains(beds().get(mateSlot))&&acceptsAt(mateSlot,entity)){
                if(takeSlot(entity,mateSlot)){
                    slot=mateSlot;
                    GameplayLog.event(entity,"home","joined partner large nest bed={}",beds().get(mateSlot));
                }
            }
        }
        // In a large family bed it is the newly grown child who leaves, not a parent ticking first.
        if(largeBed(entity.getUUID())&&NestOccupancy.stage(entity)!=1&&level instanceof ServerLevel server)
            for(UUID id:List.copyOf(residents.keySet()))if(!id.equals(entity.getUUID())&&slot.equals(residents.get(id))
                    &&server.getEntity(id) instanceof YukkuriEntity child&&NestOccupancy.stage(child)==1)enforceBedCapacity(child);
        if(acceptsAt(slot,entity))return;
        if(!separate(entity)){
            GameplayLog.event(entity,"home","no separate bed fitting stage/body shelter={} oldBed={}",worldPosition,bed(entity.getUUID()));
            entity.habitat().release();
        }else GameplayLog.event(entity,"home","separate bed after growth shelter={} bed={}",worldPosition,bed(entity.getUUID()));
    }
    /** Rework two real lining portions at the occupied bed; no material or floor is spawned. */
    public boolean prepareLargeBed(YukkuriEntity mother){
        BlockPos at=bed(mother.getUUID());
        if(at==null||largeBeds.contains(at)||kind()!=ShelterBlock.Kind.BURROW||lining<2||!usable(mother)
                ||mother.distanceToSqr(Vec3.atBottomCenterOf(at))>.64)return false;
        for(var entry:residents.entrySet())if(entry.getValue()<beds().size()&&!beds().get(entry.getValue()).equals(at)&&beds().get(entry.getValue()).distSqr(at)<4
                &&!entry.getKey().equals(mother.family().partner()))return false;
        var room=new AABB(at.getX()-.5,at.getY(),at.getZ()-.5,at.getX()+1.5,at.getY()+1.1,at.getZ()+1.5);
        if(!level.noCollision(mother,room))return false;
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++)if(!level.getBlockState(at.offset(dx,-1,dz)).isFaceSturdy(level,at.offset(dx,-1,dz),Direction.UP))return false;
        int work=largeBedWork.merge(at,1,Integer::sum);setChanged();
        if(work==1)GameplayLog.event(mother,"home","large wild nest preparation started bed={} lining={}",at,lining);
        if(work<120)return true;
        largeBedWork.remove(at);largeBeds.add(at);lining-=2;privateNests.remove(mother.getUUID());
        bedding.enlarge(at);
        watchFloors((ServerLevel)level);
        var mate=mother.family().partner();
        int slot=residents.get(mother.getUUID());
        if(mate!=null&&residents.containsKey(mate)&&level instanceof ServerLevel server&&server.getEntity(mate) instanceof YukkuriEntity partner
                &&acceptsAt(slot,partner))takeSlot(partner,slot);
        changed();
        GameplayLog.event(mother,"home","large wild nest prepared bed={} liningSpent=2 lining={}",at,lining);
        return true;
    }
    /** The spawner calls this only after completing the real family relationship records. */
    public boolean claim(YukkuriEntity entity) {
        return claim(entity, null);
    }
    boolean claim(YukkuriEntity entity, YukkuriEntity foster) {
        if (kind().found()) return claimFound(entity);
        if(owns(entity.getUUID()))return true;
        if(!(level instanceof ServerLevel server)||!sound()||entity.profile().houseBody())return false;
        if(!Departure.allowsAddress(entity,worldPosition))return false;
        var families=FamilyData.get(server);
        var person=families.person(entity.getUUID());
        boolean reservedChild=person!=null&&person.status==FamilyData.Status.UNBORN
                &&(residents.containsKey(person.mother)||residents.containsKey(person.father));
        int incoming=families.reservedForResidents(entity.getUUID()::equals);
        Integer shared=parentSlot(entity, foster);
        if(shared!=null && takeSlot(entity,shared))return true;
        boolean young=reservedChild;
        int reservedYoung=families.reservedForResidents(residents::containsKey)+incoming;
        if(!fitsResident(young,reservedYoung))return false;
        if(!residents.isEmpty() && residents.keySet().stream().noneMatch(id->id.equals(entity.family().partner())
                || foster != null && id.equals(foster.getUUID())
                ||FamilyData.get((ServerLevel)level).socialKin(id,entity.getUUID())&&!(((ServerLevel)level).getEntity(id) instanceof YukkuriEntity res&&!Recognition.recognizes(res,
                        entity))))return false;
        int chosen=-1;double nearest=Double.MAX_VALUE;
        var beds=beds();var extras=nestExtras(sharers()+reservedYoung);
        for(int slot=0;slot<capacity();slot++)if(!residents.containsValue(slot)&&!reservedByLargeBed(beds.get(slot))&&!extras.contains(beds.get(slot))) {
            double distance=Double.MAX_VALUE;
            // Next to a parent or the partner: the family sleeps together in the deep part of the cave.
            for(var kin:new UUID[]{entity.family().mother(),entity.family().father(),entity.family().partner(),foster == null ? null : foster.getUUID()}) {
                if(kin==null)continue;
                var kinBed=bed(kin);
                if(kinBed!=null)distance=Math.min(distance,beds.get(slot).distSqr(kinBed));
            }
            if(chosen<0||distance<nearest){chosen=slot;nearest=distance;}
        }
        if(chosen<0)chosen=firstFreeSlot();
        if(chosen>=0 && takeSlot(entity,chosen)) {
            // Young of this parent that were taken in first (a household is claimed in no fixed order) move into the parent's cell.
            for(var id:List.copyOf(residents.keySet())) {
                if(id.equals(entity.getUUID())||privateNests.contains(id)||sharesBed(id))continue;
                if(server.getEntity(id) instanceof YukkuriEntity kid&&!kid.family().adult()&&!kid.family().readyForOwnNest()
                        &&(Bonds.parentOf(entity, kid))&&acceptsAt(chosen,kid))takeSlot(kid,chosen);
            }
            changed();return true;
        }
        return false;
    }
    private boolean takeSlot(YukkuriEntity entity,int slot) {
        var id=entity.getUUID();
        var previous=residents.get(id);
        if(previous!=null && previous!=slot && entity.life().isSleeping())return false;
        var bed=beds().get(slot);
        if(!NestResting.fits(hollow(bed),residents.entrySet().stream().filter(entry->entry.getValue()==slot).map(Map.Entry::getKey),entity,
                y->BedContainer.of(y,this,bed)))return false;
        residents.put(id,slot);
        if(previous!=null && previous!=slot && privateNests.remove(id))dropBedMaterials(beds().get(previous));
        changed();return true;
    }

    boolean related(UUID a, UUID b) {
        if (a.equals(b)) return true;
        var family = FamilyData.get((ServerLevel)level);
        if (family.socialKin(a, b)) return true;
        var personA = family.person(a);
        var personB = family.person(b);
        return personA != null && b.equals(personA.partner()) || personB != null && a.equals(personB.partner());
    }

    private boolean claimFound(YukkuriEntity entity) {
        var id = entity.getUUID();
        if (!(level instanceof ServerLevel server) || !FoundShelter.canTakeFoundShelter(entity) || !foundUsable(entity)
                || residents.keySet().stream().anyMatch(other -> !related(id, other)) || !contains(entity.blockPosition())
                || !clearsResidents(entity, entity.position(), HeadTop.reach(entity))) return false;
        if (!owns(id)) {
            int slot = cartonAcross(entity.position()) < 0 ? 1 : 0;
            boolean sharesSlot = residents.containsValue(slot);
            int reservedYoung = FamilyData.get(server).reservedForResidents(candidate -> candidate.equals(id) || owns(candidate));
            if ((sharesSlot && entity.family().adult()) || !fitsResident(sharesSlot, reservedYoung)) return false;
            residents.put(id, slot);
            emptyTicks = 0;
            changed();
        }
        return true;
    }

    /** Each found-shelter occupant needs room to turn at the real stand, including when its neighbour used a fallback. */
    boolean clearsResidents(YukkuriEntity entity, Vec3 stand, double reach) {
        if (!kind().found()) return true;
        var server = (ServerLevel) level;
        for (var id : residents.keySet()) {
            if (server.getEntity(id) instanceof YukkuriEntity other && other != entity && other.isAlive() && contains(other.blockPosition())) {
                double separation = reach + HeadTop.reach(other) + .5 / 16;
                if (other.position().subtract(stand).horizontalDistanceSqr() < separation * separation) return false;
            }
        }
        return true;
    }

    BlockPos foundBed(YukkuriEntity entity) {
        var family = FamilyData.get((ServerLevel)level);
        var id = entity.getUUID();
        int reservedYoung = family.reservedForResidents(candidate -> candidate.equals(id) || residents.containsKey(candidate));
        boolean youngInside = residentIds().stream().anyMatch(other -> level instanceof ServerLevel server
                && server.getEntity(other) instanceof YukkuriEntity child && !child.family().adult() && related(id, other));
        boolean parent = entity.family().adult() && (reservedYoung > 0 || youngInside || family.children(id).stream().anyMatch(child ->
                level instanceof ServerLevel server && server.getEntity(child) instanceof YukkuriEntity y
                        && !y.family().adult() && y.distanceToSqr(entity) < 36));
        // A parent takes the other side; so does a second grown-up when the first is held.
        boolean backTaken = residents.entrySet().stream().anyMatch(e -> e.getValue() == 0 && !e.getKey().equals(id));
        return parent || backTaken && !residents.containsValue(1) ? beds().get(1) : beds().get(0);
    }

    boolean foundUsable(YukkuriEntity entity) {
        return !entity.habitat().roaming() && foundHabitable(entity) && FoundShelter.fits(entity);
    }

    boolean foundHabitable(YukkuriEntity entity) {
        return rainStage == 0 && sound() && (dirt < 65 || entity.status().marks().dirt() >= 3 || entity.body().mold() > 0);
    }

    boolean vacantForInvitation(YukkuriEntity guest) {
        return residents.isEmpty() && level.getEntitiesOfClass(LivingEntity.class, interior(),
                other -> other != guest && other.isAlive() && !other.isSpectator() && cartonTouches(other)).isEmpty();
    }

    public boolean feedResident(Player player, InteractionHand hand, ItemStack food) {
        if (!(level instanceof ServerLevel server)) return false;
        for (var id : residents.keySet()) {
            if (!(server.getEntity(id) instanceof YukkuriEntity y) || !y.isAlive() || !holds(y)
                    || player.distanceToSqr(y) > 16 || !player.hasLineOfSight(y)) continue;
            if (!y.life().acceptsFood(food) && !y.life().canReceiveCareFood(food)) continue;
            return y.interact(player, hand) != InteractionResult.PASS;
        }
        return false;
    }
    /** A grown child leaves the family nest for a cell of its own, next to where it slept. False when the cave has no free cell. */
    public boolean separate(YukkuriEntity entity) {
        Integer slot=residents.get(entity.getUUID());
        if(slot==null)return false;
        if(!sharesBed(entity.getUUID()))return true;
        var beds=beds();var current=slot<beds.size()?beds.get(slot):null;
        int chosen=-1;double nearest=Double.MAX_VALUE;
        for(int free=0;free<capacity();free++)if(!residents.containsValue(free)&&!reservedByLargeBed(beds.get(free))) {
            double distance=current==null?0:beds.get(free).distSqr(current);
            if(distance<nearest){chosen=free;nearest=distance;}
        }
        if(chosen<0)return false;
        if(entity.life().isSleeping())entity.life().bedRemoved(current);
        residents.put(entity.getUUID(),chosen);changed();return true;
    }
    /** True when the family has outgrown the cave: no free cell is left for a new adult or the nest's young. */
    public boolean crowded() { return usedSlots()+extraCells(sharers())>=capacity(); }
    /** The caller has already verified the two real bedding portions at this resident's own usable bed. */
    public boolean completePrivateNest(YukkuriEntity entity) {
        if(level==null||level.isClientSide||kind()!=ShelterBlock.Kind.BURROW||!owns(entity.getUUID())||privateNest(entity.getUUID())||sharesBed(entity.getUUID())||!usable(entity))return false;
        var project=nestProjects.get(entity.getUUID());
        if(project==null||project.materials.size()!=2||project.work<120)return false;
        bedding.build(bed(entity.getUUID()),project.materials);
        nestProjects.remove(entity.getUUID());privateNests.add(entity.getUUID());changed();return true;
    }
    public void release(UUID id) {
        dropNestProject(id);
        boolean removedPrivate=privateNests.remove(id);
        if(removedPrivate)dropBedMaterials(bed(id));
        boolean released=residents.remove(id)!=null;
        if(released||removedPrivate)changed();
    }
    private void dropNestProject(UUID id){
        var project=nestProjects.remove(id);
        if(project!=null&&level!=null&&!level.isClientSide)for(var material:project.materials){
            Containers.dropItemStack(level,worldPosition.getX()+.5,worldPosition.getY(),worldPosition.getZ()+.5,material.copy());
            GameplayLog.world((ServerLevel)level,"habitat","nest material dropped holder={} owner={} item={} count={}",
                    worldPosition,id,material.getItem(),material.getCount());
        }
    }
    public boolean complete() {
        if(level==null)return false;
        for(var pos:ShelterPlacement.positions(worldPosition,kind(),facing())) {
            if(!level.hasChunkAt(pos))return false;
            var state=level.getBlockState(pos);
            if(!state.is(getBlockState().getBlock())||!ShelterBlock.root(pos,state).equals(worldPosition)||state.getValue(ShelterBlock.FACING)!=facing())return false;
        }
        return true;
    }
    public boolean flooded() {
        if(level==null)return false;
        if(!level.getFluidState(entrance()).isEmpty()||!level.getFluidState(worldPosition.below()).isEmpty())return true;
        return beds().stream().anyMatch(pos->!level.getFluidState(pos).isEmpty());
    }
    public boolean sound() {
        return (kind()==ShelterBlock.Kind.BURROW||condition>0) && complete() && !beds().isEmpty() && !flooded()
                && switch (kind()) {
                    case CARDBOARD -> cartonHasFloor();
                    case BURROW -> NaturalShelter.burrowEnclosed(level, worldPosition, naturalBeds, enclosure);
                    default -> beds().stream().allMatch(pos -> NaturalShelter.enclosed(level, pos));
                };
    }
    public boolean usable(YukkuriEntity entity) {
        var bed=bed(entity.getUUID());
        if (kind().found()) return bed != null && foundUsable(entity) && FoundShelter.canTakeFoundShelter(entity);
        return bed!=null&&!SettlementEvents.shelterBarred(entity)&&sound()&&moisture<85&&dirt<90&&entity.life().dryStand(bed)&&(entity.life().dryStand(entrance())||DenBarrier.sealed(this));
    }
    public boolean insulated() { return lining>=3&&moisture<55&&(kind()==ShelterBlock.Kind.BURROW||condition>=40); }
    public boolean suitableForYoung(int children) {
        if(!sound()||(kind()==ShelterBlock.Kind.CARDBOARD&&condition<40)||moisture>=60||dirt>=65||lining<2)return false;
        int reserved=FamilyData.get((ServerLevel)level).reservedForResidents(residents::containsKey);
        // The young sleep in one family nest that grows by a cell for every three of them.
        return usedSlots()+extraCells(sharers()+reserved+children)<=capacity();
    }
    public static boolean bedding(ItemStack stack) { return stack.is(ItemTags.LEAVES)||stack.is(Items.PAPER)||stack.is(Items.SHORT_GRASS)||stack.is(Items.WHEAT); }
    public boolean repairMaterial(ItemStack stack) { return kind()==ShelterBlock.Kind.BURROW&&stack.is(Items.STICK); }
    public boolean needsMaterial(ItemStack stack) { return (branches<3||condition<95)&&repairMaterial(stack)||(lining<4||dirt>=30||moisture>=60)&&bedding(stack); }
    /** Capacity follows the actual item/components in each occupied slot; empty slots use ordinary forage for planning. */
    public int foodCapacity() { var pile=pile();return pile==null?ForagePileBlockEntity.SLOTS*Items.SHORT_GRASS.getDefaultInstance().getMaxStackSize():pile.capacity(); }
    public int foodSpace(ItemStack incoming) { var pile=ensurePile();return pile==null?0:pile.foodSpace(incoming); }
    public boolean accepts(ItemStack stack) { return !stack.isEmpty()&&(needsMaterial(stack)||foodSpace(stack)>0); }
    public boolean deposit(ItemStack stack) {
        if(stack.getCount()!=1)return false;
        if((branches<3||condition<95)&&repairMaterial(stack)){branches=Math.min(3,branches+1);condition=Math.min(100,condition+15);changed();return true;}
        if((lining<4||dirt>=30||moisture>=60)&&bedding(stack)){
            if (lining < 4) {
                lining++;
                bedding.lining.add(stack.copy());
            } else if (kind().found()) return false;
            dirt=Math.max(0,dirt-30);moisture=Math.max(0,moisture-10);changed();return true;
        }
        return depositFood(stack);
    }
    /** One portion straight onto the food pile, whether or not the lining or the repair also wants it. */
    public boolean depositFood(ItemStack stack) {
        if(stack.getCount()!=1||foodSpace(stack)==0)return false;
        return returnFood(stack).isEmpty();
    }
    public ItemStack takeFood(YukkuriEntity entity) {
        var pile=pile();
        return pile==null||!owns(entity.getUUID())?ItemStack.EMPTY:pile.take(entity.life()::seeksFood);
    }
    /** A resident may collect a real portion for a child; selection follows the actual eater's acceptance. */
    public ItemStack takeFood(YukkuriEntity resident,YukkuriEntity eater) {
        var pile=pile();
        if(pile==null||!owns(resident.getUUID()))return ItemStack.EMPTY;
        return pile.take(stack->eater.life().acceptsFood(stack));
    }
    /** Preview never reserves or transfers stock; the caller cannot mutate the stored stack. */
    public ItemStack foodFor(YukkuriEntity entity) {
        var pile=pile();
        return pile==null||!owns(entity.getUUID())?ItemStack.EMPTY:pile.peek(entity.life()::seeksFood);
    }
    private ItemStack foodFor(YukkuriEntity resident,YukkuriEntity eater) {
        var pile=pile();
        if(pile==null||!owns(resident.getUUID()))return ItemStack.EMPTY;
        return pile.peek(stack->eater.life().acceptsFood(stack));
    }
    public boolean hasFoodFor(YukkuriEntity entity) { return !foodFor(entity).isEmpty(); }
    public boolean hasFoodFor(YukkuriEntity resident,YukkuriEntity eater) { return !foodFor(resident,eater).isEmpty(); }
    /** One synchronous ownership transfer, only while the resident's mouth is at the edge of the pile. */
    public boolean beginStoredMeal(YukkuriEntity entity) {
        var pile=pile();
        if(level==null||level.isClientSide||pile==null||entity.level()!=level||!usable(entity)
                ||entity.inert()||entity.isPassenger()||entity.operations().active()||entity.life().isSleeping()
                ||entity.isOnFire()||entity.isInWaterOrBubble()||entity.life().drugSleep()>0
                ||entity.distanceToSqr(pile.standPoint(entity))>=.64
                ||!entity.life().dryStand(entity.blockPosition()))return false;
        var portion=foodFor(entity);
        if(portion.isEmpty()||!entity.life().beginMeal(portion,null,false))return false;
        int stockBefore = pile.food();
        var taken = pile.take(stack->ItemStack.isSameItemSameComponents(stack,portion));
        GameplayLog.event(entity, "habitat", "stored meal handed off home={} store={} item={} taken={} stock={} -> {} nutrition={}",
                getBlockPos(), pile.getBlockPos(), portion.getItem(), taken.getCount(), stockBefore, pile.food(), entity.life().nutrition());
        return true;
    }
    /** Transfer by copy, returning any unaccepted remainder to the caller; never overfill or drop it remotely. */
    public ItemStack returnFood(ItemStack stack) {
        var pile=ensurePile();
        return pile==null?stack.copy():pile.returnFood(stack);
    }
    // ---- the forage pile block (储粮堆) ----
    /** The pile already linked to this shelter; never places anything. */
    public ForagePileBlockEntity pile() {
        if(level==null||pilePos==null||!level.hasChunkAt(pilePos))return null;
        return level.getBlockEntity(pilePos) instanceof ForagePileBlockEntity pile&&!pile.isRemoved()?pile:null;
    }
    /** The linked pile, or a new one set beside the entrance (an unowned pile there is adopted). Tries at most every 100 ticks. */
    public ForagePileBlockEntity ensurePile() {
        var pile=pile();
        if(pile!=null||!(level instanceof ServerLevel server)||server.getGameTime()<nextPileTry||!sound())return pile;
        nextPileTry=server.getGameTime()+100;
        if(kind()==ShelterBlock.Kind.BURROW&&naturalPile!=null)return ensureInnerPile(server);
        var facing=facing();var left=facing.getCounterClockWise();var mouth=entrance();
        // Order: straight ahead of the mouth, then beside it, then further out. The stand side faces the mouth's column.
        int[][] spots={{1,0},{1,1},{1,-1},{0,1},{0,-1},{2,0},{2,1},{2,-1}};
        BlockPos[] cells=new BlockPos[spots.length];Direction[] sides=new Direction[spots.length];
        for(int i=0;i<spots.length;i++) {
            cells[i]=mouth.relative(facing,spots[i][0]).relative(left,spots[i][1]);
            sides[i]=spots[i][1]==0?facing.getOpposite():spots[i][1]>0?left.getOpposite():left;
            if(server.hasChunkAt(cells[i])&&server.getBlockEntity(cells[i]) instanceof ForagePileBlockEntity free&&free.ownerFree(server,worldPosition))
                return link(free,cells[i],sides[i]);
        }
        for(int i=0;i<spots.length;i++) {
            var cell=cells[i];var stand=cell.relative(sides[i]);
            if(!server.hasChunkAt(cell)||!server.hasChunkAt(stand)||!server.getBlockState(cell).isAir()||!server.getFluidState(cell).isEmpty()
                    ||contains(cell)||cell.equals(mouth)||!SupplyPiles.supported(server,cell)
                    ||!NaturalShelter.stand(server,stand))continue;
            if(!server.setBlock(cell,ModBlocks.FORAGE_PILE.get().defaultBlockState(),3))continue;
            if(server.getBlockEntity(cell) instanceof ForagePileBlockEntity placed)return link(placed,cells[i],sides[i]);
            server.removeBlock(cell,false);
        }
        return null;
    }
    /** The store cell lies inside the cavity, off the line from the mouth to the nest; nothing is ever put outside the door. */
    private ForagePileBlockEntity ensureInnerPile(ServerLevel server) {
        var cell=naturalPile;Direction side=null;
        for(var dir:Direction.Plane.HORIZONTAL)if(naturalPileStand!=null&&cell.relative(dir).equals(naturalPileStand))side=dir;
        if(side==null||!server.hasChunkAt(cell))return null;
        if(server.getBlockEntity(cell) instanceof ForagePileBlockEntity free)return free.ownerFree(server,worldPosition)?link(free,cell,side):null;
        if(!server.getBlockState(cell).isAir()||!server.getFluidState(cell).isEmpty()||!SupplyPiles.supported(server,cell)
                ||!NaturalShelter.stand(server,naturalPileStand))return null;
        if(!server.setBlock(cell,ModBlocks.FORAGE_PILE.get().defaultBlockState(),3))return null;
        if(server.getBlockEntity(cell) instanceof ForagePileBlockEntity placed)return link(placed,cell,side);
        server.removeBlock(cell,false);return null;
    }
    private ForagePileBlockEntity link(ForagePileBlockEntity pile,BlockPos cell,Direction side) {
        pile.setApproach(side);pile.setOwner(worldPosition);pilePos=cell.immutable();
        changed();return pile;
    }
    public void initializeEncounter(int count) {
        initializeEncounter(count, 50);
    }
    /** Deep-winter spawns start with the autumn-gathered stock scaled by household size and adult providence (not a 10-day gift). */
    public void initializeEncounter(int count, int providence) {
        lining=4;branches=kind()==ShelterBlock.Kind.BURROW?2:0;
        bedding.lining.clear();
        for(int i=0;i<lining;i++)bedding.lining.add(new ItemStack(Items.SHORT_GRASS));
        // The first stock is a real heap of grass on the pile, if a spot beside the entrance is free.
        nextPileTry=0;var pile=ensurePile();
        boolean winter=level!=null&&io.github.longshou.mcyukkuri.season.Seasons.enabled()
                &&io.github.longshou.mcyukkuri.season.Seasons.at(level,worldPosition)==io.github.longshou.mcyukkuri.season.Season.WINTER;
        int stock=winter?Math.min(32,Math.max(4,count*(2+Math.clamp(Math.round(providence/25.0f),0,3))))
                :Math.min(12,Math.max(2,count*2));
        if(pile!=null)pile.returnFood(new ItemStack(Items.SHORT_GRASS,Math.min(pile.capacity(),stock)));
        changed();
    }
    public List<ItemEntity> wasteInside() {
        return level.getEntitiesOfClass(ItemEntity.class,interior(),item->item.isAlive()&&contains(item.blockPosition())&&item.getItem().is(ModItems.WASTE.get()));
    }
    public void cleaned() { dirt=Math.max(0,dirt-30);changed(); }
    public void fouled() { dirt = Math.min(100, dirt + 6); changed(); }
    public void clean(Player player) {
        for(var waste:wasteInside()) {
            var stack=waste.getItem().copy();player.getInventory().add(stack);
            if(stack.isEmpty())waste.discard();else waste.setItem(stack);
        }
        dirt=0;moisture=Math.max(0,moisture-10);changed();
        player.displayClientMessage(Component.translatable("shelter.mcyukkuri.cleaned"),true);
    }
    private void watchFloors(ServerLevel server) {
        var cells=new LinkedHashSet<Long>();
        for(var bed:naturalBeds)cells.add(bed.asLong());
        for(var bed:largeBeds)for(var at:BlockPos.betweenClosed(bed.offset(-1,0,-1),bed.offset(1,0,1)))cells.add(at.asLong());
        BurrowFloorData.of(server).watch(worldPosition,cells);
    }
    /** A floor can lose support while its doorway is in an unloaded chunk. Keep that event even if soil is replaced. */
    public static void floorChanged(ServerLevel level, BlockPos below) {
        var floor=below.above();
        var data=BurrowFloorData.of(level);
        var owners=data.floors.owners(floor.asLong());
        if(owners.isEmpty() || NestSupport.below(level,floor))return;
        for(long owner:Set.copyOf(owners)){
            data.lost(owner,floor.asLong());
            var at=BlockPos.of(owner);
            var chunk=level.getChunkSource().getChunkNow(at.getX()>>4,at.getZ()>>4);
            if(chunk!=null && chunk.getBlockEntities().get(at) instanceof ShelterBlockEntity den)den.applyLostFloors(level,data);
        }
    }
    private void reconcileFloors(ServerLevel server) {
        var data=BurrowFloorData.of(server);
        var watch=data.floors.homes.get(worldPosition.asLong());
        if(watch==null)return;
        for(long cell:watch.floors()){
            var floor=BlockPos.of(cell);
            if(server.hasChunkAt(floor) && !NestSupport.below(server,floor))data.lost(worldPosition.asLong(),cell);
        }
        applyLostFloors(server,data);
    }
    private static boolean largeBedFloor(BlockPos bed,BlockPos floor){
        return bed.getY()==floor.getY() && Math.abs(bed.getX()-floor.getX())<=1 && Math.abs(bed.getZ()-floor.getZ())<=1;
    }
    private void applyLostFloors(ServerLevel server,BurrowFloorData data){
        for(long cell:data.floors.pending(worldPosition.asLong())){
            var floor=BlockPos.of(cell);
            // Spawn the physical portions only when their actual beds can receive item entities.
            if(!server.hasChunkAt(floor) || largeBeds.stream().anyMatch(bed->largeBedFloor(bed,floor)&&!server.hasChunkAt(bed)))continue;
            removeFloor(server,floor);
        }
    }
    private void dropBedMaterials(BlockPos bed){
        var at=level.hasChunkAt(bed)?bed:worldPosition;
        for(var item:bedding.take(bed))Block.popResource(level,at,item);
    }
    private void removeFloor(ServerLevel server, BlockPos floor) {
        for(var bed:List.copyOf(largeBeds)){
            if(largeBedFloor(bed,floor)){
                largeBeds.remove(bed);
                dropBedMaterials(bed);
                releaseSleepers(server,bed);
            }
        }
        int slot=naturalBeds.indexOf(floor);
        if(slot>=0){
            releaseSleepers(server,floor);
            naturalBeds=naturalBeds.stream().filter(p->!p.equals(floor)).toList();
            residents.replaceAll((id,index)->index>slot?index-1:index);
        }
        largeBedWork.remove(floor);
        watchFloors(server);
        changed();
    }
    private void releaseSleepers(ServerLevel server, BlockPos floor) {
        for(var id:residentIds())if(floor.equals(bed(id))){
            if(server.getEntity(id) instanceof YukkuriEntity y && y.habitat().shelter()==this){
                y.life().bedRemoved(floor);
                y.habitat().release();
            }else release(id);
        }
    }
    public void tick() {
        if(level==null||level.isClientSide||dismantling)return;
        var server = (ServerLevel)level;
        if (kind()==ShelterBlock.Kind.CARDBOARD) {
            if (!cartonAreaLoaded(server)) return;
            // Persist the phase of the weather counter even if this chunk is saved between samples.
            level.blockEntityChanged(worldPosition);
        }
        ticks++;
        if(kind()==ShelterBlock.Kind.BURROW && (firstFloorCheck || ticks%100==0)){
            if(firstFloorCheck)watchFloors(server);
            firstFloorCheck=false;
            reconcileFloors(server);
        }
        if(ticks%100!=0) {
            if(kind()==ShelterBlock.Kind.CARDBOARD&&moisture>=80&&updateRainStage(server))changed();
            return;
        }
        if(kind()==ShelterBlock.Kind.BURROW&&naturalBeds.isEmpty()){dismantle();return;}
        var parts=ShelterPlacement.positions(worldPosition,kind(),facing());
        if (!parts.stream().allMatch(level::hasChunkAt)) return;
        if (kind()==ShelterBlock.Kind.CARDBOARD) removeOldCartonParts();
        if(!complete()) {dismantle();return;}
        var families=FamilyData.get(server);
        for(var id:residentIds()){
            var p=families.person(id);
            if(p!=null&&(p.status==FamilyData.Status.DEAD||p.status==FamilyData.Status.REMOVED)
                || kind().found() && (!(server.getEntity(id) instanceof YukkuriEntity y) || !y.isAlive()
                        || !contains(y.blockPosition()) && !entrance().equals(y.blockPosition())))release(id);
        }
        if (kind().found()) {
            tickFound(server);
            return;
        }
        boolean rain=beds().stream().anyMatch(pos->level.isRainingAt(pos.above()));
        if(flooded())moisture=Math.min(100,moisture+20);
        else if(rain)moisture=Math.min(100,moisture+8);
        else moisture=Math.max(0,moisture-4);
        soaked=moisture>=90?soaked+100:0;
        if(soaked>2400&&residents.size()>=3&&ModRandom.world(server).nextInt(YukkuriConfig.COLLAPSE_ONE_IN.get())==0
                &&SettlementEvents.tryCollapse(server,this))return;
        int waste=wasteInside().stream().mapToInt(item->item.getItem().getCount()).sum();
        if(waste>0)dirt=Math.min(100,dirt+Math.min(10,waste*2));
        else if(ticks%400==0&&residents.size()>0)dirt=Math.min(100,dirt+1);
        if(moisture>=60&&ticks%400==0)condition=Math.max(0,condition-1);
        if(moisture>=75&&lining>0&&ticks%1200==0){
            lining--;
            if(!bedding.lining.isEmpty())bedding.lining.removeFirst();
        }
        // Stores keep longer in autumn and winter air and spoil faster in summer heat. [original]
        int rot=moisture>=60?1200:6000;
        if(level instanceof ServerLevel&&Seasons.enabled()) {
            var season=Seasons.at(level,worldPosition);
            if(season==Season.AUTUMN||season==Season.WINTER)rot=rot*3/2;else if(season==Season.SUMMER)rot=rot/2;
        }
        var stored=pile();
        if(ticks%rot==0&&stored!=null&&!stored.raid().isEmpty())dirt=Math.min(100,dirt+3);
        if(stored==null&&!residents.isEmpty())ensurePile(); // an empty, unclaimed shelter does not grow a store on its own
        changed();
    }

    private void tickFound(ServerLevel server) {
        boolean blocked = !level.getBlockState(entrance()).getCollisionShape(level, entrance()).isEmpty()
                || !NaturalShelter.stand(level, entrance());
        boolean fire = ShelterPlacement.positions(worldPosition, kind(), facing()).stream().anyMatch(this::touchesFire);
        boolean unsupported = !cartonHasFloor();
        if (flooded() || blocked || fire || unsupported) {
            dismantle(flooded() ? "flooded" : fire ? "fire" : unsupported ? "unsupported" : "closed");
            return;
        }
        emptyTicks = residents.isEmpty() ? Math.min(24000, emptyTicks + 100) : 0;
        int previousStage = rainStage;
        moisture = Math.clamp(moisture + (level.isRainingAt(worldPosition.above(kind().height)) ? 10 : -5), 0, 100);
        updateRainStage(server);
        if (moisture == 100 && previousStage == 2 && rainStage == 2) {
            server.levelEvent(2001, worldPosition, Block.getId(getBlockState()));
            condition = 0;
            dismantle("rain_collapse");
            return;
        }
        for (var id : residents.keySet()) if (server.getEntity(id) instanceof YukkuriEntity y)
            dirt = Math.min(100, dirt + (y.body().mold() > 0 ? 2 : y.status().marks().dirt() >= 3 ? 1 : 0));
        changed();
    }

    private AABB cartonOccupantArea() { return interior().inflate(1); }

    private boolean cartonAreaLoaded(ServerLevel server) {
        var area = cartonOccupantArea();
        int minX = SectionPos.blockToSectionCoord(area.minX), maxX = SectionPos.blockToSectionCoord(area.maxX);
        int minZ = SectionPos.blockToSectionCoord(area.minZ), maxZ = SectionPos.blockToSectionCoord(area.maxZ);
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++)
            if (server.getChunkSource().getChunkNow(x,z) == null || !server.areEntitiesLoaded(ChunkPos.asLong(x,z))) return false;
        return true;
    }

    private boolean cartonHasFloor() {
        var side = facing().getClockWise();
        var floor = worldPosition.below();
        return sturdyFloor(floor) && sturdyFloor(floor.relative(side)) && sturdyFloor(floor.relative(side.getOpposite()));
    }

    private boolean sturdyFloor(BlockPos floor) { return level.getBlockState(floor).isFaceSturdy(level,floor,Direction.UP); }

    private boolean updateRainStage(ServerLevel server) {
        int stage = moisture >= 80 ? 2 : moisture >= 55 ? 1 : 0;
        // The soaked roof, walls and flap intrude into the exit. Check the footprint on each wet tick so a returning
        // body clears the soaked look promptly. Moisture and collapse still follow their usual weather tick.
        if (stage == 2 && !server.getEntitiesOfClass(LivingEntity.class, cartonOccupantArea(),
                entity -> entity.isAlive() && !entity.isSpectator() && cartonTouches(entity)).isEmpty()) stage = 1;
        if (stage == rainStage) return false;
        GameplayLog.world(server, "habitat", "found rain stage={} -> {} shelter={} moisture={}", rainStage, stage, worldPosition, moisture);
        rainStage = stage;
        return true;
    }

    private boolean touchesFire(BlockPos part) {
        for (var side : Direction.values()) {
            var neighbor = part.relative(side);
            if (level.hasChunkAt(neighbor) && level.getBlockState(neighbor).is(BlockTags.FIRE)) return true;
        }
        return false;
    }
    /** Older 3×3 cartons retain these part IDs in chunk data. The core and six shared parts keep their save data. */
    private void removeOldCartonParts() {
        for (var pos : BlockPos.betweenClosed(worldPosition.offset(-1,0,-1),worldPosition.offset(1,1,1))) {
            if (ShelterBlock.cartonPart(pos.subtract(worldPosition),facing()) || !level.hasChunkAt(pos)) continue;
            var state=level.getBlockState(pos);
            if (state.is(getBlockState().getBlock()) && state.getValue(ShelterBlock.FACING)==facing()
                    && ShelterBlock.root(pos,state).equals(worldPosition)) level.removeBlock(pos,false);
        }
    }
    public Component description() {
        if(kind()==ShelterBlock.Kind.BURROW)return Component.translatable("shelter.mcyukkuri.inspect_natural",occupants(),capacity(),branches,condition,moisture,lining,food(),dirt,
                Component.translatable("shelter.mcyukkuri."+(flooded()?"flooded":rainSheltered(worldPosition)?"cave":"pit")));
        return Component.translatable("shelter.mcyukkuri.inspect",Component.translatable("block.mcyukkuri."+kind().id),occupants(),capacity(),condition,moisture,lining,food(),dirt,
                Component.translatable("shelter.mcyukkuri."+(flooded()?"flooded":condition==0?"ruined":insulated()?"insulated":"exposed")));
    }
    public void dismantle() { dismantle("broken"); }
    void dismantle(String reason) { clearStructure(true, reason); }
    public void rollback() { clearStructure(false, "rollback"); }
    private void dropFoundMaterial(ItemStack stack, String reason) {
        Containers.dropItemStack(level, worldPosition.getX()+.5, worldPosition.getY(), worldPosition.getZ()+.5, stack.copy());
        if (level instanceof ServerLevel server)
            GameplayLog.world(server, "habitat", "drop item={} count={} source=shelter at={} reason={}",
                    stack.getItem(), stack.getCount(), worldPosition, reason);
    }

    private void clearStructure(boolean drops, String reason) {
        if(dismantling||level==null)return;dismantling=true;
        if(kind()==ShelterBlock.Kind.BURROW && level instanceof ServerLevel server)BurrowFloorData.of(server).watch(worldPosition,Set.of());
        if (kind()==ShelterBlock.Kind.CARDBOARD) removeOldCartonParts();
        if(drops){
            for(var id:List.copyOf(nestProjects.keySet()))dropNestProject(id);
            for(var bed:List.copyOf(bedding.beds.keySet()))dropBedMaterials(bed);
            for(var stack:bedding.lining)dropFoundMaterial(stack,reason);
            if (kind().found()) {
                dropFoundMaterial(new ItemStack(Items.PAPER, condition > 0 ? 3 : 1), reason);
            } else Containers.dropItemStack(level, worldPosition.getX()+.5, worldPosition.getY(), worldPosition.getZ()+.5,
                    new ItemStack(Items.STICK, branches));
        }
        // A collapse leaves the heap where it lies (its portions stay real); a rollback removes the unused pile with the shelter.
        var heap=pile();
        if((!drops||kind().found())&&heap!=null){if(!drops)heap.drain();level.removeBlock(heap.getBlockPos(),false);}
        pilePos=null;
        if (drops && kind().found() && level instanceof ServerLevel server) {
            for (var y : server.getEntitiesOfClass(YukkuriEntity.class, interior().inflate(1), entity -> contains(entity.blockPosition()))) {
                y.life().foundShelterRemoved(worldPosition, reason.equals("rain_collapse"));
                GameplayLog.event(y, "habitat", "found ejected shelter={} reason={}", worldPosition, reason);
            }
            GameplayLog.world(server, "habitat", "found removed shelter={} reason={}", worldPosition, reason);
        }
        residents.clear();privateNests.clear();nestProjects.clear();
        var positions=new ArrayList<>(ShelterPlacement.positions(worldPosition,kind(),facing()));positions.remove(worldPosition);positions.add(worldPosition);
        for(var pos:positions)if(level.hasChunkAt(pos)){
            var state=level.getBlockState(pos);
            if(state.is(getBlockState().getBlock())&&state.getValue(ShelterBlock.FACING)==facing()
                    &&ShelterBlock.root(pos,state).equals(worldPosition))level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);
        }
    }
    private void changed() {
        setChanged();
        if(level==null||level.isClientSide)return;
        var update=getUpdateTag(level.registryAccess());
        if(update.equals(lastSent))return;
        lastSent=update;
        level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),3);
    }
    @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider registries) {
        super.saveAdditional(tag,registries);tag.putInt("Version",3);saveSite(tag);
        if(pilePos!=null)tag.putLong("Pile",pilePos.asLong());
        tag.putInt("Condition",condition);tag.putInt("Moisture",moisture);tag.putInt("Lining",lining);tag.putInt("Dirt",dirt);tag.putInt("Ticks",ticks);
        if (kind().found()) {
            tag.putInt("EmptyTicks",emptyTicks);tag.putInt("RainStage",rainStage);
        }
        tag.put("LiningMaterials",saveMaterials(bedding.lining,registries));
        var beds=new ListTag();
        bedding.beds.forEach((pos,portions)->{
            var entry=new CompoundTag();entry.putLong("Pos",pos.asLong());
            entry.put("Materials",saveMaterials(portions,registries));beds.add(entry);
        });
        tag.put("BedMaterials",beds);
        saveResidents(tag,registries);
    }
    @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider registries) {
        firstFloorCheck=true;
        super.loadAdditional(tag,registries);loadSite(tag);
        pilePos=tag.contains("Pile")?BlockPos.of(tag.getLong("Pile")):null;
        // Old village templates supplied only the block entity ID and could save a zero-condition core.
        condition=Math.clamp(tag.getInt("Condition"),0,100);
        if (kind()==ShelterBlock.Kind.CARDBOARD && condition==0) condition=100;
        moisture=Math.clamp(tag.getInt("Moisture"),0,100);lining=Math.clamp(tag.getInt("Lining"),0,4);
                dirt=Math.clamp(tag.getInt("Dirt"),0,100);ticks=Math.max(0,tag.getInt("Ticks"));
        loadResidents(tag,registries);
        emptyTicks=tag.getInt("EmptyTicks");rainStage=tag.getInt("RainStage");
        bedding.lining.clear();
        bedding.lining.addAll(loadMaterials(tag,tag.contains("LiningMaterials")?"LiningMaterials":"FoundBedding",registries));
        bedding.beds.clear();
        for(var raw:tag.getList("BedMaterials",Tag.TAG_COMPOUND)){
            var entry=(CompoundTag)raw;
            bedding.build(BlockPos.of(entry.getLong("Pos")),loadMaterials(entry,"Materials",registries));
        }
    }
    private static ListTag saveMaterials(List<ItemStack> portions,HolderLookup.Provider registries){
        var list=new ListTag();
        for(var stack:portions)list.add(stack.save(registries));
        return list;
    }
    private static List<ItemStack> loadMaterials(CompoundTag tag,String key,HolderLookup.Provider registries){
        var portions=new ArrayList<ItemStack>();
        for(var raw:tag.getList(key,Tag.TAG_COMPOUND)){
            var stack=ItemStack.parseOptional(registries,(CompoundTag)raw);
            if(!stack.isEmpty())portions.add(stack);
        }
        return portions;
    }
    private void saveResidents(CompoundTag tag,HolderLookup.Provider registries) {
        tag.putLongArray("LargeBeds",largeBeds.stream().mapToLong(BlockPos::asLong).toArray());
        var largeWork=new ListTag();largeBedWork.forEach((pos,work)->{var entry=new CompoundTag();entry.putLong("Pos",pos.asLong());entry.putInt("Work",work);largeWork.add(entry);});tag.put("LargeBedWork",largeWork);
        ListTag residentsTag=new ListTag();residents.forEach((id,slot)->{var entry=new CompoundTag();entry.putUUID("Id",id);entry.putInt("Bed",slot);residentsTag.add(entry);});
                tag.put("Residents",residentsTag);
        ListTag privateTag=new ListTag();privateNests.forEach(id->{var entry=new CompoundTag();entry.putUUID("Id",id);privateTag.add(entry);});tag.put("PrivateNests",privateTag);
        ListTag projects=new ListTag();nestProjects.forEach((id,project)->{
            var entry=new CompoundTag();entry.putUUID("Id",id);entry.putInt("Work",project.work);
            var materials=new ListTag();for(var material:project.materials)materials.add(material.save(registries));
            entry.put("Materials",materials);projects.add(entry);
        });tag.put("NestProjects",projects);
    }
    private void loadResidents(CompoundTag tag,HolderLookup.Provider registries) {
        largeBeds.clear();for(long pos:tag.getLongArray("LargeBeds"))if(largeBeds.size()<16)largeBeds.add(BlockPos.of(pos));
        largeBedWork.clear();for(var raw:tag.getList("LargeBedWork",Tag.TAG_COMPOUND)){var entry=(CompoundTag)raw;if(largeBedWork.size()<16)largeBedWork.put(BlockPos.of(entry.getLong("Pos")),Math.clamp(entry.getInt("Work"),0,120));}
        residents.clear();for(Tag raw:tag.getList("Residents",Tag.TAG_COMPOUND)){var entry=(CompoundTag)raw;int slot=entry.getInt("Bed");if(entry.hasUUID("Id")&&slot>=0
                &&slot<capacity())residents.put(entry.getUUID("Id"),slot);}
        privateNests.clear();for(Tag raw:tag.getList("PrivateNests",Tag.TAG_COMPOUND)){var entry=(CompoundTag)raw;if(entry.hasUUID("Id")
                &&residents.containsKey(entry.getUUID("Id")))privateNests.add(entry.getUUID("Id"));}
        nestProjects.clear();for(Tag raw:tag.getList("NestProjects",Tag.TAG_COMPOUND)){
            var entry=(CompoundTag)raw;if(!entry.hasUUID("Id")||!owns(entry.getUUID("Id"))||privateNest(entry.getUUID("Id")))continue;
            var project=new NestProject();
            for(var material:entry.getList("Materials",Tag.TAG_COMPOUND)){
                var stack=ItemStack.parseOptional(registries,(CompoundTag)material);
                if(project.materials.size()<2&&!stack.isEmpty()&&bedding(stack))project.materials.add(stack.copyWithCount(1));
            }
            if(!project.materials.isEmpty()){project.work=Math.clamp(entry.getInt("Work"),0,project.materials.size()*60);nestProjects.put(entry.getUUID("Id"),project);}
        }
    }
    private void saveSite(CompoundTag tag) {
        tag.putLongArray("NaturalBeds",naturalBeds.stream().mapToLong(BlockPos::asLong).toArray());tag.putInt("Branches",branches);
        if(naturalEntrance!=null)tag.putLong("NaturalEntrance",naturalEntrance.asLong());
        if(naturalPile!=null&&naturalPileStand!=null){tag.putLong("NaturalPile",naturalPile.asLong());tag.putLong("NaturalPileStand",naturalPileStand.asLong());}
    }
    private void loadSite(CompoundTag tag) {
        naturalBeds=Arrays.stream(tag.getLongArray("NaturalBeds")).mapToObj(BlockPos::of)
                .filter(pos->pos.getY()==worldPosition.getY()&&Math.abs(pos.getX()-worldPosition.getX())<=NaturalShelter.RADIUS
                        &&Math.abs(pos.getZ()-worldPosition.getZ())<=NaturalShelter.RADIUS).distinct().limit(NaturalShelter.MAX_CELLS).toList();
        naturalPile=tag.contains("NaturalPile")&&tag.contains("NaturalPileStand")?BlockPos.of(tag.getLong("NaturalPile")):null;
        naturalPileStand=naturalPile==null?null:BlockPos.of(tag.getLong("NaturalPileStand"));
        if(naturalPile!=null&&(naturalPile.getY()!=worldPosition.getY()||naturalPile.distManhattan(naturalPileStand)!=1)){naturalPile=null;naturalPileStand=null;}
        branches=Math.clamp(tag.getInt("Branches"),0,3);
        naturalEntrance=tag.contains("NaturalEntrance")?BlockPos.of(tag.getLong("NaturalEntrance")):null;
        if(naturalEntrance!=null&&(!naturalEntrance.atY(worldPosition.getY()).equals(worldPosition.relative(facing()))
                ||naturalEntrance.getY()<worldPosition.getY()||naturalEntrance.getY()>worldPosition.getY()+1))naturalEntrance=null;
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        var tag=super.getUpdateTag(registries);if(pilePos!=null)tag.putLong("Pile",pilePos.asLong());saveSite(tag);saveResidents(tag,registries);tag.putInt("Condition",condition);
                tag.putInt("Moisture",moisture);tag.putInt("Lining",lining);tag.putInt("Dirt",dirt);tag.putInt("RainStage",rainStage);return tag;
    }
    @Override public void handleUpdateTag(CompoundTag tag,HolderLookup.Provider registries) { pilePos=tag.contains("Pile")?BlockPos.of(tag.getLong("Pile")):null;loadSite(tag);
            loadResidents(tag,registries);condition=tag.getInt("Condition");moisture=tag.getInt("Moisture");lining=tag.getInt("Lining");dirt=tag.getInt("Dirt");rainStage=tag.getInt("RainStage"); }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
    @Override public void onDataPacket(Connection connection,ClientboundBlockEntityDataPacket packet,HolderLookup.Provider registries) {
        handleUpdateTag(packet.getTag(),registries);
    }
}
