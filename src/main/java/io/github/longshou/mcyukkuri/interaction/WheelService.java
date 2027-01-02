package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.network.WheelPayload;
import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import io.github.longshou.mcyukkuri.pet.PetWords;
import io.github.longshou.mcyukkuri.shop.ShopTrade;
import io.github.longshou.mcyukkuri.social.GreetingReflex;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Server side of the care wheel: which wheel this player gets for this individual, what applies and what is greyed, and the click.
 * The click goes through the same refusal and execution as every care action; a refusal that comes from the pet's own state is
 * answered by the pet on screen instead of a message.
 */
public final class WheelService {
    /** The key of the wheel's hub: the profile window (observe, lineage, house rules). */
    public static final String PROFILE = "profile";
    /** The yard wheel's greeting hail (calls hello to every body in earshot) and its roll-call/yard hub keys. */
    public static final String HAIL = "hail", ROLL_CALL = "rollcall", YARD = "yard";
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

    /** A situation wheel (penance, denial) the player swapped for the full own-pet wheel, until that situation ends: per player, never kept on the pet. */
    private record FullWheel(int entityId, CareWheel.Mode situation, long matter) {}
    private static final Map<UUID, FullWheel> FULL = new HashMap<>();
    /** Index from player UUID to the yukkuri they last opened the care wheel on, so close/switch/logout releases it at once. */
    private static final Map<UUID, WeakReference<YukkuriEntity>> WAITING = new HashMap<>();

    private WheelService() {}

    /** What the wheel treats this individual as for this player. */
    private static CareWheel.Mode role(Player player, YukkuriEntity target) {
        var identity = target.status().identity();
        if (identity == Identity.PET && target.pet().owned(player)) return CareWheel.Mode.PET;
        return identity.free() || identity == Identity.HOUSE ? CareWheel.Mode.FREE : CareWheel.Mode.OTHER;
    }

    /** The wheel this player gets for this individual: what its situation calls for, unless the player chose the full wheel for this very situation. */
    static CareWheel.Mode mode(Player player, YukkuriEntity target) {
        var situation = situation(player, target);
        var full = FULL.get(player.getUUID());
        if (full == null || full.entityId() != target.getId()) return situation;
        // The same situation over the same matter: a later penance or serving wait brings the situation wheel back.
        if (full.situation() == situation && full.matter() == situationMatter(target, situation)) return CareWheel.Mode.PET;
        FULL.remove(player.getUUID()); // the verdict or serving wait changed: the situation wheel is back
        return situation;
    }

    private static long situationMatter(YukkuriEntity target, CareWheel.Mode situation) {
        return situation == CareWheel.Mode.SERVING ? target.life().servingWaitAt() : target.pet().conscience().matterAt();
    }

    private static CareWheel.Mode situation(Player player, YukkuriEntity target) {
        var operations = target.operations();
        if (operations.restrained()) {
            if (operations.pinned()) return CareWheel.Mode.PINNED;
            return switch (operations.pose()) {
                case LIFT, GRIP -> CareWheel.Mode.CARRIED;
                default -> CareWheel.Mode.BOUND;
            };
        }
        var role = role(player, target);
        if (role != CareWheel.Mode.PET) return role;
        // Beyond arm's reach but in earshot: what can be said aloud.
        if (player.distanceToSqr(target) > REACH * REACH) return CareWheel.Mode.DISTANT;
        var conscience = target.pet().conscience();
        if (conscience.payingTo(player)) return CareWheel.Mode.PENANCE;
        if (conscience.suspected(player)) return CareWheel.Mode.SUSPECTED;
        return target.life().waitingForServing() ? CareWheel.Mode.SERVING : role;
    }

