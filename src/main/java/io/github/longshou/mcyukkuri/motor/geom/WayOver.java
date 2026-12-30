package io.github.longshou.mcyukkuri.motor.geom;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Where a charged jump or a step of carried earth opens a way that walking does not: a pure search over a grid of block cells, a
 *  body's cell being the one its feet are in. It answers only for a body shut away from its goal. */
public final class WayOver {
    public record Cell(int x, int y, int z) {
        public Cell add(int dx, int dy, int dz) { return new Cell(x + dx, y + dy, z + dz); }

        public Cell up() { return add(0, 1, 0); }

        public Cell down() { return add(0, -1, 0); }
    }

    public interface Ground {
        /** Nothing solid fills the cell. */
        boolean open(Cell cell);

        /** A body can rest in it: open, with a floor under it. */
        boolean stands(Cell cell);

        /** The earth of this block may be lifted out. */
        boolean takes(Cell cell);

        /** A block of earth may be set in this cell. */
        boolean holds(Cell cell);
    }

    /** What the body can do on this ground: whether it hops up one block, how far it drops, and how high and far its charged jump
     *  goes (0 when it has none). */
    public record Mover(boolean hops, int drop, double rise, double reach) {}

    /** A charged jump from one stand to another, and what it costs beside walking (in cells walked). */
    public record Leap(Cell from, Cell to, double cost) {}

    /** The next block of a stair: stand there, lift {@code source}, set it in {@code cell}; {@code blocks} are still to be laid. */
    public record Step(Cell stand, Cell source, Cell cell, int blocks, double cost) {}

    /** How far out (blocks, level and up or down) ways are looked for. */
    private static final int RADIUS = 12, HEIGHT = 6;
    /** The highest wall (blocks) a stair of earth is laid against, and how many jumps are offered. */
    private static final int STAIR_TOP = 4, LEAPS = 24;
    /** The price of a jump and of one carried block, in cells walked: walking is always preferred, and a jump before digging. */
    private static final double LEAP_COST = 10, BLOCK_COST = 20;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** Every cell walking gets to from {@code start}, with its distance in steps, nearest first. The body stands in {@code start}
     *  even when the floor under its middle is missing: on an edge, its side holds it up. */
    public static Map<Cell, Integer> walk(Ground ground, Mover mover, Cell start) {
        var reached = new LinkedHashMap<Cell, Integer>();
        var open = new ArrayDeque<Cell>();
        reached.put(start, 0);
        open.add(start);
        while (!open.isEmpty()) {
            var at = open.poll();
            for (var side : SIDES) {
                var next = step(ground, mover, at, at.add(side[0], 0, side[1]));
                if (next == null || reached.containsKey(next) || Math.abs(next.x() - start.x()) > RADIUS
                        || Math.abs(next.z() - start.z()) > RADIUS || Math.abs(next.y() - start.y()) > HEIGHT) continue;
                reached.put(next, reached.get(at) + 1);
                open.add(next);
            }
        }
        return reached;
    }

    private static Cell step(Ground ground, Mover mover, Cell from, Cell beside) {
        if (ground.stands(beside)) return beside;
        if (!ground.open(beside)) return mover.hops() && ground.open(from.up()) && ground.stands(beside.up()) ? beside.up() : null;
        var at = beside;
        for (int fall = 1; fall <= mover.drop(); fall++) {
            at = at.down();
            if (!ground.open(at)) return null;
            if (ground.stands(at)) return at;
        }
        return null;
    }

    private static double distance(Cell a, Cell b) {
        double x = a.x() - b.x(), y = a.y() - b.y(), z = a.z() - b.z();
        return Math.sqrt(x * x + y * y + z * z);
    }

    private static double nearness(Collection<Cell> cells, Cell goal) {
        double best = Double.POSITIVE_INFINITY;
        for (var cell : cells) best = Math.min(best, distance(cell, goal));
        return best;
    }

