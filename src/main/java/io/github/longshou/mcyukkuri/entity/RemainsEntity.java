package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.random.ModRandom;

import io.github.longshou.mcyukkuri.body.GraveBlock;
import io.github.longshou.mcyukkuri.family.RemainsStem;
import io.github.longshou.mcyukkuri.body.GraveBlockEntity;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.life.Facilities;
import io.github.longshou.mcyukkuri.life.PlacedDollEntity;
import io.github.longshou.mcyukkuri.headwear.HatScale;
import io.github.longshou.mcyukkuri.headwear.JunkHeadwear;
import io.github.longshou.mcyukkuri.headwear.Headwear;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.headwear.ShellItems;
import io.github.longshou.mcyukkuri.headwear.ShellLife;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import io.github.longshou.mcyukkuri.registry.ModEntities;
import io.github.longshou.mcyukkuri.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.body.BodyFood;
import io.github.longshou.mcyukkuri.body.CorpseFood;
import io.github.longshou.mcyukkuri.body.DeathStains;
import io.github.longshou.mcyukkuri.body.HalfFood;
import io.github.longshou.mcyukkuri.body.RemainsCause;
import io.github.longshou.mcyukkuri.body.RemainsRot;
import io.github.longshou.mcyukkuri.body.RemainsWater;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Marks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.UUID;

