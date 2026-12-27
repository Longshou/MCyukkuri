package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.LateFather;
import io.github.longshou.mcyukkuri.headwear.HullBounds;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.DriveWeights;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Paddle;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;

/**
 * Water adapter for {@link LateFather}: when a father returns aboard his own afloat hat and sees his brood's newborns
 * for the first time without having been at the birth, he plays the same surprise -> look at each -> paddle to the
 * mother -> react sequence. Keeps {@code family/} free of {@code aquatic.*} imports.
 */
final class LateBirthBoat implements Intent {
    private static final double GREET_GAP = 1.6;

    private final YukkuriEntity mate;
    private final UUID broodId;
    private final LateFather state = new LateFather();
    private final long started;

    LateBirthBoat(YukkuriEntity mate, FamilyData.Brood brood) {
        this.mate = mate;
        this.broodId = brood.id;
        this.started = mate.level().getGameTime();
        state.begin(mate, brood);
    }

    UUID broodId() { return broodId; }

    @Override public String id() { return "late_birth"; }
    @Override public long deadline() { return started + (long) DriveWeights.of(AquaticGoal.DOMAIN, "late_birth_ticks"); }
    @Override public boolean satisfied() { return !state.active(); }
    @Override public List<Method> methods() { return List.of(Plan.of("late_birth_meet", this::derive)); }

    private List<Supplier<Step>> derive() {
        var mine = AquaticLife.hat(mate);
        if (mine == null || !AquaticLife.afloat(mine) || !AquaticLife.aboard(mate, mine)
                || mate.isPanicking() || mate.life().hasUrgentNeedBesidesWet() || AquaticGoal.overladen(mate, mine)) {
            return null;
        }
        float yaw = state.step(mate);
        if (!state.active()) return null;
        if (state.phase() == LateFather.Phase.TO_MOTHER && mate.level() instanceof ServerLevel level
                && state.motherId() != null && level.getEntity(state.motherId()) instanceof YukkuriEntity mother && mother.isAlive()) {
            var her = AquaticLife.hat(mother);
            if (her == null || !AquaticLife.afloat(her) || !AquaticLife.aboard(mother, her) || her == mine
                    || closeEnough(her, mine)) {
                state.arrivedAtMother();
                return List.of(() -> new Step.Wait(() -> true, 1, Behaviors.BOAT_DRIFT));
            }
            return List.of(() -> new Step.Do(new Paddle(
                    () -> her.isRemoved() ? null : GuardLabour.beside(mother, her, mine),
                    distance -> closeEnough(her, mine))));
        }
        if (Float.isFinite(yaw) && Math.abs(Mth.wrapDegrees(yaw - mate.yBodyRot)) > Face.FACE_ARRIVED) {
            return List.of(() -> new Step.Do(new Face(yaw)));
        }
        return List.of(() -> new Step.Wait(() -> true, 2, Behaviors.BOAT_DRIFT));
    }

    private static boolean closeEnough(PlacedHatEntity her, PlacedHatEntity mine) {
        double brims = HullBounds.RADIUS * (her.hullScale() + mine.hullScale()) / HullBounds.SCALE;
        return mine.position().subtract(her.position()).horizontalDistance() <= brims + GREET_GAP;
    }

    @Override public void ended(IntentRunner.Result result) { state.clear(); }
}
