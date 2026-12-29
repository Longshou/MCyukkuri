package io.github.longshou.mcyukkuri.item;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.interaction.InteractionDispatch;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/**
 * A simple waterproof raincoat for a grown pet yukkuri (docs/features/pets-and-shop.md). Keeps rain off the skin
 * without warming, stopping toileting, or preventing water immersion from wetting the wearer; blocks mating and
 * crushes newborns if left on during a live birth.
 */
public final class RaincoatItem extends Item {
    public RaincoatItem(Properties properties) { super(properties); }

    @Override public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!(target instanceof YukkuriEntity entity)) return InteractionResult.PASS;
        if (!player.level().isClientSide && !InteractionDispatch.fitWear(player, entity, stack)) return InteractionResult.FAIL;
        return InteractionResult.sidedSuccess(player.level().isClientSide);
    }

    @Override public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.mcyukkuri.raincoat.tooltip").withStyle(ChatFormatting.GRAY));
    }
}
