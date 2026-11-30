package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceTier;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.network.WheelPayload;
import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import io.github.longshou.mcyukkuri.shop.ShopTrade;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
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
    /** The yard wheel's hub: the roll call (a wheel of the own pets in earshot); the roll call's hub brings the yard wheel back. */
    public static final String ROLL_CALL = "rollcall", YARD = "yard";
    /** Key prefix of a roll-call sector: the id of the pet it opens the wheel of. */
    public static final String PET_PREFIX = "pet:";
    /** How far the voice wheel reaches an own pet (blocks, open air). */
    public static final double VOICE = InteractionDispatch.VOICE_REACH;
    /** The entity id that asks for the yard wheel (nothing aimed at). */
    public static final int NO_TARGET = -1;
    /** How far the wheel reaches for another's pet or a free one; the care actions then check their own, shorter, reach. */
    private static final double REACH = 5;
    /** Roll-call sectors: no more than a wheel can lay out. */
    private static final int ROLL_CALL_MAX = 12;
    private static final String[] BEARING = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};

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
        // Beyond arm's reach but in earshot: what can be said aloud.
        if (player.distanceToSqr(target) > REACH * REACH) return CareWheel.Mode.DISTANT;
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
            case "cmd_free" -> target.pet().care().commands().active();
            default -> true;
        };
    }

    private static CareAction action(String key) {
        return Arrays.stream(CareAction.values()).filter(value -> value.key().equals(key)).findFirst().orElse(null);
    }

    /** The individual this request names, if the player can still reach it; a live one out of reach says why. */
    private static YukkuriEntity reachable(ServerPlayer player, int entityId) {
        if (!(player.level().getEntity(entityId) instanceof YukkuriEntity target)) return null;
        String reason = InteractionDispatch.rangeRefusal(player, target, role(player, target) == CareWheel.Mode.PET ? VOICE : REACH);
        if (reason == null) return target;
        InteractionDispatch.refuse(player, target, "wheel", reason);
        return null;
    }

    /** The player pressed the wheel key at this individual. */
    public static void open(ServerPlayer player, int entityId) {
        if (entityId == NO_TARGET) {
            openYard(player);
            return;
        }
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

    /** The player chose an entry of the wheel (an action key, {@link #PROFILE}, or a yard navigation key). */
    public static void act(ServerPlayer player, int entityId, String key) {
        if (entityId == NO_TARGET) {
            actYard(player, key);
            return;
        }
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

    // the yard: nothing aimed at, every own pet in earshot

    /** The player's own pets that are loaded within the voice's open-air reach, nearest first (the pets' own ears decide who hears). */
    private static List<YukkuriEntity> inEarshot(ServerPlayer player) {
        double reach = InteractionDispatch.VOICE_REACH;
        return player.level().getEntitiesOfClass(YukkuriEntity.class, player.getBoundingBox().inflate(reach),
                        pet -> pet.isAlive() && role(player, pet) == CareWheel.Mode.PET && player.distanceToSqr(pet) <= reach * reach)
                .stream().sorted(Comparator.comparingDouble(player::distanceToSqr)).toList();
    }

    private static void openYard(ServerPlayer player) {
        if (inEarshot(player).isEmpty()) {
            player.displayClientMessage(Component.translatable("wheel.mcyukkuri.no_pets"), true);
            return;
        }
        var snapshot = WheelSnapshot.build(CareWheel.Mode.YARD, key -> true, key -> null);
        PacketDistributor.sendToPlayer(player, new WheelPayload.Sync(NO_TARGET, snapshot));
    }

    /** One sector per own pet in earshot: its id and the direction it lies in, relative to where the player looks. Names and states are not sent. */
    private static void rollCall(ServerPlayer player) {
        var entries = new ArrayList<WheelSnapshot.Entry>();
        for (var pet : inEarshot(player)) {
            if (entries.size() == ROLL_CALL_MAX) break;
            double toward = Math.toDegrees(Math.atan2(player.getX() - pet.getX(), pet.getZ() - player.getZ()));
            int slice = Math.floorMod((int) Math.round(Mth.wrapDegrees(toward - player.getYRot()) / 45), 8);
            entries.add(new WheelSnapshot.Entry(PET_PREFIX + pet.getId(), "", BEARING[slice]));
        }
        PacketDistributor.sendToPlayer(player, new WheelPayload.Sync(NO_TARGET, new WheelSnapshot(CareWheel.Mode.ROLLCALL, entries)));
    }

    /** A click on the yard wheel: the roll call, back from it, a pick from it, or a command called to every own pet that hears. */
    private static void actYard(ServerPlayer player, String key) {
        if (key.equals(ROLL_CALL)) {
            rollCall(player);
            return;
        }
        if (key.equals(YARD)) {
            openYard(player);
            return;
        }
        if (key.startsWith(PET_PREFIX)) {
            try {
                open(player, Integer.parseInt(key.substring(PET_PREFIX.length())));
            } catch (NumberFormatException bad) {
                GameplayLog.world((ServerLevel) player.level(), "interaction", "wheel click rejected; player={} key={}", player.getUUID(), key);
            }
            return;
        }
        var action = action(key);
        if (action == null || !CareWheel.offers(CareWheel.Mode.YARD, key)) {
            GameplayLog.world((ServerLevel) player.level(), "interaction", "yard call rejected; player={} key={}", player.getUUID(), key);
            return;
        }
        callYard(player, action);
    }

    /** One command called to every own pet in earshot; each pet's own ears and state decide whether it answers. */
    public static void callYard(ServerPlayer player, CareAction action) {
        int pets = 0, heard = 0;
        for (var pet : inEarshot(player)) {
            pets++;
            // A pet that does not hear, or cannot take the call up now, gives no sign; the ones that do answer on their own.
            if (InteractionDispatch.refusal(player, pet, action) == null && InteractionDispatch.perform(player, pet, action)) heard++;
        }
        GameplayLog.world((ServerLevel) player.level(), "interaction", "yard call; player={} action={} pets_in_reach={} answered={}", player.getUUID(), action, pets, heard);
    }

    /** The pet's own state keeps it from doing this now: it says so itself, with the face of what it is going through. */
    private static void answer(ServerPlayer player, YukkuriEntity target, CareAction action, String reason) {
        GameplayLog.limited(target, "interaction", action.key() + ":" + reason, 20,
                "interaction answered by the pet; player={} action={} reason={}", player.getUUID(), action.key(), reason);
        switch (reason) {
            case "throttle", "unheard" -> { } // its answer to the previous click is still playing; a call it did not hear gets no sign at all
            case "fear" -> target.showReaction("surprise", "afraid", FaceTier.Tier.SHORT);
            case "leisure" -> target.showReaction("cheek_puff", "refuse", FaceTier.Tier.SHORT);
            default -> target.showReaction("surprise", "busy", FaceTier.Tier.SHORT);
        }
    }
}
