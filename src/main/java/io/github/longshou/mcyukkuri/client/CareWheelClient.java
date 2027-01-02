package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.interaction.WheelService;
import io.github.longshou.mcyukkuri.network.WheelPayload;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * The care wheel's key (default R, rebindable): holding it aims at the individual under the crosshair, or the one in the player's hand,
 * shows {@link CareWheelHud} at once and asks the server what applies to it; releasing the key runs the action the pointer is on, and
 * the wheel is gone with the key whatever was chosen. While the wheel is open the mouse
 * moves its pointer instead of the camera, and attacking, using and the hotbar wheel are held back so nothing else happens by accident.
 */
final class CareWheelClient {
    static final KeyMapping KEY = new KeyMapping("key.mcyukkuri.care_wheel", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, "key.categories.mcyukkuri");
    /** How far the crosshair picks an individual: the voice's reach (the server checks each action's own reach and who can hear). */
    private static final double REACH = WheelService.VOICE;
    /** Sensitivity at which vanilla's turn formula (0.6 s + 0.2, cubed) gives no turn at all. */
    private static final double FROZEN = -0.2 / 0.6;
    /** The key is still held after its wheel closed without a choice; it must come up before it opens another. */
    private static boolean spent;

    private CareWheelClient() {}

    static void hook(IEventBus modBus) {
        WheelPayload.Sync.installClientReceiver(CareWheelClient::answer);
        modBus.addListener(RegisterKeyMappingsEvent.class, event -> event.register(KEY));
        modBus.addListener(RegisterGuiLayersEvent.class, event -> event.registerAboveAll(MCYukkuri.id("care_wheel"), CareWheelHud::render));
        modBus.addListener(RegisterGuiLayersEvent.class, event -> event.registerAboveAll(MCYukkuri.id("care_wheel_first"), CareWheelClient::firstUse));
        // Hotbar, hearts, crosshair and the rest make way for the wheel and its one line of explanation.
        NeoForge.EVENT_BUS.addListener(RenderGuiLayerEvent.Pre.class, event -> {
            if (CareWheelHud.active() && event.getName().getNamespace().equals("minecraft")) event.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, CareWheelClient::tick);
        NeoForge.EVENT_BUS.addListener(CalculatePlayerTurnEvent.class, event -> {
            if (!CareWheelHud.active()) return;
            event.setMouseSensitivity(FROZEN);
            event.setCinematicCameraEnabled(false);
        });
        NeoForge.EVENT_BUS.addListener(InputEvent.InteractionKeyMappingTriggered.class, event -> {
            if (!CareWheelHud.active()) return;
            event.setCanceled(true);
            event.setSwingHand(false); // a cancelled click still swings the arm unless told not to
        });
        NeoForge.EVENT_BUS.addListener(InputEvent.MouseScrollingEvent.class, event -> {
            if (CareWheelHud.active()) event.setCanceled(true);
        });
    }

    private static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (CareWheelHud.active()) {
            // The held key repeats its press; that is not a new wheel.
            while (KEY.consumeClick()) { }
            CareWheelHud.tick();
            // A wheel that gave up while the key is still held (the server only answered with a message) opens no new one until it is let go.
            if (!CareWheelHud.active() && KEY.isDown()) spent = true;
            return;
        }
        if (spent) {
            spent = KEY.isDown();
            while (KEY.consumeClick()) { }
            return;
        }
        while (KEY.consumeClick()) {
            // Only a key that is still down opens it (a tap shorter than a tick has nothing to hold).
            if (mc.screen != null || mc.player == null || mc.level == null || !KEY.isDown()) continue;
            // Nothing aimed at: the yard wheel (the server answers with a message when none of the player's pets is in earshot).
            var target = HandHoldClient.held() instanceof YukkuriEntity held ? held : pick(mc);
            CareWheelHud.begin(target == null ? WheelService.NO_TARGET : target.getId(), target == null ? Component.empty() : target.getDisplayName());
            PacketDistributor.sendToServer(new WheelPayload.Open(target == null ? WheelService.NO_TARGET : target.getId()));
        }
    }

    /** The server's answer: fills the wheel that is waiting for it (none if the key has been let go or the target vanished since). */
    private static void answer(WheelPayload.Sync sync) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        var entity = sync.entityId() == WheelService.NO_TARGET ? null : level.getEntity(sync.entityId());
        if (sync.entityId() != WheelService.NO_TARGET && (entity == null || !entity.isAlive() || entity.isRemoved())) {
            CareWheelHud.closeIfAwaiting(sync.entityId());
            return;
        }
        CareWheelHud.answer(sync, entity == null ? Component.empty() : entity.getDisplayName());
    }

    /** Until the wheel has been used twice: aiming at an own pet with empty hands says which key opens it. */
    private static void firstUse(GuiGraphics g, DeltaTracker delta) {
        var mc = Minecraft.getInstance();
        if (ClientConfig.wheelLearned() || mc.player == null || mc.level == null || mc.screen != null || mc.options.hideGui || CareWheelHud.active()
                || HandHoldClient.hasEnding() || !mc.player.getMainHandItem().isEmpty() || !mc.player.getOffhandItem().isEmpty()) return;
        var pet = pick(mc);
        if (pet == null) return;
        var mood = pet.moodReadout();
        if (!mood.hasUUID("keeper") || !mood.getUUID("keeper").equals(mc.player.getUUID())) return;
        var text = Component.translatable("wheel.mcyukkuri.first", KEY.getTranslatedKeyMessage());
        int width = mc.font.width(text), x = (g.guiWidth() - width) / 2, y = g.guiHeight() - 64;
        g.fill(x - 5, y - 3, x + width + 5, y + 11, WheelPalette.STRIP);
        g.drawString(mc.font, text, x, y, WheelPalette.TEXT);
    }

    /** The individual under the crosshair within the voice's reach, null when there is none or a wall is in the way. */
    static YukkuriEntity pick(Minecraft mc) {
        var hit = pickHit(mc);
        return hit == null ? null : (YukkuriEntity) hit.getEntity();
    }

    /** The entity ray hit for the individual under the crosshair within the voice's reach, clipped by solid blocks. */
    static EntityHitResult pickHit(Minecraft mc) {
        var player = mc.player;
        var from = player.getEyePosition();
        var look = player.getViewVector(1);
        // A wall in the way ends the pick there: a pet behind it is called by name from the roll call instead.
        var wall = mc.level.clip(new ClipContext(from, from.add(look.scale(REACH)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        double reach = wall.getType() == HitResult.Type.MISS ? REACH : wall.getLocation().distanceTo(from);
        var to = from.add(look.scale(reach));
        return ProjectileUtil.getEntityHitResult(player, from, to, new AABB(from, to).inflate(1),
                entity -> entity instanceof YukkuriEntity && entity.isAlive() && !entity.isSpectator(), reach * reach);
    }
}
