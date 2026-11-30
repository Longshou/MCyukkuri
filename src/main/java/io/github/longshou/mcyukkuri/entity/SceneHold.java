package io.github.longshou.mcyukkuri.entity;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;

/**
 * Two different holds keep a mod body from acting; do not confuse them.
 * <p>The museum's start hold ({@link #TAG}, `yukkuri scenario hold`): a scene's mobs wait while the player gets into position.
 * {@link Mob#isImmobile()} skips the AI step (no goal, navigation or control starts) while travel still runs, so the body falls, lands,
 * floats and is pushed like a free one. Vanilla mobs cannot take this hold.
 * <p>The factory hold (plant/): a body a plant station has claimed carries {@link #PLANT_TAG} (written only by plant/PlantHold), and a body
 * riding a plant vehicle (a loading claw or a plant cart, marked by {@link #PLANT_VEHICLE_TAGS}) is held by that fact, nothing stored.
 * <p>{@link #inert} is the one query every life system uses to decide nothing and start nothing (it also covers deliberate NoAI).
 */
public final class SceneHold {
    public static final String TAG = "scn_hold";
    public static final String PLANT_TAG = "plant_hold";
    /** Tags of the vehicles only the plant's own machines may put a mob on: the claw and the cart. */
    public static final java.util.List<String> PLANT_VEHICLE_TAGS = java.util.List.of("plant_claw", "plant_cart");

    private SceneHold() {}

    public static boolean plantVehicle(Entity vehicle) {
        return vehicle != null && PLANT_VEHICLE_TAGS.stream().anyMatch(vehicle.getTags()::contains);
    }

    public static boolean held(Entity entity) {
        return entity.getTags().contains(TAG) || entity.getTags().contains(PLANT_TAG) || plantVehicle(entity.getVehicle());
    }

    public static boolean inert(Mob mob) { return mob.isNoAi() || held(mob); }
}
