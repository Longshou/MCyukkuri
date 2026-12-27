package io.github.longshou.mcyukkuri.registry;

import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.rare.MyonLife;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.life.PlacedDollEntity;
import io.github.longshou.mcyukkuri.play.RollingToyEntity;
import io.github.longshou.mcyukkuri.social.PlacedTreasureEntity;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

public final class ModEntities {
    public static final DeferredRegister<EntityType<?>> TYPES =
            DeferredRegister.create(Registries.ENTITY_TYPE, MCYukkuri.MOD_ID);
    public static final DeferredHolder<EntityType<?>, EntityType<PlacedHatEntity>> PLACED_HAT =
            TYPES.register("placed_hat", () -> EntityType.Builder.<PlacedHatEntity>of(
                    PlacedHatEntity::new, MobCategory.MISC)
                    .sized(.6f, .1143f).clientTrackingRange(8).updateInterval(2).build(MCYukkuri.id("placed_hat").toString()));
    /** The doll is a still prop: it never moves, so only its spawn state is synced. */
    public static final DeferredHolder<EntityType<?>, EntityType<PlacedDollEntity>> PLACED_DOLL =
            TYPES.register("placed_doll", () -> EntityType.Builder.<PlacedDollEntity>of(
                    PlacedDollEntity::new, MobCategory.MISC)
                    .sized(.55f, .55f).clientTrackingRange(8).updateInterval(20).build(MCYukkuri.id("placed_doll").toString()));
    /** A kept treasure lying flat on a nest floor: a still prop, only its spawn state is synced. */
    public static final DeferredHolder<EntityType<?>, EntityType<PlacedTreasureEntity>> PLACED_TREASURE =
            TYPES.register("placed_treasure", () -> EntityType.Builder.<PlacedTreasureEntity>of(
                    PlacedTreasureEntity::new, MobCategory.MISC)
                    .sized(.45f, .12f).clientTrackingRange(8).updateInterval(20).build(MCYukkuri.id("placed_treasure").toString()));
    /** A round toy (yarn ball or glass marble) that physically rolls along the ground and is picked up on right-click. */
    public static final DeferredHolder<EntityType<?>, EntityType<RollingToyEntity>> ROLLING_TOY =
            TYPES.register("rolling_toy", () -> EntityType.Builder.<RollingToyEntity>of(
                    RollingToyEntity::new, MobCategory.MISC)
                    .sized(.4f, .4f).clientTrackingRange(8).updateInterval(1).build(MCYukkuri.id("rolling_toy").toString()));
    // Body bounds at 16 model units per block; hats and ribbons are visual accessories.
    public static final DeferredHolder<EntityType<?>,EntityType<RemainsEntity>> REMAINS=TYPES.register("yukkuri_remains",
            ()->EntityType.Builder.<RemainsEntity>of(RemainsEntity::new,MobCategory.MISC)
                    .sized(.75f,.35f).clientTrackingRange(8).updateInterval(3).build(MCYukkuri.id("yukkuri_remains").toString()));
    private static final Map<YukkuriVariant, DeferredHolder<EntityType<?>, EntityType<YukkuriEntity>>> VARIANTS =
            new EnumMap<>(YukkuriVariant.class);
    public static final DeferredHolder<EntityType<?>, EntityType<YukkuriEntity>> REIMU =
            register(YukkuriVariant.REIMU);
    public static final DeferredHolder<EntityType<?>, EntityType<YukkuriEntity>> MARISA =
            register(YukkuriVariant.MARISA);
    public static final DeferredHolder<EntityType<?>, EntityType<YukkuriEntity>> HOUSE_REIMU =
            register(YukkuriVariant.HOUSE_REIMU);
    public static final DeferredHolder<EntityType<?>, EntityType<YukkuriEntity>> HOUSE_MARISA =
            register(YukkuriVariant.HOUSE_MARISA);

