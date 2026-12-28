package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.network.HandPayload;
import io.github.longshou.mcyukkuri.pet.CommandMath;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * What a player does with the bare hand to a body it already has something going on with (docs/features/pets-and-shop.md). Nothing here
 * runs out by itself: a held or pressed-down body and a standing command last until the player ends them, and the one way to end any of
 * them is the use button. In the hand the attack button strokes when it is let go early and squeezes for as long as it stays down.
 */
public final class HandHold {
    /** What a mouse button asks for. */
    public enum Act { STROKE, SQUEEZE, EASE, END }

    /** What goes on until the player ends it, as the line on that player's screen names it. */
    public enum Lasting { NONE, HELD, PRESSED, COME, FOLLOW, STAY, NEST, POINT;
        public boolean inHand() { return this == HELD || this == PRESSED; }
        public boolean busyHand() { return inHand() || this == POINT; }
    }

    /** Active pointing state per online player so observers who begin tracking later see the raised arm. */
    private static final Map<UUID, Integer> POINTING_PET = new HashMap<>();

    private HandHold() {}

    public static void hook() {
        NeoForge.EVENT_BUS.addListener(PlayerEvent.StartTracking.class, HandHold::startTracking);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedOutEvent.class, HandHold::loggedOut);
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, event -> POINTING_PET.clear());
    }

    private static void startTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer watcher) || watcher instanceof FakePlayer) return;
        if (!(event.getTarget() instanceof ServerPlayer pointer)) return;
        Integer petId = POINTING_PET.get(pointer.getUUID());
        if (petId != null) PacketDistributor.sendToPlayer(watcher, new HandPayload.Pointing(pointer.getId(), petId, true));
    }

    private static void loggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        POINTING_PET.remove(event.getEntity().getUUID());
    }

    public static void act(ServerPlayer player, int entityId, Act act) {
        if (!(player.level().getEntity(entityId) instanceof YukkuriEntity body)) return;
        var hand = body.operations();
        if (hand.heldBy(player)) {
            switch (act) {
                case STROKE -> InteractionDispatch.stroke(player, body);
                case SQUEEZE -> InteractionDispatch.perform(player, body, CareAction.GRIP);
                case EASE -> hand.ease();
                case END -> hand.letGo(player);
            }
        } else if (act == Act.END && body.pet().owned(player) && body.pet().care().commands().current() == CommandMath.Command.POINT) {
            body.pet().care().commands().lowerPoint(player);
        } else if (act == Act.END && body.pet().owned(player) && body.pet().care().commands().active())
            InteractionDispatch.perform(player, body, CareAction.CMD_FREE);
    }

    static Lasting of(CommandMath.Command command) {
        return switch (command) {
            case COME -> Lasting.COME;
            case FOLLOW -> Lasting.FOLLOW;
            case STAY -> Lasting.STAY;
            case NEST -> Lasting.NEST;
            case POINT -> Lasting.POINT;
        };
    }

    /** Tells the pet's owner's screen that this command runs from now on, or (null) that none does. */
    public static void commanded(YukkuriEntity pet, UUID owner, CommandMath.Command command) {
        tell(pet, owner, command == null ? Lasting.NONE : of(command));
    }

    /** Broadcasts whether this player's arm is raised to point at the crosshair for this pet (for first- and third-person rendering). */
    public static void tellPointing(YukkuriEntity pet, UUID player, boolean active) {
        if (player == null) return;
        if (active) POINTING_PET.put(player, pet.getId());
        else POINTING_PET.remove(player, pet.getId());
        var online = pet.level().getPlayerByUUID(player);
        if (!(online instanceof ServerPlayer sp)) return;
        var packet = new HandPayload.Pointing(sp.getId(), pet.getId(), active);
        if (sp instanceof FakePlayer) PacketDistributor.sendToPlayersTrackingEntity(sp, packet);
        else PacketDistributor.sendToPlayersTrackingEntityAndSelf(sp, packet);
    }

    static void tell(YukkuriEntity body, UUID player, Lasting state) {
        if (((ServerLevel) body.level()).getServer().getPlayerList().getPlayer(player) instanceof ServerPlayer online && !(online instanceof FakePlayer))
            PacketDistributor.sendToPlayer(online, new HandPayload.Lasting(body.getId(), state));
    }
}
