package io.github.longshou.mcyukkuri.mind;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.social.GreetingReflex;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.PunishmentReaction;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * Naming denies identity (komicolle 40720 No.11518829): to a yukkuri, "Reimu is Reimu"; a personal name given from
 * outside denies that and makes it unable to take it easy. The lecture adds that a baby may even vomit filling and
 * die of it; by the user's decision (2026-10-18) naming here is never fatal.
 *
 * <ul>
 *   <li>Young (baby or juvenile): strong denial, crying, unease +25, +10 for every earlier naming still remembered.</li>
 *   <li>Adult: refusal ("that is not the name"), a sulk, unease +12, +6 per earlier naming.</li>
 *   <li>Called by its own species name: no denial, it introduces itself happily ("Reimu is Reimu!").</li>
 *   <li>Its owner naming a pet softens the blow (x0.6, project design): the pet line has no naming system of its own,
 *       and the exam already has the yukkuri answer with its species name.</li>
 * </ul>
 * The vanilla name tag still writes the custom name; naming changes neither species, identity nor kinship.
 * {@code /yukkuri name <targets> <name>} drives the same path for headless checks and the playground.
 */
public final class Naming {
    private static final Map<String, List<String>> OWN = Map.of(
            "reimu", List.of("reimu", "灵梦", "靈夢", "霊夢", "れいむ", "レイム", "れいみゅ"),
            "marisa", List.of("marisa", "魔理沙", "魔里沙", "まりさ", "マリサ", "まりちゃ"),
            "alice", List.of("alice", "arisu", "爱丽丝", "愛麗絲", "アリス", "ありす", "ありちゅ"),
            "patchouli", List.of("patchouli", "pachuri", "帕秋莉", "帕邱莉", "パチュリー", "ぱちゅりー", "ぱちぇ"),
            "chen", List.of("chen", "橙", "ちぇん", "チェン"),
            "remilia", List.of("remilia", "蕾米莉亚", "蕾咪", "レミリア", "れみりゃ"),
            "flandre", List.of("flandre", "芙兰", "芙蘭", "フランドール", "ふらん"),
            "myon", List.of("myon", "youmu", "妖梦", "妖夢", "みょん", "ミョン", "ようむ"));

    /** Naming by itself never lifts unease past this, five short of the body's own breaking point, so it cannot start the fatal sickness. */
    public static float ceiling(YukkuriEntity y) { return y.mind().breakpoint() - 5; }

    /** Vanilla applies the tag after this event, inside Mob.interact; this only reacts (server side). */