    /** Tier 1: whether the action concerns this individual at all (otherwise the wheel does not show it). */
    static boolean applies(Player player, YukkuriEntity target, String key) {
        var role = role(player, target);
        boolean own = role == CareWheel.Mode.PET;
        // Another's pet and a free one are only ever offered what their own wheel offers, whatever situation wheel they are in, and to be set free.
        if (!own && !key.equals("release") && !CareWheel.offers(role, key)) return false;
        return switch (key) {
            case "remove_badge" -> target.pet().visibleGrade() != BadgeGrade.NONE && (own || target.pet().collectible());
            case "take_accessory" -> !target.operations().takingAccessory()
                    && (target.life().hasAccessory() || target.headwear().reassembling() || target.life().custody().junk() != null);
            case "unwrap" -> own && target.pet().care().swaddled() || target.leafSwaddle().worn();
            case "remove_raincoat" -> own && target.pet().care().raincoated();
            case "allow_eat" -> own && target.life().waitingForServing();
            case "ask_good", "question" -> own;
            case "adopt" -> target.status().identity().free();
            case "decline_event" -> target.pet().care().requests().canDeclineDemand(player) || target.social().canDismissFoodRequest(player) || WildEvents.canDecline(target, player);
            case "release" -> target.operations().canRelease();
            default -> true;
        };
    }

    private static CareAction action(String key) {
        return Arrays.stream(CareAction.values()).filter(value -> value.key().equals(key)).findFirst().orElse(null);
    }

    /** The action key a click on this wheel key runs now ({@link CareWheel#actsAs}): 放倒 rolls a pet already on its back. */
    private static String actsAs(Player player, YukkuriEntity target, String key) {
        return CareWheel.actsAs(key, target.operations().laidOutBy(player));
    }

