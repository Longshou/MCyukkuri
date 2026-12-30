package io.github.longshou.mcyukkuri.motor.action;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.Earth;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.MotionPose;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.settlement.Burrowing;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;

/** A step of carried earth: from where it stands a body scrapes one block of loose ground into its mouth and sets it down as a block of
 *  the same earth in a cell beside it. The earth is always in the ground or in the mouth; broken off, the mouthful falls as an item. */
public final class SetEarth implements Action {
    public static final String ID = "set_earth";
    /** How far (blocks) beyond its own radius the mouth reaches a block's middle, level. */
    private static final double REACH = 1.1;

    private final BlockPos source, cell;
    private Vec3 middle;
    private int work;
    private long startTick;
    private boolean carrying;

    public SetEarth(BlockPos source, BlockPos cell) {
        this.source = source;
        this.cell = cell;
    }

    /** Whether a mouth at {@code feet} reaches the block at {@code pos}: beside it, level with it, just under or just over. */
    public static boolean within(YukkuriEntity body, Vec3 feet, BlockPos pos) {
        double across = Vec3.atBottomCenterOf(pos).subtract(feet).horizontalDistance();
        int up = pos.getY() - Mth.floor(feet.y + .1);
        return across <= REACH + body.getBbWidth() / 2 && up >= -1 && up <= 1;
    }

    private static MouthOccupancy mouth(YukkuriEntity body) { return body.component(YukkuriComponents.MOUTH); }

    @Override public String id() { return ID; }

    @Override public Feasibility check(YukkuriEntity body) {
        if (!EventHooks.canEntityGrief(body.level(), body)) return Feasibility.of(Reason.NO_TOOL, 0, "mob_griefing_off");
        if (!body.onGround() && !(body.getVehicle() instanceof SurfaceHost)) return Feasibility.of(Reason.NO_SUPPORT, 0, "not_standing");
        if (mouth(body).purpose() != Purpose.EARTH) {
            if (!mouth(body).canHold(Purpose.EARTH)) return Feasibility.of(Reason.TOO_HEAVY, 0, "mouth_full");
            if (body.life().energy() < Earth.DIG_ENERGY) return Feasibility.of(Reason.EXHAUSTED, 0, "no_strength");
            if (!within(body, body.position(), source)) return Feasibility.of(Reason.NO_CONTACT, 0, "earth_out_of_reach");
            if (!Earth.takes(body.level(), source, body)) return Feasibility.of(Reason.TARGET_GONE, 0, "not_earth_to_take");
        }
        if (!within(body, body.position(), cell)) return Feasibility.of(Reason.NO_CONTACT, 0, "cell_out_of_reach");
        return Earth.holds(body.level(), cell, body) ? Feasibility.pass() : Feasibility.of(Reason.NO_ROOM, 0, "cell_taken");
    }

    @Override public void start(YukkuriEntity body) {
        startTick = body.level().getGameTime();
        carrying = mouth(body).purpose() == Purpose.EARTH;
        var floor = body.blockPosition().below();
        // Settle in the middle of its own cell, where its side lies over no other; on a brim or an edge it works from where it is.
        middle = body.getVehicle() == null && body.level().getBlockState(floor).isFaceSturdy(body.level(), floor, Direction.UP)
                ? new Vec3(floor.getX() + .5, body.getY(), floor.getZ() + .5) : null;
    }

    @Override public Progress tick(YukkuriEntity body) {
        if (middle != null) {
            double left = Motor.shuffle(body, middle, ID);
            if (left > 0) return new Running(left, TravelMode.PASS);
            middle = null;
            startTick = body.level().getGameTime();
        }
        return carrying ? set(body) : dig(body);
    }

