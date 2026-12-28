package io.github.longshou.mcyukkuri.headwear;

import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.Vec3;

/**
 * Rules for a loose {@code marisa_shell} item lying on the ground: it carries its own life and break grade (0..3),
 * ignores non-blow hazards (fire, lava, drowning, cactus, magic), takes damage only from blows, and shatters cleanly at zero.
 */
public final class ShellItems {
    public static final String KEY_LIFE = "ShellLife";
    public static final String KEY_MAX = "ShellMaxLife";
    private static final String KEY_LAST_HIT = "ShellLastHit";

    private ShellItems() {}

    public static boolean isShell(ItemStack stack) {
        return !stack.isEmpty() && stack.is(ModItems.MARISA_SHELL.get());
    }

    public static boolean isShellItem(ItemEntity item) {
        return isShell(item.getItem());
    }

    /** Only physical blows damage a dropped shell; ambient/thermal hazards leave it untouched. */
    public static boolean isBlow(DamageSource source) {
        if (source.is(DamageTypeTags.IS_PROJECTILE) || source.is(DamageTypeTags.IS_EXPLOSION)) return true;
        return source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypes.MOB_ATTACK)
                || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO) || source.is(DamageTypes.FALLING_ANVIL)
                || source.is(DamageTypes.FALLING_BLOCK) || source.is(DamageTypes.FALLING_STALACTITE)
                || source.is(DamageTypes.FLY_INTO_WALL);
    }

    /** Server handler for attacking a dropped shell via {@code HandPayload.StrikeShell} or {@code ShellItemAttackMixin}. */
    public static void strike(ServerPlayer player, int entityId) {
        if (player.level().getEntity(entityId) instanceof ItemEntity item) strike(player, item);
    }

    /** Applies a melee blow to a lying {@code marisa_shell} with vanilla reach, border and attack-strength checks. */
    public static void strike(ServerPlayer player, ItemEntity item) {
        if (player == null || item == null || item.isRemoved() || !isShellItem(item) || player.isSpectator()) return;
        var level = player.serverLevel();
        if (!level.getWorldBorder().isWithinBounds(item.blockPosition())) return;
        if (!player.canInteractWithEntity(item.getBoundingBox(), 1.0)) return;
        if (!player.getItemInHand(InteractionHand.MAIN_HAND).isItemEnabled(level.enabledFeatures())) return;
        float base = (float) player.getAttributeValue(Attributes.ATTACK_DAMAGE);
        float scale = player.getAttackStrengthScale(0.5f);
        float amount = base * (0.2f + scale * scale * 0.8f);
        player.resetAttackStrengthTicker();
        item.hurt(player.damageSources().playerAttack(player), amount);
    }

    /** Handles {@code ItemEntity#hurt} for {@code marisa_shell}; returns null when vanilla should proceed (e.g. void/kill). */
    public static Boolean hurt(ItemEntity item, DamageSource source, float amount) {
        if (!isShellItem(item)) return null;
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return null;
        if (item.isInvulnerableTo(source)) return Boolean.FALSE;
        if (!isBlow(source) || !Float.isFinite(amount) || amount <= 0f) return Boolean.FALSE;
        if (!(item.level() instanceof ServerLevel level)) return Boolean.TRUE;
        var stack = item.getItem().copy();
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        long now = level.getGameTime();
        if (tag.contains(KEY_LAST_HIT) && !ShellLife.hitReady(tag.getLong(KEY_LAST_HIT), now)) return Boolean.FALSE;
        float max = tag.contains(KEY_MAX) && tag.getFloat(KEY_MAX) > 0f ? tag.getFloat(KEY_MAX) : ShellLife.BASE_ADULT_MAX;
        float life = tag.contains(KEY_LIFE) ? Math.clamp(tag.getFloat(KEY_LIFE), 0f, max)
                : ShellLife.lifeForGrade(Math.clamp(tag.getInt("HatDamage"), 0, ShellLife.CRITICAL), max);
        var hit = ShellLife.hit(life, max, amount);
        float scale = tag.contains("HatScale") ? tag.getFloat("HatScale") : 1f;
        Vec3 at = item.position().add(0, 0.25, 0);
        if (hit.shattered()) {
            ShellEffects.shatter(level, at, scale, item.getRandom());
            GameplayLog.event(item, "headwear", "dropped shell shattered life={} -> 0/{} cause={}", life, max, source.getMsgId());
            item.discard();
            return Boolean.TRUE;
        }
        tag.putFloat(KEY_LIFE, hit.life());
        tag.putFloat(KEY_MAX, max);
        tag.putLong(KEY_LAST_HIT, now);
        if (hit.afterGrade() > 0) tag.putInt("HatDamage", hit.afterGrade());
        else tag.remove("HatDamage");
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        item.setItem(stack);
        Vec3 origin = source.getSourcePosition();
        Vec3 normal = origin == null ? new Vec3(0, 1, 0) : origin.subtract(at);
        ShellEffects.knock(level, at, normal, amount, scale, item.getRandom());
        if (hit.afterGrade() > hit.beforeGrade()) ShellEffects.crack(level, at, item.getRandom());
        GameplayLog.event(item, "headwear", "dropped shell struck life={} -> {}/{} grade={} -> {} cause={}",
                life, hit.life(), max, hit.beforeGrade(), hit.afterGrade(), source.getMsgId());
        return Boolean.TRUE;
    }
}
