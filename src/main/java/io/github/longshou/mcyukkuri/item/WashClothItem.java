package io.github.longshou.mcyukkuri.item;

import io.github.longshou.mcyukkuri.body.DetachedItems;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.shop.ShopRegistry;
import io.github.longshou.mcyukkuri.interaction.InteractionDispatch;
import io.github.longshou.mcyukkuri.house.HouseNestBlockEntity;
import io.github.longshou.mcyukkuri.house.HouseholdEcology;
import io.github.longshou.mcyukkuri.house.SupplyPileBlockEntity;
import io.github.longshou.mcyukkuri.house.SupplyPiles;
import io.github.longshou.mcyukkuri.life.CareBlock;
import io.github.longshou.mcyukkuri.life.CareBlockEntity;
import io.github.longshou.mcyukkuri.life.PoopBlockEntity;
import io.github.longshou.mcyukkuri.life.UrinePuddles;
import io.github.longshou.mcyukkuri.registry.ModItems;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class WashClothItem extends Item {
    public WashClothItem(Properties properties) { super(properties); }
    public static int water(ItemStack stack) { return Math.clamp(stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getInt("Water"),0,8); }
    private static void useWater(ItemStack stack) { CustomData.update(DataComponents.CUSTOM_DATA,stack,data->data.putInt("Water",water(stack)-1)); }
    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack=player.getItemInHand(hand);
        var hit=getPlayerPOVHitResult(level,player,ClipContext.Fluid.SOURCE_ONLY);
        if (!level.getFluidState(hit.getBlockPos()).is(FluidTags.WATER)) return InteractionResultHolder.pass(stack);
        if (!level.isClientSide) { CustomData.update(DataComponents.CUSTOM_DATA,stack,data->data.putInt("Water",8));
                player.displayClientMessage(Component.translatable("care.mcyukkuri.cloth.wet"),true); }
        return InteractionResultHolder.sidedSuccess(stack,level.isClientSide);
    }
    @Override public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!(target instanceof YukkuriEntity entity)) return InteractionResult.PASS;
        stack = player.getItemInHand(hand);
        if (water(stack)==0) { player.displayClientMessage(Component.translatable("care.mcyukkuri.cloth.dry"),true); return InteractionResult.FAIL; }
        if (player.level() instanceof ServerLevel level) {
            if (!InteractionDispatch.requireReach(player, entity, 3)) return InteractionResult.FAIL;
            if (ShopRegistry.get(level).protectedAt(level, entity.blockPosition())) {
                InteractionDispatch.refuse(player, entity, "wash", "shop");
                return InteractionResult.FAIL;
            }
            if(entity.life().wash(player))useWater(stack);
            else InteractionDispatch.refuse(player,entity,"wash","condition");
        }
        return InteractionResult.sidedSuccess(player.level().isClientSide);
    }
    @Override public InteractionResult useOn(UseOnContext context) {
        if(context.getPlayer()!=null&&!context.getPlayer().mayBuild())return InteractionResult.FAIL;
        var blockState=context.getLevel().getBlockState(context.getClickedPos());
        if(blockState.is(Blocks.WATER_CAULDRON)&&(context.getPlayer()==null||!context.getPlayer().isSecondaryUseActive())){
            var stack=context.getItemInHand();
            int before=water(stack);
            if(before>=8)return InteractionResult.PASS;
            if(!context.getLevel().isClientSide){
                int cauldronBefore=blockState.getValue(LayeredCauldronBlock.LEVEL);
                CustomData.update(DataComponents.CUSTOM_DATA,stack,data->data.putInt("Water",8));
                LayeredCauldronBlock.lowerFillLevel(blockState,context.getLevel(),context.getClickedPos());
                context.getLevel().playSound(null,context.getClickedPos(),SoundEvents.BOTTLE_FILL,SoundSource.BLOCKS,1,1);
                context.getLevel().gameEvent(context.getPlayer(),GameEvent.FLUID_PICKUP,context.getClickedPos());
                if(context.getPlayer()!=null){
                    context.getPlayer().awardStat(Stats.USE_CAULDRON);
                    context.getPlayer().displayClientMessage(Component.translatable("care.mcyukkuri.cloth.wet"),true);
                    GameplayLog.event(context.getPlayer(),"interaction",
                            "wash_cloth refilled source=cauldron at={} water={} -> 8 cauldronLevel={} -> {}",
                            context.getClickedPos(),before,cauldronBefore,cauldronBefore-1);
                }
            }
            return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
        }
        if(context.getLevel().getBlockEntity(context.getClickedPos()) instanceof HouseNestBlockEntity nest){
            if(!context.getLevel().isClientSide){
                boolean dismantle=context.getPlayer()!=null&&context.getPlayer().isSecondaryUseActive();
                int removed=nest.clean(dismantle);
                HouseholdEcology.cleaned((ServerLevel)context.getLevel(),context.getClickedPos());
                if(dismantle)context.getLevel().removeBlock(context.getClickedPos(),false);
                if(removed>0){if(water(context.getItemInHand())>0)useWater(context.getItemInHand());var waste=new ItemStack(ModItems.WASTE.get(),removed);
                    GameplayLog.world((ServerLevel)context.getLevel(),"needs","waste recovered source=nest at={} volume={} -> 0 yieldVolume={}",context.getClickedPos(),removed,removed);
                    if(context.getPlayer()!=null)SupplyPiles.give(context.getPlayer(),waste);
                    else Block.popResource(context.getLevel(),context.getClickedPos(),waste);}}
            return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
        }
        var level = context.getLevel();
        if (water(context.getItemInHand()) > 0 && level instanceof ServerLevel server) {
            var hitPos = context.getClickedPos().above();
            if (UrinePuddles.hasNear(server, hitPos, 1.0) || UrinePuddles.hasNear(server, context.getClickedPos(), 1.0)) {
                int wiped = UrinePuddles.cleanNear(server, hitPos, 1.0) + UrinePuddles.cleanNear(server, context.getClickedPos(), 1.0);
                if (wiped > 0) {
                    useWater(context.getItemInHand());
                    if (context.getPlayer() != null) notifyCleanup(server, context.getPlayer(), hitPos);
                    return InteractionResult.sidedSuccess(false);
                }
            }
        }
        if (context.getLevel().getBlockEntity(context.getClickedPos()) instanceof PoopBlockEntity heap) {
            if (water(context.getItemInHand())==0) return InteractionResult.FAIL;
            if (!context.getLevel().isClientSide) {
                // Decayed single heaps drop below 1.0 volume; takeForCleanup clears fractional residue like staff/settler cleanup.
                var waste = heap.takeForCleanup();
                boolean cleaned = !waste.isEmpty();
                giveCleaned(context, waste);
                if (cleaned && context.getPlayer() != null)
                    notifyCleanup((ServerLevel) context.getLevel(), context.getPlayer(), context.getClickedPos());
            }
            return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
        }
        if (!(context.getLevel().getBlockEntity(context.getClickedPos()) instanceof CareBlockEntity care) || care.kind()!=CareBlock.Kind.TOILET) {
            var player=context.getPlayer();
            if(player==null||!player.isSecondaryUseActive())return InteractionResult.PASS;
            if(!context.getLevel().isClientSide){
                var level=context.getLevel();
                var center=level.getBlockEntity(context.getClickedPos()) instanceof SupplyPileBlockEntity?context.getClickedPos():context.getClickedPos().above();
                var area=new AABB(center).inflate(1);
                double removed=0;
                for(var cursor:BlockPos.betweenClosed(center.offset(-1,0,-1),center.offset(1,0,1))){
                    var pos=cursor.immutable();
                    if(!level.hasChunkAt(pos)||!SupplyPiles.supported(level,pos)||!level.getBlockState(pos).getCollisionShape(level,pos).isEmpty())continue;
                    var point=Vec3.atBottomCenterOf(pos).add(0,.025,0);
                    if(player.getEyePosition().distanceToSqr(point)>25||level.clip(new ClipContext(player.getEyePosition(),point,
                            ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player)).getType()!=HitResult.Type.MISS)continue;
                    if(level.getBlockEntity(pos) instanceof SupplyPileBlockEntity pile){var contents=pile.takeAll();removed+=SupplyPiles.waste(contents)?DetachedItems.volume(contents):contents.getCount();}
                    HouseholdEcology.cleaned((ServerLevel)level,pos);
                }
                var loose=context.getLevel().getEntitiesOfClass(ItemEntity.class,area,
                        item->item.isAlive()&&player.distanceToSqr(item)<=25&&player.hasLineOfSight(item)
                                && SupplyPiles.material(item.getItem()));
                for(var item:loose){removed+=SupplyPiles.waste(item.getItem())?DetachedItems.volume(item.getItem()):item.getItem().getCount();item.discard();}
                HouseholdEcology.cleaned((ServerLevel)level,center);
                if(removed>0){
                    GameplayLog.world((ServerLevel)level,"needs","waste recovered source=sweep at={} volume={} -> 0 yieldVolume={}",center,removed,removed);
                    int whole = (int)removed;
                    if (whole > 0) SupplyPiles.give(player, new ItemStack(ModItems.WASTE.get(), whole));
                    if (removed > whole) SupplyPiles.give(player, DetachedItems.waste(removed - whole));
                    if(water(context.getItemInHand())>0)useWater(context.getItemInHand());
                    notifyCleanup((ServerLevel) level, player, center);
                }
                player.displayClientMessage(Component.translatable("house.mcyukkuri.supplies.cleaned",removed),true);
            }
            return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
        }
        if (water(context.getItemInHand())==0) return InteractionResult.FAIL;
        if (!context.getLevel().isClientSide) giveCleaned(context, care.takeWaste(Integer.MAX_VALUE));
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
    }
    public static void notifyCleanup(ServerLevel level, Player player, BlockPos pos) {
        var area = new AABB(pos).inflate(8);
        for (var pet : level.getEntitiesOfClass(YukkuriEntity.class, area,
                y -> y.isAlive() && y.pet().owned(player)))
            pet.mind().feeling().relieveAftermath(player, "cleanup", pos);
    }
    private static void giveCleaned(UseOnContext context, ItemStack waste) {
        if (waste.isEmpty()) return;
        useWater(context.getItemInHand());
        if (context.getPlayer() != null) SupplyPiles.give(context.getPlayer(), waste);
        else Block.popResource(context.getLevel(), context.getClickedPos(), waste);
    }
    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("care.mcyukkuri.cloth.charges",water(stack)));
        tooltip.add(Component.translatable("house.mcyukkuri.supplies.sweep"));
    }
}
