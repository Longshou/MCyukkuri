package io.github.longshou.mcyukkuri.item;

import io.github.longshou.mcyukkuri.random.ModRandom;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.HatScale;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.headwear.ShellItems;
import io.github.longshou.mcyukkuri.headwear.ShellLife;
import io.github.longshou.mcyukkuri.interaction.InteractionDispatch;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class AccessoryItem extends Item {
    public AccessoryItem(Properties properties) { super(properties); }
    @Override public void appendHoverText(ItemStack stack,TooltipContext context,List<Component> lines,TooltipFlag flag){
        if(ShellItems.isShell(stack)){
            var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
            float max=tag.contains(ShellItems.KEY_MAX)&&tag.getFloat(ShellItems.KEY_MAX)>0f?tag.getFloat(ShellItems.KEY_MAX):ShellLife.BASE_ADULT_MAX;
            float life=tag.contains(ShellItems.KEY_LIFE)?Math.clamp(tag.getFloat(ShellItems.KEY_LIFE),0f,max)
                    :ShellLife.lifeForGrade(Math.clamp(tag.getInt("HatDamage"),0,ShellLife.CRITICAL),max);
            int grade=Math.max(0,ShellLife.grade(life,max));
            lines.add(Component.translatable("item.mcyukkuri.marisa_shell.life",Math.round(life*10)/10f,Math.round(max*10)/10f,grade).withStyle(ChatFormatting.GRAY));
        }
        lines.add(Component.translatable("operation.mcyukkuri.hint.accessory").withStyle(ChatFormatting.GRAY));
    }
    @Override public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!(target instanceof YukkuriEntity entity)) return InteractionResult.PASS;
        if (!player.level().isClientSide) {
            if(player.isSecondaryUseActive()){
                return InteractionDispatch.hangAccessory(player,entity,hand)?InteractionResult.CONSUME:InteractionResult.FAIL;
            }
            if (!receive(entity, stack, player.getUUID())) {
                String reason = recipientMismatchReason(entity, stack);
                if (reason == null) reason = entity.life().accessoryReceiptRefusalReason();
                logRefusal(entity, player, reason == null ? "held_shards_not_released" : reason);
                InteractionDispatch.refuse(player,entity,"return_accessory","accessory_fit");
                return InteractionResult.FAIL;
            }
            stack.shrink(1);
            entity.operations().animateHat(player,true);
        }
        return InteractionResult.sidedSuccess(player.level().isClientSide);
    }
    /** Loose accessories are interchangeable physical items. */
    public static boolean matches(YukkuriEntity entity,ItemStack stack){
        return matchesRecipient(entity,stack)&&entity.life().accessoryReceiptRefusalReason()==null;
    }
    /** Accept one physical item. The caller consumes it only after this succeeds. */
    public static boolean receive(YukkuriEntity entity,ItemStack stack,UUID player){
        return matches(entity,stack)&&entity.life().receiveAccessory(stack,player);
    }
    public static boolean matchesRecipient(YukkuriEntity entity,ItemStack stack){
        return recipientMismatchReason(entity,stack)==null;
    }
    public static String recipientMismatchReason(YukkuriEntity entity,ItemStack stack){
        if(!(stack.getItem() instanceof AccessoryItem)||stack.isEmpty())return "kind";
        var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        return recipientProfileMismatchReason(entity,stack.getItem(),data);
    }
    /** Age and former owner do not restrict an accessory or repair fragment of the same kind. */
    public static String recipientProfileMismatchReason(YukkuriEntity entity,Item accessory,CompoundTag data){
        if(accessory!=ModItems.accessoryFor(entity))return "kind";
        if(!entity.getVariant().assetId().equals(data.getString("Variant")))return "variant";
        return null;
    }
    private static void logRefusal(YukkuriEntity entity,Player player,String reason){
        GameplayLog.limited(entity,"headwear","accessory_receive_refused",20,
                "accessory receive refused reason={} player={}",reason,player.getUUID());
    }
    /** Type, physical condition, the size it was worn at and who it left (the owner) distinguish loose items. */
    public static void markSource(ItemStack stack,YukkuriEntity owner){
        CustomData.update(DataComponents.CUSTOM_DATA,stack,tag->{
            tag.putString("Variant",owner.getVariant().assetId());
            tag.putString("SourceModel",ModItems.accessoryModelFor(owner));
            tag.putUUID(OWNER,owner.getUUID());
            tag.putFloat(SCALE,HatScale.of(owner));
            owner.headwear().writeAccessoryState(tag);
        });
        owner.pet().markAccessory(stack);
    }
    private static final String OWNER="Owner",SCALE="HatScale";
    /** The individual this hat left (its stack records it when it leaves the head), or null for a hat nobody lost. */
    public static UUID ownerOf(ItemStack stack){
        var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        return tag.hasUUID(OWNER)?tag.getUUID(OWNER):null;
    }
    /** Whether this individual looks on the hat as its own: it left this one, or it is a hat nobody lost (interchangeable). */
    public static boolean isMine(YukkuriEntity entity,ItemStack stack){
        var owner=ownerOf(stack);
        return owner==null||owner.equals(entity.getUUID());
    }
    /** The size an aquatic hat was worn at (a placed hull takes it), or the full-grown standard of its kind. */
    public static float scaleOf(ItemStack stack){
        var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        return tag.contains(SCALE)?tag.getFloat(SCALE):HatScale.factor(ModItems.aquaticHatKind(stack));
    }
    /** Right-click on water with an aquatic hat: it is set down there as its own floating hull (the item is spent). */
    @Override public InteractionResultHolder<ItemStack> use(Level level,Player player,InteractionHand hand){
        var stack=player.getItemInHand(hand);
        if(!ModItems.aquaticHatKind(stack).aquatic())return InteractionResultHolder.pass(stack);
        var hit=getPlayerPOVHitResult(level,player,ClipContext.Fluid.SOURCE_ONLY);
        if(hit.getType()!=HitResult.Type.BLOCK)return InteractionResultHolder.pass(stack);
        if(!level.isClientSide){
            var water=hit.getBlockPos();
            var at=new Vec3(hit.getLocation().x,water.getY(),hit.getLocation().z);
            if(PlacedHatEntity.setDownFromItem((ServerLevel)level,stack,player,at,player.getYRot())==null){
                player.displayClientMessage(Component.literal("这里的水放不下这顶帽子（"+PlacedHatEntity.lastRefusal()+"）"),true);
                return InteractionResultHolder.fail(stack);
            }
            if(!player.getAbilities().instabuild)stack.shrink(1);
        }
        return InteractionResultHolder.sidedSuccess(stack,level.isClientSide);
    }
    public static boolean suspend(Player player,ItemStack stack,BlockPos anchor){
        var one=stack.copyWithCount(1);
        CustomData.update(DataComponents.CUSTOM_DATA,one,tag->{tag.putLong("SuspensionAnchor",anchor.asLong());tag.putString("SuspensionDimension",
                player.level().dimension().location().toString());tag.putInt("SuspensionTicks",600);});
        var position=Vec3.atBottomCenterOf(anchor).add(0,-.35,0);
        var drop=ModRandom.created(new ItemEntity(player.level(),position.x,position.y,position.z,one), ModRandom.world(player.level()));
        drop.setDeltaMovement(Vec3.ZERO);drop.setNoGravity(true);drop.setPickUpDelay(20);
        if(!player.level().addFreshEntity(drop))return false;
        stack.shrink(1);return true;
    }
    private static void clearSuspension(ItemStack stack){CustomData.update(DataComponents.CUSTOM_DATA,stack,tag->{tag.remove("SuspensionAnchor");
            tag.remove("SuspensionDimension");tag.remove("SuspensionTicks");});}
    @Override public void inventoryTick(ItemStack stack,Level level,Entity carrier,int slot,boolean selected){
        if(!level.isClientSide&&stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).contains("SuspensionAnchor"))clearSuspension(stack);
    }
    @Override public boolean onEntityItemUpdate(ItemStack stack,ItemEntity item){
        if(item.level().isClientSide)return false;
        var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();if(!tag.contains("SuspensionAnchor"))return false;
        var anchor=BlockPos.of(tag.getLong("SuspensionAnchor"));var position=Vec3.atBottomCenterOf(anchor).add(0,-.35,0);
        int remaining=tag.getInt("SuspensionTicks")-1;
        if(remaining<=0||!item.level().dimension().location().toString().equals(tag.getString("SuspensionDimension"))
                ||item.distanceToSqr(position)>4||item.level().getBlockState(anchor).getCollisionShape(item.level(),anchor).isEmpty()){
            clearSuspension(stack);item.setNoGravity(false);return false;
        }
        item.setNoGravity(true);item.setDeltaMovement(Vec3.ZERO);item.setPos(position);
        CustomData.update(DataComponents.CUSTOM_DATA,stack,data->data.putInt("SuspensionTicks",remaining));return false;
    }
}
