package io.github.longshou.mcyukkuri.body;

import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.FarewellBalance;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Burial retains the identity, source size and real leaf/stick materials; breaking a grave never mints another body. */
public final class GraveBlockEntity extends BlockEntity {
    /** In-game day index ({@code dayTime / 24000}) the body was buried on, kept in the buried record. */
    public static final String BURIED_DAY="BuriedDay";
    private CompoundTag remains=new CompoundTag();
    private ListTag materials=new ListTag();
    private boolean smoothed,noStick;
    /** Where the stick's foot stands from the block's bottom centre, the way its placer faced, its lean away from them and size. */
    private float stickX,stickY,stickZ,stickYaw,stickLean,stickScale=1;

    public GraveBlockEntity(BlockPos pos,BlockState state){super(ModBlocks.GRAVE_ENTITY.get(),pos,state);}
    public float sourceScale(){float value=remains.contains("SourceScale")?remains.getFloat("SourceScale"):1;return Float.isFinite(value)?Math.clamp(value,.05f,4f):1;}
    public boolean isLeafGrave(){return getBlockState().getValue(GraveBlock.LEAF);}
    public int loads(){return getBlockState().getValue(GraveBlock.LOADS);}
    public boolean hasStick(){return getBlockState().getValue(GraveBlock.STICK);}
    public boolean smoothed(){return smoothed;}
    public boolean noStick(){return noStick;}
    public boolean finished(){return !isLeafGrave()||loads()>=FarewellBalance.LEAF_LOADS;}
    public float stickX(){return stickX;}
    public float stickY(){return stickY;}
    public float stickZ(){return stickZ;}
    public float stickYaw(){return stickYaw;}
    public float stickLean(){return stickLean;}
    public float stickScale(){return stickScale;}
    public UUID identity(){return remains.hasUUID("Identity")?remains.getUUID("Identity"):null;}
    public UUID partner(){return remains.hasUUID("Partner")?remains.getUUID("Partner"):null;}
    public int materialCount(){return materials.size();}

    public boolean matchesKin(YukkuriEntity observer){
        UUID id=identity();
        return id!=null&&Bonds.corpseKin(observer,id,partner());
    }

    public void bury(CompoundTag data){remains=data.copy();sync();}

