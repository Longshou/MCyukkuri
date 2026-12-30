package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.body.BodySigns;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.ShellItems;
import io.github.longshou.mcyukkuri.interaction.HandClickRules;
import io.github.longshou.mcyukkuri.interaction.HandHold;
import io.github.longshou.mcyukkuri.interaction.HandHold.Lasting;
import io.github.longshou.mcyukkuri.interaction.WheelService;
import io.github.longshou.mcyukkuri.network.HandPayload;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.block.CartographyTableBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.GrindstoneBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.LoomBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.SmithingTableBlock;
import net.minecraft.world.level.block.StonecutterBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The mouse on a body that something goes on with ({@link HandHold}), and the one line that says what goes on and how it ends. A hand that
 * holds or presses down a body is busy: the use button ends that anywhere, the attack button strokes (a tap) or squeezes (held down), and
 * neither reaches the world. A pointing hand is busy too: the use button takes it down, the attack button waves the pet back. Under a standing command the use button with empty hands, aimed at that pet from anywhere the voice
 * carries, ends the command; otherwise every button keeps its ordinary meaning.
 */
final class HandHoldClient {
    /** Ticks the attack button is down before it squeezes; let go sooner, it strokes. */
    private static final int SQUEEZE_AFTER = 4;
    /** Ticks a new command shows its line without being aimed at, so that its owner reads how it ends. */
    private static final int TOLD_TICKS = 80;
    private static final int MARGIN = 84;

    private static final Map<Integer, Lasting> LASTING = new HashMap<>();
    private static ClientLevel level;
    /** The game time at which the attack button went down on the held body (-1: it is up), whether it squeezes, and whether it was tapped since the last tick. */
    private static long down = -1;
    private static boolean squeezing, tapped;
    /** The use button ended something and has not come up since: it must not go on to act on the world. */
    private static boolean spent;
    private static YukkuriEntity aimed, told;
    private static int toldFor;

    private HandHoldClient() {}

