package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.PetRequests;
import net.minecraft.world.entity.Entity;
import io.github.longshou.mcyukkuri.body.DetachedItems;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import java.util.UUID;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Arrays;
import net.minecraft.server.level.ServerLevel;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.social.Departure;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.shop.ShopKind;
import io.github.longshou.mcyukkuri.shop.ShopRegistry;
import io.github.longshou.mcyukkuri.motor.surface.BedContainer;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import io.github.longshou.mcyukkuri.registry.ModItems;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;

public final class CareBlockEntity extends BlockEntity implements Container {
    private final NonNullList<ItemStack> items;
    private final LinkedHashMap<UUID,Integer> residents=new LinkedHashMap<>();
    private final LinkedHashMap<UUID,NestLayout.Place> resting=new LinkedHashMap<>();
    public Vec3 restOffset(UUID id){var p=resting.get(id);return p==null?new Vec3(0,.1,0):new Vec3(p.x(),.1,p.z());}
    private double wasteVolume;
    private int water;
    private ItemStack displayFood = ItemStack.EMPTY;
    private int visibleFoodCount;
    /** Dye-selected look (CareStyles); "" is the default. Saved and synced with the block. */
    private String pattern="";
    public CareBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.CARE.get(), pos, state);
        items = NonNullList.withSize(kind() == CareBlock.Kind.WATERER ? 0 : 9, ItemStack.EMPTY);
    }
    public CareBlock.Kind kind() { return ((CareBlock)getBlockState().getBlock()).kind(); }
    public UUID resident() { return residents.keySet().stream().findFirst().orElse(null); }
    public boolean owns(UUID id){return residents.containsKey(id);}
    public List<UUID> residentIds(){return List.copyOf(residents.keySet());}
    public boolean largeNest(){return getBlockState().getBlock() instanceof LargeNestBlock;}
    public boolean canopyNest(){return getBlockState().is(ModBlocks.PREDATOR_NEST.get());}
    /** Ground centre of the bed: this block's centre, or for a 2x2 nest the shared corner of its four cells. */
    public BlockPos northWest(){return largeNest()?LargeNestBlock.northWest(getBlockState(),worldPosition):worldPosition;}
    public Vec3 centre(){return largeNest()?Vec3.atLowerCornerOf(northWest()).add(1,0,1):Vec3.atBottomCenterOf(worldPosition);}
    /** The cells this bed stands on (a 2x2 nest's four, else its one), one block high. A body is on the nest when its box lies
     *  over this floor (rim included), never by the cell its feet round into: {@link #holds}. */
    public AABB footprint(){int size=largeNest()?2:1;var nw=northWest();return new AABB(nw.getX(),nw.getY(),nw.getZ(),nw.getX()+size,nw.getY()+1,nw.getZ()+size);}
    /** Whether {@code body}'s box lies over this bed's floor at its own level: on the nest, not beside or beneath it. */
    public boolean holds(Entity body){return footprint().intersects(body.getBoundingBox());}
    /** The level floor and visible hollow that resting bodies must fit (sizes in NestResting), around {@link #centre()}. */
    public NestResting.Bed bed(){
        if(getBlockState().getBlock() instanceof PetNestBlock)return PetNestBlock.bed(getBlockState());
        return canopyNest()?NestResting.PREDATOR_AERIE:largeNest()?NestResting.LARGE:NestResting.LEDGE;
    }
    /** Above the highest pad or floor of this nest (a newborn landing there counts as "in the nest", no fall damage) and
     *  below every rim or bolster top; every other nest keeps the old shared value, the aerie's flat 3.0u platform needs
     *  its own, taller one (see {@link io.github.longshou.mcyukkuri.family.FamilyNest#cushions}). */
    public double padTop(){return padTop(canopyNest());}
    /** Pure form of {@link #padTop()} (no block entity needed) for unit tests. */
    public static double padTop(boolean canopyNest){return canopyNest?3.3/16:2.1/16;}
    public boolean hasRestingPlace(UUID id){return resting.containsKey(id);}
    /** The side the entrance (the low lip) faces; the predator's ledge has none and reports north. */
    public Direction entrance(){
        var state=getBlockState();
        return state.getBlock() instanceof PetNestBlock?state.getValue(PetNestBlock.FACING)
                :state.getBlock() instanceof LargeNestBlock?state.getValue(LargeNestBlock.FACING):Direction.NORTH;
    }
    /** How far the level floor reaches from the origin toward the entrance (the doorway's inner edge). */
    public double entranceReach(){return getBlockState().getBlock() instanceof PetNestBlock?PetNestBlock.entranceReach(getBlockState()):bed().box();}
    /** Bed grade (CareBlock.grade): 1 straw or wild, 2 cushion or woven, 3 velvet; 0 for other facilities. */
    public int grade(){return ((CareBlock)getBlockState().getBlock()).grade();}
    public boolean canClaim(YukkuriEntity entity){
        if(kind()!=CareBlock.Kind.NEST||!Departure.allowsAddress(entity,worldPosition))return false;
        if (level instanceof ServerLevel server) {
            var shop = ShopRegistry.get(server).shopAt(server, worldPosition.getCenter());
            if (shop != null && shop.kind == ShopKind.PET) {
                if (Custody.view(entity).role() == Custody.Role.STOCK) return shop.acceptsStock(server, this, entity);
                // Keep the pet shop's family rooms free for litter stock; studs and residents must not claim them.
                if (shop.familyNest(worldPosition)) return false;
            }
        }
        if (canopyNest()) {
            var data = FamilyData.get((ServerLevel)level);
            var id = entity.getUUID();
            int stage = NestOccupancy.stage(entity);
            Predicate<UUID> kin = stage == 2
                    ? child -> data.children(id).contains(child) && data.acknowledgesChild(id, child)
                    : parent -> Arrays.asList(entity.family().caregiverIds()).contains(parent) && data.acknowledgesChild(parent, id);
            return entity.getVariant().isPredator() && NestOccupancy.acceptsCanopy(currentResidents(true), id, stage, entity.family().mutualPartner(), kin);
        }
        return fits(entity.getUUID(), NestOccupancy.stage(entity), resident -> true);
    }
    private Map<UUID,Integer> currentResidents(boolean recordedStages) {
        var current=new LinkedHashMap<UUID,Integer>();
        residents.forEach((id,savedStage)->{
            var person=level instanceof ServerLevel server?FamilyData.get(server).person(id):null;
            if(person==null||person.status==FamilyData.Status.ALIVE)
                current.put(id,!recordedStages&&level instanceof ServerLevel server&&server.getEntity(id) instanceof YukkuriEntity y?NestOccupancy.stage(y):savedStage);
        });
        return current;
    }
    public boolean fits(UUID incoming, int stage, Predicate<UUID> mayShare) {
        var current=currentResidents(false);
        return current.keySet().stream().allMatch(id -> id.equals(incoming) || mayShare.test(id))
                && NestOccupancy.accepts(largeNest(),current,incoming,stage);
    }
    public String occupancy(){return "residents="+residents+" large="+largeNest();}
    public double waste() { return wasteVolume; }
    public int water() { return water; }
    public boolean refillWater(boolean bucket) { return changeWater(WaterPortions.refill(water, bucket)); }
    /** Tell every body that saw or heard {@code actor} pour the cue's supply here (call after the pour is logged); others learn when they next look. */
    public void announce(Cue cue, Entity actor) {
        if (!(level instanceof ServerLevel server)) return;
        var witnesses = Senses.witnesses(server, worldPosition, cue);
        GameplayLog.world(server, "perception", "event cue={} at={} actor={} witnesses={}", cue, worldPosition.toShortString(),
                actor == null ? "-" : actor.getUUID(), witnesses.size());
        var kind = cue.need == Cue.Need.WATER ? PetRequests.Kind.WATER : PetRequests.Kind.FOOD;
        for (var witness : witnesses) {
            var body = witness.body();
            body.component(YukkuriComponents.FIXTURE_BELIEF).noticed(this);
            GameplayLog.event(body, "perception", "noticed cue={} via={} at={}", cue, witness.via(), worldPosition.toShortString());
            body.pet().care().requests().witnessed(kind, actor, witness.via());
        }
    }
    public boolean spendWater() { return changeWater(WaterPortions.spend(water)); }
    private boolean changeWater(int portions) {
        if (water == portions) return false;
        water = portions;
        changed();
        return true;
    }
    public int capacity(){return ((CareBlock)getBlockState().getBlock()).capacity();}
    public boolean acceptsWaste(ItemStack stack) {
        if (!stack.is(ModItems.WASTE.get())) return false;
        double volume = DetachedItems.volume(stack);
        return volume > 0 && volume <= capacity() - wasteVolume;
    }
    public ItemStack displayFood() { return displayFood; }
    public int visibleFoodCount(){return visibleFoodCount;}
    public String pattern(){return pattern;}
    public void setPattern(String value){if(!pattern.equals(value)){pattern=value;changed();}}
    private String blockId(){return BuiltInRegistries.BLOCK.getKey(getBlockState().getBlock()).getPath();}
    private void reconcileGrowth(ServerLevel server){
        // Resolve the member who changed stage first, rather than ejecting whichever parent ticks first.
        for(UUID member:List.copyOf(residents.keySet()))if(server.getEntity(member) instanceof YukkuriEntity actor){
            int stage=NestOccupancy.stage(actor);Integer previous=residents.get(member);
            if(previous==null||previous==stage)continue;
            if(canopyNest()?canClaim(actor):NestOccupancy.accepts(largeNest(),residents,actor)){residents.put(member,stage);changed();}
            else {
                release(member);
                GameplayLog.event(actor,"home","growth released shared nest nest={} oldStage={} stage={}",worldPosition,previous,stage);
                var address=actor.life().home();
                if(address!=null&&address.dimension().equals(server.dimension())&&address.pos().equals(worldPosition)){
                    actor.life().releaseHome();
                    // The released child takes its own bed the ordinary way; a free nest nowhere near means it rests beside its parents.
                    if(actor.life().claimNearestNest())GameplayLog.event(actor,"home","released child claimed a free nest nest={} stage={}",actor.life().home().pos(),stage);
                    else GameplayLog.event(actor,"home","released child has no bed nest={} stage={} reason=no_claimable_nest",worldPosition,stage);
                }
            }
        }
    }
    /** Residency admission (never released here) and tonight's sleeping slot are separate: {@code REFUSED} is not even
     *  eligible to live here and loses its address; {@code NO_SPACE_TONIGHT} keeps its address (an overflow body sleeps
     *  beside the nest instead, see PredatorLife.needsRoost) but has no supported place this call; {@code ADMITTED} has
     *  a real place in {@link #resting}. */
    public enum Claim { ADMITTED, NO_SPACE_TONIGHT, REFUSED }
    public Claim claim(UUID id) {
        if(!(level instanceof ServerLevel server)||!(server.getEntity(id) instanceof YukkuriEntity entity))return Claim.REFUSED;
        reconcileGrowth(server);
        if(!canClaim(entity))return Claim.REFUSED;
        residents.keySet().removeIf(member->{var person=FamilyData.get(server).person(member);return person!=null&&person.status!=FamilyData.Status.ALIVE;});
        resting.keySet().retainAll(residents.keySet());
        int stage=NestOccupancy.stage(entity);
        var place=supportedPlace(entity);
        if(place==null){
            GameplayLog.limited(entity,"home","nest_no_body_space",200,"nest claim refused reason=no_supported_body_space nest={} block={} bodyWidth={} occupants={}", () -> new Object[]{
                    worldPosition,blockId(),entity.getBbWidth(),residents.size()});
            // A shared large nest that already holds residents still admits an eligible family member's residency
            // without a floor slot tonight so it keeps its home address and rests beside the nest instead of wandering homeless.
            if(NestOverflow.allowsOverflowResidency(largeNest(),residents.size())){
                boolean removedSeat=resting.remove(id)!=null;
                Integer previous=residents.put(id,stage);
                if(removedSeat||previous==null||previous!=stage)changed();
            }
            return Claim.NO_SPACE_TONIGHT;
        }
        if(!place.equals(resting.put(id,place)))changed();
        Integer previous=residents.put(id,stage);if(previous==null||previous!=stage)changed();return Claim.ADMITTED;
    }
    public NestLayout.Place supportedPlace(YukkuriEntity entity) {
        var container=BedContainer.of(entity,worldPosition);
        Predicate<NestLayout.Place> supported=p->container.takesPlace(p.x(),p.z());
        if(canopyNest()&&!expecting(entity)){
            boolean young=dependentYoung(entity);
            return NestResting.choose(entity,bed(),aerieReservedSeats(young),supported,young);
        }
        return NestResting.choose(entity,bed(),resting,supported,prefersCentre(entity));
    }
    /** Plans the bed anew round a resident that nest-mates hold up on the way to its place; whoever it leaves over sleeps beside the nest tonight.
     *  An aerie's seats are reserved by class and stay. */
    public boolean reseat(YukkuriEntity entity,boolean squeeze) {
        if(canopyNest()||!owns(entity.getUUID()))return false;
        var plan=NestResting.reseat(entity,bed(),centre(),resting,y->BedContainer.of(y,worldPosition),squeeze,largeNest());
        if(plan==null)return false;
        resting.clear();
        resting.putAll(plan);
        changed();
        return true;
    }
    /** A mother carrying an unfinished brood lies in the middle of her bed (she gives birth there). */
    public static boolean expecting(YukkuriEntity entity){var brood=entity.family().brood();return brood!=null&&!brood.cancelled&&!brood.complete();}
    /** A dependent young (not yet adult or subadult, and not itself an expecting mother) in a predator aerie. */
    private static boolean dependentYoung(YukkuriEntity entity){return !expecting(entity)&&NestOccupancy.stage(entity)<2;}
    /** This body's seating bias in the bed's real layout search (user 12-07): an expecting mother always claims the
     *  true centre in any large bed; a predator aerie additionally seats its dependent young (not yet adult or
     *  subadult) toward the centre, so the ordinary "most free space" rule for everyone else naturally pushes the
     *  two adults to opposite sides around them instead of stacking everyone on one edge. Not a role table: this is
     *  the one predicate every seat in the bed reads, by the body's own stage, not an assigned slot. */
    public boolean prefersCentre(YukkuriEntity entity){return expecting(entity)||canopyNest()&&NestOccupancy.stage(entity)<2;}
    /** Half-width of the aerie's one canonical ordinary adult and dependent young (docs/features/species-and-body.md:
     *  adult .80, red young .40); the two reservations below are sized to these, not to whichever real body happens
     *  to be seating tonight. */
    private static final double AERIE_ADULT_HALF=.40,AERIE_YOUNG_HALF=.20;
    /** Distance from the aerie's centre to each of its two side seats: the real max reach of a lone canonical adult
     *  on NestResting.PREDATOR_AERIE's own floor (levelHalf minus her own half-width and one arrival gap) -- the same
     *  point the "most free space" search already drives a lone adult to, not a separately chosen number. */
    private static final double AERIE_ADULT_SIDE=NestResting.PREDATOR_AERIE.levelHalf()-AERIE_ADULT_HALF-SurfaceApproach.ARRIVAL;
    /** Distance from the aerie's centre to each of its two young seats: the least a young can sit off-axis from a
     *  side seat and still clear a canonical adult there (their combined half-width plus one arrival gap on each
     *  side), with a hair of slack against float rounding at that exact boundary. */
    private static final double AERIE_YOUNG_SIDE=AERIE_ADULT_HALF+AERIE_YOUNG_HALF+2*SurfaceApproach.ARRIVAL+1/64.0;
    private static final UUID AERIE_SEAT_A=new UUID(0,-1001),AERIE_SEAT_B=new UUID(0,-1002);
    /** Reserves the aerie's seats by body class (user 12-07), removing the order dependence a plain centre bias
     *  still left (NestLayoutTest): a dependent young's search runs against two fixed adult-sized placeholders on
     *  the nest's own X axis, and an ordinary adult's search runs against two fixed young-sized placeholders on the
     *  Z axis -- so whichever class arrives first still settles on the axis the OTHER class will need, every night,
     *  instead of however the first arrival's own "most free space" search happened to break ties. An expecting
     *  mother is not reserved for or against: she keeps the plain real-occupant search (and her designed overflow of
     *  the father, CareBlockEntity.claim NO_SPACE_TONIGHT). */
    private Map<UUID,NestLayout.Place> aerieReservedSeats(boolean young){
        var seats=new LinkedHashMap<>(resting);
        if(young){
            var adult=new NestLayout.Place(0,0,(float)(2*AERIE_ADULT_HALF),AERIE_ADULT_HALF);
            seats.put(AERIE_SEAT_A,adult.at(AERIE_ADULT_SIDE,0));
            seats.put(AERIE_SEAT_B,adult.at(-AERIE_ADULT_SIDE,0));
        } else {
            var youngBody=new NestLayout.Place(0,0,(float)(2*AERIE_YOUNG_HALF),AERIE_YOUNG_HALF);
            seats.put(AERIE_SEAT_A,youngBody.at(0,AERIE_YOUNG_SIDE));
            seats.put(AERIE_SEAT_B,youngBody.at(0,-AERIE_YOUNG_SIDE));
        }
        return seats;
    }
    public void release(UUID id) { if(residents.remove(id)!=null){resting.remove(id);changed();} }
    void releaseResidents(ServerLevel server) {
        for(var id:residentIds())if(server.getEntity(id) instanceof YukkuriEntity resident){
            var address=resident.life().home();
            if(address!=null && address.dimension().equals(server.dimension()) && address.pos().equals(worldPosition))
                resident.life().nestRemoved(worldPosition);
        }
    }
    public boolean relieve(ItemStack portion) {
        if (!(level instanceof ServerLevel server) || kind() != CareBlock.Kind.TOILET || !acceptsWaste(portion)) return false;
        double before = wasteVolume;
        wasteVolume += DetachedItems.volume(portion);
        changed();
        GameplayLog.world(server, "needs", "toilet stored at={} volume={} -> {}", worldPosition, before, wasteVolume);
        return true;
    }
    /** Transfer whole units and keep the fraction in the toilet. */
    public ItemStack takeWaste(int limit) {
        if (!(level instanceof ServerLevel server) || kind() != CareBlock.Kind.TOILET) return ItemStack.EMPTY;
        int whole = Math.min(limit, (int)wasteVolume);
        if (whole == 0) return ItemStack.EMPTY;
        subtractWaste(server, whole);
        return new ItemStack(ModItems.WASTE.get(), whole);
    }
    /** A cleaner scoops up to one unit from a toilet, including a smaller remainder. */
    public ItemStack takeWasteForCleanup() {
        if (!(level instanceof ServerLevel server) || kind() != CareBlock.Kind.TOILET || wasteVolume == 0) return ItemStack.EMPTY;
        double taken = Math.min(1, wasteVolume);
        subtractWaste(server, taken);
        return DetachedItems.waste(taken);
    }
    private void subtractWaste(ServerLevel server, double taken) {
        double before = wasteVolume;
        wasteVolume -= taken;
        changed();
        GameplayLog.world(server, "needs", "toilet taken at={} volume={} -> {}", worldPosition, before, wasteVolume);
    }
    double drainWaste(ServerLevel server) {
        double before = wasteVolume;
        wasteVolume = 0;
        GameplayLog.world(server, "needs", "toilet spilled at={} volume={} -> 0", worldPosition, before);
        return before;
    }
    public boolean hasFood() {
        return hasFood(stack -> stack.is(YukkuriEntity.FOOD));
    }
    public boolean hasFood(Predicate<ItemStack> accepts) {
        return !peekFood(accepts).isEmpty();
    }
    ItemStack peekFood(Predicate<ItemStack> accepts) {
        if (kind() != CareBlock.Kind.BOWL) return ItemStack.EMPTY;
        for (var stack : items) if (!stack.isEmpty() && stack.is(YukkuriEntity.FOOD) && accepts.test(stack)) return stack;
        return ItemStack.EMPTY;
    }
    /** Called only after the consumer rechecks distance, line of sight and hunger. */
    public ItemStack takeFood() {
        return takeFood(stack -> stack.is(YukkuriEntity.FOOD));
    }
    public ItemStack takeFood(Predicate<ItemStack> accepts) {
        if (kind() != CareBlock.Kind.BOWL) return ItemStack.EMPTY;
        for (int i=0; i<items.size(); i++) if (items.get(i).is(YukkuriEntity.FOOD) && accepts.test(items.get(i))) return removeItem(i, 1);
        return ItemStack.EMPTY;
    }
    /** The bowl keeps its portion until the actual receiver takes it. A refused spawn or mouth leaves the bowl intact. */
    boolean handFood(Predicate<ItemStack> accepts, Predicate<ItemStack> receiver) {
        if (kind() != CareBlock.Kind.BOWL) return false;
        for (int slot = 0; slot < items.size(); slot++) {
            var source = items.get(slot);
            if (!source.is(YukkuriEntity.FOOD) || !accepts.test(source)) continue;
            if (!receiver.test(source.copyWithCount(1))) return false;
            removeItem(slot, 1);
            return true;
        }
        return false;
    }
    public int foodCount() { return items.stream().filter(s -> s.is(YukkuriEntity.FOOD)).mapToInt(ItemStack::getCount).sum(); }
    private void changed() {
        setChanged();
    }
    /** A loaded nest checks its sides once, in case neighbours changed while it was unloaded. */
    @Override public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel server && (getBlockState().getBlock() instanceof PetNestBlock || getBlockState().getBlock() instanceof LargeNestBlock))
            server.scheduleTick(worldPosition, getBlockState().getBlock(), 1);
    }
    @Override public void setChanged() {
        super.setChanged();
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }
    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
        tag.putDouble("Waste", wasteVolume);
        if (kind() == CareBlock.Kind.WATERER) tag.putInt("Water", water);
        if (resident() != null) {tag.putUUID("Resident", resident());tag.putInt("ResidentStage",residents.get(resident()));}
        tag.put("RestingPlaces",NestResting.save(resting));
        if(!pattern.isEmpty())tag.putString("Pattern",pattern);
        var guests=new ListTag();for(var entry:residents.entrySet())if(!entry.getKey().equals(resident())){
            var guest=new CompoundTag();guest.putUUID("Id",entry.getKey());guest.putInt("Stage",entry.getValue());guests.add(guest);
        }tag.put("NestGuests",guests);
    }
    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        items.clear(); ContainerHelper.loadAllItems(tag, items, registries);
        wasteVolume = Poops.loadVolume(tag, "Waste", "WastePortions", registries);
        if (kind() == CareBlock.Kind.WATERER) water = Math.clamp(tag.getInt("Water"), 0, WaterPortions.CAPACITY);
        NestResting.load(tag.getList("RestingPlaces",Tag.TAG_COMPOUND),resting);
        String saved=tag.getString("Pattern");pattern=CareStyles.valid(blockId(),saved)?saved:"";
        residents.clear();if(tag.hasUUID("Resident"))residents.put(tag.getUUID("Resident"),tag.contains("ResidentStage")?Math.clamp(tag.getInt("ResidentStage"),0,2):2);
        for(var raw:tag.getList("NestGuests",Tag.TAG_COMPOUND)){var guest=(CompoundTag)raw;if(guest.hasUUID("Id")&&(canopyNest()||residents.size()<6))residents.put(guest.getUUID("Id"),Math.clamp(guest.getInt("Stage"),0,2));}
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        // Inventory contents use the vanilla menu; only the visible fill level is broadcast.
        CompoundTag tag = new CompoundTag();
        tag.putDouble("Waste", wasteVolume);
        if (kind() == CareBlock.Kind.WATERER) tag.putInt("Water", water);
        tag.putInt("FoodCount",foodCount());
        if(!pattern.isEmpty())tag.putString("Pattern",pattern);
        ItemStack food = items.stream().filter(stack -> stack.is(YukkuriEntity.FOOD)).findFirst().orElse(ItemStack.EMPTY);
        if (!food.isEmpty()) tag.put("DisplayFood", food.copyWithCount(1).save(registries));
        return tag;
    }
    @Override public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
        wasteVolume = tag.getDouble("Waste");
        if (kind() == CareBlock.Kind.WATERER) water = tag.getInt("Water");
        visibleFoodCount=Math.max(0,tag.getInt("FoodCount"));
        pattern=tag.getString("Pattern");
        displayFood = tag.contains("DisplayFood") ? ItemStack.parseOptional(registries,tag.getCompound("DisplayFood")) : ItemStack.EMPTY;
    }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
    @Override public void onDataPacket(Connection connection, ClientboundBlockEntityDataPacket packet, HolderLookup.Provider registries) {
        handleUpdateTag(packet.getTag(), registries);
    }
    @Override public int getContainerSize() { return items.size(); }
    @Override public boolean canPlaceItem(int slot, ItemStack stack) { return kind() != CareBlock.Kind.WATERER; }
    @Override public boolean isEmpty() { return items.stream().allMatch(ItemStack::isEmpty); }
    @Override public ItemStack getItem(int slot) { return items.get(slot); }
    @Override public ItemStack removeItem(int slot, int count) {
        ItemStack result = ContainerHelper.removeItem(items, slot, count); if (!result.isEmpty()) changed(); return result;
    }
    @Override public ItemStack removeItemNoUpdate(int slot) { return ContainerHelper.takeItem(items, slot); }
    @Override public void setItem(int slot, ItemStack stack) {
        boolean stocked = kind() == CareBlock.Kind.BOWL && hasFood();
        items.set(slot, stack); stack.limitSize(getMaxStackSize(stack)); changed();
        if (kind() == CareBlock.Kind.BOWL && !stocked && hasFood()) announce(Cue.FOOD_IN_BOWL, null);
    }
    @Override public boolean stillValid(Player player) { return Container.stillValidBlockEntity(this, player); }
    @Override public void clearContent() { items.clear(); changed(); }
}