    public static void nameTag(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide() || !(event.getTarget() instanceof YukkuriEntity y)) return;
        var stack = event.getItemStack();
        if (!stack.is(Items.NAME_TAG)) return;
        var name = stack.get(DataComponents.CUSTOM_NAME);
        if (name == null) return;
        named(y, event.getEntity().getUUID(), name.getString());
    }

    public static boolean ownName(YukkuriEntity y, String name) {
        String n = name.toLowerCase(Locale.ROOT).replaceAll("[\\s・·._-]", "");
        for (String alias : OWN.getOrDefault(y.getVariant().dialogueSpecies(), List.of())) if (n.contains(alias.toLowerCase(Locale.ROOT))) return true;
        return GivenNames.matchesAny(y.getVariant().dialogueSpecies(), n);
    }

    public static String displayName(YukkuriEntity entity) {
        var custom = entity.getCustomName();
        return custom == null ? entity.mind().givenName() : custom.getString();
    }

    /** The reaction to being given {@code name} by {@code namer} (null: a command). Returns a short description. */
    public static String named(YukkuriEntity y, UUID namer, String name) {
        return named(y, namer, name, true);
    }

    /** Staff apply the held vanilla tag and use the shared punishment reaction for the visible denial. */
    public static void useHeldTag(HumanNpc staff, YukkuriEntity y) {
        var stack = staff.getMainHandItem();
        var name = stack.get(DataComponents.CUSTOM_NAME);
        Motor.face(staff, y.getBoundingBox().getCenter());
        y.setCustomName(name);
        y.setPersistenceRequired();
        stack.shrink(1);
        staff.swing(InteractionHand.MAIN_HAND);
        named(y, staff.getUUID(), name.getString(), false);
        PunishmentReaction.human(y, staff, "name_tag");
        GameplayLog.event(y, "interaction", "name tag used; actor={} name={} remaining={}", staff.getUUID(), name.getString(), stack.getCount());
    }

    private static String named(YukkuriEntity y, UUID namer, String name, boolean show) {
        if (y.level().isClientSide || !y.isAlive()) return "not a living server-side individual";
        var mind = y.mind();
        boolean young = !y.family().adult();
        if (ownName(y, name)) {
            mind.add(-2, "own_name");
            Performances.play(y, "joy.name_intro", Facts.of("own_name_ack"));
            MCYukkuri.LOGGER.info("[mind] {} #{} called by its own name '{}': accepted", y.getVariant().assetId(), y.getId(), name);
            return "own name: accepted";
        }
        int count = mind.named();
        long now = y.level().getGameTime();
        var call = mind.forcedCall().press(ForcedCall.Kind.NAME, namer, now, false, GreetingReflex.profileOf(y));
        ForcedCall.Stage stage = call.stage();
        // Reload-saved naming memory still pushes repeat renames at least into protest.
        if (count >= 3 && stage == ForcedCall.Stage.PUZZLED) stage = ForcedCall.Stage.BOTHERED;
        LivingEntity caller = namer != null && y.level() instanceof ServerLevel sl && sl.getEntity(namer) instanceof LivingEntity living
                ? living : null;
        float soften = namer != null && y.pet().isPet() && y.pet().ownedBy(namer) ? .6f : 1f;
        float delta;
        String event = switch (stage) {
            case FRESH, PUZZLED -> "renamed_upset";
            case BOTHERED -> "renamed_protest";
            case PLEADING -> "renamed_despair";
            case BROKEN -> "renamed_broken";
        };
        String line = mind.pick(event, mind.pick("renamed_upset", young ? "afraid" : "request_sulk"));
        if (young) {
            delta = Math.min(50, 25 + 10 * (count - 1)) * soften;
        } else {
            delta = Math.min(30, 12 + 6 * (count - 1)) * soften;
        }
        // Never fatal, not even through the sickness: naming alone stops short of the breaking point.
        delta = Math.max(0, Math.min(delta, ceiling(y) - mind.unease()));
        mind.add(delta, "renamed");
        GreetingReflex.drainEnergy(y, call.energyCost());
        if (namer != null && (call.closenessDelta() != 0 || call.fearGain() != 0)) {
            y.life().personality().relationshipChanged(namer,
                    Math.round(call.closenessDelta() * soften),
                    Math.max(0, Math.round(call.fearGain() * soften)));
        }
        GreetingReflex.interruptForCall(y, caller, call);
        if (show && GreetingReflex.canSpeak(y)) {
            boolean woke = y.life().isSleeping() && y.life().wakeForGreeting(caller);
            if (!y.life().isSleeping() || woke) {
                if (caller != null) y.ownerAction();
                String clip = switch (stage) {
                    case FRESH, PUZZLED -> young ? "struggle" : "sulk";
                    case BOTHERED -> call.angry() && !y.getVariant().isPredator() ? "puff" : "mood_flick";
                    case PLEADING -> "hide_face";
                    case BROKEN -> "tremble";
                };
                String face = switch (stage) {
                    case FRESH, PUZZLED -> young ? "teary" : "angry";
                    case BOTHERED -> call.angry() ? "angry" : "teary_frown";
                    case PLEADING -> "squeezed_frown";
                    case BROKEN -> "squeezed_sob";
                };
                mind.perform(clip, stage == ForcedCall.Stage.BROKEN ? 70 : 60);
                if (stage == ForcedCall.Stage.PUZZLED && young) {
                    Performances.play(y, "sad.name_break", Facts.of(line).to(caller));
                } else if (stage == ForcedCall.Stage.PUZZLED) {
                    Performances.play(y, "sad.name_recoil", Facts.of(line).band(count >= 3 ? "broken" : "angry").to(caller));
                } else {
                    y.forceReaction(face, line, io.github.longshou.mcyukkuri.entity.presentation.FaceRules.Tier.MEDIUM, caller);
                }
            }
        }
        if (show && call.torment() && caller != null) {
            PunishmentReaction.forcedCall(y, caller, call, "forced_name");
        }
        String result = (young ? "young" : "adult") + " denied name '" + name + "' (naming " + count
                + ", stage " + stage + ", strain " + Math.round(call.strain() * 100) / 100f
                + ", unease +" + Math.round(delta) + " -> " + Math.round(mind.unease()) + ", line " + line + ")";
        MCYukkuri.LOGGER.info("[mind] {} #{} {}", y.getVariant().assetId(), y.getId(), result);
        return result;
    }

    /** {@code /yukkuri name <targets> <name>}: give the name as a name tag would, through the same reaction. */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("name").then(Commands.argument("targets", EntityArgument.entities())
                .then(Commands.argument("name", StringArgumentType.greedyString()).executes(context -> {
                    String name = StringArgumentType.getString(context, "name");
                    int done = 0;
                    for (Entity target : EntityArgument.getEntities(context, "targets")) {
                        if (!(target instanceof YukkuriEntity y) || !y.isAlive()) continue;
                        var namer = context.getSource().getEntity() == null ? null : context.getSource().getEntity().getUUID();
                        String result = named(y, namer, name);
                        y.setCustomName(Component.literal(name));
                        y.setPersistenceRequired();
                        done++;
                        context.getSource().sendSuccess(() -> Component.literal("#" + y.getId() + " " + result), true);
                    }
                    if (done == 0) context.getSource().sendFailure(Component.literal("no living yukkuri among the targets"));
                    return done;
                })));
    }

    private Naming() {}
}
