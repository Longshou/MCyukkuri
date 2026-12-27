package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.registry.ModEntities;
import io.github.longshou.mcyukkuri.settlement.site.SiteBuilder;
import io.github.longshou.mcyukkuri.settlement.site.SitePlan;
import io.github.longshou.mcyukkuri.settlement.site.SitePlanner;
import io.github.longshou.mcyukkuri.settlement.site.SiteSlot;
import io.github.longshou.mcyukkuri.settlement.site.SiteTier;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import org.slf4j.LoggerFactory;

/**
 * Real-navigation acceptance checks for built settlements and caves: both the smallest (baby) and largest (adult)
 * resident probes must walk every bed through its doorway to the clearing, outdoor food, common store and waste pit, and back.
 */
public final class SiteAccess {
    private static final int FOOD_RADIUS = 24, FOOD_Y = 4, FOOD_SAMPLES = 8, MAX_CANDIDATES = 12;

    /** Result of attempting to build and verify one planned site. */
    public record Built(SitePlan plan, SiteBuilder.Result result) {}

    /** Pure verdict of one home's reachability facts (both body sizes). Returns null when acceptable, else the first missing link. */
    static String homeMissing(String label, boolean surveyed, int beds, int minBeds,
                              boolean bedsRoundTrip, boolean doorToPlaza, boolean foodRoundTrip) {
        if (!surveyed) return label + " fails the burrow survey";
        if (beds < minBeds) return label + " has only " + beds + " beds";
        if (!bedsRoundTrip) return label + " has a bed without a round-trip path through its door";
        if (!doorToPlaza) return label + " door cannot walk to the plaza and back";
        if (!foodRoundTrip) return label + " cannot reach outdoor food and return";
        return null;
    }

    /** Pure verdict of the shared site facilities (clearing, dwellings, store, pit). Returns null when acceptable. */
    static String siteMissing(boolean hasPlaza, String firstHomeError, boolean hasStore, boolean storeRoundTrip,
                              boolean hasPit, boolean pitRoundTrip) {
        if (!hasPlaza) return "no plaza";
        if (firstHomeError != null) return firstHomeError;
        if (hasStore && !storeRoundTrip) return "the granary cannot be reached from the plaza and back";
        if (hasPit && !pitRoundTrip) return "the waste pit cannot be reached from the plaza and back";
        return null;
    }

    /** Verify an already-built {@link SitePlan} with real baby and adult navigation probes. Returns null when acceptable. */
    public static String verify(ServerLevel level, SitePlan plan) {
        var plazaSlot = plan.slots().stream().filter(s -> s.kind() == SiteSlot.Kind.PLAZA).findFirst().orElse(null);
        if (plazaSlot == null) return siteMissing(false, null, false, false, false, false);
        var plaza = plazaSlot.anchor();
        var small = probe(level, true);
        var large = probe(level, false);
        if (small == null || large == null) return "cannot create navigation probes";
        var food = foodStands(level, plaza, FOOD_RADIUS);
        String homeError = null;
        for (var slot : plan.slots()) {
            if (!slot.dwelling()) continue;
            var core = level.getBlockEntity(slot.anchor()) instanceof ShelterBlockEntity own ? own : null;
            var site = NaturalShelter.survey(level, slot.anchor(), slot.facing(), core == null ? null : core.pileCell());
            String label = slot.kind() + " at " + slot.anchor().toShortString();
            if (site == null) { homeError = homeMissing(label, false, 0, 0, false, false, false); break; }
            int minBeds = Math.min(slot.capacity(), 9);
            if (site.beds().size() < minBeds) { homeError = homeMissing(label, true, site.beds().size(), minBeds, false, false, false); break; }
            var door = site.entrance();
            boolean bedsOk = true;
            for (var bed : site.sleeping()) {
                if (!bothRoundTrip(small, large, bed, door)) { bedsOk = false; break; }
            }
            boolean plazaOk = bedsOk && bothRoundTrip(small, large, door, plaza);
            boolean foodOk = plazaOk && reachesAnyFood(small, large, door, food);
            homeError = homeMissing(label, true, site.beds().size(), minBeds, bedsOk, plazaOk, foodOk);
            if (homeError != null) break;
        }
        var stores = plan.slots().stream().filter(s -> s.kind() == SiteSlot.Kind.GRANARY).toList();
        boolean storeOk = stores.isEmpty() || stores.stream().allMatch(s -> bothRoundTrip(small, large, plaza, s.anchor()));
        var pits = plan.slots().stream().filter(s -> s.kind() == SiteSlot.Kind.PIT).toList();
        boolean pitOk = pits.isEmpty() || pits.stream().anyMatch(s -> bothRoundTrip(small, large, plaza, s.anchor()));
        return siteMissing(true, homeError, !stores.isEmpty(), storeOk, !pits.isEmpty(), pitOk);
    }

    /** Verify one natural or dug cave plan with real baby and adult navigation from every bed through the mouth to food and back. */
    static boolean verifyCave(ServerLevel level, ShelterPlacement.Plan plan, BlockPos origin) {
        var site = NaturalShelter.survey(level, plan.center(), plan.facing());
        if (site == null) return false;
        var small = probe(level, true);
        var large = probe(level, false);
        if (small == null || large == null) return false;
        var door = site.entrance();
        for (var bed : site.sleeping()) {
            if (!bothRoundTrip(small, large, bed, door)) return false;
        }
        var food = foodStands(level, origin, FOOD_RADIUS);
        return reachesAnyFood(small, large, door, food);
    }