    private Progress dig(YukkuriEntity body) {
        var level = (ServerLevel) body.level();
        var state = level.getBlockState(source);
        face(body, source);
        var clip = ClipMarkers.of(Behaviors.SHELTER_DIG);
        if (++work % Math.max(1, clip.length()) == clip.ticks("scrape", 0)) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state),
                    source.getX() + .5, source.getY() + .6, source.getZ() + .5, 6, .25, .15, .25, .02);
            level.playSound(null, source, state.getSoundType().getHitSound(), SoundSource.BLOCKS, .6f, .8f);
        }
        if (!within(body, body.position(), source)) return Outcome.of(Reason.NO_CONTACT, 0, "earth_out_of_reach");
        if (!Earth.takes(level, source, body)) return Outcome.of(Reason.TARGET_GONE, 0, "not_earth_to_take");
        int needed = Burrowing.digTicks(state);
        if (work < needed) return new Running(needed - work, TravelMode.PASS, true);
        if (!mouth(body).canHold(Purpose.EARTH)) return Outcome.of(Reason.TOO_HEAVY, 0, "mouth_full");
        var mouthful = Earth.mouthful(state);
        level.destroyBlock(source, false, body);
        mouth(body).set(Purpose.EARTH, mouthful);
        body.life().forgetReach();
        body.life().spendEnergy(Earth.DIG_ENERGY);
        body.life().spendNutrition(Earth.DIG_NUTRITION);
        GameplayLog.event(body, "move", "pickup earth item={} from={}", mouthful.getItem(), source);
        carrying = true;
        work = 0;
        startTick = level.getGameTime();
        return new Running(ClipMarkers.of(YukkuriAction.MOUTH_ITEM_PLACE.id()).length(), TravelMode.PASS, true);
    }

    private Progress set(YukkuriEntity body) {
        var level = (ServerLevel) body.level();
        var clip = ClipMarkers.of(YukkuriAction.MOUTH_ITEM_PLACE.id());
        int release = clip.ticks("release", 12);
        face(body, cell);
        if (work++ == 0) startTick = level.getGameTime();
        if (work == release) {
            if (mouth(body).purpose() != Purpose.EARTH) return Outcome.of(Reason.DROPPED, 0, "mouthful_gone");
            if (!within(body, body.position(), cell)) return Outcome.of(Reason.NO_CONTACT, 0, "cell_out_of_reach");
            if (!Earth.holds(level, cell, null)) return Outcome.of(Reason.NO_ROOM, 0, "cell_taken");
            var placed = Earth.placed(mouth(body).stack(Purpose.EARTH));
            level.setBlockAndUpdate(cell, placed);
            var item = mouth(body).takeFirst(Purpose.EARTH).getItem();
            level.playSound(null, cell, placed.getSoundType().getPlaceSound(), SoundSource.BLOCKS, .7f, .8f);
            body.life().forgetReach();
            GameplayLog.event(body, "move", "place earth item={} at={}", item, cell);
        }
        return work < clip.length() ? new Running(clip.length() - work, TravelMode.PASS, true)
                : new Outcome.Done("at=" + cell.toShortString());
    }

    private static void face(YukkuriEntity body, BlockPos at) {
        float turn = (float) BodyAbility.of(body).turnRate();
        float error = Mth.wrapDegrees(SurfaceApproach.yaw(body.position(), Vec3.atCenterOf(at)) - body.yBodyRot);
        Motor.face(body, body.yBodyRot + Mth.clamp(error, -turn, turn));
    }

    @Override public void finished(YukkuriEntity body, Outcome outcome) {
        // Broken off with the earth still in its mouth: it goes on the ground. Where nothing holds it, it stays in the mouth.
        if (!(outcome instanceof Outcome.Done)) mouth(body).releaseFirst(Purpose.EARTH, 20);
    }

    @Override public MotionPose pose() {
        return carrying ? new MotionPose(YukkuriAction.MOUTH_ITEM_PLACE.id(), startTick, false)
                : new MotionPose(Behaviors.SHELTER_DIG, startTick, true);
    }

    @Override public String startDetail() { return "from=" + source.toShortString() + " to=" + cell.toShortString(); }
}