    public static final DeferredHolder<EntityType<?>, EntityType<YukkuriEntity>> CHEN =
            register(YukkuriVariant.CHEN);
    public static final DeferredHolder<EntityType<?>, EntityType<YukkuriEntity>> ALICE =
            register(YukkuriVariant.ALICE);
    public static final DeferredHolder<EntityType<?>, EntityType<YukkuriEntity>> PATCHOULI =
            register(YukkuriVariant.PATCHOULI);
    public static final DeferredHolder<EntityType<?>, EntityType<YukkuriEntity>> REMILIA =
            register(YukkuriVariant.REMILIA);
    public static final DeferredHolder<EntityType<?>, EntityType<YukkuriEntity>> FLANDRE =
            register(YukkuriVariant.FLANDRE);
    public static final DeferredHolder<EntityType<?>, EntityType<YukkuriEntity>> MYON =
            register(YukkuriVariant.MYON);

    private static DeferredHolder<EntityType<?>, EntityType<YukkuriEntity>> register(
            YukkuriVariant variant) {
        var holder = TYPES.register(variant.assetId(), () -> EntityType.Builder
                .<YukkuriEntity>of((type, level) -> new YukkuriEntity(type, level, variant), MobCategory.CREATURE)
                .sized(variant.width(), variant.height())
                .eyeHeight(variant.eyeHeight())
                .clientTrackingRange(8)
                .build(MCYukkuri.id(variant.assetId()).toString()));
        VARIANTS.put(variant, holder);
        return holder;
    }

    public static void registerAttributes(EntityAttributeCreationEvent event) {
        for (var variant : YukkuriVariant.values()) event.put(forVariant(variant), MyonLife.attributes(variant).build());
    }

    /** Holder lookup is safe during deferred item construction; resolving it remains the caller's responsibility. */
    public static DeferredHolder<EntityType<?>, EntityType<YukkuriEntity>> holderFor(YukkuriVariant variant) {
        return VARIANTS.get(variant);
    }
    public static EntityType<YukkuriEntity> forVariant(YukkuriVariant variant) { return holderFor(variant).get(); }

    public static void registerSpawnPlacements(RegisterSpawnPlacementsEvent event) {
        for (var variant : YukkuriVariant.values()) {
            if (!variant.naturalSpawn()) continue;
            var placement = variant == YukkuriVariant.MARISA ? SpawnPlacementTypes.NO_RESTRICTIONS : SpawnPlacementTypes.ON_GROUND;
            event.register(forVariant(variant), placement, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    (entityType, level, reason, pos, random) -> {
                        if (!YukkuriConfig.NATURAL_SPAWNS.get() || level.getRawBrightness(pos, 0) <= 8
                                || !level.getFluidState(pos).isEmpty()) return false;
                        var below = level.getBlockState(pos.below());
                        var belowFluid = level.getFluidState(pos.below());
                        boolean waterBiome = variant == YukkuriVariant.MARISA && (level.getBiome(pos).is(Biomes.RIVER) || level.getBiome(pos).is(Biomes.SWAMP));
                        boolean waterSurface = waterBiome && belowFluid.is(FluidTags.WATER) && belowFluid.isSource();
                        boolean groundOk = below.is(BlockTags.ANIMALS_SPAWNABLE_ON)
                                || waterBiome && (below.is(BlockTags.DIRT) || below.is(BlockTags.SAND)
                                        || below.is(Blocks.GRAVEL) || below.is(Blocks.CLAY) || below.is(Blocks.MUD));
                        if (!groundOk && !waterSurface) return false;
                        if (waterBiome) {
                            return level.getLevel().getEntitiesOfClass(YukkuriEntity.class, new AABB(pos).inflate(64),
                                    y -> y.profile().aquatic()).isEmpty()
                                    && level.getLevel().getEntitiesOfClass(YukkuriEntity.class, new AABB(pos).inflate(24)).size()
                                            < YukkuriConfig.LOCAL_SPAWN_CAP.get();
                        }
                        if (variant == YukkuriVariant.MARISA && !below.is(BlockTags.ANIMALS_SPAWNABLE_ON)) return false;
                        if (variant.isPredator()) {
                            return level.getLevel().getEntitiesOfClass(YukkuriEntity.class,
                                    new AABB(pos).inflate(32)).size() < YukkuriConfig.LOCAL_SPAWN_CAP.get();
                        }
                        return level.getLevel().getEntitiesOfClass(YukkuriEntity.class,
                                new AABB(pos).inflate(56)).isEmpty();
                    },
                    RegisterSpawnPlacementsEvent.Operation.REPLACE);
        }
    }

    private ModEntities() {}
}
