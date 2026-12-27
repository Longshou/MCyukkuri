package io.github.longshou.mcyukkuri.item;

import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.network.FinderPayload;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import io.github.longshou.mcyukkuri.world.FinderLogic;
import io.github.longshou.mcyukkuri.world.FinderLogic.Entry;
import io.github.longshou.mcyukkuri.world.FinderLogic.Filter;
import io.github.longshou.mcyukkuri.world.FinderLogic.LivingForm;
import io.github.longshou.mcyukkuri.world.YukkuriFinder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Yukkuri compass: right click opens the filter/finds screen; sneak + right click cycles to the next find.
 * Filter choice and current needle target live in {@link DataComponents#CUSTOM_DATA} on the item stack.
 */
public final class YukkuriCompassItem extends Item {
    private static final String KEY_SPECIES = "FinderSpecies";
    private static final String KEY_SUBSPECIES = "FinderSubspecies";
    private static final String KEY_LIVING = "FinderLiving";
    private static final String KEY_HAS_TARGET = "FinderHasTarget";
    private static final String KEY_TARGET_DIM = "FinderTargetDim";
    private static final String KEY_TARGET_X = "FinderTargetX";
    private static final String KEY_TARGET_Y = "FinderTargetY";
    private static final String KEY_TARGET_Z = "FinderTargetZ";
    private static final String KEY_TARGET_KEY = "FinderTargetKey";
    private static final String KEY_SKIPPED = "FinderSkipped";
    private static final int MAX_LIST_ROWS = 48;

    public YukkuriCompassItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
            if (player.isSecondaryUseActive()) {
                cycleNext(serverPlayer, serverLevel, stack);
            } else {
                openScreen(serverPlayer, serverLevel, stack, hand == InteractionHand.OFF_HAND);
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    public static Filter readFilter(ItemStack stack) {
        var tag = readTag(stack);
        String species = tag.getString(KEY_SPECIES);
        String subspecies = tag.getString(KEY_SUBSPECIES);
        LivingForm living = LivingForm.byId(tag.getString(KEY_LIVING));
        return new Filter(species, subspecies, living);
    }

    public static String readTargetKey(ItemStack stack) {
        return readTag(stack).getString(KEY_TARGET_KEY);
    }

    /** Returns the target {@link GlobalPos} if set and valid, or {@code null} (needle spins aimlessly). */
    public static GlobalPos readTarget(ItemStack stack) {
        var tag = readTag(stack);
        if (!tag.getBoolean(KEY_HAS_TARGET)) return null;
        var dimId = ResourceLocation.tryParse(tag.getString(KEY_TARGET_DIM));
        if (dimId == null) return null;
        return GlobalPos.of(
                ResourceKey.create(Registries.DIMENSION, dimId),
                new BlockPos(tag.getInt(KEY_TARGET_X), tag.getInt(KEY_TARGET_Y), tag.getInt(KEY_TARGET_Z)));
    }

    private static List<String> readSkipped(ItemStack stack) {
        var tag = readTag(stack);
        var list = tag.getList(KEY_SKIPPED, Tag.TAG_STRING);
        var out = new ArrayList<String>(list.size());
        for (int i = 0; i < list.size(); i++) out.add(list.getString(i));
        return out;
    }

    private static CompoundTag readTag(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }

    private static void writeFilter(ItemStack stack, Filter filter) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putString(KEY_SPECIES, filter.species());
            tag.putString(KEY_SUBSPECIES, filter.subspecies());
            tag.putString(KEY_LIVING, filter.living().id);
        });
    }

    private static void writeTarget(ItemStack stack, ServerLevel level, Entry entry, List<String> skipped) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            if (entry == null) {
                tag.putBoolean(KEY_HAS_TARGET, false);
                tag.remove(KEY_TARGET_DIM);
                tag.remove(KEY_TARGET_X);
                tag.remove(KEY_TARGET_Y);
                tag.remove(KEY_TARGET_Z);
                tag.remove(KEY_TARGET_KEY);
            } else {
                tag.putBoolean(KEY_HAS_TARGET, true);
                tag.putString(KEY_TARGET_DIM, level.dimension().location().toString());
                tag.putInt(KEY_TARGET_X, entry.x());
                tag.putInt(KEY_TARGET_Y, entry.y());
                tag.putInt(KEY_TARGET_Z, entry.z());
                tag.putString(KEY_TARGET_KEY, entry.key());
            }
            var list = new ListTag();
            for (String s : skipped) list.add(StringTag.valueOf(s));
            tag.put(KEY_SKIPPED, list);
        });
    }

    private static Filter sanitizeFilter(String rawSpecies, String rawSubspecies, LivingForm rawLiving) {
        String species = "";
        YukkuriVariant variant = YukkuriVariant.fromAssetId(rawSpecies);
        if (variant != null) species = variant.assetId();

        String subspecies = "";
        if (variant != null && rawSubspecies != null && !rawSubspecies.isEmpty()) {
            for (var kind : SubspeciesLife.Kind.values()) {
                if (kind == SubspeciesLife.Kind.NORMAL || !kind.fits(variant)) continue;
                if (kind.name().equalsIgnoreCase(rawSubspecies)) {
                    subspecies = kind.name().toLowerCase(Locale.ROOT);
                    break;
                }
            }
        }
        return new Filter(species, subspecies, rawLiving == null ? LivingForm.ANY : rawLiving);
    }

    private static void openScreen(ServerPlayer player, ServerLevel level, ItemStack stack, boolean offhand) {
        Filter filter = readFilter(stack);
        var result = YukkuriFinder.search(level, player.blockPosition(), player.getUUID(), filter);
        var skipped = readSkipped(stack);
        var dead = mergeDead(skipped, result.deadKeys(), readTargetKey(stack), result.entries());
        var current = FinderLogic.chooseOrNearest(result.entries(), readTargetKey(stack), dead);
        sendOpenPacket(player, level, offhand, filter, current == null ? "" : current.key(), result.entries());
    }

    private static void cycleNext(ServerPlayer player, ServerLevel level, ItemStack stack) {
        Filter filter = readFilter(stack);
        String oldKey = readTargetKey(stack);
        var skipped = readSkipped(stack);
        var result = YukkuriFinder.search(level, player.blockPosition(), player.getUUID(), filter);
        var dead = mergeDead(skipped, result.deadKeys(), oldKey, result.entries());
        var updatedSkipped = oldKey.isEmpty() || !dead.contains(oldKey)
                ? skipped : FinderLogic.rememberSkipped(skipped, oldKey);

        Entry chosen = FinderLogic.next(result.entries(), oldKey, dead);
        writeTarget(stack, level, chosen, updatedSkipped);
        player.containerMenu.broadcastChanges();
        announce(player, chosen);
    }

    public static void applySelection(ServerPlayer player, InteractionHand hand,
                                      String rawSpecies, String rawSubspecies, LivingForm rawLiving,
                                      String targetKey, boolean close) {
        ItemStack stack = player.getItemInHand(hand);
        if (!(stack.getItem() instanceof YukkuriCompassItem)) return;
        ServerLevel level = player.serverLevel();
        Filter filter = sanitizeFilter(rawSpecies, rawSubspecies, rawLiving);
        writeFilter(stack, filter);

        var result = YukkuriFinder.search(level, player.blockPosition(), player.getUUID(), filter);
        var skipped = readSkipped(stack);
        String oldKey = readTargetKey(stack);
        var dead = mergeDead(skipped, result.deadKeys(), oldKey, result.entries());
        var updatedSkipped = !oldKey.isEmpty() && dead.contains(oldKey)
                ? FinderLogic.rememberSkipped(skipped, oldKey) : skipped;

        Entry chosen = FinderLogic.chooseOrNearest(result.entries(), targetKey, dead);
        if (!close) {
            sendOpenPacket(player, level, hand == InteractionHand.OFF_HAND, filter,
                    chosen == null ? "" : chosen.key(), result.entries());
            return;
        }
        writeTarget(stack, level, chosen, updatedSkipped);
        player.containerMenu.broadcastChanges();
        announce(player, chosen);
    }

    private static Set<String> mergeDead(List<String> skipped, Set<String> serverDead, String oldKey, List<Entry> entries) {
        var dead = new HashSet<>(skipped);
        dead.addAll(serverDead);
        if (oldKey != null && !oldKey.isEmpty()) {
            boolean stillAlive = false;
            for (var e : entries) {
                if (e.key().equals(oldKey) && !serverDead.contains(oldKey)) {
                    stillAlive = true;
                    break;
                }
            }
            if (!stillAlive) dead.add(oldKey);
        }
        // Only suppress skipped keys that are actually dead when cycling; live entries remain findable.
        dead.retainAll(serverDead);
        if (oldKey != null && !oldKey.isEmpty() && entries.stream().noneMatch(e -> e.key().equals(oldKey))) {
            dead.add(oldKey);
        }
        return dead;
    }

    private static void sendOpenPacket(ServerPlayer player, ServerLevel level, boolean offhand,
                                       Filter filter, String selectedKey, List<Entry> entries) {
        var origin = player.blockPosition();
        var rows = new ArrayList<FinderPayload.Row>();
        for (int i = 0; i < Math.min(entries.size(), MAX_LIST_ROWS); i++) {
            var e = entries.get(i);
            double dx = e.x() - origin.getX();
            double dz = e.z() - origin.getZ();
            double dist = Math.hypot(dx, dz);
            boolean near = FinderLogic.isNear(dist);
            rows.add(new FinderPayload.Row(
                    e.key(), e.form(), e.hasLeader(), e.generated(), e.aquatic(),
                    e.count(), e.species(),
                    FinderLogic.directionKey(dx, dz),
                    FinderLogic.roundedDistance(dist), near));
        }
        PacketDistributor.sendToPlayer(player, new FinderPayload.Open(
                offhand, filter.species(), filter.subspecies(), filter.living(), selectedKey, rows));
    }

    private static void announce(ServerPlayer player, Entry chosen) {
        if (chosen == null) {
            player.displayClientMessage(Component.translatable("finder.mcyukkuri.msg.none"), true);
            return;
        }
        var origin = player.blockPosition();
        double dx = chosen.x() - origin.getX();
        double dz = chosen.z() - origin.getZ();
        double dist = Math.hypot(dx, dz);
        Component label = shortLabel(chosen.form(), chosen.hasLeader(), chosen.species());
        if (FinderLogic.isNear(dist)) {
            player.displayClientMessage(Component.translatable("finder.mcyukkuri.msg.near", label), true);
        } else {
            Component dir = Component.translatable("finder.mcyukkuri.dir." + FinderLogic.directionKey(dx, dz));
            int rounded = FinderLogic.roundedDistance(dist);
            player.displayClientMessage(Component.translatable("finder.mcyukkuri.msg.found", label, dir, rounded), true);
        }
    }

    private static Component shortLabel(LivingForm form, boolean hasLeader, List<String> species) {
        if (form == LivingForm.FAMILY && !species.isEmpty()) {
            return Component.translatable("finder.mcyukkuri.label.family_of",
                    Component.translatable("finder.mcyukkuri.species." + species.getFirst()));
        }
        if (form == LivingForm.CAVE && hasLeader) {
            return Component.translatable("finder.mcyukkuri.form.cave_led");
        }
        return Component.translatable("finder.mcyukkuri.form." + form.id);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        Filter filter = readFilter(stack);
        Component sp = filter.hasSpecies()
                ? Component.translatable("finder.mcyukkuri.species." + filter.species())
                : Component.translatable("finder.mcyukkuri.any");
        if (filter.hasSubspecies()) {
            sp = Component.translatable("subspecies.mcyukkuri.kind." + filter.subspecies());
        }
        Component lv = Component.translatable("finder.mcyukkuri.form." + filter.living().id);
        tooltip.add(Component.translatable("finder.mcyukkuri.tooltip.filter", sp, lv).withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("finder.mcyukkuri.tooltip.hint").withStyle(ChatFormatting.DARK_GRAY));
    }
}
