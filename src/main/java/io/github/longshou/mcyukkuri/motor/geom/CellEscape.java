package io.github.longshou.mcyukkuri.motor.geom;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.ToDoubleBiFunction;
import java.util.function.ToDoubleFunction;

/**
 * Pure bounded flood over connected non-pathfindable cells starting from the cell a body already occupies,
 * so a walker pushed, dropped, or interrupted inside a hollow prop or tray (e.g. a play tunnel, shelter shell,
 * or low nest) can treat its open side as an ordinary exit step while outside walkers still route around it.
 */
public final class CellEscape {
    @FunctionalInterface
    public interface StepCheck {
        boolean canStep(WayOver.Cell from, double fromY, WayOver.Cell to, double toY);
    }

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[] DELTAS_Y = {0, -1, 1};

    /** Returns each reachable non-pathfindable cell and its resting floor Y, starting with {@code start -> startY}. */
    public static Map<WayOver.Cell, Double> flood(WayOver.Cell start, double startY, int maxCells, int maxRadius,
                                                  Predicate<WayOver.Cell> nonPathfindable,
                                                  ToDoubleFunction<WayOver.Cell> floorY,
                                                  StepCheck canStep) {
        return flood(start, startY, maxCells, maxRadius, nonPathfindable, (cell, fromY) -> floorY.applyAsDouble(cell), canStep);
    }

    /** Same as {@link #flood(WayOver.Cell, double, int, int, Predicate, ToDoubleFunction, StepCheck)}, passing the parent cell's floor Y so stepped slopes stay reachable past half a block below {@code startY}. */
    public static Map<WayOver.Cell, Double> flood(WayOver.Cell start, double startY, int maxCells, int maxRadius,
                                                  Predicate<WayOver.Cell> nonPathfindable,
                                                  ToDoubleBiFunction<WayOver.Cell, Double> floorY,
                                                  StepCheck canStep) {
        var found = new LinkedHashMap<WayOver.Cell, Double>();
        if (maxCells <= 0 || !Double.isFinite(startY)) return found;
        found.put(start, startY);
        var queue = new ArrayDeque<WayOver.Cell>();
        queue.add(start);
        while (!queue.isEmpty() && found.size() < maxCells) {
            var cur = queue.poll();
            double curY = found.get(cur);
            for (var side : SIDES) {
                for (int dy : DELTAS_Y) {
                    if (found.size() >= maxCells) return found;
                    var next = cur.add(side[0], dy, side[1]);
                    if (found.containsKey(next)) continue;
                    if (Math.abs(next.x() - start.x()) > maxRadius
                            || Math.abs(next.z() - start.z()) > maxRadius
                            || Math.abs(next.y() - start.y()) > 1) continue;
                    if (!nonPathfindable.test(next)) continue;
                    double nextY = floorY.applyAsDouble(next, curY);
                    if (!Double.isFinite(nextY) || !canStep.canStep(cur, curY, next, nextY)) continue;
                    found.put(next, nextY);
                    queue.add(next);
                    break;
                }
            }
        }
        return found;
    }

    private CellEscape() {}
}
