package io.github.longshou.mcyukkuri.plant;

import io.github.longshou.mcyukkuri.MCYukkuri;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The processing plant's machines. They are not craftable and mining one drops nothing (their loot tables are empty): they exist only where the
 * plant or the museum places them, so they have no block items.
 */
public final class PlantWorld {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MCYukkuri.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MCYukkuri.MOD_ID);
    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, MCYukkuri.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MCYukkuri.MOD_ID);

    private static BlockBehaviour.Properties machine() { return BlockBehaviour.Properties.of().strength(3f).sound(SoundType.METAL).noOcclusion(); }

    public static final DeferredBlock<LoadingArmBlock> LOADING_ARM = BLOCKS.register("loading_arm", () -> new LoadingArmBlock(machine()));
    public static final DeferredBlock<LoadingArmRailBlock> LOADING_ARM_RAIL = BLOCKS.register("loading_arm_rail", () -> new LoadingArmRailBlock(machine()));
    public static final DeferredBlock<StationBlock> DRY_BRUSH = BLOCKS.register("dry_brush_cleaner", () -> new StationBlock(machine(), () -> PlantWorld.DRY_BRUSH_ENTITY.get()));
    public static final DeferredBlock<StationBlock> AUTO_SHAVER = BLOCKS.register("auto_shaver", () -> new StationBlock(machine(), () -> PlantWorld.SHAVER_ENTITY.get()));
    public static final DeferredBlock<StationBlock> STASIS_CHILLER = BLOCKS.register("stasis_chiller", () -> new StationBlock(machine(), () -> PlantWorld.CHILLER_ENTITY.get()));
    public static final DeferredBlock<TraumaChamberBlock> TRAUMA_CHAMBER = BLOCKS.register("trauma_chamber", () -> new TraumaChamberBlock(machine()));
    public static final DeferredBlock<PressVatBlock> PRESS_VAT = BLOCKS.register("press_vat", () -> new PressVatBlock(machine()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LoadingArmBlockEntity>> LOADING_ARM_ENTITY = BLOCK_ENTITIES.register("loading_arm",
            () -> BlockEntityType.Builder.of(LoadingArmBlockEntity::new, LOADING_ARM.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LoadingArmRailBlockEntity>> RAIL_ENTITY = BLOCK_ENTITIES.register("loading_arm_rail",
            () -> BlockEntityType.Builder.of(LoadingArmRailBlockEntity::new, LOADING_ARM_RAIL.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DryBrushBlockEntity>> DRY_BRUSH_ENTITY = BLOCK_ENTITIES.register("dry_brush_cleaner",
            () -> BlockEntityType.Builder.of(DryBrushBlockEntity::new, DRY_BRUSH.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AutoShaverBlockEntity>> SHAVER_ENTITY = BLOCK_ENTITIES.register("auto_shaver",
            () -> BlockEntityType.Builder.of(AutoShaverBlockEntity::new, AUTO_SHAVER.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<StasisChillerBlockEntity>> CHILLER_ENTITY = BLOCK_ENTITIES.register("stasis_chiller",
            () -> BlockEntityType.Builder.of(StasisChillerBlockEntity::new, STASIS_CHILLER.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TraumaChamberBlockEntity>> TRAUMA_ENTITY = BLOCK_ENTITIES.register("trauma_chamber",
            () -> BlockEntityType.Builder.of(TraumaChamberBlockEntity::new, TRAUMA_CHAMBER.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PressVatBlockEntity>> PRESS_ENTITY = BLOCK_ENTITIES.register("press_vat",
            () -> BlockEntityType.Builder.of(PressVatBlockEntity::new, PRESS_VAT.get()).build(null));

    /** Tracked every tick: its position is written every tick by its arm, and it is saved so a rider survives a reload. */
    public static final DeferredHolder<EntityType<?>, EntityType<ArmClaw>> CLAW = ENTITIES.register("arm_claw",
            () -> EntityType.Builder.<ArmClaw>of(ArmClaw::new, MobCategory.MISC).sized(.5f, .5f).fireImmune().clientTrackingRange(10).updateInterval(1)
                    .build(MCYukkuri.id("arm_claw").toString()));

    /** Token carriers: the manju holds the custody token of the individual it was made from (inert until a later package gives it a use). */
    public static final DeferredItem<Item> SMALL_MANJU = ITEMS.register("small_yukkuri_manju", () -> new Item(new Item.Properties().stacksTo(16)));
    public static final DeferredItem<Item> LARGE_MANJU = ITEMS.register("large_yukkuri_manju", () -> new Item(new Item.Properties().stacksTo(16)));

    private PlantWorld() {}

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        BLOCK_ENTITIES.register(bus);
        ENTITIES.register(bus);
        ITEMS.register(bus);
        bus.addListener(PlantWorld::capabilities);
    }

    private static void capabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, CHILLER_ENTITY.get(),
                (entity, side) -> side == Direction.DOWN ? new ExtractOnly(entity.output()) : null);
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, PRESS_ENTITY.get(),
                (entity, side) -> side == Direction.DOWN ? new ExtractOnly(entity.output()) : null);
    }
}
