package io.github.longshou.mcyukkuri.motor;

import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.motor.action.ChargedHop;
import io.github.longshou.mcyukkuri.motor.action.SetEarth;
import io.github.longshou.mcyukkuri.motor.geom.WayOver;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;

/** The step kinds beyond walking: the ways a charged jump or a step of carried earth open for this body toward a goal, each as a
 *  stand to walk to and the one action done there. A {@code GoTo} ending at the stand needs an {@code until} on the action's result
 *  to run it with {@code then}: arriving alone would already satisfy it. Empty while walking still leads on. */
public final class WaysOver {
    /** {@code cost} is in cells walked, so any ordinary way compares below it. */
    public record Way(String kind, Vec3 stand, Supplier<Action> action, double cost) {}

    /** Ways toward {@code goal}, cheapest first. Reads only; the action's own check still has the last word. */
    public static List<Way> find(YukkuriEntity body, Vec3 goal) {
        var level = body.level();
        var ability = BodyAbility.of(body);
        var charge = BodyAbility.charge(body);
        boolean leaps = BodyAbility.chargeRefusal(body) == null;
        var mover = new WayOver.Mover(ability.canJump() && !BodyAbility.cannotSpring(body),
                (int) Math.floor(ability.safeDrop(body.family().adult())),
                leaps ? charge.daring(BodyAbility.courage(body)) : 0, leaps ? charge.reach() : 0);
        var ground = ground(body);
        var start = cell(body.blockPosition());
        var aim = cell(BlockPos.containing(goal));
        var ways = new ArrayList<Way>();
        for (var leap : WayOver.leaps(ground, mover, start, aim)) {
            var from = leap.from().equals(start) ? body.position() : floor(body, leap.from());
            var to = floor(body, leap.to());
            if (from == null || to == null || body.motor().leapSpent(from, body.life().energy())
                    || !ChargedHop.reaches(body, from, to)) continue;
            ways.add(new Way("leap", from, () -> new ChargedHop(from, to), leap.cost()));
            break;
        }
        var mouth = body.component(YukkuriComponents.MOUTH);
        boolean carrying = mouth.purpose() == Purpose.EARTH;
        if (EventHooks.canEntityGrief(level, body) && (carrying || mouth.canHold(Purpose.EARTH) && body.life().energy() >= Earth.DIG_ENERGY))
            WayOver.stair(ground, mover, start, aim, carrying).ifPresent(step -> {
                var stand = step.stand().equals(start) ? body.position() : floor(body, step.stand());
                if (stand != null) ways.add(new Way("earth", stand, () -> new SetEarth(pos(step.source()), pos(step.cell())), step.cost()));
            });
        ways.sort(Comparator.comparingDouble(Way::cost));
        return ways;
    }

    private static Vec3 floor(YukkuriEntity body, WayOver.Cell cell) {
        return SurfaceApproach.floor(body, Vec3.atBottomCenterOf(pos(cell)));
    }

    private static WayOver.Cell cell(BlockPos pos) { return new WayOver.Cell(pos.getX(), pos.getY(), pos.getZ()); }

    private static BlockPos pos(WayOver.Cell cell) { return new BlockPos(cell.x(), cell.y(), cell.z()); }

    /** The world as the search reads it. A body that cannot swim does not count water as ground to stand in. */
    private static WayOver.Ground ground(YukkuriEntity body) {
        var level = body.level();
        boolean swims = BodyAbility.swims(body);
        return new WayOver.Ground() {
            @Override public boolean open(WayOver.Cell cell) {
                var at = pos(cell);
                return level.hasChunkAt(at) && level.getBlockState(at).getCollisionShape(level, at).isEmpty()
                        && !level.getFluidState(at).is(FluidTags.LAVA);
            }

            @Override public boolean stands(WayOver.Cell cell) {
                var at = pos(cell);
                return open(cell) && (swims || level.getFluidState(at).isEmpty())
                        && level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP);
            }

            @Override public boolean takes(WayOver.Cell cell) { return Earth.takes(level, pos(cell), body); }

            @Override public boolean holds(WayOver.Cell cell) { return Earth.holds(level, pos(cell), body); }
        };
    }

    private WaysOver() {}
}