    /**
     * Try candidate site plans around {@code (cx, cz)} (shift 0 first, then larger shifts within loaded chunks).
     * Builds each candidate with rollback recording, clears door lanes, runs {@link #verify}, rolls back failures, and returns
     * the first verified site — or null when no candidate works (leaving terrain untouched).
     */
    static Built buildVerified(ServerLevel level, SiteTier tier, long seed, int cx, int cz, int palette,
                               SiteBuilder.LevelTerrain terrain, int maxShift) {
        int[] shifts = maxShift <= 0 ? new int[]{0} : maxShift <= 8 ? new int[]{0, maxShift} : new int[]{0, 8, maxShift};
        var seen = new java.util.HashSet<String>();
        int tried = 0;
        String lastWhy = null;
        for (int shift : shifts) {
            var candidates = SitePlanner.candidates(tier, seed, cx, cz, palette, terrain, shift);
            for (var plan : candidates) {
                if (tried >= MAX_CANDIDATES) break;
                if (!seen.add(plan.ox + "," + plan.oz + "," + plan.rotation)) continue;
                if (!SiteBuilder.loaded(level, plan)) continue;
                tried++;
                var clip = new BoundingBox(plan.minX, level.getMinBuildHeight(), plan.minZ, plan.maxX, level.getMaxBuildHeight() - 1, plan.maxZ);
                var result = SiteBuilder.build(level, plan, clip, terrain, true, true);
                clearSlotLanes(level, plan);
                var bad = verify(level, plan);
                if (bad == null) return new Built(plan, result);
                lastWhy = bad;
                LoggerFactory.getLogger(SiteAccess.class).info("[settlement] site rejected ox={} oz={} rot={} reason={}",
                        plan.ox, plan.oz, plan.rotation, bad);
                result.before().forEach((pos, state) -> level.setBlock(pos, state, 3));
            }
            if (tried >= MAX_CANDIDATES) break;
        }
        if (lastWhy != null) GameplayLog.world(level, "settlement", "no verified site near ({}, {}) tried={} last={}", cx, cz, tried, lastWhy);
        return null;
    }

    /** Clear logs/leaves in the 3-block lane ahead of doors before checking real navigation, mirroring {@link SiteLife#clearLanes}. */
    private static void clearSlotLanes(ServerLevel level, SitePlan plan) {
        var temp = new SettlementData.Site(java.util.UUID.randomUUID(), plan.tier, plan.seed, plan.rotation, plan.palette, plan.center(), false);
        temp.levels = plan.levels();
        SiteLife.clearLanes(level, temp);
    }

    private static YukkuriEntity probe(ServerLevel level, boolean baby) {
        var body = ModEntities.REIMU.get().create(level);
        if (body == null) return null;
        if (baby) body.family().initializeGrowthAge(18_000);
        body.refreshDimensions();
        return body;
    }

    private static boolean canWalk(YukkuriEntity probe, BlockPos from, BlockPos to) {
        Motor.relocate(probe, Vec3.atBottomCenterOf(from), probe.getYRot(), "site_check");
        probe.setOnGround(true);
        return probe.life().reachable(to, false);
    }

    private static boolean bothRoundTrip(YukkuriEntity small, YukkuriEntity large, BlockPos a, BlockPos b) {
        if (a.equals(b)) return true;
        return canWalk(small, a, b) && canWalk(small, b, a) && canWalk(large, a, b) && canWalk(large, b, a);
    }

    private static boolean reachesAnyFood(YukkuriEntity small, YukkuriEntity large, BlockPos door, List<BlockPos> food) {
        if (food.isEmpty()) return false;
        int checked = 0;
        for (var spot : food) {
            if (++checked > FOOD_SAMPLES) break;
            if (bothRoundTrip(small, large, door, spot)) return true;
        }
        return false;
    }

    /** Outdoor edible plant stands around {@code origin}, nearest first and spaced at least 3 blocks apart. */
    private static List<BlockPos> foodStands(ServerLevel level, BlockPos origin, int radius) {
        var raw = new ArrayList<BlockPos>();
        for (var pos : BlockPos.betweenClosed(origin.offset(-radius, -FOOD_Y, -radius), origin.offset(radius, FOOD_Y, radius))) {
            if (!level.hasChunkAt(pos)) continue;
            var state = level.getBlockState(pos);
            if (!Grazing.edible(state) && !state.is(Blocks.SWEET_BERRY_BUSH)) continue;
            if (!NaturalShelter.stand(level, pos) || NaturalShelter.roof(level, pos)) continue;
            raw.add(pos.immutable());
        }
        raw.sort(Comparator.comparingDouble(p -> p.distSqr(origin)));
        var spaced = new ArrayList<BlockPos>();
        for (var pos : raw) {
            if (spaced.size() >= FOOD_SAMPLES) break;
            if (spaced.stream().noneMatch(s -> s.distSqr(pos) < 9)) spaced.add(pos);
        }
        return spaced;
    }

    private SiteAccess() {}
}