    /** Adds one real leaf or grass stack into this leaf grave (max 4 loads). Returns true if accepted. */
    public boolean addLeafLoad(ItemStack realLeaf){
        if(level==null||level.isClientSide||realLeaf.isEmpty()||!isLeafGrave())return false;
        int now=loads();
        if(now>=FarewellBalance.LEAF_LOADS)return false;
        materials.add(realLeaf.copyWithCount(1).save(level.registryAccess()));
        int next=now+1;
        level.setBlockAndUpdate(worldPosition,getBlockState().setValue(GraveBlock.LOADS,next));
        setChanged();
        level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),3);
        GameplayLog.world((ServerLevel)level,"remains","leaf grave load {} -> {} grave={} identity={}",now,next,worldPosition.toShortString(),identity());
        return true;
    }

    public void markSmoothed(){
        if(smoothed)return;
        smoothed=true;
        sync();
    }

    public void markNoStick(){
        if(noStick)return;
        noStick=true;
        sync();
    }

    /** A child's own leaf beside the heap: it is part of the grave, but the heap does not grow by it. */
    public boolean addOffering(ItemStack realLeaf){
        if(level==null||level.isClientSide||realLeaf.isEmpty()||!isLeafGrave())return false;
        materials.add(realLeaf.copyWithCount(1).save(level.registryAccess()));
        setChanged();
        GameplayLog.world((ServerLevel)level,"remains","leaf grave offering grave={} identity={}",worldPosition.toShortString(),identity());
        return true;
    }

    /** Stands one real stick where the placing clip left it ({@code foot}: from the block's bottom centre). */
    public boolean addStick(ItemStack realStick,Vec3 foot,float yaw,float lean,float scale){
        if(level==null||level.isClientSide||realStick.isEmpty()||!isLeafGrave()||hasStick())return false;
        materials.add(realStick.copyWithCount(1).save(level.registryAccess()));
        stickX=(float)foot.x;stickY=(float)foot.y;stickZ=(float)foot.z;stickYaw=yaw;stickLean=lean;stickScale=scale;
        level.setBlockAndUpdate(worldPosition,getBlockState().setValue(GraveBlock.STICK,true));
        setChanged();
        level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),3);
        GameplayLog.world((ServerLevel)level,"remains","leaf grave stick placed grave={} identity={} foot={} yaw={} lean={} scale={}",
                worldPosition.toShortString(),identity(),foot,yaw,lean,scale);
        return true;
    }

    /** Conservation: when a player breaks a leaf grave, drop the exact real leaves/grass and stick that went into it. */
    public void dropMaterials(ServerLevel server,BlockPos pos){
        if(materials.isEmpty())return;
        for(Tag raw:materials){
            if(!(raw instanceof CompoundTag itemTag))continue;
            var stack=ItemStack.parseOptional(server.registryAccess(),itemTag);
            if(!stack.isEmpty())Containers.dropItemStack(server,pos.getX()+.5,pos.getY()+.1,pos.getZ()+.5,stack);
        }
        materials.clear();
    }

    private void sync(){setChanged();if(level!=null)level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),3);}

    /**
     * Server side: the marker read like a sign, from the buried record only: the name if it had one, species, age stage,
     * cause-of-death category and burial day.
     */
    public void read(Player player){
        if(level==null||level.isClientSide)return;
        Component name=null,species=Component.translatable("entity.mcyukkuri."+remains.getString("Variant"));
        if(remains.contains("Name")){
            // The remains name is "<name>'s remains"; its argument is the living name, which is the species name when it had none.
            Component stored=Component.Serializer.fromJson(remains.getString("Name"),level.registryAccess());
            Object who=stored!=null&&stored.getContents() instanceof TranslatableContents named&&named.getKey().equals(RemainsEntity.NAMED)
                    &&named.getArgs().length>0?named.getArgs()[0]:stored;
            Component living=who instanceof Component component?component:who==null?null:Component.literal(String.valueOf(who));
            if(living!=null&&living.getContents() instanceof TranslatableContents type&&(type.getKey().startsWith("entity.")||type.getKey().startsWith("subspecies.")))
                species=living;
            else name=living;
        }
        String stage=remains.getString("Stage"),category=RemainsCause.of(remains);
        player.displayClientMessage(Component.translatable("grave.mcyukkuri.read",
                name==null?Component.translatable("grave.mcyukkuri.title.nameless"):Component.translatable("grave.mcyukkuri.title.named",name),
                species,Component.translatable(stage.isEmpty()?"grave.mcyukkuri.stage_unknown":"stage.mcyukkuri."+stage),
                Component.translatable("remains.mcyukkuri.category."+category),remains.contains(BURIED_DAY)?remains.getLong(BURIED_DAY)+1:"?"),false);
        String identity=remains.hasUUID("Identity")?remains.getUUID("Identity").toString():"none";
        int suppressed = GameplayLog.admit(player, "remains", "grave_read:"+identity, 100);
        if (suppressed >= 0) GameplayLog.limitedEvent(player, "remains", suppressed,
                "grave read grave={} identity={} variant={} stage={} category={} buried_day={} named={} leaf={} loads={} stick={}",
                worldPosition.toShortString(),identity,remains.getString("Variant"),stage.isEmpty()?"none":stage,category,
                remains.contains(BURIED_DAY)?remains.getLong(BURIED_DAY):"none",name!=null,isLeafGrave(),loads(),hasStick());
    }
    @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider registries){
        super.saveAdditional(tag,registries);
        tag.put("Remains",remains.copy());
        if(!materials.isEmpty())tag.put("Materials",materials.copy());
        if(smoothed)tag.putBoolean("Smoothed",true);
        if(noStick)tag.putBoolean("NoStick",true);
        saveStick(tag);
    }
    private void saveStick(CompoundTag tag){
        tag.putFloat("StickX",stickX);tag.putFloat("StickY",stickY);tag.putFloat("StickZ",stickZ);
        tag.putFloat("StickYaw",stickYaw);tag.putFloat("StickLean",stickLean);tag.putFloat("StickScale",stickScale);
    }
    @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider registries){
        super.loadAdditional(tag,registries);
        remains=tag.getCompound("Remains").copy();
        materials=tag.getList("Materials",Tag.TAG_COMPOUND).copy();
        smoothed=tag.getBoolean("Smoothed");
        noStick=tag.getBoolean("NoStick");
        stickX=tag.getFloat("StickX");stickY=tag.getFloat("StickY");stickZ=tag.getFloat("StickZ");
        stickYaw=tag.getFloat("StickYaw");stickLean=tag.getFloat("StickLean");
        stickScale=tag.contains("StickScale")?tag.getFloat("StickScale"):1;
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries){
        var tag=new CompoundTag();
        tag.put("Remains",remains.copy());
        tag.putBoolean("Smoothed",smoothed);
        saveStick(tag);
        return tag;
    }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
}
