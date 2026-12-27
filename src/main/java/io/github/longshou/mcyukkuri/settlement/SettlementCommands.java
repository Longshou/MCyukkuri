package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.random.ModRandom;

import io.github.longshou.mcyukkuri.world.SearchBudget.Result;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.Poops;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.settlement.site.SiteBuilder;
import io.github.longshou.mcyukkuri.settlement.site.SitePlanner;
import io.github.longshou.mcyukkuri.settlement.site.SiteTier;
import io.github.longshou.mcyukkuri.settlement.site.SiteWorld;
import io.github.longshou.mcyukkuri.world.FinderLogic;
import io.github.longshou.mcyukkuri.world.YukkuriFinder;
import java.util.Collection;
import java.util.Locale;
import java.util.function.Function;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

public final class SettlementCommands {
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("settlement").then(Commands.literal("spawn")
                .then(Commands.argument("kind", StringArgumentType.word())
                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(new String[]{"wanderer", "family", "forest", "forest_led", "bandits",
                                "band", "village", "village_led", "village_unled", "village_led_babies", "demo", "demo_adults"}, builder))
                        .executes(context -> spawn(context.getSource(), StringArgumentType.getString(context, "kind"), BlockPos.containing(context.getSource().getPosition())))
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(context -> spawn(context.getSource(), StringArgumentType.getString(context, "kind"), BlockPosArgument.getLoadedBlockPos(context, "pos"))))))
                .then(Commands.literal("info").executes(context -> info(context.getSource())))
                .then(Commands.literal("site")
                        .then(Commands.literal("info").executes(context -> siteInfo(context.getSource())))
                        .then(Commands.literal("vacant")
                                .then(Commands.argument("kind", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(new String[]{"band", "village", "demo"}, builder))
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .executes(context -> vacantSite(context.getSource(), StringArgumentType.getString(context, "kind"), BlockPosArgument.getLoadedBlockPos(context, "pos"))))))
                        .then(Commands.literal("check").executes(context -> siteCheck(context.getSource()))))
                .then(Commands.literal("migrate").executes(context -> migrate(context.getSource())))
                .then(Commands.literal("slave").then(Commands.argument("targets", EntityArgument.entities())
                        .executes(context -> slave(context.getSource(), EntityArgument.getEntities(context, "targets")))))
                .then(Commands.literal("finder")
                        .executes(context -> finder(context.getSource(), "any"))
                        .then(Commands.argument("form", StringArgumentType.word())
                                .executes(context -> finder(context.getSource(), StringArgumentType.getString(context, "form")))))
                .then(CommonsCommands.command());
    }
    private static SettlementData.Group nearest(CommandSourceStack source) {
        var data = SettlementData.get(source.getLevel());
        BlockPos here = BlockPos.containing(source.getPosition());
        SettlementData.Group nearest = null;
        for (var group : data.groups()) if (nearest == null || group.center.distSqr(here) < nearest.center.distSqr(here)) nearest = group;
        return nearest;
    }
    /**
     * Test aid: sets the standing of group members to 嗯嗯奴隶 the way five rejections would leave it (record only: no goal, no
     * position, no food). A member that still wears its accessory is restored at the next observation, so take the hat first.
     */
    private static int slave(CommandSourceStack source, Collection<? extends Entity> targets) {
        int changed = 0;
        for (var target : targets) {
            if (!(target instanceof YukkuriEntity yukkuri) || yukkuri.level() != source.getLevel()) continue;
            var group = yukkuri.settlement().group();
            if (group == null) continue;
            var data = SettlementData.get(source.getLevel());
            var record = data.member(group, yukkuri.getUUID());
            record.previousRole = record.role == SettlementData.Role.LEADER ? SettlementData.Role.LEADER : SettlementData.Role.MEMBER;
            record.rejections = 5;
            data.setRole(group, yukkuri.getUUID(), SettlementData.Role.UNUN_SLAVE);
            changed++;
        }
        final int count = changed;
        source.sendSuccess(() -> Component.literal("Set " + count + " group member(s) to ununn slave"), true);
        return changed;
    }
    /** Test aid: the nearest community's loaded leader tries to move now (the site search still applies). */
    private static int migrate(CommandSourceStack source) {
        var group = nearest(source);
        if (group == null) { source.sendFailure(Component.translatable("commands.mcyukkuri.settlement.info.none")); return 0; }
        if (group.leader == null || !(source.getLevel().getEntity(group.leader) instanceof YukkuriEntity leader)) {
            source.sendFailure(Component.translatable("commands.mcyukkuri.settlement.migrate.noleader")); return 0;
        }
        var result=Migration.start(leader, group, true);
        if(result==Result.DEFERRED) {
            source.sendSuccess(()->Component.literal("Settlement search queued; the leader will continue shortly."),false);return 0;
        }
        if (result==Result.NOT_FOUND) { source.sendFailure(Component.translatable("commands.mcyukkuri.settlement.migrate.fail")); return 0; }
        source.sendSuccess(() -> Component.translatable("commands.mcyukkuri.settlement.migrate", group.migrateTo.toShortString()), true);
        return 1;
    }
    /** Reports the community nearest to the command position: leader, vacancy, member roles and threat count. */
    private static int info(CommandSourceStack source) {
        var level = source.getLevel();
        SettlementData.Group nearest = nearest(source);
        if (nearest == null) { source.sendFailure(Component.translatable("commands.mcyukkuri.settlement.info.none")); return 0; }
        final SettlementData.Group group = nearest;
        int members = 0, outcast = 0, slaves = 0;
        for (var member : LoadedGroupMembers.query(level, group.id, new AABB(group.center).inflate(64),
                e -> e.isAlive() && group.id.equals(e.settlement().groupId()))) {
            members++;
            var role = group.role(member.getUUID());
            if (role == SettlementData.Role.OUTCAST) outcast++; else if (role == SettlementData.Role.UNUN_SLAVE) slaves++;
        }
        long vacant = group.vacant() && group.vacantSince > 0 ? level.getGameTime() - group.vacantSince : 0;
        final int loaded = members, cast = outcast, enslaved = slaves;
        source.sendSuccess(() -> Component.translatable("commands.mcyukkuri.settlement.info", group.kind.name().toLowerCase(Locale.ROOT),
                group.center.toShortString(), group.leader == null ? "-" : group.leader.toString().substring(0, 8), group.led, vacant / 20,
                loaded, cast, enslaved, group.threat), false);
        return 1;
    }
    private static SettlementData.Site nearestSite(CommandSourceStack source) {
        SettlementData.Site nearest = null;
        BlockPos here = BlockPos.containing(source.getPosition());
        for (var site : SettlementData.get(source.getLevel()).sites())
            if (nearest == null || site.origin.distSqr(here) < nearest.origin.distSqr(here)) nearest = site;
        return nearest;
    }
    private static int siteInfo(CommandSourceStack source) {
        var site = nearestSite(source);
        if (site == null) { source.sendFailure(Component.translatable("commands.mcyukkuri.settlement.site.none")); return 0; }
        source.sendSuccess(() -> Component.translatable("commands.mcyukkuri.settlement.site.info", site.tier.name().toLowerCase(Locale.ROOT),
                site.origin.toShortString(), site.state.name().toLowerCase(Locale.ROOT), site.prosperity,
                site.group == null ? "-" : site.group.toString().substring(0, 8)), false);
        var pit = SiteLife.pit(site);
        var plan = site.plan();
        source.sendSuccess(() -> Component.literal("Country " + (plan == null ? "?" : plan.profile().name().toLowerCase(Locale.ROOT))
                + ", waste pit " + (pit.isEmpty() ? "none" : pit.getFirst().toShortString() + " (" + pit.size() + " cells)")), false);
        if (!pit.isEmpty()) {
            var level = source.getLevel();
            var cells = new StringBuilder();
            double total = 0;
            for (var cell : pit) {
                double portions = Poops.portions(level, cell);
                total += portions;
                cells.append(" " + portions);
            }
            var group = site.group == null ? null : SettlementData.get(level).group(site.group);
            int slaves = 0, inPit = 0;
            if (group != null) for (var member : LoadedGroupMembers.query(level, group.id, new AABB(group.center).inflate(64),
                    e -> e.isAlive() && group.id.equals(e.settlement().groupId()) && group.role(e.getUUID()) == SettlementData.Role.UNUN_SLAVE)) {
                slaves++;
                if (GroupPits.inCells(pit, member.blockPosition())) inPit++;
            }
            final double sum = total;
            final int slaveCount = slaves, slavesInPit = inPit;
            final String perCell = cells.toString();
            source.sendSuccess(() -> Component.literal("Droppings in pit: " + sum + " of " + pit.size() * Poops.CAPACITY + " portions, per cell:" + perCell
                    + "; slaves " + slaveCount + " (in pit " + slavesInPit + ")"), false);
        }
        return 1;
    }
    private static int siteCheck(CommandSourceStack source) {
        var site = nearestSite(source);
        if (site == null || site.plan() == null) { source.sendFailure(Component.translatable("commands.mcyukkuri.settlement.site.none")); return 0; }
        var bad = SiteBuilder.validate(source.getLevel(), site.plan());
        source.sendSuccess(() -> Component.translatable("commands.mcyukkuri.settlement.site.check", bad == null ? "ok" : bad), false);
        return bad == null ? 1 : 0;
    }
    /** Builds a whole planned site on the ground around {@code pos} and moves a fitting group in. */
    private static int spawnSite(CommandSourceStack source, SiteTier tier, BlockPos pos) {
        return spawnSite(source, tier, pos, null);
    }
    /** {@code led}: null rolls the configured leader chance; true/false forces a village with or without a leader (tests). */
    private static int spawnSite(CommandSourceStack source, SiteTier tier, BlockPos pos, Boolean led) {
        return spawnSite(source, tier, pos, led, true);
    }
    /** Build real vacant homes for migration or later settlement, using the ordinary site planner and builder. */
    private static int vacantSite(CommandSourceStack source, String kind, BlockPos pos) {
        var tier = SiteTier.byName(kind);
        if (tier == null) { source.sendFailure(Component.translatable("commands.mcyukkuri.settlement.unknown")); return 0; }
        return spawnSite(source, tier, pos, null, false);
    }
    private static int spawnSite(CommandSourceStack source, SiteTier tier, BlockPos pos, Boolean led, boolean populate) {
        return spawnSite(source, tier, pos, led, populate, leader -> SettlementComposition.forTier(tier, ModRandom.world(source.getLevel()), leader));
    }
    private static int spawnSite(CommandSourceStack source, SiteTier tier, BlockPos pos, Boolean led, boolean populate,
                                 Function<Boolean, SettlementComposition> composition) {
        var level = source.getLevel();
        var terrain = new SiteBuilder.LevelTerrain(level);
        long seed = ModRandom.world(level).nextLong();
        int palette = SiteWorld.palette(level.getBiome(pos));
        var data = SettlementData.get(level);
        io.github.longshou.mcyukkuri.settlement.site.SitePlan plan;
        SiteBuilder.Result result;
        if (tier == SiteTier.DEMO) {
            int rotation = SitePlanner.bestRotation(tier, seed, pos.getX(), pos.getZ(), palette, terrain);
            plan = SitePlanner.plan(tier, seed, rotation, pos.getX(), pos.getZ(), palette, terrain, false);
            if (plan == null) { source.sendFailure(Component.translatable("commands.mcyukkuri.settlement.site.fail", SitePlanner.lastFailure())); return 0; }
            if (!SiteBuilder.loaded(level, plan)) {
                source.sendFailure(Component.translatable("commands.mcyukkuri.settlement.site.fail", "the area is not loaded")); return 0;
            }
            var existing = data.siteAt(plan.ox, plan.oz);
            if (existing != null && data.group(existing.group) != null) {
                source.sendFailure(Component.literal("A community already lives on the site at " + existing.origin.toShortString() + "; clear the area first"));
                return 0;
            }
            var clip = new BoundingBox(plan.minX, level.getMinBuildHeight(), plan.minZ, plan.maxX, level.getMaxBuildHeight() - 1, plan.maxZ);
            result = SiteBuilder.build(level, plan, clip, terrain, true, false);
        } else {
            var built = SiteAccess.buildVerified(level, tier, seed, pos.getX(), pos.getZ(), palette, terrain, 16);
            if (built == null) {
                source.sendFailure(Component.translatable("commands.mcyukkuri.settlement.site.fail", SitePlanner.lastFailure()));
                return 0;
            }
            plan = built.plan();
            result = built.result();
            var existing = data.siteAt(plan.ox, plan.oz);
            if (existing != null && data.group(existing.group) != null) {
                result.before().forEach((at, state) -> level.setBlock(at, state, 3));
                source.sendFailure(Component.literal("A community already lives on the site at " + existing.origin.toShortString() + "; clear the area first"));
                return 0;
            }
        }
        var stale = data.siteAt(plan.ox, plan.oz);
        if (stale != null) data.removeSite(stale.id);
        var site = data.addSite(plan, false);
        boolean leader = populate && (led != null ? led : ModRandom.world(level).nextInt(100) < YukkuriConfig.LEADER_CHANCE.get());
        SiteLife.clearLanes(level, site);
        if (!populate) {
            source.sendSuccess(() -> Component.literal("Vacant " + tier.name().toLowerCase(Locale.ROOT) + " site at " + pos.toShortString()
                    + " (" + result.blocks() + " blocks)"), true);
            return 1;
        }
        var members = SettlementSpawner.spawnAtSite(level, site, composition.apply(leader), true);
        String name = tier.name().toLowerCase(Locale.ROOT);
        if (members.isEmpty()) {
            if (tier != SiteTier.DEMO) { result.before().forEach((at, state) -> level.setBlock(at, state, 3)); data.removeSite(site.id); }
            source.sendFailure(Component.translatable("commands.mcyukkuri.settlement.site.empty", name, result.blocks(), SettlementSpawner.lastFailure())); return 0;
        }
        // The demo scenes can name the second parent of the first household before any member moves.
        if (tier == SiteTier.DEMO) members.get(1).addTag("mcyukkuri.demo_subject");
        source.sendSuccess(() -> Component.translatable("commands.mcyukkuri.settlement.site.built", name, result.blocks(), members.size()), true);
        return members.size();
    }
    private static int spawn(CommandSourceStack source, String kind, BlockPos pos) {
        var tier = SiteTier.byName(kind);
        if (tier != null) return spawnSite(source, tier, pos);
        if ("demo_adults".equals(kind)) return spawnSite(source, SiteTier.DEMO, pos, null, true, leader -> SettlementComposition.demoAdults());
        if ("village_led_babies".equals(kind))
            return spawnSite(source, SiteTier.VILLAGE, pos, true, true,
                    leader -> SettlementComposition.villageWithBabies(ModRandom.world(source.getLevel())));
        if ("village_led".equals(kind) || "village_unled".equals(kind))
            return spawnSite(source, SiteTier.VILLAGE, pos, "village_led".equals(kind));
        SettlementSpawner.Preset preset;
        try { preset = SettlementSpawner.Preset.valueOf(kind.toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException invalid) { source.sendFailure(Component.translatable("commands.mcyukkuri.settlement.unknown")); return 0; }
        var members = SettlementSpawner.spawn(source.getLevel(), pos, preset);
        if (members.isEmpty()) { source.sendFailure(Component.translatable("commands.mcyukkuri.settlement.blocked")); return 0; }
        source.sendSuccess(() -> Component.translatable("commands.mcyukkuri.settlement.spawned", members.size()), true);
        return members.size();
    }
    private static int finder(CommandSourceStack source, String formId) {
        var form = FinderLogic.LivingForm.byId(formId);
        var origin = BlockPos.containing(source.getPosition());
        var viewer = source.getEntity() == null ? null : source.getEntity().getUUID();
        var result = YukkuriFinder.search(source.getLevel(), origin, viewer, new FinderLogic.Filter("", "", form));
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "finder form=%s count=%d dead=%d structMs=%.2f pending=%s",
                form.id, result.entries().size(), result.deadKeys().size(), result.structureMs(), result.structuresPending())), false);
        for (int i = 0; i < Math.min(10, result.entries().size()); i++) {
            var e = result.entries().get(i);
            double dist = e.distance(origin.getX(), origin.getZ());
            String dir = FinderLogic.directionKey(e.x() - origin.getX(), e.z() - origin.getZ());
            source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                    "  %s form=%s led=%s gen=%s n=%d sp=%s at=%d,%d,%d dir=%s dist=%.0f",
                    e.key(), e.form().id, e.hasLeader(), e.generated(), e.count(), e.species(),
                    e.x(), e.y(), e.z(), dir, dist)), false);
        }
        return result.entries().size();
    }
    private SettlementCommands() {}
}
