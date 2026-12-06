package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;

/** Stateless home and rest policies. Resolve from the current profile at each entry;
 * addresses, search order and persistence still belong to LifeHome. Aquatic residents
 * use the ordinary land-home policy here.
 */
enum HomeProvider {
    ORDINARY,
    HOUSE {
        @Override BlockPos homeStand(YukkuriEntity entity) { return entity.house().homeStand(); }

        @Override FoodPlan beforeFood(YukkuriLife life) {
            if (life.temperature().unsafeSleep() && life.temperature().plan()) return FoodPlan.TEMPERATURE;
            // This can start work or consume the house goal's wait. Call only at the original planning slot.
            return life.entity().house().preferRoutine() ? FoodPlan.ROUTINE : FoodPlan.CONTINUE;
        }

        @Override boolean ordinaryRestAllowed(YukkuriLife life) {
            return homeStand(life.entity()) == null || life.energy() <= 10;
        }

    },
    PREDATOR {
        @Override boolean acceptsPredatorNest() { return true; }

        @Override boolean standsOnLeaves(YukkuriEntity entity, BlockPos support) {
            return entity.predator().supportsCanopyStand(support);
        }

        @Override void lostHome(YukkuriEntity entity, BlockPos pos) {
            if (!entity.level().getBlockState(pos).is(ModBlocks.PREDATOR_NEST.get())) entity.predator().lostNest(pos);
        }

        @Override boolean canFlyTo(YukkuriEntity entity, BlockPos stand) {
            return entity.predator().canFlyTo(stand);
        }

        @Override Predicate<BlockPos> quietSites(YukkuriEntity entity, BlockPos centre, int radius) {
            return entity.predator().quietSites(centre, radius);
        }

        @Override SearchResult findHome(YukkuriEntity entity) {
            return switch (entity.predator().findNest()) {
                case FOUND -> SearchResult.FOUND;
                case NOT_FOUND -> SearchResult.NOT_FOUND;
                case DEFERRED -> SearchResult.DEFERRED;
            };
        }
    };

    enum FoodPlan { CONTINUE, TEMPERATURE, ROUTINE }

    /** A search result, not permission to erase an existing address or run a fallback search. */
    enum SearchResult {
        FOUND, NOT_FOUND, DEFERRED
    }

    static HomeProvider forEntity(YukkuriEntity entity) {
        return switch (entity.profile().ecology()) {
            case HOUSE -> HOUSE;
            // A kept predator (shop stock, or a pet with an owner) beds in a pet nest like any pet; a wild one builds its own.
            case PREDATOR -> kept(entity) ? ORDINARY : PREDATOR;
            case WILD, AQUATIC -> ORDINARY;
        };
    }

    private static boolean kept(YukkuriEntity entity) {
        var custody = Custody.view(entity);
        return custody.owner() != null || custody.role() == Custody.Role.STOCK;
    }

    BlockPos homeStand(YukkuriEntity entity) { return null; }
    boolean acceptsPredatorNest() { return false; }
    boolean standsOnLeaves(YukkuriEntity entity, BlockPos support) { return false; }
    boolean canFlyTo(YukkuriEntity entity, BlockPos stand) { return false; }
    Predicate<BlockPos> quietSites(YukkuriEntity entity, BlockPos centre, int radius) { return pos -> true; }
    void lostHome(YukkuriEntity entity, BlockPos pos) {}

    SearchResult findHome(YukkuriEntity entity) {
        return switch(entity.habitat().findHome()) {
            case FOUND -> SearchResult.FOUND;
            case NOT_FOUND -> SearchResult.NOT_FOUND;
            case DEFERRED -> SearchResult.DEFERRED;
        };
    }

    FoodPlan beforeFood(YukkuriLife life) { return FoodPlan.CONTINUE; }
    boolean ordinaryRestAllowed(YukkuriLife life) { return true; }
}
