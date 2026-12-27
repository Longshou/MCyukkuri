package io.github.longshou.mcyukkuri.settlement.site;

import io.github.longshou.mcyukkuri.registry.ModBlocks;
import io.github.longshou.mcyukkuri.settlement.NaturalShelter;
import io.github.longshou.mcyukkuri.settlement.site.SiteGeom.Part;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import io.github.longshou.mcyukkuri.settlement.ShelterBlockEntity;

/**
 * Turns a {@link SitePlan} into blocks. Written against {@link LevelAccessor} and a clip box so the same code runs in
 * world generation (one chunk at a time, no reads outside the clip) and from commands (whole footprint, with a
 * before-map for reset). All blocks are computed first and written last, in one pass, with flag 2 (no neighbour
 * cascades). Burrow cores (the shelter blocks) are never placed here: residents claim them.
 */
public final class SiteBuilder {
    /** Natural ground level (first free y) of a column, read before anything is changed. */
    public interface Natural { int at(int x, int z); }
    public record Result(Map<BlockPos, BlockState> before, int blocks) {}

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    public static Result build(LevelAccessor level, SitePlan plan, BoundingBox clip, Natural natural, boolean clearTrees, boolean recordBefore) {
        var job = new Job(level, plan, clip, natural, clearTrees);
        job.run();
        var before = new LinkedHashMap<BlockPos, BlockState>();
        for (var entry : job.blocks.entrySet()) {
            var pos = BlockPos.of(entry.getKey());
            if (recordBefore) {
                var current = level.getBlockState(pos);
                if (current == entry.getValue()) continue;
                before.put(pos, current);
            }
            level.setBlock(pos, entry.getValue(), Block.UPDATE_CLIENTS);
            var fluid = entry.getValue().getFluidState();
            if (!fluid.isEmpty()) level.scheduleTick(pos, fluid.getType(), 0);
        }
        return new Result(before, job.blocks.size());
    }

    /** True when every column of the plan's bounds lies in a loaded chunk. */
    public static boolean loaded(LevelAccessor level, SitePlan plan) {
        for (int x = plan.minX; x <= plan.maxX + 15; x += 16) for (int z = plan.minZ; z <= plan.maxZ + 15; z += 16)
            if (!level.hasChunk(Math.min(x, plan.maxX) >> 4, Math.min(z, plan.maxZ) >> 4)) return false;
        return true;
    }

