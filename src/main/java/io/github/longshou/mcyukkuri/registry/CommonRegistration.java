package io.github.longshou.mcyukkuri.registry;

import io.github.longshou.mcyukkuri.aquatic.AquaticLife;
import io.github.longshou.mcyukkuri.aquatic.HullAfloat;
import io.github.longshou.mcyukkuri.badge.BadgeItem;
import io.github.longshou.mcyukkuri.command.PlaygroundTools;
import io.github.longshou.mcyukkuri.command.YukkuriCommands;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.event.HomeClaim;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.pet.PetPrivileges;
import io.github.longshou.mcyukkuri.family.RelationshipCleanup;
import io.github.longshou.mcyukkuri.family.ShedStemDrops;
import io.github.longshou.mcyukkuri.freezer.FreezerModule;
import io.github.longshou.mcyukkuri.house.HouseEggs;
import io.github.longshou.mcyukkuri.house.HouseholdEcology;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.human.HumanWorld;
import io.github.longshou.mcyukkuri.human.HumanDoors;
import io.github.longshou.mcyukkuri.human.PicnicFood;
import io.github.longshou.mcyukkuri.human.TownPools;
import io.github.longshou.mcyukkuri.human.TownMarkers;
import io.github.longshou.mcyukkuri.intent.AskLedger;
import io.github.longshou.mcyukkuri.intent.Conductor;
import io.github.longshou.mcyukkuri.intent.DriveWeights;
import io.github.longshou.mcyukkuri.life.Facilities;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.item.CarrierItem;
import io.github.longshou.mcyukkuri.mind.Naming;
import io.github.longshou.mcyukkuri.motor.AbilityTable;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.network.ReadoutNetworking;
import io.github.longshou.mcyukkuri.life.UrinePuddles;
import io.github.longshou.mcyukkuri.network.BodyEffectNetworking;
import io.github.longshou.mcyukkuri.body.DeathStains;
import io.github.longshou.mcyukkuri.network.DeathStainPayload;
import io.github.longshou.mcyukkuri.network.PuddlePayload;
import io.github.longshou.mcyukkuri.interaction.InteractionDispatch;
import io.github.longshou.mcyukkuri.interaction.WheelService;
import io.github.longshou.mcyukkuri.pet.SceneReset;
import io.github.longshou.mcyukkuri.command.PlaygroundFields;
import io.github.longshou.mcyukkuri.pet.exam.ExamSession;
import io.github.longshou.mcyukkuri.pet.stage.Staging;
import io.github.longshou.mcyukkuri.play.RollingToyEntity;
import io.github.longshou.mcyukkuri.settlement.ForageGoal;
import io.github.longshou.mcyukkuri.settlement.Grazing;
import io.github.longshou.mcyukkuri.settlement.GroupMemberEvents;
import io.github.longshou.mcyukkuri.settlement.SettlementTicker;
import io.github.longshou.mcyukkuri.settlement.VillageStrays;
import io.github.longshou.mcyukkuri.settlement.ShelterIndexEvents;
import io.github.longshou.mcyukkuri.settlement.FoundShelterCleanup;
import io.github.longshou.mcyukkuri.settlement.SiteClaimer;
import io.github.longshou.mcyukkuri.shop.ShopPerformance;
import io.github.longshou.mcyukkuri.shop.ShopProtection;
import io.github.longshou.mcyukkuri.shop.ShopStaff;
import io.github.longshou.mcyukkuri.shop.ShopTrade;
import io.github.longshou.mcyukkuri.shop.ShopRegistry;
import io.github.longshou.mcyukkuri.network.ShopRowPayload;
import io.github.longshou.mcyukkuri.network.MuseumMenuPayload;
import io.github.longshou.mcyukkuri.network.PlaytestMarkPayload;
import io.github.longshou.mcyukkuri.network.ShopInfoPayload;
import io.github.longshou.mcyukkuri.interaction.HandHold;
import io.github.longshou.mcyukkuri.network.HandPayload;
import io.github.longshou.mcyukkuri.network.WheelPayload;
import io.github.longshou.mcyukkuri.network.CarrierPayload;
import io.github.longshou.mcyukkuri.network.FinderPayload;
import io.github.longshou.mcyukkuri.world.YukkuriFinder;
import io.github.longshou.mcyukkuri.status.Reactions;
import io.github.longshou.mcyukkuri.status.TraceRecorder;
import io.github.longshou.mcyukkuri.world.SearchBudgetEvents;
import java.util.function.Consumer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerWakeUpEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.minecraft.server.level.ServerLevel;
import io.github.longshou.mcyukkuri.settlement.ShelterBlockEntity;
import io.github.longshou.mcyukkuri.life.PetNestBlock;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.level.ModifyCustomSpawnersEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import io.github.longshou.mcyukkuri.human.VillageBin;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Explicit common event wiring; callback order is declared here. */
public final class CommonRegistration {
    public static void register(IEventBus modBus, Consumer<FMLCommonSetupEvent> commonSetup) {
        // The aquatic add-on: a set-down hat in water floats, the aquatic life's goal and natural spawn (the base never names them).
        HullAfloat.register();
        AquaticLife.register();
        modBus.addListener(EventPriority.NORMAL, false, EntityAttributeCreationEvent.class, HumanWorld::attributes);
        modBus.addListener(EventPriority.NORMAL, false, EntityAttributeCreationEvent.class, ModEntities::registerAttributes);

        modBus.addListener(EventPriority.NORMAL, false, RegisterSpawnPlacementsEvent.class, HumanWorld::placements);
        modBus.addListener(EventPriority.NORMAL, false, RegisterSpawnPlacementsEvent.class, ModEntities::registerSpawnPlacements);

        modBus.addListener(EventPriority.NORMAL, false, BuildCreativeModeTabContentsEvent.class, HumanWorld::creative);
        modBus.addListener(EventPriority.NORMAL, false, BuildCreativeModeTabContentsEvent.class, ModCreativeTabs::addVanillaSpawnEggs);
        modBus.addListener(EventPriority.NORMAL, false, BuildCreativeModeTabContentsEvent.class, FreezerModule::creative);

        modBus.addListener(EventPriority.NORMAL, false, FMLCommonSetupEvent.class, commonSetup);

        modBus.addListener(EventPriority.NORMAL, false, RegisterPayloadHandlersEvent.class, ReadoutNetworking::register);
        modBus.addListener(EventPriority.NORMAL, false, RegisterPayloadHandlersEvent.class, BodyEffectNetworking::register);
        modBus.addListener(EventPriority.NORMAL, false, RegisterPayloadHandlersEvent.class, PuddlePayload::register);
        modBus.addListener(EventPriority.NORMAL, false, RegisterPayloadHandlersEvent.class, DeathStainPayload::register);
        modBus.addListener(EventPriority.NORMAL, false, RegisterPayloadHandlersEvent.class, ShopRowPayload::register);
        modBus.addListener(EventPriority.NORMAL, false, RegisterPayloadHandlersEvent.class, ShopInfoPayload::register);
        modBus.addListener(EventPriority.NORMAL, false, RegisterPayloadHandlersEvent.class, MuseumMenuPayload::register);
        modBus.addListener(EventPriority.NORMAL, false, RegisterPayloadHandlersEvent.class, PlaytestMarkPayload::register);
        modBus.addListener(EventPriority.NORMAL, false, RegisterPayloadHandlersEvent.class, CarrierPayload::register);
        modBus.addListener(EventPriority.NORMAL, false, RegisterPayloadHandlersEvent.class, FinderPayload::register);
        modBus.addListener(EventPriority.NORMAL, false, RegisterPayloadHandlersEvent.class, WheelPayload::register);
        modBus.addListener(EventPriority.NORMAL, false, RegisterPayloadHandlersEvent.class, HandPayload::register);
        HandHold.hook();

        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RegisterCommandsEvent.class, YukkuriCommands::register);

        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, ServerTickEvent.Pre.class, TraceRecorder::tickPre);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Pre.class, SearchBudgetEvents::tick);

        // Preserve the constructor prefix, including the settlement ticker's position.
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, SiteClaimer::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, SettlementTicker::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ModifyCustomSpawnersEvent.class,
                event -> event.addCustomSpawner(VillageStrays::tick));
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, RelationshipCleanup::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, HouseholdEcology::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, PlaygroundTools::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, HomeClaim::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, WildEvents::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, ShedStemDrops::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, YukkuriWorldData::tickDeathHeadwear);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, ExamSession::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, PetPrivileges::expire);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, Staging::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, Grazing::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, Reactions::tickThunder);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, GroupMemberEvents::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, ShopPerformance::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, ServerTickEvent.Post.class, TraceRecorder::tickPost);

        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityJoinLevelEvent.class, Custody::joining);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityJoinLevelEvent.class, TownMarkers::joining);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityJoinLevelEvent.class, PicnicFood::joining);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityJoinLevelEvent.class, YukkuriWorldData::joining);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityJoinLevelEvent.class, CarrierItem::joining);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityJoinLevelEvent.class, FamilyData::joining);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityJoinLevelEvent.class, HouseholdEcology::joining);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityJoinLevelEvent.class, HouseholdEcology::itemJoin);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityJoinLevelEvent.class, Facilities::itemJoin);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ItemTossEvent.class, RollingToyEntity::onItemToss);
        // Restore staging before cognition mirrors the entity's saved state.
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityJoinLevelEvent.class, Staging::joining);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityJoinLevelEvent.class, GroupMemberEvents::joining);
        // A lightning strike: every yukkuri in earshot hears the thunder clap.
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityJoinLevelEvent.class, Reactions::lightning);
        // Last, after every listener that may refuse the join: a naturally spawned aquatic marisa is seated on her hat.
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, EntityJoinLevelEvent.class, AquaticLife::joined);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, EntityJoinLevelEvent.class, TraceRecorder::joined);

        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, EntityLeaveLevelEvent.class, TraceRecorder::leaving);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityLeaveLevelEvent.class, FamilyData::leaving);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityLeaveLevelEvent.class, HouseEggs::leaving);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityLeaveLevelEvent.class, HouseholdEcology::leaving);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityLeaveLevelEvent.class, GroupMemberEvents::leaving);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityLeaveLevelEvent.class, SearchBudgetEvents::leaving);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityLeaveLevelEvent.class, ShopStaff::leaving);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, net.neoforged.neoforge.event.entity.living.LivingDeathEvent.class, ShopRegistry::animalDied);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, net.neoforged.neoforge.event.tick.LevelTickEvent.Post.class, ShopRegistry::levelTick);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, net.neoforged.neoforge.event.tick.LevelTickEvent.Post.class, HumanDoors::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, net.neoforged.neoforge.event.tick.LevelTickEvent.Post.class, UrinePuddles::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, net.neoforged.neoforge.event.level.ChunkWatchEvent.Sent.class, UrinePuddles::onChunkSent);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, net.neoforged.neoforge.event.level.ChunkWatchEvent.UnWatch.class, UrinePuddles::onChunkUnwatch);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, net.neoforged.neoforge.event.level.ChunkWatchEvent.Sent.class, DeathStains::onChunkSent);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, net.neoforged.neoforge.event.level.ChunkWatchEvent.UnWatch.class, DeathStains::onChunkUnwatch);

        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityMountEvent.class, Motor::mounting);

        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LivingEntityUseItemEvent.Finish.class, HouseholdEcology::finished);

        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerWakeUpEvent.class, HouseholdEcology::woke);

        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, BlockEvent.BreakEvent.class, HouseholdEcology::broke);
        // A gate opened or a block broken out in sight or hearing of a body that searched its ground out: it searches again.
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, net.neoforged.neoforge.event.VanillaGameEvent.class, ForageGoal::wayOpened);
        // Pet beds overhang their diagonal cells too, which send no shape update: a block change there refits them.
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, BlockEvent.NeighborNotifyEvent.class,
                event -> {
                    PetNestBlock.nearbyChanged(event.getLevel(), event.getPos());
                    if(event.getLevel() instanceof ServerLevel level)ShelterBlockEntity.floorChanged(level,event.getPos());
                });
        // Pet shops: nothing is destroyed inside and stock is not handled before it is bought; first, so later handlers see the cancellation.
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, BlockEvent.BreakEvent.class, ShopProtection::broke);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, BlockEvent.EntityPlaceEvent.class, ShopProtection::placed);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, BlockEvent.FluidPlaceBlockEvent.class, ShopProtection::fluid);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, net.neoforged.neoforge.event.level.PistonEvent.Pre.class, ShopProtection::piston);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, PlayerInteractEvent.RightClickBlock.class, ShopProtection::used);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerInteractEvent.RightClickBlock.class, io.github.longshou.mcyukkuri.interaction.FoodLaying::used);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerInteractEvent.RightClickBlock.class, event -> {
            if (event.getLevel() instanceof ServerLevel server) {
                var block = server.getBlockState(event.getPos()).getBlock();
                if (block == net.minecraft.world.level.block.Blocks.BELL) {
                    io.github.longshou.mcyukkuri.life.YukkuriLife.heardBanditThreat(server, net.minecraft.world.phys.Vec3.atCenterOf(event.getPos()), event.getEntity(), 0.58, "bell");
                } else if (block == net.minecraft.world.level.block.Blocks.NOTE_BLOCK) {
                    io.github.longshou.mcyukkuri.life.YukkuriLife.heardBanditThreat(server, net.minecraft.world.phys.Vec3.atCenterOf(event.getPos()), event.getEntity(), 0.42, "note_block");
                }
            }
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, PlayerInteractEvent.EntityInteract.class, ShopProtection::touched);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, PlayerInteractEvent.EntityInteractSpecific.class, ShopProtection::touchedAt);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, AttackEntityEvent.class, ShopProtection::struck);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, net.neoforged.neoforge.event.entity.ProjectileImpactEvent.class, ShopProtection::projectile);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, net.neoforged.neoforge.event.entity.EntityInvulnerabilityCheckEvent.class, ShopProtection::looseGoods);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, LivingIncomingDamageEvent.class, ShopProtection::harmed);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, ExplosionEvent.Detonate.class, ShopProtection::exploded);

        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerInteractEvent.EntityInteract.class, HouseholdEcology::sheared);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerInteractEvent.EntityInteract.class, InteractionDispatch::spyglassScoping);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerInteractEvent.EntityInteract.class, InteractionDispatch::interact);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerInteractEvent.EntityInteract.class, Naming::nameTag);
        // A melee swing at a body frozen stiff is chisel progress; after the shop guard (HIGH) that cancels what must not be touched.
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, AttackEntityEvent.class, InteractionDispatch::chisel);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, AttackEntityEvent.class,
                io.github.longshou.mcyukkuri.perception.PersonAwareness::playerStruck);

        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerEvent.ItemCraftedEvent.class, HouseholdEcology::crafted);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerEvent.PlayerLoggedOutEvent.class, WheelService::playerLeft);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerEvent.PlayerChangedDimensionEvent.class, WheelService::playerChangedDimension);

        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerEvent.ItemSmeltedEvent.class, HouseholdEcology::smelted);

        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerTickEvent.Post.class, HouseholdEcology::purgeInventory);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerTickEvent.Post.class, ShopRegistry::playerTick);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerTickEvent.Post.class,
                YukkuriGroundNavigation::playerPassage);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, ItemEntityPickupEvent.Pre.class, ShopTrade::pickingUp);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ItemEntityPickupEvent.Pre.class, BadgeItem::pickingUp);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ItemEntityPickupEvent.Post.class, ShopTrade::pickedUp);



        // Commerce already ran at the end of YukkuriEntity.tick; carrying precedes discovery.
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityTickEvent.Post.class, WildEvents::discover);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityTickEvent.Post.class, FoundShelterCleanup::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityTickEvent.Post.class, VillageBin::residentTick);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, EntityJoinLevelEvent.class, PlaygroundFields::joining);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityTickEvent.Post.class, PlaygroundFields::tick);

        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerAboutToStartEvent.class, TownPools::append);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartingEvent.class, SceneReset::started);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartingEvent.class, ResourceWarmup::started);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartingEvent.class, ShopStaff::started);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartingEvent.class, ShopPerformance::started);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartingEvent.class, TraceRecorder::started);

        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStoppingEvent.class, TraceRecorder::stopping);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStoppingEvent.class, ExamSession::stopping);

        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStoppedEvent.class, SettlementTicker::stopped);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStoppedEvent.class, event -> { Conductor.reset(); AskLedger.server().clear(); });
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStoppedEvent.class, HomeClaim::stopped);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStoppedEvent.class, SceneReset::stopped);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStoppedEvent.class, GroupMemberEvents::stopped);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStoppedEvent.class, ShelterIndexEvents::stopped);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStoppedEvent.class, ShopStaff::stopped);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStoppedEvent.class, ShopPerformance::stopped);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStoppedEvent.class, SearchBudgetEvents::stopped);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStoppedEvent.class, WheelService::stopped);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStoppedEvent.class, YukkuriFinder::stopped);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStoppedEvent.class, FamilyData::stopped);

        // Ability data: reload before any action reads it, and let /reload swap the numbers.
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, AddReloadListenerEvent.class,
                event -> event.addListener(new AbilityTable()));
        // Desire data, the same way.
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, AddReloadListenerEvent.class,
                event -> event.addListener(new DriveWeights()));
        // Food nutrition, taste, filling, effects, and species likes.
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, AddReloadListenerEvent.class,
                event -> event.addListener(new io.github.longshou.mcyukkuri.life.FoodTable()));
        // Long-term conditions (no grades): onset/clear thresholds, dry look, and debuff ranges.
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, AddReloadListenerEvent.class,
                event -> event.addListener(new io.github.longshou.mcyukkuri.body.ConditionTable()));

        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ChunkEvent.Load.class, ShelterIndexEvents::loaded);

        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ChunkEvent.Unload.class, ShelterIndexEvents::unloaded);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TagsUpdatedEvent.class, ShelterIndexEvents::tagsUpdated);

        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LevelEvent.Unload.class, SettlementTicker::unloaded);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LevelEvent.Unload.class, GroupMemberEvents::unloaded);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LevelEvent.Unload.class, ShelterIndexEvents::unloaded);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LevelEvent.Unload.class, SearchBudgetEvents::unloaded);
    }

    private CommonRegistration() {}
}