/** Persistent physical remains. Only deliberate collection transfers them to an inventory. */
public final class RemainsEntity extends Entity {
    /** Translation key of the remains name ("X's remains"); its one argument is the name the body had alive. */
    public static final String NAMED="item.mcyukkuri.yukkuri_remains.named";
    private static final String CARRIED_ITEMS = "CarriedItems";
    private static final byte DISSOLVE_EVENT = 42;
    private static volatile Consumer<RemainsEntity> dissolveEffect = entity -> {};
    public static void installDissolveEffect(Consumer<RemainsEntity> effect) { dissolveEffect = Objects.requireNonNull(effect); }
    private static final EntityDataAccessor<ItemStack> REMAINS=SynchedEntityData.defineId(RemainsEntity.class,EntityDataSerializers.ITEM_STACK);
    public RemainsEntity(EntityType<? extends RemainsEntity> type,Level level){super(type,level);ModRandom.construct(this);}
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder){builder.define(REMAINS,ItemStack.EMPTY);}
    /** Game ticks these remains have lain in the world (decay clock, body/RemainsRot); carried, buried or frozen remains do not age. */
    private long rot;
    public long rot(){return rot;}
    public int stage(){return RemainsRot.stage(data());}
    /** Ticks these remains have spent in water (body/RemainsWater); like the decay clock it only runs in the world. */
    private long soak;
    private int waterStage;
    private boolean carriesItems;
    private BlockPos refusedCarriedDrop;
    public long soak(){return soak;}
    public int waterStage(){return waterStage;}
    /** The remains as an item stack, carrying the current decay and soaking clocks. */
    public ItemStack remains(){var stack=entityData.get(REMAINS).copy();if(!stack.isEmpty()&&(rot>0||soak>0))CustomData.update(DataComponents.CUSTOM_DATA,stack,tag->{
            if(rot>0)tag.putLong("Rot",rot);if(soak>0)tag.putLong(RemainsWater.SOAK,soak);});return stack;}
    /** Set the decay clock (tests, /yukkuri body rot). */
    public void setRot(long ticks){rot=Math.max(0,ticks);refreshStage();}
    private void refreshStage(){
        int now=RemainsRot.stageFor(rot);if(now==stage())return;
        var stack=remains();CustomData.update(DataComponents.CUSTOM_DATA,stack,tag->tag.putInt("RotStage",now));setRemains(stack);
        MCYukkuri.LOGGER.info("[remains] #{} is now {} (rot {})",getId(),RemainsRot.id(now),rot);
    }
    /**
     * Water softens, dissolves and finally breaks up the body; a stage never reverses. Dissolving takes the remaining filling
     * into the water (shared food balance becomes zero). Once gone, worn headwear and any carried items stay, filling particles
     * puff in the water, and the entity is discarded.
     */
    private void refreshWater(){
        var old=data();
        int now=RemainsWater.stageFor(soak,dimension(old,"SourceScale",1f)),before=waterStage;
        if(now<=before)return;
        if(now==RemainsWater.GONE){dissolveAway(before,old);return;}
        var stack=remains();float food=CorpseFood.remaining(old);
        CustomData.update(DataComponents.CUSTOM_DATA,stack,tag->{tag.putInt(RemainsWater.STAGE,now);if(now==RemainsWater.DISSOLVING)CorpseFood.dissolve(tag);});
        setRemains(stack);var after=data();
        // At most two transitions per body, each a real resource change: never throttled.
        GameplayLog.event(this,"body","remains water stage {} -> {}; soak={} food {} -> {} category={} identity={}",
                RemainsWater.id(before),RemainsWater.id(now),soak,food,CorpseFood.remaining(after),RemainsCause.of(after),
                after.hasUUID("Identity")?after.getUUID("Identity"):"none");
    }
    private void dissolveAway(int before,CompoundTag old){
        if(level().isClientSide||isRemoved())return;
        var at=position().add(0,.05,0);
        int carriedBefore=old.getList(CARRIED_ITEMS,Tag.TAG_COMPOUND).size();
        boolean carriedDone=dropCarriedItems(at);
        var current=data();
        var junk=JunkHeadwear.read(current);
        String junkId=junk==null?"none":junk.id();
        boolean junkDone=releaseJunk(()->dropPermanent(JunkHeadwear.item(),at));
        String ornament=dropAccessory(at);
        if(!carriedDone||!junkDone||ornament==null){
            if(waterStage<RemainsWater.DISSOLVING){
                var stack=remains();
                CustomData.update(DataComponents.CUSTOM_DATA,stack,tag->{tag.putInt(RemainsWater.STAGE,RemainsWater.DISSOLVING);CorpseFood.dissolve(tag);});
                setRemains(stack);
            }
            GameplayLog.limited(this,"body","remains_dissolve_deferred",40,
                    "remains dissolve waiting for drop carriedDone={} junkDone={} ornament={}",carriedDone,junkDone,ornament);
            return;
        }
        GameplayLog.event(this,"body","remains water stage {} -> gone; soak={} food {} -> 0 category={} identity={} ornament={} junk={} carried={}",
                RemainsWater.id(before),soak,CorpseFood.remaining(old),RemainsCause.of(old),
                old.hasUUID("Identity")?old.getUUID("Identity"):"none",ornament,junkId,carriedBefore);
        level().broadcastEntityEvent(this,DISSOLVE_EVENT);
        discard();
    }
    private boolean dropCarriedItems(Vec3 at){
        var items=data().getList(CARRIED_ITEMS,Tag.TAG_COMPOUND);
        if(items.isEmpty())return true;
        while(!items.isEmpty()){
            var stack=ItemStack.parseOptional(registryAccess(),items.getCompound(0));
            if(!stack.isEmpty()&&ItemContact.release(this,stack,at,Vec3.ZERO)==null)break;
            items.removeFirst();
        }
        var remains=remains();
        CustomData.update(DataComponents.CUSTOM_DATA,remains,tag->{
            if(items.isEmpty())tag.remove(CARRIED_ITEMS);else tag.put(CARRIED_ITEMS,items);
        });
        setRemains(remains);
        return items.isEmpty();
    }
    private boolean dropPermanent(ItemStack stack,Vec3 at){
        var drop=ItemContact.release(this,stack,at,Vec3.ZERO);
        if(drop==null)return false;
        drop.setUnlimitedLifetime();
        return true;
    }
    private String dropAccessory(Vec3 at){
        var current=data();
        if(!current.getBoolean("Accessory"))return "none";
        var variant=YukkuriVariant.fromAssetId(current.getString("Variant"));
        if(variant==null)return "none";
        int flags=current.getInt("SubspeciesFlags");
        var rawKind=SubspeciesLife.kindFromFlags(flags);
        var kind=rawKind==SubspeciesLife.Kind.RETIRED_8||!rawKind.fits(variant)?SubspeciesLife.Kind.NORMAL:rawKind;
        var stack=new ItemStack(ModItems.accessoryFor(variant,kind));
        int damage=Headwear.visualLevel(current.getInt("Headwear"));
        float renderScale=dimension(current,"RenderScale",1f);
        int medal=current.getInt("Medal");
        CustomData.update(DataComponents.CUSTOM_DATA,stack,tag->{
            tag.putString("Variant",variant.assetId());
            tag.putString("SourceModel",ModItems.accessoryModelFor(variant,kind));
            if(current.hasUUID("Identity"))tag.putUUID("Owner",current.getUUID("Identity"));
            tag.putFloat("HatScale",HatScale.of(renderScale,flags));
            if(damage>0&&damage<=ShellLife.CRITICAL)tag.putInt("HatDamage",damage);
            if(kind==SubspeciesLife.Kind.SHELL_MARISA&&current.contains(ShellItems.KEY_MAX)){
                tag.putFloat(ShellItems.KEY_LIFE,current.getFloat(ShellItems.KEY_LIFE));
                tag.putFloat(ShellItems.KEY_MAX,current.getFloat(ShellItems.KEY_MAX));
            }
            tag.putInt("BadgeTier",medal);
            tag.putString("BadgeVariant",variant.assetId());
        });
        String itemId=BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        String result;
        if(ModItems.aquaticHatKind(stack).aquatic()&&level() instanceof ServerLevel server&&placeAquaticHat(server,stack)!=null)
            result=itemId+"(placed_hat)";
        else if(dropPermanent(stack,at))result=itemId;
        else return null;
        var remains=remains();
        CustomData.update(DataComponents.CUSTOM_DATA,remains,tag->tag.remove("Accessory"));
        setRemains(remains);
        return result;
    }
    private PlacedHatEntity placeAquaticHat(ServerLevel server,ItemStack stack){
        var surface=BlockPos.containing(getX(),getY()+.05,getZ());
        if(!server.getFluidState(surface).is(FluidTags.WATER))return null;
        while(surface.getY()<server.getMaxBuildHeight()-1&&server.getFluidState(surface.above()).is(FluidTags.WATER))
            surface=surface.above();
        return PlacedHatEntity.setDownFromItem(server,stack,new Vec3(getX(),surface.getY(),getZ()),getYRot(),random,"remains_dissolved");
    }
    @Override public void handleEntityEvent(byte id){
        if(id==DISSOLVE_EVENT)dissolveEffect.accept(this);
        else super.handleEntityEvent(id);
    }
    /** Set the soaking clock (/yukkuri body soak); the stage still only moves forward. */
    public void setSoak(long ticks){soak=Math.max(0,ticks);refreshWater();}
    /** One real bite from this corpse's shared food balance. It does not create a loose item. */
    public BodyFood.Bite biteFood(){return CorpseFood.take(this,1);}
    /** One real bite from one half of an offered body (never more than that half holds). */
    public BodyFood.Bite biteFood(HalfFood.Side half){return CorpseFood.take(this,1,half);}
    /**
     * Where one half of an offered body lies and the mouth meets it: the body's centre moved sideways along its own left axis (the renderer
     * and the mouth use this one point). Not meaningful for whole remains.
     */
    public Vec3 halfCentre(HalfFood.Side half){
        double yaw=Math.toRadians(getYRot()),dx=(half==HalfFood.Side.LEFT?1:-1)*RemainsCause.HALF_OFFSET*dimension(data(),"RenderScale",1);
        return position().add(Math.cos(yaw)*dx,0,Math.sin(yaw)*dx);
    }
    /** The synced stack itself, replaced (never edited in place) whenever the remains data changes; clients use it to detect change. */
    public ItemStack syncedRemains(){return entityData.get(REMAINS);}
    public CompoundTag data(){return entityData.get(REMAINS).getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();}

    public UUID identity() {
        var tag = data();
        return tag.hasUUID("Identity") ? tag.getUUID("Identity") : null;
    }

    public static RemainsEntity find(ServerLevel level, YukkuriEntity near, UUID identity, double range) {
        var matches = level.getEntitiesOfClass(RemainsEntity.class, near.getBoundingBox().inflate(range),
                body -> identity.equals(body.identity()) && body.distanceToSqr(near) <= range * range && near.hasLineOfSight(body));
        return matches.isEmpty() ? null : matches.getFirst();
    }
    public void setRemains(ItemStack stack){entityData.set(REMAINS,stack.copyWithCount(1));rot=stack.getOrDefault(DataComponents.CUSTOM_DATA,
            CustomData.EMPTY).copyTag().getLong("Rot");var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
            soak=Math.max(0,tag.getLong(RemainsWater.SOAK));waterStage=RemainsWater.stage(tag);
            carriesItems=tag.contains(CARRIED_ITEMS,Tag.TAG_LIST);refreshDimensions();}
    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key){super.onSyncedDataUpdated(key);if(REMAINS.equals(key))refreshDimensions();}
    public static float dimension(CompoundTag data,String key,float fallback){float v=data.contains(key)?data.getFloat(key):fallback;return Float.isFinite(v)?Math.clamp(v,.04f,8):fallback;}
    @Override public EntityDimensions getDimensions(Pose pose){var d=data();return EntityDimensions.scalable(dimension(d,"Width",.75f),dimension(d,"Height",.35f));}
    @Override public boolean isPickable(){return !isRemoved();}
    public static ItemStack snapshot(YukkuriEntity source,DamageSource cause){
        return snapshot(source,cause,false);
    }
    public static ItemStack snapshot(YukkuriEntity source,DamageSource cause,boolean stemDepletion){
        return snapshot(source,cause,stemDepletion,false);
    }
    public static ItemStack snapshot(YukkuriEntity source,DamageSource cause,boolean stemDepletion,boolean sukkiriExhaustion){
        return snapshot(source,cause,stemDepletion,sukkiriExhaustion,"");
    }
    /** {@code internalCause} is the body's own cause when the killing damage is only a generic carrier (body/RemainsCause). */
    public static ItemStack snapshot(YukkuriEntity source,DamageSource cause,boolean stemDepletion,boolean sukkiriExhaustion,String internalCause){
        return snapshot(source,cause,stemDepletion,sukkiriExhaustion,internalCause,java.util.List.of());
    }
    public static ItemStack snapshot(YukkuriEntity source,DamageSource cause,boolean stemDepletion,boolean sukkiriExhaustion,String internalCause,java.util.List<RemainsStem> stems){
        var result=new ItemStack(ModItems.REMAINS.get());
        CustomData.update(DataComponents.CUSTOM_DATA,result,tag->{
            tag.putUUID("Identity",source.getUUID());tag.putString("Variant",source.getVariant().assetId());
            // The smell niche: predator bodies reek to everyone, ordinary bodies only to ordinary kinds (body/RemainsRot.reeks).
            tag.putBoolean("Predator",source.getVariant().isPredator());
            if(stems!=null&&!stems.isEmpty())tag.put(RemainsStem.KEY,RemainsStem.saveAll(stems));
            tag.putInt("SubspeciesFlags",source.subspeciesFlags());
            tag.putString("Model",source.subspecies().assetId());tag.put("Body",source.body().save());
            tag.put("Marks",Marks.write(source.status().marks().visible()));
            tag.putFloat(CorpseFood.CAPACITY,BodyFood.capacity(source));
            tag.putFloat(CorpseFood.REMAINING,source.body().remainsFood());
            tag.putInt("FoodSweetness",Math.round(source.mind().sweetness()));
            tag.putBoolean("FoodFoul",source.mind().foulFilling());
            tag.putFloat("RenderScale",source.growthScale()*source.getScale());
            tag.putFloat("SourceScale",source.growthScale()*source.getScale()*(source.profile().modelScale()));
            tag.putFloat("Width",source.getBbWidth());tag.putFloat("Height",source.getBbHeight()*.65f);
            tag.putBoolean("Accessory",source.life().hasAccessory());tag.putInt("Medal",source.pet().visibleGrade().id());
            tag.putInt("Headwear",Headwear.nativeVisual(source.visibleHeadwear()));
            if(source.headwear().isShell()){
                tag.putFloat(ShellItems.KEY_LIFE,source.headwear().shellLife());
                tag.putFloat(ShellItems.KEY_MAX,source.headwear().shellMaxLife());
            }
            var junk=source.life().custody().junk();
            if(junk!=null)tag.putString(JunkHeadwear.KEY,junk.id());
            tag.putLong("DiedAt",source.level().getGameTime());
            tag.putString("Stage",source.family().stageId());
            // Who the body belonged to for the living: kept individuals are never eaten, and a partner remembers it was theirs.
            tag.putBoolean("Kept",source.pet().isPet()||source.pet().owner()!=null||source.profile().houseBody());
            if(source.family().partner()!=null)tag.putUUID("Partner",source.family().partner());
            // "Please eat me" (social/SelfOffering): a body given to one child, which eats it without disgust.
            if(source.offering().recipient()!=null){tag.putBoolean("Offered",true);tag.putUUID("OfferedTo",source.offering().recipient());}
            if(cause!=null)tag.putString("Cause",cause.typeHolder().unwrapKey().map(key->key.location().toString()).orElse(cause.getMsgId()));
            // Context supplements the original damage ID; it never replaces another cause of death.
            if(stemDepletion&&cause!=null&&cause.is(DamageTypes.STARVE))
                tag.putString("CauseDetail","stem_nutrition_depletion");
            // 1.12 すっき死: a body that spent its last strength finishing the act.
            if(sukkiriExhaustion)tag.putBoolean("SukkiriExhaustion",true);
            // The remains form follows the real cause; the internal cause survives a generic killing carrier.
            if(internalCause!=null&&!internalCause.isEmpty())tag.putString(RemainsCause.INTERNAL,internalCause);
            String category=RemainsCause.category(cause,internalCause,stemDepletion&&cause!=null&&cause.is(DamageTypes.STARVE),sukkiriExhaustion);
            // An offered body is cleaved down the middle (the cause only decides whether it still can be): each half holds half of the real
            // food, and the remains are as wide as both halves lie so picking, culling and contact cover them.
            if(tag.getBoolean("Offered")&&RemainsCause.cleaves(category)){
                category=RemainsCause.OFFERED;CorpseFood.divide(tag,tag.getFloat(CorpseFood.REMAINING));
                tag.putFloat("Width",tag.getFloat("Width")*RemainsCause.SPLIT_WIDTH_SCALE);
            }
            tag.putString(RemainsCause.CATEGORY,category);
        });
        result.set(DataComponents.CUSTOM_NAME,Component.translatable(NAMED,source.getName()));return result;
    }
    public static boolean place(Level level,Vec3 position,float yaw,ItemStack stack,boolean checkCollision){
        if(level.isClientSide||!stack.is(ModItems.REMAINS.get()))return false;
        var corpse=ModEntities.REMAINS.get().create(level);if(corpse==null)return false;
        corpse.moveTo(position.x,position.y,position.z,yaw,0);
        corpse.setRemains(placedStem(level,position,yaw,stack));
        if(checkCollision&&(!level.noCollision(corpse)||!level.getFluidState(corpse.blockPosition()).isEmpty()))return false;
        return level.addFreshEntity(corpse);
    }
    public static ItemStack placedStem(Level level,Vec3 position,float yaw,ItemStack stack) {
        var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        var stems=RemainsStem.visibleAll(data);
        if(stems.isEmpty())return stack;
        var placed=stack.copy();
        boolean folded=stems.stream().anyMatch(stem->!level.noCollision(stem.extent(position,yaw)));
        CustomData.update(DataComponents.CUSTOM_DATA,placed,tag->tag.putBoolean(RemainsStem.FOLDED,folded));
        return placed;
    }
    @Override public AABB getBoundingBoxForCulling(){
        var data=data();
        var stems=RemainsStem.visibleAll(data);
        var body=super.getBoundingBoxForCulling();
        if(stems.isEmpty()||data.getBoolean(RemainsStem.FOLDED))return body;
        for(var stem:stems)body=body.minmax(stem.extent(position(),getYRot()));
        return body;
    }
    /** The existing physical remains can accept real mouth items when there was no supported release at death. */
    public static void retainCarriedItems(ItemStack remains, ListTag items) {
        if (!items.isEmpty()) CustomData.update(DataComponents.CUSTOM_DATA, remains, tag -> tag.put(CARRIED_ITEMS, items));
    }
    private void putDownCarriedItems() {
        if (!carriesItems || !onGround() || isInWaterOrBubble() || !level().getFluidState(blockPosition()).isEmpty()
                || blockPosition().equals(refusedCarriedDrop)) return;
        var items = data().getList(CARRIED_ITEMS, Tag.TAG_COMPOUND);
        if (items.isEmpty()) return;
        var at = position().add(0, .05, 0);
        var ground = ItemContact.releaseSurface(this, at);
        if (ground == null) return;
        while (!items.isEmpty()) {
            var stack = ItemStack.parseOptional(registryAccess(), items.getCompound(0));
            if (!stack.isEmpty()) {
                boolean placed = Facilities.doll(stack)
                        ? PlacedDollEntity.place((ServerLevel) level(), stack, ground, getYRot()) != null
                        : ItemContact.release(this, stack, at, Vec3.ZERO) != null;
                if (!placed) {
                    refusedCarriedDrop = blockPosition();
                    break;
                }
            }
            items.removeFirst();
        }
        var remains = remains();
        CustomData.update(DataComponents.CUSTOM_DATA, remains, tag -> {
            if (items.isEmpty()) tag.remove(CARRIED_ITEMS); else tag.put(CARRIED_ITEMS, items);
        });
        setRemains(remains);
    }
    @Override public InteractionResult interact(Player player,InteractionHand hand){
        if(isRemoved()||player.isSpectator()||!player.mayBuild()||player.distanceToSqr(this)>36)return InteractionResult.PASS;
        var held=player.getItemInHand(hand);
        if(held.is(ItemTags.SHOVELS))return bury(player,hand);
        if(!held.isEmpty())return InteractionResult.PASS;
        if(player.isSecondaryUseActive() && JunkHeadwear.read(data())!=null){
            if(!level().isClientSide)releaseJunk(() -> {
                player.setItemInHand(hand,JunkHeadwear.item());
                return true;
            });
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        if(!level().isClientSide){player.setItemInHand(hand,remains());discard();}
        return InteractionResult.sidedSuccess(level().isClientSide);
    }
    private InteractionResult bury(Player player,InteractionHand hand){
        BlockPos top=graveTop();
        var tool=player.getItemInHand(hand);
        if(!buryable(top)||!level().mayInteract(player,top)||!level().mayInteract(player,top.below())
                ||!player.mayUseItemAt(top,Direction.UP,tool))return InteractionResult.FAIL;
        if(level().isClientSide)return InteractionResult.SUCCESS;
        if(!bury(player.getGameProfile().getName(),player.getDirection()))return InteractionResult.FAIL;
        if(!player.getAbilities().instabuild)tool.hurtAndBreak(1,player,LivingEntity.getSlotForHand(hand));
        return InteractionResult.CONSUME;
    }
    private BlockPos graveTop(){return BlockPos.containing(getX(),getY()+.05,getZ());}
    /** Remains can be shovelled into a mound where they lie on soil, with room above. */
    private boolean buryable(BlockPos top){return onGround()&&level().getBlockState(top.below()).is(BlockTags.DIRT)&&level().isEmptyBlock(top);}
    /** Remains can be covered with leaves/grass on any sturdy dry surface with replaceable space above. */
    public boolean leafCoverable(){
        BlockPos top=graveTop();var state=level().getBlockState(top);
        return onGround()&&!isInWaterOrBubble()&&level().getBlockState(top.below()).isFaceSturdy(level(),top.below(),Direction.UP)
                &&(state.isAir()||state.canBeReplaced())&&level().getFluidState(top).isEmpty();
    }
    /** Where these remains first lay (for drag distance tracking); falls back to current position. */
    public Vec3 deathSpot(){
        var d=data();
        return d.contains("DeathX")?new Vec3(d.getDouble("DeathX"),d.getDouble("DeathY"),d.getDouble("DeathZ")):position();
    }
    public void recordDeathSpotIfAbsent(){
        if(data().contains("DeathX"))return;
        var stack=remains();var at=position();
        CustomData.update(DataComponents.CUSTOM_DATA,stack,tag->{tag.putDouble("DeathX",at.x);tag.putDouble("DeathY",at.y);tag.putDouble("DeathZ",at.z);});
        setRemains(stack);
    }
    /** Moves these remains horizontally while being dragged backward (never through solid blocks). */
    public boolean draggedBy(double dx,double dz){
        if(level().isClientSide||isRemoved())return false;
        recordDeathSpotIfAbsent();
        var next=getBoundingBox().move(dx,0,dz);
        if(!level().noCollision(this,next))return false;
        setPos(getX()+dx,getY(),getZ()+dz);
        setDeltaMovement(Vec3.ZERO);
        return true;
    }
    /**
     * Server side: cover these remains with the first real leaf or grass load, atomically replacing the corpse entity with
     * a {@link GraveBlock} ({@code LEAF=true, LOADS=1}). Immediately stops smell and carrion eating.
     */
    public boolean coverWithLeaves(String burier,Direction looking,ItemStack realLeaf){
        BlockPos top=graveTop();
        if(level().isClientSide||isRemoved()||realLeaf.isEmpty()||!leafCoverable())return false;
        putDownCarriedItems();
        if(carriesItems)return false;
        if(!putDownJunk())return false;
        var facing=looking.getOpposite();
        var state=ModBlocks.GRAVE.get().defaultBlockState().setValue(GraveBlock.FACING,facing)
                .setValue(GraveBlock.LEAF,true).setValue(GraveBlock.LOADS,0).setValue(GraveBlock.STICK,false);
        if(!level().setBlockAndUpdate(top,state))return false;
        if(!(level().getBlockEntity(top) instanceof GraveBlockEntity grave)){
            level().removeBlock(top,false);return false;
        }
        var buried=data();var name=remains().get(DataComponents.CUSTOM_NAME);
        if(name!=null)buried.putString("Name",Component.Serializer.toJson(name,level().registryAccess()));
        buried.putLong(GraveBlockEntity.BURIED_DAY,level().getDayTime()/24000);
        grave.bury(buried);
        grave.addLeafLoad(realLeaf);
        if(level() instanceof ServerLevel server)DeathStains.clearNear(server,top,1.25);
        GameplayLog.event(this,"remains","covered with leaves by {} grave={} facing={} identity={} variant={} item={}",
                burier,top.toShortString(),facing.getName(),buried.hasUUID("Identity")?buried.getUUID("Identity"):"none",
                buried.getString("Variant"),BuiltInRegistries.ITEM.getKey(realLeaf.getItem()));
        discard();
        return true;
    }
    /**
     * Server side: shovel these remains into a mound where they lie (a player's shovel, or /yukkuri body bury as a showcase start).
     * The grave keeps the remains record plus its name and burial day; the marker faces {@code burier}, who looks {@code looking}.
     */
    public boolean bury(String burier,Direction looking){
        BlockPos top=graveTop();
        if(level().isClientSide||isRemoved()||!buryable(top))return false;
        putDownCarriedItems();
        if(carriesItems)return false;
        if(!putDownJunk())return false;
        // The marker faces the one who buried the body; the mound's head end is away from them.
        var facing=looking.getOpposite();
        if(!level().setBlockAndUpdate(top,ModBlocks.GRAVE.get().defaultBlockState().setValue(GraveBlock.FACING,facing)))return false;
        if(!(level().getBlockEntity(top) instanceof GraveBlockEntity grave)){
            level().removeBlock(top,false);return false;
        }
        var buried=data();var name=remains().get(DataComponents.CUSTOM_NAME);
        if(name!=null)buried.putString("Name",Component.Serializer.toJson(name,level().registryAccess()));
        buried.putLong(GraveBlockEntity.BURIED_DAY,level().getDayTime()/24000);
        grave.bury(buried);
        GameplayLog.event(this,"remains","buried by {} grave={} facing={} identity={} variant={} stage={} category={} buried_day={} rot={} water={}",
                burier,top.toShortString(),facing.getName(),buried.hasUUID("Identity")?buried.getUUID("Identity"):"none",
                buried.getString("Variant"),buried.contains("Stage")?buried.getString("Stage"):"none",RemainsCause.of(buried),
                buried.getLong(GraveBlockEntity.BURIED_DAY),RemainsRot.id(stage()),RemainsWater.id(waterStage));
        discard();
        return true;
    }
    /** A last processing or burial action leaves one physical item in reach, or waits for a successful release. */
    public boolean putDownJunk(){
        var at=position().add(0,.05,0);
        return releaseJunk(() -> ItemContact.hasReleaseSupport(this,at)
                && ItemContact.release(this,JunkHeadwear.item(),at,Vec3.ZERO)!=null);
    }
    private boolean releaseJunk(BooleanSupplier destination){
        var junk=JunkHeadwear.read(data());
        if(junk==null)return true;
        if(!destination.getAsBoolean())return false;
        var remains=remains();
        CustomData.update(DataComponents.CUSTOM_DATA,remains,tag->tag.remove(JunkHeadwear.KEY));
        setRemains(remains);
        GameplayLog.event(this,"headwear","remains junk released variant={}",junk.id());
        return true;
    }
    @Override public void tick(){
        super.tick();
        if(level().isClientSide){if(tickCount%10==0)rotParticles();return;}
        if(++rot%20==0)refreshStage();
        if(isInWater()&&++soak%20==0){refreshWater();if(isRemoved())return;}
        boolean afloat=isInWaterOrBubble();
        var motion=getDeltaMovement();
        // Dissolved residue has lost its body and settles to the bottom.
        if(afloat&&waterStage<RemainsWater.DISSOLVING) {
            // A water death stays recoverable where it happened.  This is physical
            // buoyancy for the corpse entity, not an inventory transfer or a rescue.
            if(motion.y<.025)motion=motion.add(0,Math.min(.04,.025-motion.y),0);
        } else if(!isNoGravity())motion=motion.add(0,-.04,0);
        setDeltaMovement(motion);
        move(MoverType.SELF,getDeltaMovement());
        setDeltaMovement(getDeltaMovement().multiply(.8,afloat?.72:onGround()?.0:.98,.8));
        putDownCarriedItems();
    }
    /** A thin haze of spores over stale remains, a heavier one over rotten ones (client only). */
    private void rotParticles(){
        int stage=stage();if(stage==0||random.nextInt(stage==2?2:5)!=0)return;
        level().addParticle(stage==2?ParticleTypes.SMOKE:ParticleTypes.MYCELIUM,
                getX()+(random.nextDouble()-.5)*getBbWidth(),getY()+getBbHeight()*.7,getZ()+(random.nextDouble()-.5)*getBbWidth(),0,.02,0);
    }
    @Override protected void addAdditionalSaveData(CompoundTag tag){if(!remains().isEmpty())tag.put("Remains",remains().save(registryAccess()));}
    @Override protected void readAdditionalSaveData(CompoundTag tag) {
        var stack = ItemStack.parseOptional(registryAccess(), tag.getCompound("Remains"));
        var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        if (data.contains("FactoryOwner") || data.contains("FactorySource")) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack, saved -> {
                saved.remove("FactoryOwner");
                saved.remove("FactorySource");
            });
            GameplayLog.event(this, "remains", "legacy factory claim cleared");
        }
        setRemains(stack);
    }
}
