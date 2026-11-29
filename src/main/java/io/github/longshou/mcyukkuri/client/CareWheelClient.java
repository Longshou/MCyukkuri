package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.network.WheelPayload;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * The care wheel's key (default R, rebindable): aims at the individual under the crosshair, asks the server what applies to it and
 * opens {@link CareWheelScreen} with the answer. Holding the key and releasing it on an action runs it; tapping the key keeps the
 * wheel open for clicking.
 */
final class CareWheelClient {
    static final KeyMapping KEY = new KeyMapping("key.mcyukkuri.care_wheel", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, "key.categories.mcyukkuri");
    /** How far the crosshair picks an individual; the server checks the same reach. */
    private static final double REACH = 5;
    /** When the key press that asked for the wheel happened; a wheel opened by a press shorter than {@link CareWheelScreen#TAP_MILLIS} stays open. */
    private static long pressed;

    private CareWheelClient() {}

    static void keys(RegisterKeyMappingsEvent event) { event.register(KEY); }

    static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        while (KEY.consumeClick()) {
            if (mc.screen != null || mc.player == null || mc.level == null) continue;
            var target = pick(mc);
            if (target == null) {
                mc.player.displayClientMessage(Component.translatable("wheel.mcyukkuri.no_target"), true);
                continue;
            }
            pressed = System.currentTimeMillis();
            PacketDistributor.sendToServer(new WheelPayload.Open(target.getId()));
        }
    }

    /** The server's answer: open the wheel, unless the player has since opened something else. */
    static void open(WheelPayload.Sync sync) {
        var mc = Minecraft.getInstance();
        if (mc.screen != null || mc.level == null || mc.level.getEntity(sync.entityId()) == null) return;
        mc.setScreen(new CareWheelScreen(sync, mc.level.getEntity(sync.entityId()).getDisplayName(), pressed));
    }

    private static YukkuriEntity pick(Minecraft mc) {
        var player = mc.player;
        var from = player.getEyePosition();
        var look = player.getViewVector(1);
        var to = from.add(look.scale(REACH));
        var hit = ProjectileUtil.getEntityHitResult(player, from, to, new AABB(from, to).inflate(1),
                entity -> entity instanceof YukkuriEntity && entity.isAlive() && !entity.isSpectator(), REACH * REACH);
        return hit == null ? null : (YukkuriEntity) hit.getEntity();
    }

    /** Whether the wheel key is still down (a mouse button binding counts as released, so it behaves as a tap). */
    static boolean held() {
        var key = KEY.getKey();
        return key.getType() == InputConstants.Type.KEYSYM
                && InputConstants.isKeyDown(Minecraft.getInstance().getWindow().getWindow(), key.getValue());
    }
}