    private static CareAction effective(Player player, YukkuriEntity target, String key) {
        return action(actsAs(player, target, key));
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
            endWait(player.getUUID(), "yard");
            openYard(player);
            return;
        }
        var target = reachable(player, entityId);
        if (target == null) {
            endWait(player.getUUID(), "unreachable");
            return;
        }
        if (ShopTrade.shopOfStock(target) != null) {
            endWait(player.getUUID(), "shop");
            InteractionDispatch.openCare(player, target);
            return;
        }
        beginWait(player, target);
        PacketDistributor.sendToPlayer(player, new WheelPayload.Sync(target.getId(), snapshot(player, target)));
    }

    /** The client closed the wheel without executing an action (cancel, release on dead zone/category, focus loss, timeout). */
    public static void close(ServerPlayer player, int entityId) {
        UUID id = player.getUUID();
        endWait(id, "closed");
        if (entityId != NO_TARGET && player.level().getEntity(entityId) instanceof YukkuriEntity target) {
            target.pet().conscience().wheelWait().endFor(id, "closed");
        }
    }

    /** Releases any yukkuri currently waiting on this player's open wheel. */
    private static void beginWait(ServerPlayer player, YukkuriEntity target) {
        UUID id = player.getUUID();
        var prevRef = WAITING.get(id);
        var prev = prevRef == null ? null : prevRef.get();
        if (prev != null && prev != target) prev.pet().conscience().wheelWait().endFor(id, "switched");
        if (target.pet().conscience().wheelWait().begin(player)) WAITING.put(id, new WeakReference<>(target));
        else WAITING.remove(id);
    }

    private static void endWait(UUID playerId, String reason) {
        var ref = WAITING.remove(playerId);
        var target = ref == null ? null : ref.get();
        if (target != null) target.pet().conscience().wheelWait().endFor(playerId, reason);
    }

    public static void playerLeft(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        endWait(id, "logout");
        FULL.remove(id);
    }

    public static void playerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        UUID id = event.getEntity().getUUID();
        endWait(id, "dimension");
        FULL.remove(id);
    }

    public static void stopped(ServerStoppedEvent event) {
        WAITING.clear();
        FULL.clear();
    }

    /** What the server offers this player at this individual now (the same snapshot the client is sent). */
    static WheelSnapshot snapshot(Player player, YukkuriEntity target) {
        var current = target.pet().care().commands().current();
        String command = current == null || !target.pet().owned(player) ? "" : "cmd_" + current.name().toLowerCase(Locale.ROOT);
        return WheelSnapshot.build(mode(player, target), key -> applies(player, target, key), key -> refusal(player, target, key),
                key -> {
                    String now = actsAs(player, target, key);
                    return now.equals(key) ? "" : now;
                }, command::equals, key -> unlearned(player, target, key), about(player, target, command));
    }

    /** An own pet's action that asks for a skill it has not learned: still offered where it is, and marked. */
    private static boolean unlearned(Player player, YukkuriEntity target, String key) {
        if (role(player, target) != CareWheel.Mode.PET) return false;
        return switch (key) {
            case "cmd_point" -> target.skills().grade(Ability.READ_HAND) == 0;
            case "lie_command", "show_rump" -> !target.life().personality().knowsWait();
            default -> false;
        };
    }

    /** Whose it is and how it is: closeness, the most pressing need and the command under way; the first and last are the owner's alone. */
    private static WheelSnapshot.About about(Player player, YukkuriEntity target, String command) {
        var role = role(player, target);
        String whose = role == CareWheel.Mode.PET ? "wheel.mcyukkuri.whose.own" : role == CareWheel.Mode.OTHER ? "wheel.mcyukkuri.whose.other"
                : target.status().identity().translationKey();
        var state = new ArrayList<String>();
        if (role == CareWheel.Mode.PET) state.add(PetWords.closeness(target.life().personality().trust(player.getUUID())));
        var needs = target.life().needWarnings(0);
        if (needs.strongest() != null) state.add(PetWords.need(needs.strongest(), needs.severity()));
        if (!command.isEmpty()) state.add("wheel.mcyukkuri.doing." + command);
        return new WheelSnapshot.About(whose, List.copyOf(state));
    }

    private static String refusal(Player player, YukkuriEntity target, String key) {
        if (key.equals(PROFILE)) return profileRefusal(player, target);
        if (key.equals(CareWheel.FULL_WHEEL)) return null;
        return InteractionDispatch.refusal(player, target, effective(player, target, key));
    }

    /** The player chose the full wheel in a penance, denial or serving-wait wheel; false when the situation is already over. */
    static boolean chooseFull(Player player, YukkuriEntity target) {
        var situation = situation(player, target);
        if (situation != CareWheel.Mode.PENANCE && situation != CareWheel.Mode.SUSPECTED && situation != CareWheel.Mode.SERVING) return false;
        FULL.put(player.getUUID(), new FullWheel(target.getId(), situation, situationMatter(target, situation)));
        return true;
    }

    /** Why the profile window will not open, null when it can: within reach it is the whole window, an own pet farther off but in earshot and in sight shows it read-only. */
    static String profileRefusal(Player player, YukkuriEntity target) {
        var near = InteractionDispatch.reachRefusal(player, target, REACH);
        if (near == null || role(player, target) != CareWheel.Mode.PET) return near;
        return InteractionDispatch.reachRefusal(player, target, VOICE);
    }

    /** The profile click; {@code open} false only for the scenario observer, which has no window to open. */
    public static boolean profile(ServerPlayer player, YukkuriEntity target, boolean open) {
        String reason = profileRefusal(player, target);
        if (reason != null) {
            InteractionDispatch.refuse(player, target, PROFILE, reason);
            return false;
        }
        boolean readonly = InteractionDispatch.reachRefusal(player, target, REACH) != null;
        GameplayLog.event(target, "interaction", "profile opened readonly={} player={}", readonly, player.getUUID());
        if (!open) return true;
        if (readonly) InteractionDispatch.openProfileFromAfar(player, target);
        else InteractionDispatch.openCare(player, target);
        return true;
    }

    /** Scenario readout of the wheel the server would send: its mode, the keys it shows and those clickable. {@code full} first picks the full wheel. */
    public static void describe(ServerPlayer player, YukkuriEntity target, boolean full) {
        if (full) chooseFull(player, target);
        var snapshot = snapshot(player, target);
        GameplayLog.event(target, "interaction", "wheel_open pet={} mode={} shown={} enabled={} acts_as={} running={}", target.getId(), snapshot.mode(),
                String.join(",", snapshot.entries().stream().map(WheelSnapshot.Entry::key).toList()),
                String.join(",", snapshot.entries().stream().filter(WheelSnapshot.Entry::enabled).map(WheelSnapshot.Entry::key).toList()),
                String.join(",", snapshot.entries().stream().filter(entry -> !entry.label().isEmpty())
                        .map(entry -> entry.key() + ">" + entry.label()).toList()),
                String.join(",", snapshot.entries().stream().filter(WheelSnapshot.Entry::running).map(WheelSnapshot.Entry::key).toList()));
    }

    /** The player chose an entry of the wheel (an action key, {@link #PROFILE}, or a yard navigation key). */
    public static void act(ServerPlayer player, int entityId, String key) {
        if (entityId == NO_TARGET) {
            if (!key.startsWith(PET_PREFIX)) endWait(player.getUUID(), "yard");
            actYard(player, key);
            return;
        }
        if (key.equals(CareWheel.FULL_WHEEL)) {
            var target = reachable(player, entityId);
            if (target == null || ShopTrade.shopOfStock(target) != null) {
                endWait(player.getUUID(), "rejected");
                return;
            }
            if (target.pet().ownedBy(player.getUUID())) target.ownerAction();
            if (chooseFull(player, target)) open(player, entityId);
            else {
                endWait(player.getUUID(), "rejected");
                GameplayLog.limited(target, "interaction", "wheel:" + key, 20, "wheel click rejected; player={} key={}", player.getUUID(), key);
            }
            return;
        }
        endWait(player.getUUID(), key.equals(PROFILE) ? "profile" : "action");
        var target = reachable(player, entityId);
        if (target == null || ShopTrade.shopOfStock(target) != null) return;
        target.pet().conscience().wheelWait().endFor(player.getUUID(), key.equals(PROFILE) ? "profile" : "action");
        if (key.equals(PROFILE)) {
            profile(player, target, true);
            return;
        }
        // Whatever the pet answers to this click (its beat, its refusal, the verb's own line) is spoken to the owner who just acted.
        if (target.pet().ownedBy(player.getUUID())) target.ownerAction();
        var action = effective(player, target, key);
        if (action == null || !applies(player, target, key)) {
            GameplayLog.limited(target, "interaction", "wheel:" + key, 20, "wheel click rejected; player={} key={}", player.getUUID(), key);
            return;
        }
        // The wheel the client shows may be stale (the pet started sulking, walked out of reach, or was picked up since): the new mode decides what is offered.
        var nowMode = mode(player, target);
        if (!CareWheel.offers(nowMode, key)) {
            InteractionDispatch.refuse(player, target, key, nowMode == CareWheel.Mode.DISTANT ? "range" : "busy");
            return;
        }
        String reason = InteractionDispatch.refusal(player, target, action);
        if (reason == null) {
            // The pet turns and shows it heard before the verb's own performance (which may wait on a held face) begins.
            // Scolding a sleeper plays its own wake face directly instead of flashing an awake-style ack first.
            if (WheelAnswers.verbal(action) && !(action == CareAction.COLD && target.life().isSleeping()))
                WheelAnswers.acknowledge(player, target, action);
            InteractionDispatch.perform(player, target, action);
        } else if (CareWheel.petState(reason)) answer(player, target, action, reason);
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
        boolean hasPets = !inEarshot(player).isEmpty();
        var snapshot = WheelSnapshot.build(CareWheel.Mode.YARD, key -> hasPets || key.equals(HAIL), key -> null);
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
        if (key.equals(HAIL)) {
            GreetingReflex.hailAll(player);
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

    /** The pet's own state keeps it from doing this now: it says so itself, an event of its own by the reason and its numbers ({@link WheelAnswers}). */
    static void answer(Player player, YukkuriEntity target, CareAction action, String reason) {
        GameplayLog.limited(target, "interaction", action.key() + ":" + reason, 20,
                "interaction answered by the pet; player={} action={} reason={}", player.getUUID(), action.key(), reason);
        switch (reason) {
            case "unheard" -> { } // a call it did not hear gets no sign at all
            // A click inside the throttle of the one before: the pet goes on with a more visible beat of the run, nothing is taught again.
            case "throttle" -> WheelAnswers.acknowledge(player, target, action);
            default -> WheelAnswers.refused(player, target, action, reason);
        }
    }
}
