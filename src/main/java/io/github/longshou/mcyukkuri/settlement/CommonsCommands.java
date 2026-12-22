package io.github.longshou.mcyukkuri.settlement;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import java.util.Locale;

/**
 * Operator report and test doors for package 12 ({@code /yukkuri settlement rules ...}). None of these gives a
 * community an order: they only skip the waiting (time of day, daily limit) of what the leader does on its own, or read
 * the record. Targets the ruled community nearest to the command position. {@code rules ration} runs the leader's
 * evening food check now (stock-taking, famine level, relief for short households only).
 */
public final class CommonsCommands {
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("rules")
                .executes(context -> report(context.getSource()))
                .then(Commands.literal("hunt").executes(context -> hunt(context.getSource())))
                .then(Commands.literal("ration").executes(context -> ration(context.getSource())))
                .then(Commands.literal("famine")
                        .then(Commands.argument("level", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[]{"auto", "0", "1", "2"}, b))
                                .executes(context -> famine(context.getSource(), StringArgumentType.getString(context, "level")))))
                .then(Commands.literal("birthlimit")
                        .then(Commands.argument("young", IntegerArgumentType.integer(1, 8))
                                .executes(context -> birthLimit(context.getSource(), IntegerArgumentType.getInteger(context, "young")))));
    }

    private static SettlementData.Group nearest(CommandSourceStack source) {
        var data = SettlementData.get(source.getLevel());
        BlockPos here = BlockPos.containing(source.getPosition());
        SettlementData.Group nearest = null;
        for (var group : data.groups()) {
            if (!CommunityRules.ruled(group)) continue;
            if (nearest == null || group.center.distSqr(here) < nearest.center.distSqr(here)) nearest = group;
        }
        return nearest;
    }
    private static String id(UUID id) { return id == null ? "-" : id.toString().substring(0, 8); }
    private static int fail(CommandSourceStack source, String text) { source.sendFailure(Component.literal(text)); return 0; }
    private static int ok(CommandSourceStack source, String text) { source.sendSuccess(() -> Component.literal(text), false); return 1; }

    /** Everything a check needs in one reply: rules, store, each household's share, the hunt, the record. */
    private static int report(CommandSourceStack source) {
        var level = source.getLevel();
        var group = nearest(source);
        if (group == null) return fail(source, "no community with rules nearby");
        var c = group.commons;
        long now = level.getGameTime();
        var out = new StringBuilder();
        out.append("community ").append(id(group.id)).append(" center ").append(group.center.toShortString())
                .append(" leader ").append(id(SettlementData.get(level).activeLeader(group))).append(" rules ").append(c.rulesText())
                .append(" birthLimit ").append(c.birthLimit).append('\n');
        out.append("leadership vacancy ").append(group.vacant()).append(" former ").append(id(group.formerLeader))
                .append(" death ").append(group.leaderDied).append(" loss_at ").append(group.leaderLossAt)
                .append(" candidate ").append(id(group.successor)).append(" witness ").append(id(group.successionWitness))
                .append(" confirmed ").append(group.successionTicks).append('/').append(LeaderSuccession.DELAY_TICKS)
                .append(" meeting ").append(group.successionAt == null ? "-" : group.successionAt.toShortString())
                .append(" attempt_left ").append(Math.max(0, group.successionUntil - now)).append('\n');
        out.append("store ").append(CommonStore.stock(level, group)).append('/').append(CommonStore.capacity(level, group))
                .append(" piles ").append(CommonStore.piles(level, group).size()).append(CommonStore.piles(level,
                        group).stream().map(p -> " " + p.getBlockPos().toShortString() + "=" + p.food()).reduce("", String::concat)).append(" famine ").append(c.famine)
                .append(c.famineOverride >= 0 ? " (forced " + c.famineOverride + ")" : "").append(" organised ").append(CommonHunt.organised(level, group)).append('\n');
        out.append("check day ").append(c.checkDay).append(" food_days ").append(c.foodDays100 / 100f).append(" short_homes ").append(c.shortHomes)
                .append(" famine_days ").append(c.famineDays).append(" short_days ").append(c.shortDays).append(" fail_days ").append(c.failDays)
                .append(" outings ").append(c.fruitful).append('/').append(c.outings).append(" hunt_fails ").append(c.huntFails).append('\n');
        out.append("levy since check ").append(c.levyToday).append(" kept ").append(c.keptToday).append(" levy total ").append(c.levyTotal)
                .append(" store_target ").append(Rations.storeTarget(level, group)).append('\n');
        Rations.households(level, group).forEach(line -> out.append("  ").append(line).append('\n'));
        out.append("relief day ").append(c.rationDay).append(" given ").append(c.rationGiven).append('/').append(c.rationWanted)
                .append(" stock_then ").append(c.rationStock).append('\n');
        c.rations.forEach((key, r) -> out.append("  home ").append(BlockPos.of(key).toShortString()).append(" mouths ").append(r.mouths)
                .append(" weight ").append(r.weight).append(" allotted ").append(r.allotted).append(" left ").append(r.left)
                .append(" own ").append(r.own).append(' ').append(r.note).append('\n'));
        var h = c.hunt;
        out.append("hunt ").append(h.phase.name().toLowerCase(Locale.ROOT)).append(" chief ").append(id(h.chief))
                .append(" departed ").append(h.departed).append(" outcome ").append(h.outcome)
                .append(" dest ").append(h.dest == null ? "-" : h.dest.toShortString()).append(" party ").append(h.party.size())
                .append(" done ").append(h.done.size()).append(" levy ").append(h.delivered).append(" kept ").append(h.kept).append(" today ").append(h.today).append('\n');
        for (CompoundTag record : c.hunts) out.append("  hunt day ").append(record.getLong("Day")).append(" party ").append(record.getInt("Party"))
                .append(" defied ").append(record.getInt("Defied")).append(" levy ").append(record.getInt("Delivered")).append(" kept ").append(record.getInt("Kept"))
                .append(" radius ").append(record.getInt("Radius")).append(" dest ").append(record.getString("Dest"))
                .append(" departed ").append(record.getBoolean("Departed"))
                .append(" outcome ").append(record.getString("Outcome")).append(" ticks ").append(record.getLong("Ended") - record.getLong("Called")).append('\n');
        var pressure = Migration.pressure(level, group, leader(level, group));
        out.append("migration ").append(group.migrateTo == null ? "settled" : Migration.phase(group, now).name().toLowerCase(Locale.ROOT)
                        + " to " + group.migrateTo.toShortString() + " reason " + c.migrateReason
                        + " vanguard " + id(group.migrateVanguard) + " pivot_arrived " + (group.migrateArrivedAt == 0 ? "-" : (now - group.migrateArrivedAt) + " ago"))
                .append(c.settledUntil > now ? " settling " + (c.settledUntil - now) : "").append(" threat ").append(group.threat)
                .append(" deaths ").append(c.deaths.size()).append('\n');
        out.append("pressure now ").append(pressure.text()).append(" main ").append(pressure.main()).append('\n');
        out.append("pressure at last review ").append(c.pressureText.isEmpty() ? "-" : c.pressureText).append('\n');
        c.standing.forEach((who, s) -> {
            if (s.intrusions == 0) return;
            out.append("  standing ").append(id(who)).append(" intrusions ").append(s.intrusions).append('\n');
        });
        int skip = Math.max(0, c.log.size() - 20), i = 0;
        for (CompoundTag e : c.log) {
            if (i++ < skip) continue;
            out.append("  log ").append(e.getLong("T")).append(' ').append(e.getString("K")).append(' ')
                    .append(e.hasUUID("W") ? id(e.getUUID("W")) : "-").append(' ').append(e.getString("D")).append('\n');
        }
        return ok(source, out.toString());
    }

    private static YukkuriEntity leader(ServerLevel level, SettlementData.Group group) { return CommunityRules.leader(level, group); }

    private static int hunt(CommandSourceStack source) throws CommandSyntaxException {
        var level = source.getLevel();
        var group = nearest(source);
        if (group == null) return fail(source, "no community with rules nearby");
        var leader = leader(level, group);
        if (leader == null) return fail(source, "the leader is not loaded");
        String why = CommonHunt.call(leader, group, true);
        if (why != null) {
            // Scenes and datapacks issue this without anyone reading the reply.
            GameplayLog.event(leader, "settlement", "hunt not called reason={}", why);
            // Thrown like a vanilla refusal: a returned 0 still counts as success to "execute store success".
            throw new SimpleCommandExceptionType(Component.literal("hunt not called: " + why)).create();
        }
        return ok(source, "hunt called: party " + group.commons.hunt.party.size() + " dest " + group.commons.hunt.dest.toShortString());
    }

    private static int ration(CommandSourceStack source) {
        var level = source.getLevel();
        var group = nearest(source);
        if (group == null) return fail(source, "no community with rules nearby");
        return ok(source, "food check: " + Rations.dailyCheck(level, group, leader(level, group)));
    }

    private static int famine(CommandSourceStack source, String value) {
        var group = nearest(source);
        if (group == null) return fail(source, "no community with rules nearby");
        int level;
        if ("auto".equals(value)) level = -1;
        else try { level = Math.clamp(Integer.parseInt(value), 0, 2); } catch (NumberFormatException e) { return fail(source, "auto, 0, 1 or 2"); }
        group.commons.famineOverride = level;
        if (level >= 0) group.commons.famine = level;
        SettlementData.get(source.getLevel()).setDirty();
        return ok(source, "famine " + (level < 0 ? "judged from the stores" : "forced to " + level) + " (applies from the next food check)");
    }

    private static int birthLimit(CommandSourceStack source, int young) {
        var group = nearest(source);
        if (group == null) return fail(source, "no community with rules nearby");
        group.commons.birthLimit = young;
        SettlementData.get(source.getLevel()).setDirty();
        return ok(source, "birth limit " + young);
    }

    private CommonsCommands() {}
}