    private static boolean arrives(double nearness) { return nearness < 1.5; }

    /** Walking neither gets to the goal nor leads on out of sight of it. */
    private static boolean shutIn(Collection<Cell> walked, Cell start, Cell goal) {
        if (arrives(nearness(walked, goal))) return false;
        if (Math.abs(goal.x() - start.x()) <= RADIUS && Math.abs(goal.z() - start.z()) <= RADIUS) return true;
        return walked.stream().noneMatch(c -> Math.abs(c.x() - start.x()) == RADIUS || Math.abs(c.z() - start.z()) == RADIUS);
    }

    private static int maxY(Collection<Cell> cells) {
        int best = Integer.MIN_VALUE;
        for (var cell : cells) best = Math.max(best, cell.y());
        return best;
    }

    /** Whether standing at {@code landing} gets the body meaningfully nearer the goal than {@code before},
     *  or reaches strictly higher ground when the goal still lies above where walking could reach. */
    private static boolean gains(Ground ground, Mover mover, Cell landing, Cell goal, double before, int beforeMaxY,
                                 Map<Cell, Boolean> known) {
        var answer = known.get(landing);
        if (answer != null) return answer;
        var region = walk(ground, mover, landing).keySet();
        double after = nearness(region, goal);
        boolean gain = arrives(after) || after < before - 2 || goal.y() > beforeMaxY && maxY(region) > beforeMaxY;
        for (var cell : region) known.put(cell, gain);
        return gain;
    }

    /** Charged jumps that lead on, cheapest first. The caller still has to fly each arc. */
    public static List<Leap> leaps(Ground ground, Mover mover, Cell start, Cell goal) {
        var found = new ArrayList<Leap>();
        if (mover.rise() <= 0) return found;
        var walked = walk(ground, mover, start);
        if (!shutIn(walked.keySet(), start, goal)) return found;
        double before = nearness(walked.keySet(), goal);
        int beforeMaxY = maxY(walked.keySet());
        var known = new HashMap<Cell, Boolean>();
        int across = (int) Math.floor(mover.reach()), up = (int) Math.floor(mover.rise());
        for (var from : walked.entrySet())
            for (int dx = -across; dx <= across; dx++)
                for (int dz = -across; dz <= across; dz++) {
                    double level = Math.hypot(dx, dz);
                    if (level == 0 || level > mover.reach()) continue;
                    // Right beside a face two blocks up, no arc clears its lip.
                    for (int dy = -mover.drop(); dy <= (level < 1.5 ? Math.min(1, up) : up); dy++) {
                        var to = from.getKey().add(dx, dy, dz);
                        if (walked.containsKey(to) || !ground.stands(to) || !ground.open(from.getKey().up())
                                || !gains(ground, mover, to, goal, before, beforeMaxY, known)) continue;
                        found.add(new Leap(from.getKey(), to, from.getValue() + LEAP_COST + level + Math.max(0, dy)));
                    }
                }
        found.sort(Comparator.comparingDouble(Leap::cost));
        return found.size() > LEAPS ? new ArrayList<>(found.subList(0, LEAPS)) : found;
    }

    /**
     * The next block of the cheapest stair of earth that leads on. A stair against a wall of height {@code h} is the columns of
     * height 1 to h-1 from the floor to the wall; blocks go in layer by layer, the far end first, so each is set from the column
     * behind it. It is read from the ground as it lies, so a stair broken off is taken up where it stands.
     */
    public static Optional<Step> stair(Ground ground, Mover mover, Cell start, Cell goal, boolean carrying) {
        return stair(ground, mover, start, goal, carrying, c -> true);
    }