    static void hook(IEventBus modBus) {
        HandPayload.Lasting.installClientReceiver(HandHoldClient::receive);
        modBus.addListener(RegisterGuiLayersEvent.class, event -> event.registerAbove(VanillaGuiLayers.SELECTED_ITEM_NAME, MCYukkuri.id("hand_line"), HandHoldClient::render));
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, HandHoldClient::tick);
        NeoForge.EVENT_BUS.addListener(InputEvent.InteractionKeyMappingTriggered.class, HandHoldClient::click);
    }

    private static void receive(HandPayload.Lasting payload) {
        if (payload.state() == Lasting.NONE) {
            LASTING.remove(payload.entityId());
            return;
        }
        LASTING.put(payload.entityId(), payload.state());
        if (!payload.state().busyHand() && Minecraft.getInstance().level != null) {
            told = body(payload.entityId());
            toldFor = TOLD_TICKS;
        }
    }

    private static YukkuriEntity body(int id) { return Minecraft.getInstance().level.getEntity(id) instanceof YukkuriEntity y && y.isAlive() ? y : null; }

    /** The body in this player's hand, lifted or pressed down, null when the hands are free. */
    static YukkuriEntity held() {
        for (var entry : LASTING.entrySet()) if (entry.getValue().inHand() && body(entry.getKey()) instanceof YukkuriEntity y) return y;
        return null;
    }

    /** True while a held body, raised finger, or aimed commanded pet claims the use button and bottom hint line. */
    static boolean hasEnding() { return held() != null || pointing() != null || commanded() != null; }

    /** The pet this player is pointing for, null when not pointing. */
    static YukkuriEntity pointing() {
        for (var entry : LASTING.entrySet()) if (entry.getValue() == Lasting.POINT && body(entry.getKey()) instanceof YukkuriEntity y) return y;
        return null;
    }

    private static void send(YukkuriEntity body, HandHold.Act act) { PacketDistributor.sendToServer(new HandPayload.Act(body.getId(), act)); }

    private static void click(InputEvent.InteractionKeyMappingTriggered event) {
        if (CareWheelHud.active() || event.isPickBlock()) return;
        var hand = held();
        var busy = hand != null ? hand : pointing();
        if (event.isUseItem() && spent || busy != null) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
        if (event.isAttack()) {
            if (busy == null && Minecraft.getInstance().player != null
                    && Minecraft.getInstance().hitResult instanceof EntityHitResult entityHit
                    && entityHit.getEntity() instanceof ItemEntity item && ShellItems.isShellItem(item)) {
                event.setCanceled(true);
                event.setSwingHand(true);
                PacketDistributor.sendToServer(new HandPayload.StrikeShell(item.getId()));
                Minecraft.getInstance().player.resetAttackStrengthTicker();
                return;
            }
            tapped = hand != null;
            // A pointing hand has nothing to squeeze: the attack button waves the pet back.
            if (hand == null && busy != null) send(busy, HandHold.Act.BECKON);
            return;
        }
        if (spent) return;
        var ends = busy != null ? busy : commanded();
        boolean mainHand = event.getHand() == InteractionHand.MAIN_HAND;
        var mc = Minecraft.getInstance();
        var player = mc.player;
        boolean bothEmpty = player != null && player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty();
        if (ends == null && event.isUseItem() && player != null && mc.level != null && !player.isSpectator()) {
            boolean bowl = player.getItemInHand(event.getHand()).is(Items.BOWL);
            if (bowl || mainHand && bothEmpty) {
                var pot = KotatsuTable.pickPot(mc);
                if (pot != null && !pot.visibleStiff() && (bowl || pot.kotatsuPotAccessible())) {
                    event.setCanceled(true);
                    event.setSwingHand(false);
                    spent = true;
                    PacketDistributor.sendToServer(new HandPayload.TakeStew(pot.getId(), event.getHand()));
                    return;
                }
            }
        }
        var from = player == null ? null : player.getEyePosition();
        var hit = ends == null && mainHand && bothEmpty && player != null && mc.level != null ? CareWheelClient.pickHit(mc) : null;
        double entityDist = hit == null || from == null ? Double.POSITIVE_INFINITY : hit.getLocation().distanceTo(from);
        boolean usableBlock = false;
        double blockDist = Double.POSITIVE_INFINITY;
        if (mc.hitResult instanceof BlockHitResult blockHit && mc.level != null && from != null) {
            blockDist = blockHit.getLocation().distanceTo(from);
            usableBlock = isUsableBlock(mc.level, blockHit.getBlockPos());
        }
        double entityReach = player == null ? 0 : player.entityInteractionRange();
        var choice = HandClickRules.emptyUse(busy != null, ends != null, mainHand, bothEmpty,
                usableBlock, entityDist, blockDist, entityReach, WheelService.VOICE);
        if (choice == HandClickRules.EmptyUse.NONE) return;
        if (choice == HandClickRules.EmptyUse.GREET && mc.hitResult instanceof EntityHitResult) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        spent = true;
        if (choice == HandClickRules.EmptyUse.END) send(ends, HandHold.Act.END);
        else PacketDistributor.sendToServer(new HandPayload.Shout(hit.getEntity().getId()));
    }

    private static boolean isUsableBlock(ClientLevel level, BlockPos pos) {
        if (level.getBlockEntity(pos) != null) return true;
        var state = level.getBlockState(pos);
        if (state.getMenuProvider(level, pos) != null) return true;
        var block = state.getBlock();
        return block instanceof DoorBlock || block instanceof TrapDoorBlock || block instanceof FenceGateBlock
                || block instanceof BedBlock || block instanceof ButtonBlock || block instanceof LeverBlock
                || block instanceof CraftingTableBlock || block instanceof AnvilBlock || block instanceof BellBlock
                || block instanceof NoteBlock || block instanceof CakeBlock || block instanceof ComposterBlock
                || block instanceof RespawnAnchorBlock || block instanceof GrindstoneBlock || block instanceof LoomBlock
                || block instanceof SmithingTableBlock || block instanceof StonecutterBlock
                || block instanceof CartographyTableBlock || block instanceof EnchantingTableBlock;
    }

    /** The pet under the crosshair whose command the empty hand would end now. */
    private static YukkuriEntity commanded() {
        var player = Minecraft.getInstance().player;
        return aimed != null && player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty() ? aimed : null;
    }

    private static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level != level) {
            level = mc.level;
            LASTING.clear();
            told = null;
            down = -1;
            squeezing = false;
        }
        aimed = null;
        if (mc.level == null || mc.player == null || LASTING.isEmpty() && down < 0 && !squeezing && !spent) {
            tapped = false;
            return;
        }
        if (toldFor > 0) toldFor--;
        if (!mc.options.keyUse.isDown()) spent = false;
        var hand = held();
        boolean free = mc.screen == null && !CareWheelHud.active() && hand != null && (hand.visibleSigns() & BodySigns.DYING) == 0 && LASTING.get(hand.getId()) == Lasting.HELD;
        if (free && mc.options.keyAttack.isDown()) {
            if (down < 0) down = mc.level.getGameTime();
            if (!squeezing && mc.level.getGameTime() - down >= SQUEEZE_AFTER) {
                squeezing = true;
                send(hand, HandHold.Act.SQUEEZE);
            }
        } else {
            if (hand != null && squeezing) send(hand, HandHold.Act.EASE);
            else if (free && (tapped || down >= 0)) send(hand, HandHold.Act.STROKE);
            down = -1;
            squeezing = false;
        }
        tapped = false;
        if (hand == null && !LASTING.isEmpty() && CareWheelClient.pick(mc) instanceof YukkuriEntity y && LASTING.containsKey(y.getId())) aimed = y;
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || LASTING.isEmpty() || mc.options.hideGui || CareWheelHud.active()) return;
        var body = held();
        if (body == null) body = pointing();
        if (body == null) body = aimed != null ? aimed : toldFor > 0 && told != null && told.isAlive() ? told : null;
        var state = body == null ? null : LASTING.get(body.getId());
        if (state == null) return;
        String key = state == Lasting.HELD && (body.visibleSigns() & BodySigns.DYING) != 0
                ? "hand.mcyukkuri.held_dead"
                : "hand.mcyukkuri." + state.name().toLowerCase(Locale.ROOT);
        var font = mc.font;
        var what = Component.translatable(key, body.getDisplayName());
        var use = mc.options.keyUse.getTranslatedKeyMessage();
        var button = state.busyHand() || aimed == body ? use : Component.translatable("hand.mcyukkuri.end.aim", use);
        var ends = Component.translatable(key + (state == Lasting.POINT && PointingClient.understood() ? ".end.there" : ".end"));
        // What goes on, the button as a key cap in the wheel's colour, what it does.
        int cap = font.width(button) + 6, gap = 6, w = font.width(what) + gap + cap + gap + font.width(ends);
        int x = (g.guiWidth() - w) / 2, y = g.guiHeight() - MARGIN;
        g.fill(x - 7, y - 5, x + w + 7, y + 13, WheelPalette.FILL_DEAD);
        g.renderOutline(x - 7, y - 5, w + 14, 18, WheelPalette.FILL_HOVER);
        g.drawString(font, what, x, y, WheelPalette.TEXT, false);
        x += font.width(what) + gap;
        g.fill(x, y - 2, x + cap, y + 10, WheelPalette.FILL_HOVER);
        g.drawString(font, button, x + 3, y, WheelPalette.TEXT_HOVER, false);
        g.drawString(font, ends, x + cap + gap, y, WheelPalette.TEXT, false);
    }
}