    /** The reason a freshly built site would not work, or null: survey every dwelling and walk plaza to every door and the pit. */
    public static String validate(ServerLevel level, SitePlan plan) {
        for (var slot : plan.slots()) {
            if (!slot.dwelling()) continue;
            // A home that already has its core keeps its forage pile in one of the cells: that cell still counts.
            var core = level.getBlockEntity(slot.anchor()) instanceof ShelterBlockEntity own ? own : null;
            var site = NaturalShelter.survey(level, slot.anchor(), slot.facing(), core == null ? null : core.pileCell());
            if (site == null) return slot.kind() + " at " + slot.anchor().toShortString() + " fails the burrow survey";
            if (site.beds().size() < Math.min(slot.capacity(), 9)) return slot.kind() + " at " + slot.anchor().toShortString() + " has only " + site.beds().size() + " beds";
            for (var bed : site.sleeping()) if (!walkable(level, bed)) return "blocked bed " + bed.toShortString();
        }
        var start = plan.slots().stream().filter(s -> s.kind() == SiteSlot.Kind.PLAZA).findFirst().orElse(null);
        if (start == null) return "no plaza";
        var seen = new HashSet<BlockPos>();
        var queue = new ArrayDeque<BlockPos>();
        queue.add(start.anchor()); seen.add(start.anchor());
        while (!queue.isEmpty() && seen.size() < 8000) {
            var at = queue.poll();
            for (var side : Direction.Plane.HORIZONTAL) for (int dy = 2; dy >= -3; dy--) {
                var next = at.relative(side).above(dy);
                if (Math.abs(next.getX() - plan.ox) > plan.tier.bound || Math.abs(next.getZ() - plan.oz) > plan.tier.bound) continue;
                if (walkable(level, next) && seen.add(next)) { queue.add(next); break; }
            }
        }
        for (var slot : plan.slots()) {
            if (!slot.dwelling() && slot.kind() != SiteSlot.Kind.GRANARY) continue;
            var door = slot.kind() == SiteSlot.Kind.GRANARY ? slot.anchor() : slot.door();
            if (!seen.contains(door)) return slot.kind() + " door " + door.toShortString() + " cannot be reached from the plaza";
        }
        var pit = plan.slots().stream().filter(s -> s.kind() == SiteSlot.Kind.PIT).toList();
        if (!pit.isEmpty() && pit.stream().noneMatch(s -> seen.contains(s.anchor()))) return "the waste pit cannot be reached from the plaza";
        return null;
    }
    private static boolean walkable(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos) || !level.getFluidState(pos).isEmpty()) return false;
        if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty() || !level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty()) return false;
        var below = level.getBlockState(pos.below());
        return below.is(Blocks.DIRT_PATH) || below.isFaceSturdy(level, pos.below(), Direction.UP);
    }

    // ---- terrain samplers
    /** Ground sampler for loaded worlds (commands, exhibits): skips trees, plants and water. */
    public static final class LevelTerrain implements SitePlanner.Ground, Natural {
        private final LevelAccessor level;
        private final Map<Long, Integer> cache = new HashMap<>();
        public LevelTerrain(LevelAccessor level) { this.level = level; }
        @Override public int at(int x, int z) {
            long key = SiteGeom.key(x, z);
            var known = cache.get(key);
            if (known != null) return known;
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), min = level.getMinBuildHeight() + 1;
            var pos = new BlockPos.MutableBlockPos();
            while (y > min) {
                var state = level.getBlockState(pos.set(x, y - 1, z));
                if (state.getFluidState().isEmpty() && !state.isAir() && !state.is(BlockTags.LOGS) && !state.is(BlockTags.LEAVES)
                        && !state.getCollisionShape(level, pos).isEmpty()) break;
                y--;
            }
            cache.put(key, y);
            return y;
        }
    }

    /** A coarse height grid captured at structure start; deterministic input for every later rebuild. */
    public static final class GridTerrain implements SitePlanner.Ground {
        private final int x0, z0, step, nx, nz;
        private final int[] heights;
        public GridTerrain(int x0, int z0, int step, int nx, int nz, int[] heights) {
            this.x0 = x0; this.z0 = z0; this.step = step; this.nx = nx; this.nz = nz; this.heights = heights;
        }
        /** Bilinear between the four surrounding samples: on a slope the nearest sample alone would misplace a door by blocks. */
        @Override public int at(int x, int z) {
            if (nx < 2 || nz < 2) {
                int ix = Math.max(0, Math.min(nx - 1, Math.floorDiv(x - x0 + step / 2, step)));
                int iz = Math.max(0, Math.min(nz - 1, Math.floorDiv(z - z0 + step / 2, step)));
                return heights[iz * nx + ix];
            }
            double gx = (x - x0) / (double)step, gz = (z - z0) / (double)step;
            int ix = Math.max(0, Math.min(nx - 2, (int)Math.floor(gx))), iz = Math.max(0, Math.min(nz - 2, (int)Math.floor(gz)));
            double tx = Math.max(0, Math.min(1, gx - ix)), tz = Math.max(0, Math.min(1, gz - iz));
            double north = heights[iz * nx + ix] * (1 - tx) + heights[iz * nx + ix + 1] * tx;
            double south = heights[(iz + 1) * nx + ix] * (1 - tx) + heights[(iz + 1) * nx + ix + 1] * tx;
            return (int)Math.floor(north * (1 - tz) + south * tz + .5);
        }
    }

    /** Ground that counts as a burrow bank ({@code NaturalShelter.earth} without the sturdiness test). */
    static boolean earthy(BlockState state) {
        return state.is(BlockTags.DIRT) || state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.LOGS) || state.is(Blocks.MOSS_BLOCK);
    }

    // ---- the builder proper
    private static final class Job {
        final LevelAccessor level; final SitePlan plan; final BoundingBox clip; final Natural natural; final boolean clearTrees;
        final SiteProfile pf;
        final Map<Long, BlockState> blocks = new LinkedHashMap<>();
        final Map<Long, Integer> heights = new HashMap<>();
        /** Standing level of every column a part levelled (its flattened cells and their eased rim); other columns keep the natural ground. */
        final Map<Long, Integer> standing = new HashMap<>();
        /** The level of the part being built: every part is placed on its own ground, there is no site-wide platform. */
        int G;
        Job(LevelAccessor level, SitePlan plan, BoundingBox clip, Natural natural, boolean clearTrees) {
            this.level = level; this.plan = plan; this.clip = clip; this.natural = natural; this.clearTrees = clearTrees; this.G = plan.level; this.pf = plan.profile();
        }
        boolean inClip(int x, int z) { return x >= clip.minX() && x <= clip.maxX() && z >= clip.minZ() && z <= clip.maxZ(); }
        void set(int x, int y, int z, BlockState state) {
            if (inClip(x, z) && y >= clip.minY() && y <= clip.maxY()) blocks.put(BlockPos.asLong(x, y, z), state);
        }
        BlockState get(int x, int y, int z) {
            var known = blocks.get(BlockPos.asLong(x, y, z));
            if (known != null) return known;
            return inClip(x, z) && y >= level.getMinBuildHeight() && y < level.getMaxBuildHeight() ? level.getBlockState(new BlockPos(x, y, z)) : AIR;
        }
        int nat(int x, int z) { return heights.computeIfAbsent(SiteGeom.key(x, z), key -> natural.at(x, z)); }
        double hash(int x, int z, int salt) { return SiteRng.hash(plan.seed, x, z, salt); }

        /** Where things stand: the part's level on a levelled column, else the natural ground. */
        int levelAt(int x, int z) {
            var known = standing.get(SiteGeom.key(x, z));
            return known != null ? known : nat(x, z);
        }

        void run() {
            // Each part flattens only what it needs, at the height of the ground it stands on; the one-block rim around that
            // is eased towards the natural ground so nothing sits on a platform. Burrows are dug into the bank, not cut out of it.
            for (int i = 0; i < plan.parts.size(); i++) {
                if (!plan.used(i)) continue;
                var part = plan.parts.get(i);
                G = plan.levelAt(i);
                var footprint = levelled(part, i);
                for (long key : footprint) {
                    int x = SiteGeom.keyX(key), z = SiteGeom.keyZ(key);
                    if (!inClip(x, z)) continue;
                    standing.put(key, G);
                    level(x, z, G, Blocks.GRASS_BLOCK.defaultBlockState());
                }
                for (long key : footprint) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                    int x = SiteGeom.keyX(key) + dx, z = SiteGeom.keyZ(key) + dz;
                    long rim = SiteGeom.key(x, z);
                    if (footprint.contains(rim) || plan.flat.contains(rim) || standing.containsKey(rim) || !inClip(x, z)) continue;
                    int n = nat(x, z), t = Math.max(G - 1, Math.min(G + 1, n));
                    standing.put(rim, t);
                    if (t != n) level(x, z, t, hash(x, z, 3) < .1 ? Blocks.COARSE_DIRT.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState());
                }
            }
            for (int i = 0; i < plan.parts.size(); i++) {
                if (!plan.used(i)) continue;
                var part = plan.parts.get(i);
                G = plan.levelAt(i);
                switch (part.kind()) {
                    case HOME, HALL -> burrow(part, plan.hillside(part));
                    case GRANARY -> burrow(part, true);
                    case PLAZA -> plaza(part);
                    case POOL -> pool(part);
                    case PIT -> pit(part);
                    case NURSERY -> nursery(part);
                    case KNOLL -> knoll(part, plan.naturalRise(i));
                }
            }
            paths();
            works();
            meadow();
        }

        /**
         * The columns a part flattens to its own level. A burrow flattens only the trodden ground in front of its mouth (the
         * bank itself is dug into, never cut down); a pit nothing (it is scraped into the ground as it lies); a lookout on a
         * real rise only its top.
         */
        Set<Long> levelled(Part part, int index) {
            return switch (part.kind()) {
                case HOME, HALL, GRANARY -> SiteGeom.lane(part);
                case PIT -> Set.of();
                case KNOLL -> {
                    if (!plan.naturalRise(index)) yield SiteGeom.cells(part);
                    var top = new HashSet<Long>();
                    for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) top.add(SiteGeom.key(part.x() + dx, part.z() + dz));
                    yield top;
                }
                default -> SiteGeom.cells(part);
            };
        }

        /** Cut or fill one column so its top block (at target - 1) is {@code top}; everything above is cleared of growth. */
        void level(int x, int z, int target, BlockState top) {
            int h = nat(x, z);
            if (h > target) for (int y = target; y < h; y++) set(x, y, z, AIR);
            else for (int y = h; y < target - 1; y++) set(x, y, z, (pf.arid() ? Blocks.SAND : Blocks.DIRT).defaultBlockState());
            set(x, target - 1, z, top);
            if (clearTrees) {
                for (int y = Math.max(h, target); y <= target + 14 && y < level.getMaxBuildHeight(); y++) {
                    var state = get(x, y, z);
                    if (!state.isAir() && (state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES) || state.canBeReplaced() || state.is(BlockTags.FLOWERS)
                            || state.is(Blocks.VINE) || state.is(BlockTags.REPLACEABLE_BY_TREES))) set(x, y, z, AIR);
                }
            }
        }

        BlockState leaves() { return pf.leaf.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true); }
        /** The turf over a heaped bank: grass, or bare earth in arid country (a roof must be earth, never sand). */
        BlockState turf() { return (pf.arid() ? Blocks.COARSE_DIRT : Blocks.GRASS_BLOCK).defaultBlockState(); }
        BlockState wallBlock(double h) { return pf.walls[Math.min(pf.walls.length - 1, (int)(h * pf.walls.length))].defaultBlockState(); }
        BlockState flora(double h) {
            var block = pf.flora[Math.min(pf.flora.length - 1, (int)(h * pf.flora.length))];
            return block.defaultBlockState();
        }
        BlockState rock() { return pf.rock.defaultBlockState(); }
        BlockState log(Direction.Axis axis) { return pf.log.defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis); }
        /** Snow over the highest block of a column in cold country; the layer sits on top and never inside the cavity. */
        void cap(int x, int z, int top) {
            if (pf.snowy() && get(x, top, z).isAir()) set(x, top, z, Blocks.SNOW.defaultBlockState());
        }
        /**
         * Make the ground surface of a column at least {@code target} (first free y): soil up to the turf, nothing cut. The new
         * surface becomes the column's standing level for paths, brush and flowers.
         */
        void raise(int x, int z, int target) {
            if (!inClip(x, z)) return;
            int current = levelAt(x, z);
            if (target <= current) return;
            for (int y = current; y < target - 1; y++) set(x, y, z, pf.soil.defaultBlockState());
            set(x, target - 1, z, turf());
            standing.put(SiteGeom.key(x, z), target);
            cap(x, z, target);
        }
        /** Free air standing on solid ground, inside the clip. */
        boolean open(int x, int y, int z) { return inClip(x, z) && get(x, y, z).isAir() && get(x, y - 1, z).blocksMotion(); }
        /** Plug any water or lava next to a dug cell with soil, so opening the bank never lets a spring into a burrow. */
        void seal(int x, int y, int z) {
            for (var side : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}}) {
                int sx = x + side[0], sy = y + side[1], sz = z + side[2];
                if (!get(sx, sy, sz).getFluidState().isEmpty()) set(sx, sy, sz, pf.walls[0].defaultBlockState());
            }
        }

        // Both styles share the open mouth and the same roofed chamber. The hill bank eases into the slope, while the
        // flat-ground mound has the old rounded skirt and a crown over the chamber within its own footprint.
        void burrow(Part p, boolean hillside) {
            int[] d = SiteGeom.dims(p);
            int halfW = d[0], depth = d[1], cavHalf = d[2], cavDepth = d[3];
            boolean granary = p.kind() == SiteGeom.Kind.GRANARY;
            // the ground surface (first free y) the bank needs over each column: the roof line over the cavity, a block lower
            // beside it, lower again at the outer corners of the face so the mouth sits in a hollow of the slope
            var need = new HashMap<Long, Integer>();
            for (int u = -halfW; u <= halfW; u++) for (int w = 0; w <= depth; w++) {
                if (w == 0 && u == 0) continue;
                boolean cavity = Math.abs(u) <= cavHalf && w >= 1 && w <= cavDepth;
                int r = cavity ? G + 3 : w == 0 && Math.abs(u) > 1 ? G + 1 : G + 2;
                int x = SiteGeom.fx(p, u, w), z = SiteGeom.fz(p, u, w);
                if (!hillside) {
                    boolean corner = Math.abs(u) == halfW && (w == 0 || w == depth);
                    if (cavity) r = G + (u == 0 && w == 2 ? 5 : 4);
                    else if (!corner && hash(x, z, 14) >= .35) r = G + 3;
                }
                need.put(SiteGeom.key(x, z), r);
            }
            if (hillside) easeBank(p, need);
            for (int u = -halfW; u <= halfW; u++) for (int w = 0; w <= depth; w++) {
                int x = SiteGeom.fx(p, u, w), z = SiteGeom.fz(p, u, w);
                if (!inClip(x, z)) continue;
                int n = nat(x, z);
                if (w == 0 && u == 0) {
                    // the mouth: a notch in the bank face, open to the sky, a little worn
                    set(x, G - 1, z, Blocks.COARSE_DIRT.defaultBlockState());
                    for (int y = 0; y <= 3; y++) { set(x, G + y, z, AIR); if (y < 2) seal(x, G + y, z); }
                    continue;
                }
                // the bank's own earth from floor to roof line: only loose or foreign stuff in it is replaced with soil
                for (int y = G - 1; y <= G + 2 && y < n; y++) if (!earthy(get(x, y, z))) set(x, y, z, wallBlock(hash(x, z, 12 + y - G)));
                raise(x, z, need.get(SiteGeom.key(x, z)));
                if (Math.abs(u) <= cavHalf && w >= 1 && w <= cavDepth) {
                    set(x, G - 1, z, pf.floor.defaultBlockState());
                    set(x, G, z, AIR); set(x, G + 1, z, AIR);
                    seal(x, G, z); seal(x, G + 1, z);
                }
            }
            // a fallen trunk lying along the foot of the flank and a half-buried stone at the mouth: only on open ground at the
            // burrow's own level, never in a wall, and the trunk only whole (two blocks) or not at all
            if ((p.a() & 2) != 0 && !granary) {
                int side = (p.a() & 4) != 0 ? 1 : -1;
                int x1 = SiteGeom.fx(p, side * (halfW + 1), 1), z1 = SiteGeom.fz(p, side * (halfW + 1), 1);
                int x2 = SiteGeom.fx(p, side * (halfW + 1), 2), z2 = SiteGeom.fz(p, side * (halfW + 1), 2);
                if (open(x1, G, z1) && open(x2, G, z2)) { set(x1, G, z1, log(p.facing().getAxis())); set(x2, G, z2, log(p.facing().getAxis())); }
            }
            if ((p.a() & 1) != 0) {
                int side = (p.a() & 8) != 0 ? 1 : -1;
                int x = SiteGeom.fx(p, side * 2, -1), z = SiteGeom.fz(p, side * 2, -1);
                if (open(x, G, z)) set(x, G, z, rock());
            }
            // the trodden approach: three cells, ragged (the spoil of the digging, pushed out and walked flat)
            for (int k = 1; k <= 3; k++) for (int u = -1; u <= 1; u++) {
                int x = SiteGeom.fx(p, u, -k), z = SiteGeom.fz(p, u, -k);
                if (!inClip(x, z)) continue;
                double h = hash(x, z, 17);
                BlockState lane = k == 1 && u == 0 ? Blocks.GRAVEL.defaultBlockState()
                        : u == 0 ? (h < .6 ? Blocks.COARSE_DIRT : Blocks.DIRT_PATH).defaultBlockState()
                        : (h < .65 ? turf() : Blocks.COARSE_DIRT.defaultBlockState());
                set(x, G - 1, z, lane);
                for (int y = 0; y < 3; y++) set(x, G + y, z, AIR);
            }
            if (granary) {
                var pile = ModBlocks.FORAGE_PILE.get().defaultBlockState();
                for (int side = -1; side <= 1; side += 2) set(SiteGeom.fx(p, side, 1), G, SiteGeom.fz(p, side, 1), pile);
            }
        }

        /** The made-up bank runs out into the slope, a block lower about every two blocks. */
        void easeBank(Part p, Map<Long, Integer> need) {
            var own = SiteGeom.cells(p);
            int[] box = SiteGeom.bounds(need.keySet());
            for (int x = box[0] - 5; x <= box[2] + 5; x++) for (int z = box[1] - 5; z <= box[3] + 5; z++) {
                long key = SiteGeom.key(x, z);
                if (own.contains(key) || plan.flat.contains(key)) continue;
                int target = Integer.MIN_VALUE;
                for (var e : need.entrySet())
                    target = Math.max(target, e.getValue() - (int)Math.ceil(Math.hypot(x - SiteGeom.keyX(e.getKey()), z - SiteGeom.keyZ(e.getKey())) * .6 - .01));
                raise(x, z, target);
            }
        }

        // ---- shared ground
        /** A trodden clearing: bare, uneven earth with a fallen trunk and a few stones lying about. No paving, no seats. */
        void plaza(Part p) {
            for (long key : SiteGeom.cells(p)) {
                int x = SiteGeom.keyX(key), z = SiteGeom.keyZ(key);
                if (!inClip(x, z)) continue;
                int dx = x - p.x(), dz = z - p.z();
                double h = hash(x, z, 21);
                BlockState top;
                if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) top = (h < .55 ? Blocks.COARSE_DIRT : Blocks.DIRT_PATH).defaultBlockState();
                else top = (h < .45 ? Blocks.COARSE_DIRT : h < .62 ? (pf.dry() ? Blocks.COARSE_DIRT : Blocks.PODZOL) : h < .8 ? Blocks.DIRT_PATH : Blocks.GRASS_BLOCK).defaultBlockState();
                if (pf.arid()) top = Blocks.COARSE_DIRT.defaultBlockState();
                set(x, G - 1, z, top);
                set(x, G, z, AIR);
            }
            // a fallen trunk beside the middle to sit on, and a few stones that happen to lie there
            for (int dx = -1; dx <= 1; dx++) set(p.x() + dx, G, p.z() - 1, log(Direction.Axis.X));
            for (int i = 0; i < 6; i++) {
                int x = p.x() + (int)Math.floor(hash(p.x() + i, p.z(), 23) * 9 - 4.5), z = p.z() + (int)Math.floor(hash(p.x(), p.z() + i, 24) * 9 - 4.5);
                if (Math.abs(x - p.x()) + Math.abs(z - p.z()) <= 1 || z == p.z() - 1 && Math.abs(x - p.x()) <= 1 || !SiteGeom.inPlaza(p, x - p.x(), z - p.z()) || hash(x, z, 22) < .4) continue;
                set(x, G, z, rock());
            }
        }

        void pool(Part p) {
            var water = SiteGeom.poolWater(p);
            for (var cell : water) {
                int x = (int)cell[0], z = (int)cell[1];
                if (!inClip(x, z)) continue;
                set(x, G - 3, z, Blocks.MUD.defaultBlockState());
                set(x, G - 2, z, Blocks.WATER.defaultBlockState());
                set(x, G - 1, z, hash(x, z, 31) < .22 && !pf.snowy() ? Blocks.LILY_PAD.defaultBlockState() : AIR);
                set(x, G, z, AIR);
            }
            for (long key : SiteGeom.poolShelf(p)) {
                int x = SiteGeom.keyX(key), z = SiteGeom.keyZ(key);
                if (!inClip(x, z)) continue;
                // A full block, so the drinking edge tops out at G - 1 exactly: one step below the meadow and a hand's width
                // above the water. Mud (14/16) topped out at G - 1.125 — level with the water and 1.125 below the meadow, a
                // step no body can take back up — so the shore keeps its mud and clay colour in packed mud instead.
                set(x, G - 2, z, (hash(x, z, 32) < .25 ? Blocks.CLAY : Blocks.PACKED_MUD).defaultBlockState());
                set(x, G - 1, z, AIR);
                set(x, G, z, AIR);
            }
        }

        /**
         * The waste pit: a shallow scraped hollow one block below its rim, bare earth only. Nothing is built in or around it;
         * a few weeds grow on the trodden rim.
         */
        void pit(Part p) {
            for (var cell : SiteGeom.pitDip(p)) {
                int x = (int)cell[0], z = (int)cell[1];
                if (!inClip(x, z)) continue;
                int n = nat(x, z);
                double h = hash(x, z, 41);
                for (int y = G - 1; y < Math.max(n, G + 1); y++) set(x, y, z, AIR);
                for (int y = n; y < G - 2; y++) set(x, y, z, pf.walls[0].defaultBlockState());
                set(x, G - 2, z, (pf.dry() ? (h < .6 ? Blocks.COARSE_DIRT : Blocks.DIRT)
                        : h < .4 ? Blocks.PODZOL : h < .75 ? Blocks.COARSE_DIRT : Blocks.DIRT).defaultBlockState());
                seal(x, G - 1, z);
            }
            // the rim keeps its own height; only its top is trodden bare in places, with a few weeds
            for (long key : SiteGeom.pitRim(p)) {
                int x = SiteGeom.keyX(key), z = SiteGeom.keyZ(key);
                if (!inClip(x, z)) continue;
                int y = levelAt(x, z);
                double h = hash(x, z, 42), g = hash(x, z, 43);
                if (get(x, y - 1, z).is(BlockTags.DIRT)) set(x, y - 1, z, (h < .5 || pf.dry() ? Blocks.COARSE_DIRT : Blocks.GRASS_BLOCK).defaultBlockState());
                var above = get(x, y, z);
                if (above.isAir() || above.canBeReplaced())
                    set(x, y, z, g < .22 ? (pf.dry() ? Blocks.DEAD_BUSH : g < .11 ? Blocks.FERN : Blocks.SHORT_GRASS).defaultBlockState() : AIR);
            }
        }

        void nursery(Part p) {
            for (int dx = -p.a(); dx <= p.a(); dx++) for (int dz = -p.b(); dz <= p.b(); dz++) {
                int x = p.x() + dx, z = p.z() + dz;
                if (!inClip(x, z)) continue;
                double h = hash(x, z, 51), g = hash(x, z, 52);
                set(x, G - 1, z, (h < .55 && pf.damp ? pf.floor : Blocks.GRASS_BLOCK).defaultBlockState());
                set(x, G, z, g < .38 ? Blocks.SHORT_GRASS.defaultBlockState() : g < .62 ? flora(hash(x, z, 53)) : g < .74 ? Blocks.FERN.defaultBlockState() : AIR);
            }
            // a fallen log to climb along, and a stone
            set(p.x() - 1, G, p.z() + p.b(), log(Direction.Axis.X));
            set(p.x(), G, p.z() + p.b(), log(Direction.Axis.X));
            set(p.x() + p.a(), G, p.z() - p.b(), rock());
        }

        /** The lookout: on a real rise only its top is trodden bare, with a short fallen trunk to sit by; on flat ground a low knoll of earth. */
        void knoll(Part p, boolean rise) {
            if (rise) {
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                    int x = p.x() + dx, z = p.z() + dz;
                    if (!inClip(x, z)) continue;
                    set(x, G - 1, z, (hash(x, z, 61) < .5 ? Blocks.COARSE_DIRT : Blocks.GRASS_BLOCK).defaultBlockState());
                    set(x, G, z, AIR);
                }
                for (int dx = -1; dx <= 0; dx++) set(p.x() + dx, G, p.z(), log(Direction.Axis.X));
                return;
            }
            double r = p.a() / 10.0, r2 = r * .5 + .2;
            for (long key : SiteGeom.cells(p)) {
                int x = SiteGeom.keyX(key), z = SiteGeom.keyZ(key);
                if (!inClip(x, z)) continue;
                int dx = x - p.x(), dz = z - p.z();
                boolean upper = dx * dx + dz * dz <= r2 * r2;
                var dirt = (hash(x, z, 61) < .3 ? Blocks.COARSE_DIRT : Blocks.DIRT).defaultBlockState();
                set(x, G - 1, z, dirt);
                if (upper) {
                    set(x, G, z, dirt); set(x, G + 1, z, turf()); set(x, G + 2, z, AIR);
                    if (p.a() >= 30 && dx == 0 && dz == 0) set(x, G + 2, z, pf.log.defaultBlockState());
                } else {
                    set(x, G, z, turf()); set(x, G + 1, z, AIR);
                }
            }
        }

        // ---- loose surface work, always on whatever the ground is after levelling
        void paths() {
            for (var entry : plan.paths.entrySet()) {
                int x = SiteGeom.keyX(entry.getKey()), z = SiteGeom.keyZ(entry.getKey());
                if (!inClip(x, z) || plan.flat.contains(entry.getKey())) continue;
                int y = levelAt(x, z);
                var ground = get(x, y - 1, z);
                if (!ground.is(BlockTags.DIRT)) continue;
                byte code = entry.getValue();
                set(x, y - 1, z, (code == 1 ? Blocks.DIRT_PATH : code == 2 && !pf.dry() ? Blocks.PODZOL : Blocks.COARSE_DIRT).defaultBlockState());
                var above = get(x, y, z);
                if (!above.isAir() && above.canBeReplaced()) set(x, y, z, AIR);
            }
        }

        /** Low, scattered traces at the edge of the ground: brush, stones, a fallen branch, a heap of leaves. Never a ring, never higher than one block. */
        void works() {
            for (var entry : plan.works.entrySet()) {
                int x = SiteGeom.keyX(entry.getKey()), z = SiteGeom.keyZ(entry.getKey());
                if (!inClip(x, z) || plan.flat.contains(entry.getKey()) || plan.paths.containsKey(entry.getKey())) continue;
                int y = levelAt(x, z);
                var here = get(x, y, z);
                if ((!here.isAir() && !here.canBeReplaced()) || !get(x, y - 1, z).blocksMotion()) continue;
                double h = hash(x, z, 71);
                BlockState state = switch (entry.getValue()) {
                    case 1 -> rock();
                    case 2 -> { fallen(x, y, z, h); yield null; }
                    case 3 -> leaves();
                    default -> h < .5 ? Blocks.FERN.defaultBlockState() : h < .8 ? Blocks.SHORT_GRASS.defaultBlockState() : Blocks.DEAD_BUSH.defaultBlockState();
                };
                if (state == null) continue;
                if (pf.arid() && entry.getValue() == 3) state = rock();
                set(x, y, z, state);
            }
        }

        /** A fallen trunk two or three blocks long lying flat on even ground from (x, y, z); false (nothing set) where it does not fit. */
        boolean fallen(int x, int y, int z, double h) {
            var axis = h < .5 ? Direction.Axis.X : Direction.Axis.Z;
            int length = hash(x, z, 72) < .5 ? 2 : 3, dx = axis == Direction.Axis.X ? 1 : 0, dz = 1 - dx;
            for (int i = 0; i < length; i++) {
                int cx = x + dx * i, cz = z + dz * i;
                long key = SiteGeom.key(cx, cz);
                if (!inClip(cx, cz) || plan.flat.contains(key) || plan.paths.containsKey(key) || levelAt(cx, cz) != y) return false;
                var here = get(cx, y, cz);
                if ((!here.isAir() && !here.canBeReplaced()) || !get(cx, y - 1, cz).blocksMotion()) return false;
            }
            for (int i = 0; i < length; i++) set(x + dx * i, y, z + dz * i, log(axis));
            return true;
        }

        void meadow() {
            int lo = (int)Math.max(clip.minX(), plan.minX), hi = (int)Math.min(clip.maxX(), plan.maxX);
            for (int x = lo; x <= hi; x++) for (int z = Math.max(clip.minZ(), plan.minZ); z <= Math.min(clip.maxZ(), plan.maxZ); z++) {
                double dist = Math.hypot(x - plan.ox, z - plan.oz);
                long key = SiteGeom.key(x, z);
                if (dist > plan.meadowOuter || plan.flat.contains(key) || plan.paths.containsKey(key) || plan.works.containsKey(key)) continue;
                double density = pf.arid() ? .06 : dist <= plan.tier.hedge ? .16 : .34;
                if (hash(x, z, 81) >= density) continue;
                int y = levelAt(x, z);
                if (!get(x, y - 1, z).is(Blocks.GRASS_BLOCK) || !get(x, y, z).isAir()) continue;
                set(x, y, z, plantAt(dist, hash(x, z, 82), hash(x, z, 83)));
            }
        }

        BlockState plantAt(double dist, double roll, double ageRoll) {
            BlockState chosen = flora(roll);
            if (chosen.is(Blocks.SWEET_BERRY_BUSH)) {
                if (dist <= plan.tier.hedge) return Blocks.FERN.defaultBlockState();
                return chosen.setValue(SweetBerryBushBlock.AGE, ageRoll < .5 ? 2 : 3);
            }
            if (!pf.arid() && dist > plan.tier.hedge && roll < .02 && (pf == SiteProfile.FOREST || pf == SiteProfile.BIRCH
                    || pf == SiteProfile.FLOWER || pf == SiteProfile.CHERRY || pf == SiteProfile.MEADOW)) {
                return Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(SweetBerryBushBlock.AGE, ageRoll < .5 ? 2 : 3);
            }
            return chosen;
        }
    }
    private SiteBuilder() {}
}
