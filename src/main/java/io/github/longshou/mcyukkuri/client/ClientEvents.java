package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.body.WoundSurface;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.interaction.CareMenu;
import io.github.longshou.mcyukkuri.item.OperationToolItem;
import io.github.longshou.mcyukkuri.item.SwaddleStyle;
import io.github.longshou.mcyukkuri.item.YukkuriCompassItem;
import net.minecraft.client.renderer.item.CompassItemPropertyFunction;
import net.minecraft.resources.ResourceLocation;
import io.github.longshou.mcyukkuri.life.Consumables;
import io.github.longshou.mcyukkuri.life.Facilities;
import io.github.longshou.mcyukkuri.play.Playgrounds;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import io.github.longshou.mcyukkuri.registry.ModEntities;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.registry.ModMenus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.item.ItemProperties;
import io.github.longshou.mcyukkuri.plant.PlantWorld;
import io.github.longshou.mcyukkuri.plant.StasisChillerBlockEntity;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

import java.util.List;

public final class ClientEvents {

    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        for (var variant : YukkuriVariant.values())
            event.registerEntityRenderer(ModEntities.forVariant(variant), YukkuriRenderer::new);
        event.registerEntityRenderer(EntityType.ITEM,HouseScrapRenderer::new);
        event.registerEntityRenderer(ModEntities.REMAINS.get(),RemainsRenderer::new);
        event.registerBlockEntityRenderer(ModBlocks.CARE.get(), CareRenderer::new);
        event.registerBlockEntityRenderer(ModBlocks.POOP_ENTITY.get(), PoopRenderer::new);
        event.registerBlockEntityRenderer(Playgrounds.ENTITY.get(),PlaygroundRenderer::new);
        event.registerBlockEntityRenderer(ModBlocks.SHELTER_ENTITY.get(), ShelterRenderer::new);
        event.registerBlockEntityRenderer(ModBlocks.FORAGE_PILE_ENTITY.get(), ForagePileRenderer::new);
        event.registerBlockEntityRenderer(ModBlocks.PRODUCE_CRATE_ENTITY.get(), ProduceCrateRenderer::new);
        event.registerBlockEntityRenderer(ModBlocks.HOUSE_NEST_ENTITY.get(),HouseNestRenderer::new);
        event.registerBlockEntityRenderer(ModBlocks.HOUSE_SUPPLIES_ENTITY.get(),SupplyPileRenderer::new);
        event.registerBlockEntityRenderer(ModBlocks.GRAVE_ENTITY.get(),GraveRenderer::new);
        event.registerBlockEntityRenderer(ModBlocks.DETACHED_STEM_ENTITY.get(),DetachedStemRenderer::new);
    }


    /**
     * The swaddle cloth's icon follows its style: property mcyukkuri:swaddle_style is (ordinal + .5) / 8, so the item model's overrides at
     * k / 8 pick swaddle_cloth_<style> (models/item/swaddle_cloth.json).
     */
    public static void registerItemProperties(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            ItemProperties.register(ModItems.SWADDLE_CLOTH.get(), MCYukkuri.id("swaddle_style"),
                    (stack, level, entity, seed) -> (SwaddleStyle.of(stack).ordinal() + .5f) / 8);
            ItemProperties.register(ModItems.YUKKURI_COMPASS.get(), ResourceLocation.withDefaultNamespace("angle"),
                    new CompassItemPropertyFunction((clientLevel, stack, entity) -> YukkuriCompassItem.readTarget(stack)));
            // The heated awl glows (models/item/care_awl.json override) until its heat runs out.
            ItemProperties.register(OperationToolItem.Tool.AWL.item(), MCYukkuri.id("hot"), (stack, level, entity, seed) ->
                    OperationToolItem.isHot(stack, level != null ? level : Minecraft.getInstance().level) ? 1 : 0);
            // Manju look follows the sweetness tier frozen into the item (models/item/*_yukkuri_manju.json overrides at .25/.5/.75).
            for (var manju : List.of(PlantWorld.SMALL_MANJU, PlantWorld.LARGE_MANJU))
                ItemProperties.register(manju.get(), MCYukkuri.id("sweetness_tier"), (stack, level, entity, seed) -> {
                    var data = stack.get(DataComponents.CUSTOM_DATA);
                    return data == null ? 0 : data.copyTag().getInt(StasisChillerBlockEntity.TIER_KEY) * .25f;
                });
        });
    }

    public static void registerReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(YukkuriModel.RELOAD);
        event.registerReloadListener(SpeechBubble.RELOAD);
        event.registerReloadListener(AgitationPresentation.RELOAD);
        event.registerReloadListener(PropModels.RELOAD);
        event.registerReloadListener(RestraintStraps.RELOAD);
        event.registerReloadListener(HatDamageMask.RELOAD);
        event.registerReloadListener(CarrierPresentation.RELOAD);
    }

    static void warmWoundSurface(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof YukkuriView body)
            WoundSurface.warm(body.assetId());
    }

    static void clearWoundDisplays(LevelEvent.Unload event) {
        if(event.getLevel().isClientSide()){
            HairWoundRenderer.clear();
            WoundRenderer.clearLevel();
            YukkuriModel.clearPaperFits();
        }
    }

    public static void registerItemExtensions(RegisterClientExtensionsEvent event) {
        var extension=new IClientItemExtensions(){
            private PropItemRenderer renderer;
            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer(){if(renderer==null)renderer=new PropItemRenderer();return renderer;}
        };
        for(String name:new String[]{"food_bowl","straw_nest","yukkuri_nest","velvet_nest","large_yukkuri_nest","large_wild_nest","yukkuri_toilet","yukkuri_carrier","yukkuri_carrier_fine","yukkuri_carrier_large","yarn_ball",
                "food_scrap","yukkuri_waste","reimu_ribbon","marisa_hat","marisa_aquatic_hat","chen_hat","alice_headband",
                "myon_hairband","marisa_kotatsu","patchouli_bonnet","remilia_bonnet","flandre_bonnet","predator_nest",
                "forage_pile"})
            event.registerItem(extension,BuiltInRegistries.ITEM.get(MCYukkuri.id(name)));
        event.registerItem(extension,ModItems.ACCESSORY_SHARD.get());
        event.registerItem(extension,ModItems.REMAINS.get());
        event.registerItem(extension,ModItems.YUKKURI_STEM.get());
        event.registerItem(extension,ModItems.NEST_LINT.get());
        event.registerItem(extension,ModItems.HOUSE_EGG.get());
        Facilities.ITEMS.values().forEach(item->event.registerItem(extension,item.get()));
        Playgrounds.ITEMS.values().forEach(item->event.registerItem(extension,item.get()));
        event.registerItem(extension,Consumables.ITEMS.get(Consumables.Kind.REPRODUCTIVE).get());
        event.registerItem(extension,ModItems.CARDBOARD_SHELTER.get());
    }

    public static void registerScreens(RegisterMenuScreensEvent event){
        event.<CareMenu,AbstractContainerScreen<CareMenu>>register(ModMenus.CARE.get(),(menu,inventory,title)->menu.cutter()
                ?new CutterScreen(menu,inventory,title):new CareScreen(menu,inventory,title));
        event.register(ModMenus.PET.get(),PetScreen::new);
    }

    private ClientEvents() {}
}