    /** Same as {@link #stair(Ground, Mover, Cell, Cell, boolean)}, skipping any step whose standing cell fails {@code usableStand}. */
    public static Optional<Step> stair(Ground ground, Mover mover, Cell start, Cell goal, boolean carrying,
                                         java.util.function.Predicate<Cell> usableStand) {
        if (!mover.hops()) return Optional.empty();
        var walked = walk(ground, mover, start);
        if (!shutIn(walked.keySet(), start, goal)) return Optional.empty();
        double before = nearness(walked.keySet(), goal);
        int beforeMaxY = maxY(walked.keySet());
        var known = new HashMap<Cell, Boolean>();
        Step best = null;
        for (var foot : walked.keySet())
            for (var side : SIDES)
                for (int h = 2; h <= STAIR_TOP; h++) {
                    var top = foot.add(side[0] * h, h, side[1] * h);
                    if (walked.containsKey(top) || !ground.stands(top) || !ground.open(foot.up())) continue;
                    var step = next(ground, walked, foot, side, h, carrying, usableStand);
                    if (step != null && (best == null || step.cost() < best.cost()) && gains(ground, mover, top, goal, before, beforeMaxY, known))
                        best = step;
                }
        return Optional.ofNullable(best);
    }

    /** The next block of the stair of height {@code h} that starts from {@code foot} toward {@code side}, or null when none fits. */
    private static Step next(Ground ground, Map<Cell, Integer> walked, Cell foot, int[] side, int h, boolean carrying,
                             java.util.function.Predicate<Cell> usableStand) {
        var height = new int[h];
        int column = 0, lowest = Integer.MAX_VALUE, blocks = 0;
        for (int m = 1; m < h; m++) {
            var base = foot.add(side[0] * m, 0, side[1] * m);
            if (ground.open(base.down()) || !ground.open(base.add(0, m, 0))) return null;
            while (height[m] < m && !ground.open(base.add(0, height[m], 0))) height[m]++;
            blocks += m - height[m];
            if (height[m] < m && height[m] <= lowest) {
                lowest = height[m];
                column = m;
            }
        }
        if (column == 0) return null;
        var cell = foot.add(side[0] * column, lowest, side[1] * column);
        var stand = foot.add(side[0] * (column - 1), height[column - 1], side[1] * (column - 1));
        if (!walked.containsKey(stand) || !usableStand.test(stand) || Math.abs(cell.y() - stand.y()) > 1 || !ground.holds(cell)) return null;
        // Only a stair she can finish: the top block of each column is laid from the top of the one before, with earth in reach there.
        for (int m = 2; m < h; m++) {
            var later = foot.add(side[0] * (m - 1), m - 1, side[1] * (m - 1));
            if (height[m] < m && !later.equals(stand) && source(ground, walked, later, foot, side, h) == null) return null;
        }
        var source = source(ground, walked, stand, foot, side, h);
        if (source == null && !carrying) return null;
        return new Step(stand, source == null ? cell : source, cell, blocks, walked.get(stand) + BLOCK_COST * blocks);
    }

    /** Loose earth beside the stand, outside the stair and the wall it climbs: at its level first, then the floor round it. */
    private static Cell source(Ground ground, Map<Cell, Integer> walked, Cell stand, Cell foot, int[] side, int h) {
        for (int dy : new int[]{0, -1, 1})
            for (var near : SIDES) {
                var cell = stand.add(near[0], dy, near[1]);
                boolean inStair = false;
                for (int m = 0; m <= h; m++) inStair |= cell.x() == foot.x() + side[0] * m && cell.z() == foot.z() + side[1] * m;
                if (!inStair && ground.takes(cell) && !isStep(ground, walked, cell)) return cell;
            }
        return null;
    }

    /** A block she walks on that stands proud of the ground beside it: taking it would undo a step, hers or the land's. */
    private static boolean isStep(Ground ground, Map<Cell, Integer> walked, Cell block) {
        if (!walked.containsKey(block.up())) return false;
        for (var side : SIDES) if (ground.open(block.add(side[0], 0, side[1]))) return true;
        return false;
    }

    private WayOver() {}
}
