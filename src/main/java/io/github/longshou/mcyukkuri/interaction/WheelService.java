package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceTier;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.network.WheelPayload;
import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import io.github.longshou.mcyukkuri.shop.ShopTrade;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import java.util.Arrays;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Server side of the care wheel: which wheel this player gets for this individual, what applies and what is greyed, and the click.
 * The click goes through the same refusal and execution as every care action; a refusal that comes from the pet's own state is
 * answered by the pet on screen instead of a message.
 */
public final class WheelService {
    /** The key of the wheel's hub: the profile window (observe, lineage, house rules). */
    public static final String PROFILE = "profile";
    /** How far the wheel reaches; the care actions then check their own, shorter, reach. */
    private static final double REACH = 5;

    private WheelService() {}

    /** What the wheel treats this individual as for this player. */
    private static CareWheel.Mode role(Player player, YukkuriEntity target) {
        var identity = target.status().identity();
        if (identity == Identity.PET && target.pet().owned(player)) return CareWheel.Mode.PET;
        return identity.free() || identity == Identity.HOUSE ? CareWheel.Mode.FREE : CareWheel.Mode.OTHER;
    }

    static CareWheel.Mode mode(Player player, YukkuriEntity target) {
        if (target.operations().restrained()) return CareWheel.Mode.BOUND;
        var role = role(player, target);
        if (role != CareWheel.Mode.PET) return role;
        var conscience = target.pet().conscience();
        return conscience.payingTo(player) ? CareWheel.Mode.PENANCE : conscience.suspected(player) ? CareWheel.Mode.SUSPECTED : role;
    }

    /** Tier 1: whether the action concerns this individual at all (otherwise the wheel does not show it). */
    static boolean applies(Player player, YukkuriEntity target, String key) {
        boolean own = role(player, target) == CareWheel.Mode.PET;
        return switch (key) {
            case "remove_badge" -> target.pet().visibleGrade() != BadgeGrade.NONE && (own || target.pet().collectible());
            case "take_accessory" -> target.life().hasAccessory() || target.headwear().reassembling() || target.life().custody().junk() != null;
            case "unwrap" -> own && target.pet().care().swaddled();
            case "ask_good", "question" -> own;
            case "adopt" -> target.status().identity().free();
            case "decline_event" -> target.social().canDismissFoodRequest(player) || WildEvents.canDecline(target, player);
            case "release" -> target.operations().canRelease();
            default -> true;
        };
    }

    private static CareAction action(String key) {
        return Arrays.stream(CareAction.values()).filter(value -> value.key().equals(key)).findFirst().orElse(null);
    }

    /** The individual this request names, if the player can still reach it; a live one out of reach says why. */
    private static YukkuriEntity reachable(ServerPlayer player, int entityId) {
        if (!(player.level().getEntity(entityId) instanceof YukkuriEntity target)) return null;
        String reason = InteractionDispatch.rangeRefusal(player, target, REACH);
        if (reason == null) return target;
        InteractionDispatch.refuse(player, target, "wheel", reason);
        return null;
    }

    /** The player pressed the wheel key at this individual. */
    public static void open(ServerPlayer player, int entityId) {
        var target = reachable(player, entityId);
        if (target == null) return;
        if (ShopTrade.shopOfStock(target) != null) {
            InteractionDispatch.openCare(player, target);
            return;
        }
        var snapshot = WheelSnapshot.build(mode(player, target), key -> applies(player, target, key),
                key -> InteractionDispatch.refusal(player, target, action(key)));
        PacketDistributor.sendToPlayer(player, new WheelPayload.Sync(target.getId(), snapshot));
    }

    /** The player chose an entry of the wheel (an action key, or {@link #PROFILE} for the hub). */
    public static void act(ServerPlayer player, int entityId, String key) {
        var target = reachable(player, entityId);
        if (target == null || ShopTrade.shopOfStock(target) != null) return;
        if (key.equals(PROFILE)) {
            InteractionDispatch.openCare(player, target);
            return;
        }
        var action = action(key);
        if (action == null || !applies(player, target, key)) {
            GameplayLog.limited(target, "interaction", "wheel:" + key, 20, "wheel click rejected; player={} key={}", player.getUUID(), key);
            return;
        }
        // The wheel the client shows may be stale (the pet started sulking or was picked up since): the new mode decides what is offered.
        if (!CareWheel.offers(mode(player, target), key)) {
            InteractionDispatch.refuse(player, target, key, "busy");
            return;
        }
        String reason = InteractionDispatch.refusal(player, target, action);
        if (reason == null) InteractionDispatch.perform(player, target, action);
        else if (CareWheel.petState(reason)) answer(player, target, action, reason);
        else InteractionDispatch.refuse(player, target, action.key(), reason);
    }

    /** The pet's own state keeps it from doing this now: it says so itself, with the face of what it is going through. */
    private static void answer(ServerPlayer player, YukkuriEntity target, CareAction action, String reason) {
        GameplayLog.limited(target, "interaction", action.key() + ":" + reason, 20,
                "interaction answered by the pet; player={} action={} reason={}", player.getUUID(), action.key(), reason);
        switch (reason) {
            case "throttle" -> { } // its answer to the previous click is still playing
            case "fear" -> target.showReaction("surprise", "afraid", FaceTier.Tier.SHORT);
            case "leisure" -> target.showReaction("cheek_puff", "refuse", FaceTier.Tier.SHORT);
            default -> target.showReaction("surprise", "busy", FaceTier.Tier.SHORT);
        }
    }
}
