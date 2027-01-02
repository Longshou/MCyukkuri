package io.github.longshou.mcyukkuri.command;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.badge.BadgeItem;
import io.github.longshou.mcyukkuri.body.BodyPart;
import io.github.longshou.mcyukkuri.entity.SceneHold;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.HullProfile;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.human.HumanWorld;
import io.github.longshou.mcyukkuri.item.AccessoryItem;
import io.github.longshou.mcyukkuri.item.CarrierContents;
import io.github.longshou.mcyukkuri.item.CarrierRelease;
import io.github.longshou.mcyukkuri.interaction.CareAction;
import io.github.longshou.mcyukkuri.interaction.HandClickRules;
import io.github.longshou.mcyukkuri.interaction.WheelService;
import io.github.longshou.mcyukkuri.mind.Sweetness;
import io.github.longshou.mcyukkuri.pose.BirthWay;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.interaction.CareMenu;
import io.github.longshou.mcyukkuri.interaction.PetMenu;
import io.github.longshou.mcyukkuri.life.Consumables;
import io.github.longshou.mcyukkuri.life.PlacedDollEntity;
import io.github.longshou.mcyukkuri.play.RollingToyEntity;
import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import io.github.longshou.mcyukkuri.pet.PetLife;
import io.github.longshou.mcyukkuri.pet.PetPrivileges;
import io.github.longshou.mcyukkuri.pet.exam.ExamMenu;
import io.github.longshou.mcyukkuri.pet.exam.ExamSession;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.settlement.SettlementData;
import io.github.longshou.mcyukkuri.shop.ShopDates;
import io.github.longshou.mcyukkuri.shop.ShopMenu;
import io.github.longshou.mcyukkuri.shop.ShopStock;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.CompoundTagArgument;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.ServerAdvancementManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.SterilizationSite;
import net.minecraft.commands.CommandSource;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import com.mojang.brigadier.builder.ArgumentBuilder;
import net.neoforged.neoforge.common.util.FakePlayer;
import io.github.longshou.mcyukkuri.pet.rules.HouseRule;
import io.github.longshou.mcyukkuri.pet.rules.HumanSight;
import io.github.longshou.mcyukkuri.interaction.HandHold;
import io.github.longshou.mcyukkuri.interaction.InteractionDispatch;
import io.github.longshou.mcyukkuri.interaction.SterilizationTarget;
import io.github.longshou.mcyukkuri.interaction.WheelService;
import io.github.longshou.mcyukkuri.social.GreetingReflex;

/**
 * Operator tools of the playground (试玩场): scenario starting conditions that need code, forced field clearing and the
 * status labels. Entities are spawned by the data pack with ordinary AI; these commands only set real state.
 */
public final class ScenarioCommands {
    /**
     * Failure text for players standing near a scenario, including commands called from scheduled functions.
     */
    static void tell(ServerLevel level, Vec3 at, String text, ChatFormatting colour) {
        var message = Component.literal(text).withStyle(colour);
        for (var player : level.players()) if (player.position().distanceToSqr(at) < 96.0 * 96.0) player.sendSystemMessage(message);
    }

    private static int refused(CommandSourceStack source, Entity at, String prefix, String reason) {
        GameplayLog.world(source.getLevel(), "scenario", "refused prefix={} reason={} at={}", prefix, reason, at.blockPosition());
        tell(source.getLevel(), at.position(), "[试玩场] " + prefix + "没有成功：" + reason, ChatFormatting.RED);
        source.sendFailure(Component.literal(reason));
        return 0;
    }

    /** One real growth step at a tick the scene chooses: the body has lived to this nourishment, and its own growth rule runs now.
     *  Succeeds only when the body actually grew (a blocked box or an unchanged size fails, so a late-command retry tries again). */
    private static int grow(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var body = yukkuri(context, "target");
        if (body == null) return 0;
        float before = body.family().scale();
        boolean grew = body.family().growNow(LongArgumentType.getLong(context, "nourishment"));
        GameplayLog.event(body, "scenario", "grow nourishment={} scale={} -> {} result={}", body.family().nourishment(), before,
                body.family().scale(), grew ? "grew" : "unchanged_or_blocked");
        return grew ? 1 : 0;
    }

    /** The history a repeated departure needs: the parent already left this child ashore {@code count} departures in a row. */
    private static int lefts(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var parent = yukkuri(context, "parent");
        var child = yukkuri(context, "child");
        if (parent == null || child == null) return 0;
        int count = IntegerArgumentType.getInteger(context, "count");
        parent.family().headcount().seedLefts(child.getUUID(), count);
        GameplayLog.event(parent, "scenario", "lefts child={} count={}", child.getUUID(), count);
        return 1;
    }

    private static int certify(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var level = context.getSource().getLevel();
        // The owner takes part (calls, points, walks off), so the scripted player must already stand there.
        var owner = operator(context.getSource(), TOOL_OPERATOR_NAME);
        var candidate = yukkuri(context, "candidate");
        if (owner == null || candidate == null || !(EntityArgument.getEntity(context, "examiner") instanceof HumanNpc examiner)) return 0;
        int fee = ExamSession.fee(candidate.pet().grade().higher());
        if (fee > 0) owner.getInventory().add(new ItemStack(Items.EMERALD, fee));
        Custody.assign(candidate, owner.getUUID(), Custody.OwnerKind.PLAYER, Custody.Role.COMPANION);
        var reason = ExamSession.start(examiner, owner, candidate);
        return reason == null ? 1 : refused(context.getSource(), candidate, "认证", reason);
    }

    private static final class WitnessPlayer extends FakePlayer {
        private final PlayerAdvancements progress;

        private WitnessPlayer(ServerLevel level, GameProfile profile, String file) {
            super(level, profile);
            var server = level.getServer();
            this.progress = new PlayerAdvancements(server.getFixerUpper(), server.getPlayerList(),
                    server.getAdvancements(), server.getWorldPath(LevelResource.PLAYER_ADVANCEMENTS_DIR).resolve(file), this) {
                @Override protected void load(ServerAdvancementManager advancements) {}
            };
        }

        void chargeAttack() { attackStrengthTicker = 100; }

        @Override public PlayerAdvancements getAdvancements() { return progress; }

        @Override public OptionalInt openMenu(MenuProvider provider, Consumer<RegistryFriendlyByteBuf> data) {
            // The witness has no client. Its counter interaction still creates the real server container.
            if (!(provider.createMenu(1, getInventory(), this) instanceof ExamMenu exam)) return OptionalInt.empty();
            closeContainer();
            containerMenu = exam;
            return OptionalInt.of(exam.containerId);
        }
    }

    private static WitnessPlayer museumWitness(ServerLevel level, GameProfile profile) {
        String file = TOOL_OPERATOR.equals(profile.getId()) ? "museum-witness.json"
                : "museum-witness-" + profile.getName().replaceAll("[^A-Za-z0-9_-]", "_") + ".json";
        return new WitnessPlayer(level, profile, file);
    }

    private static int pending(CommandContext<CommandSourceStack> c, Vec3 childStand) throws CommandSyntaxException {
        var mother = yukkuri(c, "mother");
        var father = yukkuri(c, "father");
        if (mother == null || father == null) return 0;
        var level = c.getSource().getLevel();
        if (level.players().isEmpty()) {
            var owner = FakePlayerFactory.getMinecraft(level);
            for (var parent : List.of(mother, father))
                Custody.assign(parent, owner.getUUID(), Custody.OwnerKind.PLAYER, Custody.Role.COMPANION);
        }
        String reason = childStand == null ? ScenarioSetup.birth(mother, father, "pregnant")
                : ScenarioSetup.birth(mother, father, "stem", List.of(.15f));
        if (reason != null) return refused(c.getSource(), mother, "准备胎次", reason);
        var brood = mother.family().brood();
        PetPrivileges.voluntaryBrood(brood.id, mother, father);
        if (childStand != null) {
            brood.elapsed = brood.duration;
            var child = FamilyData.get(level).birth(brood, 0, level, childStand);
            if (child == null) return refused(c.getSource(), mother, "准备幼体", FamilyData.get(level).birthBlock(brood));
            child.addTag("scn");
            child.addTag("scn_child");
        }
        GameplayLog.event(mother, "scenario", "brood={} mother_grade={} father_grade={}", brood.id,
                mother.pet().effectiveGrade(), father.pet().effectiveGrade());
        return 1;
    }

    private static int spawn(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var at=BlockPosArgument.getLoadedBlockPos(c,"at");
        String reason=ScenarioSetup.spawn(c.getSource().getLevel(),at,IntegerArgumentType.getInteger(c,"count"));
        if(reason!=null){
            tell(c.getSource().getLevel(),Vec3.atCenterOf(at),"[试玩场] 自然生成没有成功："+reason,ChatFormatting.RED);
            return 0;
        }
        tell(c.getSource().getLevel(),Vec3.atCenterOf(at),"[试玩场] 水生魔理沙按自然生成的方式加入世界：水边的坐在自己放在水面的帽子上，没有水面的留在岸上（日志 [aquatic] spawn）。",ChatFormatting.GOLD);
        return 1;
    }

    private static int done(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    private static YukkuriEntity yukkuri(CommandContext<CommandSourceStack> c, String name) throws CommandSyntaxException {
        return EntityArgument.getEntity(c, name) instanceof YukkuriEntity y ? y : null;
    }

    private static BadgeGrade badgeGrade(String id) {
        return switch (id) {
            case "bronze" -> BadgeGrade.BRONZE;
            case "silver" -> BadgeGrade.SILVER;
            case "gold" -> BadgeGrade.GOLD;
            case "platinum" -> BadgeGrade.PLATINUM;
            default -> BadgeGrade.NONE;
        };
    }

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("scenario").requires(s -> s.hasPermission(2))
                .then(Commands.literal("summon").then(Commands.argument("pool", StringArgumentType.string())
                        .then(Commands.argument("pos", Vec3Argument.vec3())
                                .then(Commands.argument("nbt", CompoundTagArgument.compoundTag()).executes(c ->
                                        ScenarioSetup.summon(c.getSource(), StringArgumentType.getString(c, "pool"),
                                                Vec3Argument.getVec3(c, "pos"), CompoundTagArgument.getCompoundTag(c, "nbt")))))))
                .then(Commands.literal("vary").then(Commands.argument("target", EntityArgument.entity())
                        .then(Commands.argument("spec", CompoundTagArgument.compoundTag()).executes(c -> {
                            var body = yukkuri(c, "target");
                            return body == null ? 0 : ScenarioSetup.vary(c.getSource(), body, CompoundTagArgument.getCompoundTag(c, "spec"));
                        }))))
                .then(Commands.literal("certify").then(Commands.argument("examiner", EntityArgument.entity())
                        .then(Commands.argument("candidate", EntityArgument.entity()).executes(ScenarioCommands::certify))))
                .then(Commands.literal("pending").then(Commands.argument("mother", EntityArgument.entity())
                        .then(Commands.argument("father", EntityArgument.entity()).executes(c -> pending(c, null))
                                .then(Commands.argument("childStand", Vec3Argument.vec3()).executes(c -> pending(c, Vec3Argument.getVec3(c, "childStand")))))))
                .then(Commands.literal("tool_click").then(Commands.argument("target", EntityArgument.entity())
                        .then(Commands.argument("action", StringArgumentType.word())
                                .executes(c -> toolClick(c, null))
                                .then(Commands.argument("offhand", StringArgumentType.word())
                                        .executes(c -> toolClick(c, StringArgumentType.getString(c, "offhand")))))))
                .then(Commands.literal("stem_supply_near").then(Commands.argument("item", StringArgumentType.word())
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 16)).executes(ScenarioCommands::stemSupplyNear))))
                .then(Commands.literal("staff_tool").then(Commands.argument("staff", EntityArgument.entity())
                        .then(Commands.literal("use").then(Commands.argument("target", EntityArgument.entity())
                                .executes(c -> staffTool(c, "use"))))
                        .then(Commands.literal("release").then(Commands.argument("target", EntityArgument.entity())
                                .executes(c -> staffTool(c, "release"))))
                        .then(Commands.literal("pickup").then(Commands.argument("target", EntityArgument.entity())
                                .executes(c -> staffTool(c, "pickup"))))))
                // The mind side of one blow, without the damage (a scene that strikes for minutes would kill its subject): the same shock a wound raises.
                .then(Commands.literal("blow").requires(source -> source.hasPermission(2)).then(Commands.argument("target", EntityArgument.entity())
                        .then(Commands.argument("magnitude", IntegerArgumentType.integer(1, 20)).executes(ScenarioCommands::blow))))
                .then(Commands.literal("care_click").then(Commands.argument("target", EntityArgument.entity())
                        .then(Commands.argument("item", StringArgumentType.word()).executes(ScenarioCommands::careClick))))
                // What the server would show the observer at this pet: the wheel's mode and the keys it offers (the client cannot be driven in a smoke run).
                .then(Commands.literal("wheel_open").then(Commands.argument("target", EntityArgument.entity())
                        .executes(c -> wheelOpen(c, false))
                        .then(Commands.literal("full").executes(c -> wheelOpen(c, true)))))
                // The server half of holding the care wheel open on one pet: what the client would send while its screen is up.
                .then(Commands.literal("wheel_hold").then(Commands.argument("target", EntityArgument.entity())
                        .then(Commands.literal("on").executes(c -> wheelHold(c, true)))
                        .then(Commands.literal("off").executes(c -> wheelHold(c, false)))))
                .then(Commands.literal("leash").then(Commands.argument("target", EntityArgument.entity())
                        .executes(ScenarioCommands::leash)))
                .then(Commands.literal("unleash").then(Commands.argument("target", EntityArgument.entity())
                        .executes(ScenarioCommands::unleash)))
                .then(Commands.literal("owner_at").then(Commands.argument("target", EntityArgument.entity())
                        // in front of the pet and close enough (within four blocks) that it cannot fail to notice an owner who sees it
                        .then(Commands.literal("watch").executes(c -> ownerAt(c, 3)))
                        // as watch, but inside the pet's all-round sight: seen whichever way its head turns afterwards
                        .then(Commands.literal("near").executes(c -> ownerAt(c, 1.5, 0, true)))
                        // behind the pet's head and looking at it, within arm's call (4.5 blocks, outside the four a pet cannot miss): the owner sees it, it does not see the owner
                        .then(Commands.literal("behind").executes(c -> ownerAt(c, 4.5, 180, true)))
                        // behind the pet and looking away: the owner can only hear it
                        .then(Commands.literal("hear").executes(c -> ownerAt(c, 10, 180, false)))
                        .then(Commands.literal("away").executes(c -> ownerAt(c, 30)))
                        // in front of the pet, facing it from twelve blocks: a call to come has to carry across the yard
                        .then(Commands.literal("far").executes(c -> ownerAt(c, 12)))))
                .then(Commands.literal("observer_at").then(Commands.argument("target", EntityArgument.entity())
                        .then(Commands.literal("watch").executes(c -> observerAt(c, 2.2, 0, true, false)))))
                .then(Commands.literal("hold").then(Commands.argument("targets", EntityArgument.entities())
                        .then(Commands.literal("on").executes(c -> hold(c, true)))
                        .then(Commands.literal("off").executes(c -> hold(c, false)))))
                // A wild body's next look-around is due now (it still waits for an idle, eligible body): stages a real watch without a commanded clip.
                .then(Commands.literal("look_around").then(Commands.argument("target", EntityArgument.entity()).executes(c -> {
                    var body = yukkuri(c, "target");
                    if (body == null) return 0;
                    body.wildLook().dueNow();
                    GameplayLog.event(body, "scenario", "look around made due");
                    return 1;
                })))
                .then(Commands.literal("house_reset").executes(c -> {
                    for (var entity : c.getSource().getLevel().getAllEntities()) {
                        if (entity instanceof YukkuriEntity y && y.pet().ownedBy(TOOL_OPERATOR)) y.pet().conscience().resetRules();
                    }
                    return 1;
                }))
                .then(Commands.literal("house_rules").then(Commands.argument("target", EntityArgument.entity())
                        .then(Commands.argument("mask", IntegerArgumentType.integer(0, (1 << HouseRule.values().length) - 1))
                                .executes(ScenarioCommands::houseRules))))
                .then(Commands.literal("house_sync").then(Commands.argument("target", EntityArgument.entity())
                        .executes(ScenarioCommands::houseSync)))
                .then(attachToolOperator(Commands.literal("tool_operator").requires(source -> source.hasPermission(2)), c -> TOOL_OPERATOR_NAME)
                        .then(Commands.literal("as").then(attachToolOperator(Commands.argument("operator", StringArgumentType.word()),
                                c -> StringArgumentType.getString(c, "operator")))))
                .then(Commands.literal("shop_door_click").then(Commands.argument("door", BlockPosArgument.blockPos())
                        .then(Commands.argument("face", StringArgumentType.word()).executes(ScenarioCommands::shopDoorClick))))
                .then(Commands.literal("shop_block_click").then(Commands.argument("pos", BlockPosArgument.blockPos())
                        .executes(c -> shopBlockClick(c, BlockPosArgument.getBlockPos(c, "pos"), Direction.UP))
                        .then(Commands.argument("face", StringArgumentType.word()).executes(c ->
                                shopBlockClick(c, BlockPosArgument.getBlockPos(c, "pos"),
                                        Direction.byName(StringArgumentType.getString(c, "face")))))))
                .then(Commands.literal("shop_stock_click").then(Commands.argument("target", EntityArgument.entity())
                        .executes(ScenarioCommands::shopStockClick)))
                .then(Commands.literal("shop_rental_click").requires(source -> source.hasPermission(2))
                        .then(Commands.argument("staff", EntityArgument.entity()).executes(ScenarioCommands::shopRentalClick)))
                .then(Commands.literal("badge_lesson_click").requires(source -> source.hasPermission(2))
                        .then(Commands.argument("target", EntityArgument.entity())
                                .executes(c -> badgeButtonClick(c, PetMenu.LESSON_BUTTON))
                                .then(Commands.argument("button", IntegerArgumentType.integer(0))
                                        .executes(c -> badgeButtonClick(c, IntegerArgumentType.getInteger(c, "button"))))))
                .then(Commands.literal("exam_counter").requires(source -> source.hasPermission(2))
                        .then(Commands.literal("open").then(Commands.argument("staff", EntityArgument.entity())
                                .executes(c -> examCounterOpen(c, EntityArgument.getEntity(c, "staff")))))
                        .then(Commands.literal("certify").executes(c -> examCounterButton(c, ExamMenu.ButtonId.CERTIFY)))
                        .then(Commands.literal("reissue").executes(c -> examCounterButton(c, ExamMenu.ButtonId.REISSUE)))
                        .then(Commands.literal("close").executes(c -> examCounterButton(c, -1))))
                .then(Commands.literal("basket")
                        .then(Commands.literal("plain").executes(c -> basketHand(c, new ItemStack(ModItems.CARRIER.get()))))
                        .then(Commands.literal("fear").then(Commands.argument("target", EntityArgument.entity())
                                .then(Commands.argument("fear", IntegerArgumentType.integer(0, 100)).executes(ScenarioCommands::basketFear))))
                        .then(Commands.literal("fine").executes(c -> basketHand(c, new ItemStack(ModItems.FINE_CARRIER.get()))))
                        .then(Commands.literal("large").executes(c -> basketHand(c, new ItemStack(ModItems.LARGE_CARRIER.get()))))
                        .then(Commands.literal("frame").then(Commands.argument("frame", EntityArgument.entity())
                                .executes(ScenarioCommands::basketFrame)))
                        .then(Commands.literal("upgrade_check").executes(ScenarioCommands::basketUpgradeCheck))
                        .then(Commands.literal("spray").then(Commands.argument("target", EntityArgument.entity())
                                .executes(c -> basketClick(c, true))))
                        .then(Commands.literal("capture").then(Commands.argument("target", EntityArgument.entity())
                                .executes(c -> basketClick(c, false))))
                        .then(Commands.literal("swap_hands").executes(ScenarioCommands::basketSwapHands))
                        .then(Commands.literal("release").then(Commands.argument("floor", BlockPosArgument.blockPos())
                                .executes(ScenarioCommands::basketRelease))))
                .then(Commands.literal("chisel").then(Commands.argument("target", EntityArgument.entity())
                        .then(Commands.argument("tool", StringArgumentType.word()).executes(ScenarioCommands::chisel))))
                .then(Commands.literal("unwrap").then(Commands.argument("targets", EntityArgument.entities()).executes(c -> {
                    int count = 0;
                    for (var target : EntityArgument.getEntities(c, "targets"))
                        if (target instanceof YukkuriEntity y && y.isAlive() && y.leafSwaddle().wrapped()) {
                            y.leafSwaddle().openForCare(); count++;
                        }
                    return count;
                })))
                .then(Commands.literal("geometry").executes(c -> SceneGeometry.read(c.getSource()))
                        .then(Commands.literal("record").executes(c -> SceneGeometry.record(c.getSource()))))
                .then(Commands.literal("community").then(Commands.argument("leader", EntityArgument.entity())
                        .then(Commands.argument("members", EntityArgument.entities())
                                .executes(c -> community(c, SettlementData.Kind.FOREST))
                                .then(Commands.literal("bandits").executes(c -> community(c, SettlementData.Kind.BANDITS))))))
                .then(Commands.literal("grow").then(Commands.argument("target", EntityArgument.entity())
                        .then(Commands.argument("nourishment", LongArgumentType.longArg(0)).executes(ScenarioCommands::grow))))
                .then(Commands.literal("lefts").then(Commands.argument("parent", EntityArgument.entity())
                        .then(Commands.argument("child", EntityArgument.entity())
                                .then(Commands.argument("count", IntegerArgumentType.integer(0)).executes(ScenarioCommands::lefts)))))
                .then(Commands.literal("push").then(Commands.argument("target", EntityArgument.entity())
                        .then(Commands.argument("dx", DoubleArgumentType.doubleArg())
                                .then(Commands.argument("dz", DoubleArgumentType.doubleArg()).executes(c -> {
                                    var body = yukkuri(c, "target");
                                    if (body == null) return 0;
                                    body.nudge(DoubleArgumentType.getDouble(c, "dx"), DoubleArgumentType.getDouble(c, "dz"));
                                    return 1;
                                })))))
                .then(Commands.literal("wound").then(Commands.argument("targets", EntityArgument.entities()).executes(c -> {
                    // A real, small injury: lost health plus a mild non-leaking dent on the skin (a generic hit leaves no wound).
                    int count = 0;
                    for (var entity : EntityArgument.getEntities(c, "targets"))
                        if (entity instanceof YukkuriEntity y && y.isAlive()) {
                            y.hurt(y.level().damageSources().generic(), 4f);
                            if (y.body().woundAt(BodyPart.FRONT, "dent", 1)) count++;
                        }
                    return count;
                })))
                .then(Commands.literal("bond").then(Commands.argument("first", EntityArgument.entity())
                        .then(Commands.argument("second", EntityArgument.entity()).executes(c -> {
                            var first = yukkuri(c, "first"); var second = yukkuri(c, "second");
                            if (first == null || second == null || first.level() != second.level()) return 0;
                            ScenarioSetup.bond(first, second);
                            return 1;
                        }))))
                .then(Commands.literal("relate").then(Commands.argument("first", EntityArgument.entity())
                        .then(Commands.argument("second", EntityArgument.entity())
                                .then(Commands.argument("delta", IntegerArgumentType.integer()).executes(c -> {
                                    var first = yukkuri(c, "first"); var second = yukkuri(c, "second");
                                    if (first == null || second == null || first.level() != second.level()) return 0;
                                    ScenarioSetup.relate(first, second, IntegerArgumentType.getInteger(c, "delta"));
                                    return 1;
                                })))))
                .then(Commands.literal("tidy_box").then(Commands.argument("target", EntityArgument.entity())
                        .then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(c -> {
                            var pet = yukkuri(c, "target");
                            if (pet == null) return 0;
                            pet.pet().care().tidying().shown(BlockPosArgument.getLoadedBlockPos(c, "pos"));
                            return 1;
                        }))))
                .then(Commands.literal("sumo").then(Commands.argument("first", EntityArgument.entity())
                        .then(Commands.argument("second", EntityArgument.entity()).executes(c -> {
                            var first = yukkuri(c, "first"); var second = yukkuri(c, "second");
                            if (first == null || second == null) return 0;
                            return first.groupInteraction().challenge(second) ? done(c.getSource(), "相扑已开始，会按正常规则继续。")
                                    : refused(c.getSource(), first, "发起相扑", "双方要清醒、成年、相识、相距四格内，且各自在干燥空地上。");
                        }))))
                .then(Commands.literal("badge").then(Commands.argument("target", EntityArgument.entity())
                        .then(Commands.argument("grade", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[]{"bronze", "silver", "gold", "platinum"}, b))
                                .then(Commands.argument("detached", BoolArgumentType.bool()).executes(c -> {
                                    var target = yukkuri(c, "target");
                                    if (target == null) return 0;
                                    var grade = badgeGrade(StringArgumentType.getString(c, "grade"));
                                    if (grade == BadgeGrade.NONE) return refused(c.getSource(), target, "签发徽章", "等级只能是 bronze、silver、gold 或 platinum。");
                                    boolean detached = BoolArgumentType.getBool(c, "detached");
                                    var holder = detached ? c.getSource().getPlayerOrException() : c.getSource().getEntityOrException();
                                    if (!target.pet().ownedBy(holder.getUUID()))
                                        return refused(c.getSource(), target, "签发徽章", "只能给自己的宠物签发令牌。");
                                    target.pet().issue(grade, 3, holder.getUUID());
                                    if (holder instanceof Player player && detached) {
                                        // The domain API creates the token from this individual's current UUID and serial; never handcraft its data.
                                        if (target.pet().reissueToken(player) == PetLife.Delivery.REFUSED)
                                            return refused(c.getSource(), target, "签发徽章", "请腾出一个物品栏空位。");
                                    }
                                    return done(c.getSource(), detached ? "已签发该个体的真实徽章令牌。" : "已签发并佩戴真实徽章。");
                                })))))
                .then(Commands.literal("date").then(Commands.argument("keeper", EntityArgument.entity())
                        .then(Commands.argument("animal", EntityArgument.entity()).executes(c -> {
                            var keeperEntity = EntityArgument.getEntity(c, "keeper"); var pet = yukkuri(c, "animal");
                            if (!(keeperEntity instanceof HumanNpc keeper) || pet == null || keeper.level() != pet.level() || pet.pet().owner() == null) return 0;
                            if (keeper.job() != HumanNpc.Job.SHOPKEEPER)
                                return refused(c.getSource(), keeper, "登记相亲", "中介必须是店员。");
                            // The fee is not taken here: this is the paid request as it stands a game day after payment.
                            if (!ShopDates.book(keeper, pet.pet().owner(), pet, pet.level().getGameTime() - ShopStock.DAY))
                                return refused(c.getSource(), keeper, "登记相亲", "店方未登记或这只已预约。");
                            return done(c.getSource(), "已登记一份已满一个游戏日的相亲预约；中介会带来约会对象。");
                        }))))
                .then(Commands.literal("mate").then(Commands.argument("first", EntityArgument.entity())
                        .then(Commands.argument("second", EntityArgument.entity()).executes(c -> {
                            var first = yukkuri(c, "first"); var second = yukkuri(c, "second");
                            if (first == null || second == null) return 0;
                            return first.family().introduce(second) ? 1 : refused(c.getSource(), first, "结为伴侣", "双方要是成年、同一维度、未亲缘相连，且没有别的伴侣。");
                        }))))
                .then(Commands.literal("aftermath").then(Commands.argument("victim", EntityArgument.entity())
                        .then(Commands.argument("source", EntityArgument.entity()).executes(c -> aftermath(c,0))
                                .then(Commands.argument("litter", IntegerArgumentType.integer(1,5))
                                        .executes(c -> aftermath(c,IntegerArgumentType.getInteger(c,"litter")))))))
                .then(Commands.literal("kin").then(Commands.argument("parent", EntityArgument.entity())
                        .then(Commands.argument("child", EntityArgument.entity())
                                .then(Commands.argument("newborn", BoolArgumentType.bool()).executes(c -> {
                                    var parent = yukkuri(c, "parent"); var child = yukkuri(c, "child");
                                    if (parent == null || child == null) return 0;
                                    String reason = ScenarioSetup.kin(parent, child, BoolArgumentType.getBool(c, "newborn"));
                                    return reason == null ? 1 : refused(c.getSource(), parent, "建立亲子", reason);
                                })))))
                .then(Commands.literal("burrow").then(Commands.argument("mouth", BlockPosArgument.blockPos())
                        .then(Commands.argument("direction", StringArgumentType.word())
                                .then(Commands.argument("cells", IntegerArgumentType.integer(5, 20)).executes(c -> {
                                    var mouth = BlockPosArgument.getLoadedBlockPos(c, "mouth");
                                    String reason = ScenarioSetup.burrow(c.getSource().getLevel(), mouth,
                                            StringArgumentType.getString(c, "direction"), IntegerArgumentType.getInteger(c, "cells"));
                                    if (reason != null) {
                                        c.getSource().sendFailure(Component.literal(reason));
                                        return 0;
                                    }
                                    return 1;
                                })))))
                .then(Commands.literal("home").then(Commands.argument("actor", EntityArgument.entity())
                        .then(Commands.argument("home", BlockPosArgument.blockPos()).executes(c -> {
                            var actor = yukkuri(c, "actor");
                            if (actor == null) return 0;
                            if (!ScenarioSetup.home(actor, BlockPosArgument.getLoadedBlockPos(c, "home")))
                                return refused(c.getSource(), actor, "指定窝位", actor.getName().getString() + " 没能认下这个窝：窝位要有顶、够得着、没被别人占着。");
                            return 1;
                        }))))
                .then(Commands.literal("forage_out").then(Commands.argument("actor", EntityArgument.entity()).executes(c -> {
                    var actor = yukkuri(c, "actor");
                    if (actor == null) return 0;
                    return actor.forageTrip().startAtMeadow() ? 1
                            : refused(c.getSource(), actor, "开始外出采草", "成体要有可用的洞穴、站在洞外干地上，且尚未开始外出。");
                })))
                .then(Commands.literal("twigs").then(Commands.argument("actor", EntityArgument.entity())
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 3)).executes(c -> {
                            var actor = yukkuri(c, "actor");
                            if (actor == null) return 0;
                            int put = ScenarioSetup.twigs(actor, IntegerArgumentType.getInteger(c, "count"));
                            return put < 0 ? refused(c.getSource(), actor, "备枝条", actor.getName().getString() + " 还没有认下洞穴。") : put;
                        }))))
                .then(Commands.literal("collapse").then(Commands.argument("actor", EntityArgument.entity()).executes(c -> {
                    var actor = yukkuri(c, "actor");
                    if (actor == null) return 0;
                    return ScenarioSetup.collapse(actor) ? 1 : refused(c.getSource(), actor, "洞穴坍塌", actor.getName().getString() + " 的洞穴不能坍塌（至少三名住户）。");
                })))
                .then(Commands.literal("eggs").then(Commands.argument("mother", EntityArgument.entity())
                        .then(Commands.argument("father", EntityArgument.entity()).executes(c -> {
                            var mother = yukkuri(c, "mother"); var father = yukkuri(c, "father");
                            if (mother == null || father == null) return 0;
                            String reason = ScenarioSetup.eggs(mother, father);
                            if (reason != null) return refused(c.getSource(), mother, "产卵场景", reason);
                            tell(c.getSource().getLevel(), mother.position(), "[试玩场] 真实胎次与窝中卵位已建立，照护与迁卵按普通规则进行。", ChatFormatting.GOLD);
                            return 1;
                        }))))
                // How her coming live birth looks, in place of the drawn one.
                .then(Commands.literal("birth_way").then(Commands.argument("mother", EntityArgument.entity())
                        .then(Commands.argument("way", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[]{BirthWay.PARTED.id, BirthWay.SQUEEZED.id}, b))
                                .executes(c -> {
                                    var mother = yukkuri(c, "mother");
                                    if (mother == null) return 0;
                                    if (mother.family().brood() == null) return refused(c.getSource(), mother, "胎生样子", "没有胎次");
                                    mother.family().brood().way = BirthWay.byId(StringArgumentType.getString(c, "way"));
                                    FamilyData.get(c.getSource().getLevel()).setDirty();
                                    return 1;
                                }))))
                .then(Commands.literal("birth").then(Commands.argument("mother", EntityArgument.entity())
                        .then(Commands.argument("father", EntityArgument.entity())
                                .then(Commands.argument("outcome", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[]{"natural", "caught", "stem", "near_term", "pregnant"}, b))
                                        .executes(c -> {
                                            var mother = yukkuri(c, "mother"); var father = yukkuri(c, "father");
                                            if (mother == null || father == null) return 0;
                                            String outcome = StringArgumentType.getString(c, "outcome");
                                            String reason = ScenarioSetup.birth(mother, father, outcome);
                                            if (reason != null) return refused(c.getSource(), mother, "接生场景", reason);
                                            tell(c.getSource().getLevel(), mother.position(), "[试玩场] 母油已怀上真实胎次（" + outcome
                                                    + "）；接下来的出生、接生和照护由普通规则发生。", ChatFormatting.GOLD);
                                            return 1;
                                        })
                                        .then(Commands.argument("sizes", StringArgumentType.string()).executes(c -> {
                                            var mother=yukkuri(c,"mother");var father=yukkuri(c,"father");
                                            if(mother==null||father==null)return 0;
                                            List<Float> sizes;
                                            try { sizes=Arrays.stream(StringArgumentType.getString(c,"sizes").split(",")).map(Float::valueOf).toList(); }
                                            catch(NumberFormatException ex){return refused(c.getSource(),mother,"接生场景","体型须用逗号分隔。");}
                                            String reason=ScenarioSetup.birth(mother,father,StringArgumentType.getString(c,"outcome"),sizes);
                                            if(reason!=null)return refused(c.getSource(),mother,"接生场景",reason);
                                            tell(c.getSource().getLevel(),mother.position(),"[试玩场] 已建立指定出生体型的真实胎次："+sizes,ChatFormatting.GOLD);
                                            return 1;
                                        }))))))
                .then(Commands.literal("shake").requires(s -> s.hasPermission(2)).then(Commands.argument("hat", EntityArgument.entity()).executes(c -> {
                    var entity = EntityArgument.getEntity(c, "hat");
                    if (!(entity instanceof PlacedHatEntity hat)) return refused(c.getSource(), entity, "摇帽", "not_a_hat");
                    var player = FakePlayerFactory.getMinecraft(c.getSource().getLevel());
                    player.setPos(hat.getX() + hat.getBbWidth() / 2 + 1, hat.getY(), hat.getZ());
                    return hat.behavior().shake(hat, player) ? 1 : 0;
                })))
                // A player's left-click on the hat itself, without a client to aim it: the hit boundary only.
                .then(Commands.literal("hit").requires(s -> s.hasPermission(2)).then(Commands.argument("hat", EntityArgument.entity()).executes(c -> {
                    var entity = EntityArgument.getEntity(c, "hat");
                    if (!(entity instanceof PlacedHatEntity hat)) return refused(c.getSource(), entity, "打帽", "not_a_hat");
                    var level = c.getSource().getLevel();
                    var player = FakePlayerFactory.getMinecraft(level);
                    player.setPos(hat.getX() + hat.getBbWidth() / 2 + 1, hat.getY(), hat.getZ());
                    return hat.hurt(level.damageSources().playerAttack(player), 1) ? 1 : 0;
                })))
                .then(Commands.literal("afloat").then(Commands.argument("owner", EntityArgument.entity())
                        .then(Commands.argument("water", Vec3Argument.vec3())
                                .then(Commands.argument("aboard", BoolArgumentType.bool()).executes(c -> afloat(c, List.of(), 0, false, false, 0))
                                        .then(Commands.argument("crew", EntityArgument.entities())
                                                .executes(c -> afloat(c, EntityArgument.getEntities(c, "crew"), 0, false, false, 0))
                                                .then(Commands.argument("food", IntegerArgumentType.integer(0, 8))
                                                        .executes(c -> afloat(c, EntityArgument.getEntities(c, "crew"), IntegerArgumentType.getInteger(c, "food"), false, false, 0))
                                                        .then(Commands.literal("middle").executes(c -> afloat(c, EntityArgument.getEntities(c, "crew"),
                                                                IntegerArgumentType.getInteger(c, "food"), true, false, 0)))
                                                        .then(Commands.literal("stick").executes(c -> afloat(c, EntityArgument.getEntities(c, "crew"),
                                                                IntegerArgumentType.getInteger(c, "food"), false, true, 0))
                                                                .then(Commands.argument("facing", FloatArgumentType.floatArg(-180, 180)).executes(c -> afloat(c,
                                                                        EntityArgument.getEntities(c, "crew"), IntegerArgumentType.getInteger(c, "food"),
                                                                        false, true, FloatArgumentType.getFloat(c, "facing")))))))))))
                .then(Commands.literal("spawn").then(Commands.argument("at", BlockPosArgument.blockPos())
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 8)).executes(ScenarioCommands::spawn))))
                .then(Commands.literal("independence").then(Commands.argument("parent", EntityArgument.entity())
                        .then(Commands.argument("teen", EntityArgument.entity())
                                .then(Commands.argument("home", BlockPosArgument.blockPos()).executes(c -> {
                                    var parent = yukkuri(c, "parent"); var teen = yukkuri(c, "teen");
                                    if (parent == null || teen == null) return 0;
                                    String reason = ScenarioSetup.independence(parent, teen, BlockPosArgument.getLoadedBlockPos(c, "home"));
                                    if (reason != null) return refused(c.getSource(), parent, "独立场景", reason);
                                    tell(c.getSource().getLevel(), parent.position(), "[试玩场] 亚成已准备独立：下一个白天机会离巢（亲油在近旁会先告别），之后自己找洞或挖穴（可用倍速）。",
                                            ChatFormatting.GOLD);
                                    return 1;
                                })))));
    }

    /** The smoke operator uses normal held-item dispatch with a real stack. */
    private static final String TOOL_OPERATOR_NAME = "MuseumOperator";
    private static final UUID TOOL_OPERATOR = UUID.fromString("2d4c7192-2a6d-4da4-9f94-c82721b9de87");

    private static UUID operatorId(String name) {
        return TOOL_OPERATOR_NAME.equals(name) ? TOOL_OPERATOR
                : UUID.nameUUIDFromBytes(("mcyukkuri:tool_operator:" + name).getBytes(StandardCharsets.UTF_8));
    }

    private static ServerPlayer operator(CommandSourceStack source, String name) {
        return source.getEntity() == null && source.getLevel().getPlayerByUUID(operatorId(name)) instanceof ServerPlayer player ? player : null;
    }

    private static <B extends ArgumentBuilder<CommandSourceStack, B>> B attachToolOperator(
            B root, Function<CommandContext<CommandSourceStack>, String> name) {
        return root
                .then(Commands.literal("enter").executes(c -> toolOperator(c.getSource(), name.apply(c), true)))
                .then(Commands.literal("move").executes(c -> moveToolOperator(c.getSource(), name.apply(c), false)))
                .then(Commands.literal("step").executes(c -> moveToolOperator(c.getSource(), name.apply(c), true)))
                .then(Commands.literal("look").then(Commands.argument("target", EntityArgument.entity())
                        .executes(c -> lookAtTarget(c, name.apply(c)))
                        .then(Commands.argument("other", EntityArgument.entity())
                                .executes(c -> lookAtPair(c, name.apply(c))))))
                .then(Commands.literal("look_pos").executes(c -> aimToolOperator(c, name.apply(c), c.getSource().getPosition())))
                .then(Commands.literal("select").then(Commands.argument("slot", IntegerArgumentType.integer(0, 8))
                        .executes(c -> selectToolOperatorSlot(c, name.apply(c)))))
                .then(Commands.literal("pick_up").then(Commands.argument("item", EntityArgument.entity())
                        .executes(c -> toolOperatorPickup(c, name.apply(c)))))
                .then(Commands.literal("drop").executes(c -> toolOperatorDrop(c, name.apply(c))))
                .then(Commands.literal("sneak").then(Commands.argument("on", BoolArgumentType.bool())
                        .executes(c -> toolOperatorSneak(c, name.apply(c)))))
                .then(Commands.literal("sprint").then(Commands.argument("on", BoolArgumentType.bool())
                        .executes(c -> toolOperatorSprint(c, name.apply(c)))))
                .then(Commands.literal("mode").then(Commands.argument("gamemode", StringArgumentType.word())
                        .executes(c -> toolOperatorMode(c, name.apply(c)))))
                .then(Commands.literal("give").then(Commands.argument("item", StringArgumentType.string())
                        .executes(c -> toolOperatorGive(c, name.apply(c), 1))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 64))
                                .executes(c -> toolOperatorGive(c, name.apply(c), IntegerArgumentType.getInteger(c, "count"))))))
                .then(Commands.literal("clear_hand").executes(c -> toolOperatorClearHand(c, name.apply(c))))
                .then(Commands.literal("attack").then(Commands.argument("target", EntityArgument.entity())
                        .executes(c -> toolOperatorAttack(c, name.apply(c)))))
                .then(Commands.literal("use_on").then(Commands.argument("target", EntityArgument.entity())
                        .executes(c -> toolOperatorUseOn(c, name.apply(c)))))
                .then(Commands.literal("release").then(Commands.argument("floor", BlockPosArgument.blockPos())
                        .executes(c -> toolOperatorRelease(c, name.apply(c)))))
                .then(Commands.literal("shout").then(Commands.argument("target", EntityArgument.entity())
                        .executes(c -> toolOperatorShout(c, name.apply(c)))))
                .then(Commands.literal("hail").executes(c -> toolOperatorHail(c, name.apply(c))))
                .then(Commands.literal("action").then(Commands.argument("care", StringArgumentType.word())
                        .then(Commands.argument("target", EntityArgument.entity())
                                .executes(c -> toolOperatorAction(c, name.apply(c))))))
                .then(Commands.literal("break").then(Commands.argument("pos", BlockPosArgument.blockPos())
                        .executes(c -> toolOperatorBreak(c, name.apply(c)))))
                .then(Commands.literal("leave").executes(c -> toolOperator(c.getSource(), name.apply(c), false)));
    }

    private static int toolOperator(CommandSourceStack source, String name, boolean enter) {
        var level = source.getLevel();
        // The hidden capture client observes the same scripted interactions as headless smoke.
        boolean capture = level.getServer().isSingleplayer() && Boolean.getBoolean("mcyukkuri.capture");
        if (source.getEntity() != null || !capture && level.players().stream().anyMatch(player -> !player.isFakePlayer())) return 0;
        UUID id = operatorId(name);
        var current = level.getPlayerByUUID(id);
        if (OperatorHands.firstPerson() && level.getServer().getPlayerList().getPlayer(id) instanceof ServerPlayer self) {
            // Filmed through its own eyes, the owner is the player at the screen: it steps into the scene and stays when the script lets it go.
            if (!enter) return 1;
            self.setGameMode(GameType.CREATIVE);
            self.getInventory().clearContent(); // the playground's own book would open with every right click
            self.getAbilities().flying = false;
            self.onUpdateAbilities();
            self.connection.teleport(source.getPosition().x, source.getPosition().y, source.getPosition().z, self.getYRot(), self.getXRot());
            return 1;
        }
        if (!enter) {
            if (!(current instanceof FakePlayer player)) return 0;
            level.removePlayerImmediately(player, Entity.RemovalReason.UNLOADED_WITH_PLAYER);
            if (capture) for (ServerPlayer viewer : level.getServer().getPlayerList().getPlayers())
                viewer.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(id)));
            return 1;
        }
        if (current != null) return 0;
        var player = museumWitness(level, new GameProfile(id, name));
        player.setPos(source.getPosition());
        // The client spawns another player only once its player info has arrived; the capture client must see the scripted owner.
        if (capture) {
            var info = new ClientboundPlayerInfoUpdatePacket(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER, player);
            for (ServerPlayer viewer : level.getServer().getPlayerList().getPlayers()) viewer.connection.send(info);
        }
        level.addNewPlayer(player);
        return level.getPlayerByUUID(id) == player ? 1 : 0;
    }

    private static int moveToolOperator(CommandSourceStack source, String name, boolean step) {
        var player = operator(source, name);
        if (player == null) return 0;
        Vec3 next = source.getPosition();
        if (step) {
            player.xo = player.getX();
            player.yo = player.getY();
            player.zo = player.getZ();
            Vec3 delta = next.subtract(player.position());
            player.setDeltaMovement(delta);
            // Server-side movement checks (e.g. tickSleepApproach) read Player.getKnownMovement(), not deltaMovement.
            player.setKnownMovement(delta);
        } else {
            player.setKnownMovement(Vec3.ZERO);
        }
        player.setPos(next);
        OperatorHands.placed(player);
        return 1;
    }

    /** Aim the smoke operator at {@code target}'s eyes from its own eyes. Vanilla {@code tp ... facing entity ... eyes} pivots the pitch at
     *  the teleported feet, so it looks level or up at a low nearby yukkuri instead of down at it. */
    private static int lookAtTarget(CommandContext<CommandSourceStack> context, String name) throws CommandSyntaxException {
        var target = EntityArgument.getEntity(context, "target");
        return aimToolOperator(context, name, target.getEyePosition());
    }

    /** Aim the smoke operator at the midpoint of two targets' eyes: a watcher keeping a parent and its child in view together. */
    private static int lookAtPair(CommandContext<CommandSourceStack> context, String name) throws CommandSyntaxException {
        var first = EntityArgument.getEntity(context, "target");
        var other = EntityArgument.getEntity(context, "other");
        return aimToolOperator(context, name, first.getEyePosition().add(other.getEyePosition()).scale(.5));
    }

    private static int aimToolOperator(CommandContext<CommandSourceStack> context, String name, Vec3 point) {
        var player = operator(context.getSource(), name);
        if (player == null) return 0;
        player.lookAt(EntityAnchorArgument.Anchor.EYES, point);
        return 1;
    }

    private static int community(CommandContext<CommandSourceStack> c, SettlementData.Kind kind) throws CommandSyntaxException {
        var leader = yukkuri(c, "leader");
        if (leader == null) return 0;
        var members = EntityArgument.getEntities(c, "members").stream().filter(YukkuriEntity.class::isInstance).map(YukkuriEntity.class::cast).toList();
        return ScenarioSetup.community(leader, members, BlockPos.containing(c.getSource().getPosition()), kind);
    }

    private static int ownerAt(CommandContext<CommandSourceStack> c, int distance) throws CommandSyntaxException {
        return ownerAt(c, distance, 0, true);
    }

    /** The observer {@code distance} blocks from the pet, {@code turn} degrees round from where its head points; it faces the pet, or away from it. */
    private static int ownerAt(CommandContext<CommandSourceStack> c, double distance, float turn, boolean facing) throws CommandSyntaxException {
        return observerAt(c, distance, turn, facing, true);
    }

    /** Straight behind, then 45 and 60 degrees to either side of it: still out of even a timid pet's 110-degree view cone. */
    private static final float[] BEHIND = {0, (float) Math.PI / 4, -(float) Math.PI / 4, (float) Math.PI / 3, -(float) Math.PI / 3};
    /** Straight ahead, then half a right angle to either side of it, still in the pet's own view; only then its sides and its back. */
    private static final float[] BEFORE = {0, (float) Math.PI / 4, -(float) Math.PI / 4, (float) Math.PI / 2, -(float) Math.PI / 2, (float) Math.PI};

    /** The same stand for the observer; {@code claim}: it becomes the body's owner (as the owner's scenes need), else it stays a stranger to it. */
    private static int observerAt(CommandContext<CommandSourceStack> c, double distance, float turn, boolean facing, boolean claim) throws CommandSyntaxException {
        var level = c.getSource().getLevel();
        var pet = yukkuri(c, "target");
        if (pet == null || c.getSource().getEntity() != null || !(level.getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer owner)) return 0;
        if (claim && !pet.pet().owned(owner)) Custody.assign(pet, owner.getUUID(), Custody.OwnerKind.PLAYER, Custody.Role.COMPANION);
        var forward = Vec3.directionFromRotation(0, pet.getYHeadRot() + turn);
        boolean direct = turn == 0 && facing && distance <= 4;
        double[] rings = direct ? new double[]{distance, Math.min(distance, 1.5)}
                : facing ? new double[]{distance} : new double[]{distance, distance * .7, distance * .5};
        var previous = owner.position();
        float oldYaw = owner.getYRot(), oldPitch = owner.getXRot();
        for (float side : turn == 0 ? BEFORE : BEHIND) {
            for (double ring : rings) {
                var ahead = forward.scale(ring);
                owner.setPos(pet.position().add(ahead.yRot(side)));
                owner.lookAt(EntityAnchorArgument.Anchor.EYES, facing ? pet.getEyePosition() : owner.getEyePosition().add(ahead));
                // One who turns away to listen needs the clear line as well: every wall between them halves the sound. So does one who stands
                // behind the pet to scold it: a post across the line refuses the hand.
                boolean sees = HumanSight.sees(owner, pet) == facing && (facing && !direct && turn == 0 || owner.hasLineOfSight(pet));
                if (distance > 16 && facing || level.noCollision(owner) && sees) {
                    OperatorHands.placed(owner);
                    return 1;
                }
            }
        }
        owner.setPos(previous);
        owner.setYRot(oldYaw);
        owner.setXRot(oldPitch);
        return 0;
    }

    /** Height of each held mob at the hold tick, so the release can log how far it fell while held (a body hanging in the air would show 0 and not on a support). */
    private static final Map<Mob, Double> HELD_FROM = new WeakHashMap<>();

    /**
     * Scene start hold: the player is shown the first beat only once in position. The mod's own bodies are only tagged (see {@link SceneHold}:
     * no decision starts, physics keep running). A vanilla mob cannot take that, so it becomes NoAI only once it rests on the ground or in
     * water, else it is left free; its pile-up of velocity is dropped at release. A mob that was already NoAI on purpose is never touched,
     * so release returns only what `on` held.
     */
    private static int hold(CommandContext<CommandSourceStack> c, boolean on) throws CommandSyntaxException {
        int changed = 0;
        for (var entity : EntityArgument.getOptionalEntities(c, "targets")) {
            if (!(entity instanceof Mob mob)) continue;
            boolean own = mob instanceof YukkuriEntity || mob instanceof HumanNpc;
            if (on) {
                if (mob.isNoAi() || SceneHold.held(mob) || !own && !mob.onGround() && !mob.isInWaterOrBubble()) continue;
                if (!own) mob.setNoAi(true);
                mob.addTag(SceneHold.TAG);
                HELD_FROM.put(mob, mob.getY());
            } else {
                if (!SceneHold.held(mob)) continue;
                var from = HELD_FROM.remove(mob);
                GameplayLog.event(mob, "scenario", "hold released fell={} on_ground={} in_water={}",
                        from == null ? 0 : Math.round((from - mob.getY()) * 100) / 100.0, mob.onGround(), mob.isInWaterOrBubble());
                if (!own) { mob.setNoAi(false); mob.setDeltaMovement(Vec3.ZERO); }
                mob.removeTag(SceneHold.TAG);
                if (mob instanceof HumanNpc npc) npc.restBeforeNextStroll();
            }
            changed++;
        }
        GameplayLog.world(c.getSource().getLevel(), "scenario", "hold {} mobs={}", on ? "on" : "off", changed);
        return changed;
    }

    private static int houseRules(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var pet = yukkuri(c, "target");
        if (pet == null || !(pet.pet().presentOwner() instanceof ServerPlayer owner) || !owner.getUUID().equals(TOOL_OPERATOR)) return 0;
        owner.lookAt(EntityAnchorArgument.Anchor.EYES, pet.getEyePosition());
        var conscience = pet.pet().conscience();
        int changed = conscience.ruleMask() ^ IntegerArgumentType.getInteger(c, "mask");
        for (var rule : HouseRule.values()) {
            if ((changed & rule.bit()) != 0) conscience.toggle(owner, rule);
        }
        conscience.tell(owner);
        return conscience.told() ? 1 : 0;
    }

    private static int houseSync(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var pet = yukkuri(c, "target");
        if (pet == null || !(pet.pet().presentOwner() instanceof ServerPlayer owner) || !owner.getUUID().equals(TOOL_OPERATOR)) return 0;
        owner.lookAt(EntityAnchorArgument.Anchor.EYES, pet.getEyePosition());
        return pet.pet().conscience().syncNearby(owner);
    }

    private static int selectToolOperatorSlot(CommandContext<CommandSourceStack> c, String name) {
        var player = operator(c.getSource(), name);
        if (player == null) return 0;
        player.getInventory().selected = IntegerArgumentType.getInteger(c, "slot");
        return 1;
    }

    private static int toolOperatorPickup(CommandContext<CommandSourceStack> c, String name) throws CommandSyntaxException {
        var player = operator(c.getSource(), name);
        if (player == null) return 0;
        var target = EntityArgument.getEntity(c, "item");
        if (player.distanceToSqr(target) > 1) return 0;
        if (target instanceof PlacedDollEntity doll) return doll.take(player) ? 1 : 0;
        if (target instanceof RollingToyEntity toy) return toy.take(player) ? 1 : 0;
        if (!(target instanceof ItemEntity item)) return 0;
        item.playerTouch(player);
        return item.isRemoved() ? 1 : 0;
    }

    /** The scripted visitor lets go of everything it holds through the vanilla drop path, so the items stay in the world. */
    private static int toolOperatorDrop(CommandContext<CommandSourceStack> c, String name) {
        var player = operator(c.getSource(), name);
        if (player == null) return 0;
        int dropped = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.isEmpty()) continue;
            player.drop(stack.copy(), false);
            player.getInventory().setItem(slot, ItemStack.EMPTY);
            dropped++;
        }
        return dropped;
    }

    /** The operator holds or lets go of the sneak key, as a player sneaking at a heap would. */
    private static int toolOperatorSneak(CommandContext<CommandSourceStack> c, String name) {
        var player = operator(c.getSource(), name);
        if (player == null) return 0;
        boolean on = BoolArgumentType.getBool(c, "on");
        player.setShiftKeyDown(on);
        player.setPose(on ? Pose.CROUCHING : Pose.STANDING);
        return 1;
    }

    private static int toolOperatorSprint(CommandContext<CommandSourceStack> c, String name) {
        var player = operator(c.getSource(), name);
        if (player == null) return 0;
        boolean on = BoolArgumentType.getBool(c, "on");
        player.setSprinting(on);
        if (!on) player.setKnownMovement(Vec3.ZERO);
        return 1;
    }

    private static int toolOperatorMode(CommandContext<CommandSourceStack> c, String name) {
        var player = operator(c.getSource(), name);
        var mode = GameType.byName(StringArgumentType.getString(c, "gamemode"), null);
        if (player == null || mode == null) return 0;
        player.gameMode.changeGameModeForPlayer(mode);
        return 1;
    }

    private static int toolOperatorGive(CommandContext<CommandSourceStack> c, String name, int count) {
        var player = operator(c.getSource(), name);
        var id = ResourceLocation.tryParse(StringArgumentType.getString(c, "item"));
        var item = id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        if (player == null || item == null) return 0;
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item, count));
        return 1;
    }

    private static int toolOperatorClearHand(CommandContext<CommandSourceStack> c, String name) {
        var player = operator(c.getSource(), name);
        if (player == null) return 0;
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        return 1;
    }

    /** A real melee swing by this operator with a recovered cooldown (a FakePlayer's ticker never runs). */
    private static int toolOperatorAttack(CommandContext<CommandSourceStack> c, String name) throws CommandSyntaxException {
        var player = operator(c.getSource(), name);
        if (player == null) return 0;
        var target = EntityArgument.getEntity(c, "target");
        player.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
        if (player instanceof WitnessPlayer witness) witness.chargeAttack();
        player.attack(target);
        return 1;
    }

    private static int toolOperatorUseOn(CommandContext<CommandSourceStack> c, String name) throws CommandSyntaxException {
        var player = operator(c.getSource(), name);
        if (player == null) return 0;
        var target = EntityArgument.getEntity(c, "target");
        player.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
        var held = player.getMainHandItem();
        var result = target instanceof Mob mob ? held.interactLivingEntity(player, mob, InteractionHand.MAIN_HAND) : InteractionResult.PASS;
        if (result == InteractionResult.PASS) result = target.interact(player, InteractionHand.MAIN_HAND);
        return result.consumesAction() ? 1 : 0;
    }

    private static int toolOperatorShout(CommandContext<CommandSourceStack> c, String name) throws CommandSyntaxException {
        var player = operator(c.getSource(), name);
        if (player == null) return 0;
        var target = EntityArgument.getEntity(c, "target");
        player.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
        var from = player.getEyePosition();
        var look = player.getViewVector(1);
        var wall = player.level().clip(new ClipContext(from, from.add(look.scale(WheelService.VOICE)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        double blockDist = wall.getType() == HitResult.Type.MISS ? Double.POSITIVE_INFINITY : wall.getLocation().distanceTo(from);
        double reach = Math.min(WheelService.VOICE, blockDist);
        var to = from.add(look.scale(reach));
        var hit = ProjectileUtil.getEntityHitResult(player, from, to, new AABB(from, to).inflate(1),
                entity -> entity == target && entity.isAlive() && !entity.isSpectator(), reach * reach);
        double entityDist = hit == null ? Double.POSITIVE_INFINITY : hit.getLocation().distanceTo(from);
        boolean bothEmpty = player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty();
        var choice = HandClickRules.emptyUse(false, false, true, bothEmpty, false,
                entityDist, blockDist, player.entityInteractionRange(), WheelService.VOICE);
        if (choice == HandClickRules.EmptyUse.GREET) {
            if (target instanceof YukkuriEntity y) y.social().clickedTalk(player);
            return 1;
        }
        if (choice != HandClickRules.EmptyUse.SHOUT) return 0;
        GreetingReflex.answerTargetedShout(player, target.getId());
        return 1;
    }

    private static int toolOperatorHail(CommandContext<CommandSourceStack> c, String name) {
        var player = operator(c.getSource(), name);
        if (player == null) return 0;
        GreetingReflex.hailAll(player);
        return 1;
    }

    private static int toolOperatorAction(CommandContext<CommandSourceStack> c, String name) throws CommandSyntaxException {
        var player = operator(c.getSource(), name);
        var target = yukkuri(c, "target");
        if (player == null || target == null) return 0;
        String key = StringArgumentType.getString(c, "care").toUpperCase(Locale.ROOT);
        CareAction action;
        try { action = CareAction.valueOf(key); } catch (IllegalArgumentException ex) { return 0; }
        player.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
        return InteractionDispatch.perform(player, target, action) ? 1 : 0;
    }

    private static int toolOperatorBreak(CommandContext<CommandSourceStack> c, String name) {
        var player = operator(c.getSource(), name);
        if (player == null) return 0;
        var pos = BlockPosArgument.getBlockPos(c, "pos");
        return player.canInteractWithBlock(pos, 0) && player.gameMode.destroyBlock(pos) ? 1 : 0;
    }

    private static int shopDoorClick(CommandContext<CommandSourceStack> c) {
        return shopBlockClick(c, BlockPosArgument.getBlockPos(c, "door"), Direction.byName(StringArgumentType.getString(c, "face")));
    }

    private static int shopBlockClick(CommandContext<CommandSourceStack> c, BlockPos pos, Direction face) {
        var level = c.getSource().getLevel();
        if (c.getSource().getEntity() != null || !(level.getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer player)) return 0;
        if (face == null || !player.canInteractWithBlock(pos, 0)) return 0;
        var hit = new BlockHitResult(Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(face.getNormal()).scale(.5)), face, pos, false);
        return player.gameMode.useItemOn(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND, hit).consumesAction() ? 1 : 0;
    }

    private static int shopStockClick(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var level = c.getSource().getLevel();
        if (c.getSource().getEntity() != null || !(level.getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer player)) return 0;
        var target = EntityArgument.getEntity(c, "target");
        player.lookAt(EntityAnchorArgument.Anchor.EYES, target.getBoundingBox().getCenter());
        return player.canInteractWithEntity(target, 0) && player.interactOn(target, InteractionHand.MAIN_HAND).consumesAction() ? 1 : 0;
    }

    private static int shopRentalClick(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var source = c.getSource();
        if (source.getEntity() != null || !(source.getLevel().getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer player)
                || !(EntityArgument.getEntity(c, "staff") instanceof HumanNpc staff) || !HumanNpc.canServe(player, staff)) return 0;
        // FakePlayer cannot open a network menu. Use the same server container and button handler.
        var menu = new ShopMenu(0, player.getInventory(), staff.getId());
        return menu.clickMenuButton(player, ShopMenu.ButtonId.RENT_TAB) && menu.clickMenuButton(player, ShopMenu.ButtonId.RENT) ? 1 : 0;
    }

    private static int badgeButtonClick(CommandContext<CommandSourceStack> c, int button) throws CommandSyntaxException {
        var level = c.getSource().getLevel();
        if (c.getSource().getEntity() != null || !(level.getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer player)
                || !(EntityArgument.getEntity(c, "target") instanceof YukkuriEntity pet)) return 0;
        // FakePlayer cannot open a network menu: a button of the handbook's server container.
        var menu = new PetMenu(0, player.getInventory(), pet.getId(), PetMenu.Page.SKILLS, false);
        return menu.clickMenuButton(player, button) ? 1 : 0;
    }

    private static int examCounterOpen(CommandContext<CommandSourceStack> c, Entity target) {
        var source = c.getSource();
        if (source.getEntity() != null || !(source.getLevel().getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer player)
                || !player.canInteractWithEntity(target, 0) || !player.hasLineOfSight(target)) return 0;
        player.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
        return player.interactOn(target, InteractionHand.MAIN_HAND).consumesAction()
                && player.containerMenu instanceof ExamMenu exam && exam.target() == target ? 1 : 0;
    }

    private static int examCounterButton(CommandContext<CommandSourceStack> c, int button) {
        var source = c.getSource();
        if (source.getEntity() != null || !(source.getLevel().getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer player)
                || !(player.containerMenu instanceof ExamMenu exam)) return 0;
        if (button >= 0) return exam.clickMenuButton(player, button) ? 1 : 0;
        player.closeContainer();
        return 1;
    }

    private static int stemSupplyNear(CommandContext<CommandSourceStack> c) {
        String name = StringArgumentType.getString(c, "item");
        int count = IntegerArgumentType.getInteger(c, "count");
        var stack = switch (name) {
            case "sugar" -> new ItemStack(Items.SUGAR);
            case "orange_juice" -> new ItemStack(ModItems.ORANGE_JUICE.get());
            default -> ItemStack.EMPTY;
        };
        if (stack.isEmpty()) return 0;
        var level = c.getSource().getLevel();
        var center = BlockPos.containing(c.getSource().getPosition());
        for (var pos : BlockPos.betweenClosed(center.offset(-4, -2, -4), center.offset(4, 2, 4))) {
            if (level.getBlockEntity(pos) instanceof io.github.longshou.mcyukkuri.family.DetachedStemBlockEntity stem && stem.bottled()) {
                int added = 0;
                for (int i = 0; i < count; i++) if (stem.supply(stack)) added++;
                return added;
            }
        }
        return 0;
    }
    private static int toolClick(CommandContext<CommandSourceStack> c, String offhandName) throws CommandSyntaxException {
        var target = yukkuri(c, "target");
        String key = StringArgumentType.getString(c, "action");
        var action = Arrays.stream(CareAction.values()).filter(value -> value.key().equals(key)).findFirst().orElse(null);
        if (target == null || action == null || action.tool == null && !action.shears()) return 0;
        var level=c.getSource().getLevel();
        var present=level.getPlayerByUUID(TOOL_OPERATOR);
        var player=present instanceof ServerPlayer operator?operator:FakePlayerFactory.getMinecraft(level);
        var prevPos = player.position();
        float prevYaw = player.getYRot(), prevPitch = player.getXRot();
        player.setPos(c.getSource().getPosition());
        if (action.sterilizes()) {
            var aimed = action == CareAction.STERILIZE_STALK ? SterilizationSite.Site.STALK : SterilizationSite.Site.BELLY;
            player.lookAt(EntityAnchorArgument.Anchor.EYES, SterilizationTarget.worldPoint(target, aimed));
        } else {
            player.lookAt(EntityAnchorArgument.Anchor.EYES, target.getBoundingBox().getCenter());
        }
        var previous = player.getMainHandItem();
        var previousOff = player.getOffhandItem();
        try {
            var tool = new ItemStack(action.shears() ? Items.SHEARS : action.tool.item());
            player.setItemInHand(InteractionHand.MAIN_HAND, tool);
            if (offhandName != null) {
                var offhand = switch (offhandName) {
                    case "water" -> net.minecraft.world.item.alchemy.PotionContents.createItemStack(Items.POTION, net.minecraft.world.item.alchemy.Potions.WATER);
                    case "orange_juice" -> new ItemStack(ModItems.ORANGE_JUICE.get());
                    default -> ItemStack.EMPTY;
                };
                player.setItemInHand(InteractionHand.OFF_HAND, offhand);
            }
            if (action.shears()) {
                var site = action.sterilizes() ? SterilizationTarget.pick(player, target) : SterilizationSite.Site.NONE;
                var menu = new CareMenu(0, player.getInventory(), target.getId(), true, false, site);
                if (OperatorHands.firstPerson() && action.sterilizes() && present instanceof ServerPlayer
                        && (menu.actions() & (1L << action.id())) != 0) {
                    OperatorHands.cut(target, action == CareAction.STERILIZE_STALK ? "stalk" : "belly");
                    return 1;
                }
                return menu.clickMenuButton(player, action.id()) ? 1 : 0;
            }
            return tool.interactLivingEntity(player, target, InteractionHand.MAIN_HAND).consumesAction() ? 1 : 0;
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, previous);
            if (offhandName != null) player.setItemInHand(InteractionHand.OFF_HAND, previousOff);
            if (OperatorHands.firstPerson() && present instanceof ServerPlayer operator) {
                operator.setPos(prevPos);
                operator.setYRot(prevYaw);
                operator.setXRot(prevPitch);
            }
        }
    }

    private static int staffTool(CommandContext<CommandSourceStack> c, String operation) throws CommandSyntaxException {
        if (!(EntityArgument.getEntity(c, "staff") instanceof HumanNpc staff)) return 0;
        var target = EntityArgument.getEntity(c, "target");
        boolean done = switch (operation) {
            case "use" -> target instanceof YukkuriEntity animal && staff.useHeldTool(animal);
            case "release" -> target instanceof YukkuriEntity animal && staff.releaseTool(animal);
            case "pickup" -> target instanceof ItemEntity item && staff.pickUpTool(item);
            default -> throw new IllegalArgumentException(operation);
        };
        return done ? 1 : 0;
    }

    /** Smoke helper: the scenario player attaches a vanilla lead as the right-click would, through the shared leash refusal. */
    private static int leash(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var target = yukkuri(c, "target");
        var player = c.getSource().getPlayer();
        if (target == null || player == null) return 0;
        String reason = InteractionDispatch.leashRefusal(player, target);
        if (reason != null) { InteractionDispatch.refuse(player, target, "leash", reason); return 0; }
        target.setLeashedTo(player, true);
        GameplayLog.event(target, "scenario", "action=leash player={} identity={}", player.getUUID(), target.status().identity());
        return 1;
    }

    /** Smoke helper: the scenario player lets go of a lead by the right-click the game answers (dropLeash and the item return). */
    private static int unleash(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var target = yukkuri(c, "target");
        var player = c.getSource().getPlayer();
        if (target == null || player == null || target.getLeashHolder() != player) return 0;
        var result = player.interactOn(target, InteractionHand.MAIN_HAND);
        GameplayLog.event(target, "scenario", "action=unleash player={} result={}", player.getUUID(), result);
        return result.consumesAction() && target.getLeashHolder() == null ? 1 : 0;
    }

    /** Opens or closes the real care-wheel hold on one pet with the museum operator (the smoke's stand-in for the client screen). */
    private static int wheelHold(CommandContext<CommandSourceStack> c, boolean on) throws CommandSyntaxException {
        var target = yukkuri(c, "target");
        if (target == null || !(c.getSource().getLevel().getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer owner)) return 0;
        GameplayLog.event(target, "scenario", "action=wheel_hold on={} player={}", on, TOOL_OPERATOR);
        if (on) WheelService.open(owner, target.getId());
        else WheelService.close(owner, target.getId());
        return 1;
    }

    /** Drives the real held-item boundary on a dedicated smoke server. */
    private static int wheelOpen(CommandContext<CommandSourceStack> c, boolean full) throws CommandSyntaxException {
        var target = yukkuri(c, "target");
        if (target == null || !(c.getSource().getLevel().getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer owner)) return 0;
        WheelService.describe(owner, target, full);
        return 1;
    }

    /** The wheel's actions on a held body, and its profile window: the observer must already be the pet's owner and near it. */
    private static final Set<String> WHEEL_CLICKS = Set.of("grip", "lift", "take_accessory", "release", "praise", "profile", "abandon");

    private static int blow(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var target = yukkuri(c, "target");
        if (target == null) return 0;
        int magnitude = IntegerArgumentType.getInteger(c, "magnitude");
        GameplayLog.event(target, "scenario", "action=blow magnitude={}", magnitude);
        target.mind().shock(Sweetness.Channel.PAIN, magnitude, TOOL_OPERATOR, "wounded");
        return 1;
    }

    private static int careClick(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var target = yukkuri(c, "target");
        if (target == null) return 0;
        String item = StringArgumentType.getString(c, "item");
        if (OperatorHands.firstPerson() && !item.startsWith("stranger_")
                && c.getSource().getLevel().getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer hand) {
            if (item.equals("profile")) { OperatorHands.profile(target); return 1; }
            // The hand has to be at the body before it takes, strokes, wipes or feeds it.
            if ((item.equals("lift") || item.equals("rub") || item.startsWith("owner_")) && hand.distanceTo(target) > 2.6 && ownerAt(c, 2) == 0) return 0;
            if (OperatorHands.ask(item, target)) return 1;
        }
        if (item.startsWith("stranger_")) {
            // The observer as a passer-by rather than the owner: the same hand actions on a stray it makes no claim on (a wild parent's scenes).
            if (!(c.getSource().getLevel().getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer hand)) return 0;
            var act = CareAction.valueOf(item.substring("stranger_".length()).toUpperCase(java.util.Locale.ROOT));
            if ((act == CareAction.GRIP || act == CareAction.LIFT) && observerAt(c, 2, 0, true, false) == 0) return 0;
            return InteractionDispatch.perform(hand, target, act) ? 1 : 0;
        }
        if (item.equals("exam_asked")) {
            // The owner in an exam: whatever command the examiner is asking for now, nothing between the items.
            if (!(c.getSource().getLevel().getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer owner)) return 0;
            for (var act : List.of(CareAction.CMD_COME, CareAction.CMD_STAY, CareAction.CMD_POINT))
                if (ExamSession.asks(target, owner, act)) return InteractionDispatch.perform(owner, target, act) ? 1 : 0;
            return 0;
        }
        if (WHEEL_CLICKS.contains(item)) {
            if (!target.pet().ownedBy(TOOL_OPERATOR) || !(c.getSource().getLevel().getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer owner)) return 0;
            if (item.equals("profile")) return WheelService.profile(owner, target, false) ? 1 : 0;
            // A hand that grips or lifts has to be at the body first.
            if ((item.equals("grip") || item.equals("lift")) && ownerAt(c, 2) == 0) return 0;
            return InteractionDispatch.perform(owner, target, CareAction.valueOf(item.toUpperCase(java.util.Locale.ROOT))) ? 1 : 0;
        }
        if (item.equals("trust_owner")) {
            // A start state: a pet that trusts its owner as a played-with one does (invitations to play are then taken up when it is free).
            if (!target.pet().ownedBy(TOOL_OPERATOR)) return 0;
            var personality = target.life().personality();
            if (personality.trust(TOOL_OPERATOR) < BondLevels.TRUST_FAMILIAR) personality.relationshipChanged(TOOL_OPERATOR, BondLevels.TRUST_FAMILIAR, 0);
            return 1;
        }
        if (item.equals("distrust_owner")) {
            // A start state: a pet with no trust in its owner (its closeness to the observer below zero), so a blow is no soft one.
            if (!target.pet().ownedBy(TOOL_OPERATOR)) return 0;
            var personality = target.life().personality();
            if (personality.trust(TOOL_OPERATOR) >= 0) personality.relationshipChanged(TOOL_OPERATOR, -personality.trust(TOOL_OPERATOR) - 20, 0);
            GameplayLog.event(target, "scenario", "action=distrust_owner trust={}", personality.trust(TOOL_OPERATOR));
            return 1;
        }
        if (item.equals("fear_owner")) {
            // A start state: a pet that has learned to dread its owner (its fear of the observer raised to 50, as after a few blows).
            if (!target.pet().ownedBy(TOOL_OPERATOR)) return 0;
            int current = target.life().personality().fear(TOOL_OPERATOR);
            if (current < 50) target.life().personality().relationshipChanged(TOOL_OPERATOR, 0, 50 - current);
            GameplayLog.event(target, "scenario", "action=fear_owner fear={} -> {}", current, target.life().personality().fear(TOOL_OPERATOR));
            return 1;
        }
        if (item.equals("decline_event")) {
            var player = c.getSource().getLevel().getPlayerByUUID(TOOL_OPERATOR);
            return player instanceof ServerPlayer && InteractionDispatch.perform(player, target, CareAction.DECLINE_EVENT) ? 1 : 0;
        }
        if (item.equals("confiscate_badge") || item.equals("confiscate_badge_own") || item.equals("confiscate_badge_fearful")) {
            var level = c.getSource().getLevel();
            if (!(level.getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer player)) return 0;
            if ((item.equals("confiscate_badge_own") || item.equals("confiscate_badge_fearful")) && !target.pet().owned(player))
                Custody.assign(target, player.getUUID(), Custody.OwnerKind.PLAYER, Custody.Role.COMPANION);
            if (item.equals("confiscate_badge_fearful")) {
                int current = target.life().personality().fear(player.getUUID());
                if (current < 50) target.life().personality().relationshipChanged(player.getUUID(), 0, 50 - current);
            }
            for (int side = 0; side < 4; side++) {
                double dx = side == 0 ? 1.2 : side == 1 ? -1.2 : 0;
                double dz = side == 2 ? 1.2 : side == 3 ? -1.2 : 0;
                player.setPos(target.getX() + dx, target.getY(), target.getZ() + dz);
                player.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
                if (level.noCollision(player) && player.hasLineOfSight(target)) break;
            }
            // The wheel's one 摘下徽章 item: the same action a click on the wheel runs.
            InteractionDispatch.perform(player, target, CareAction.REMOVE_BADGE);
            int tokens = 0;
            for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                var s = player.getInventory().getItem(i);
                if (s.getItem() instanceof BadgeItem && !s.is(HumanWorld.BADGE_HANDBOOK.get())) tokens += s.getCount();
            }
            GameplayLog.event(target, "scenario", "action=confiscate_badge target={} inv_tokens={} visible={} effective={} rank={} void={}",
                    target.getUUID(), tokens, target.pet().visibleGrade(), target.pet().effectiveGrade(), target.pet().humanRank(), target.pet().voidBadge());
            return 1;
        }
        if (item.startsWith("hand_")) {
            // What the mouse asks of a body in the hand or under a command (`hand_stroke`, `hand_squeeze`, `hand_ease`, `hand_end`).
            if (!(c.getSource().getLevel().getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer hand)) return 0;
            HandHold.act(hand, target.getId(), HandHold.Act.valueOf(item.substring("hand_".length()).toUpperCase(java.util.Locale.ROOT)));
            return 1;
        }
        if (item.startsWith("wheel_")) {
            // A click on the wheel itself (`wheel_<key>`), through the server's own wheel handling.
            if (!(c.getSource().getLevel().getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer owner)) return 0;
            WheelService.act(owner, target.getId(), item.substring("wheel_".length()));
            return 1;
        }
        if (item.startsWith("cmd_") || item.startsWith("yard_")) {
            // The owner's voice commands (docs/features/pets-and-shop.md): to one pet, or "yard_<command>" to every own pet in earshot.
            if (!(c.getSource().getLevel().getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer owner)) return 0;
            if (item.startsWith("yard_")) {
                WheelService.callYard(owner, CareAction.valueOf("CMD_" + item.substring(5).toUpperCase(java.util.Locale.ROOT)));
                return 1;
            }
            return InteractionDispatch.perform(owner, target, CareAction.valueOf(item.toUpperCase(java.util.Locale.ROOT))) ? 1 : 0;
        }
        if (item.equals("return_accessory")) {
            // The hat taken earlier is in the operator's pack: hand it back the way a player does, as the item used on the body.
            if (!(c.getSource().getLevel().getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer owner)) return 0;
            var previous = owner.getMainHandItem();
            for (int slot = 0; slot < owner.getInventory().getContainerSize(); slot++) {
                var stack = owner.getInventory().getItem(slot);
                if (!(stack.getItem() instanceof AccessoryItem)) continue;
                owner.setItemInHand(InteractionHand.MAIN_HAND, stack);
                try {
                    return stack.interactLivingEntity(owner, target, InteractionHand.MAIN_HAND).consumesAction() ? 1 : 0;
                } finally {
                    owner.setItemInHand(InteractionHand.MAIN_HAND, previous);
                }
            }
            return 0;
        }
        if (item.equals("cold") || item.equals("dislike") || item.equals("serving") || item.equals("rub") || item.equals("flick") || item.equals("ask") || item.equals("ask_good")
                || item.equals("question") || item.equals("show_rump")) {
            if (!target.pet().ownedBy(TOOL_OPERATOR)) return 0;
            if (!(target.pet().presentOwner() instanceof ServerPlayer owner) || !owner.getUUID().equals(TOOL_OPERATOR)) return 0;
            if (item.equals("cold")) return InteractionDispatch.perform(owner, target, CareAction.COLD) ? 1 : 0;
            if (item.equals("dislike")) return InteractionDispatch.perform(owner, target, CareAction.DISLIKE) ? 1 : 0;
            if (item.equals("ask")) return InteractionDispatch.perform(owner, target, CareAction.ASK) ? 1 : 0;
            if (item.equals("ask_good")) return InteractionDispatch.perform(owner, target, CareAction.ASK_GOOD) ? 1 : 0;
            if (item.equals("question")) return InteractionDispatch.perform(owner, target, CareAction.QUESTION) ? 1 : 0;
            // A stroke needs the hand on the body: the observer steps up to arm's length first, as a player would.
            if (item.equals("rub")) return ownerAt(c, 1) != 0 && InteractionDispatch.perform(owner, target, CareAction.RUB) ? 1 : 0;
            if (item.equals("flick")) return InteractionDispatch.perform(owner, target, CareAction.FLICK) ? 1 : 0;
            // "Show your rump" asks a pet that knows the wait lesson and trusts the owner: the familiar bond a played-with pet has.
            if (item.equals("show_rump")) {
                var personality = target.life().personality();
                if (personality.trust(owner.getUUID()) < BondLevels.TRUST_FAMILIAR) personality.relationshipChanged(owner.getUUID(), BondLevels.TRUST_FAMILIAR, 0);
                return ownerAt(c, 3) != 0 && InteractionDispatch.perform(owner, target, CareAction.SHOW_RUMP) ? 1 : 0;
            }
            if (!target.life().waitingForServing() || !owner.getMainHandItem().isEmpty() || ownerAt(c, 2) == 0 || !InteractionDispatch.requireReach(owner, target, 5)) return 0;
            return InteractionDispatch.perform(owner, target, CareAction.ALLOW_EAT) ? 1 : 0;
        }
        // "owner_<item>": the owner's own hand gives it (a pet takes a dose only from its owner); otherwise a passer-by's hand.
        boolean byOwner = item.startsWith("owner_");
        var stack = switch (byOwner ? item.substring("owner_".length()) : item) {
            case "empty_hand" -> ItemStack.EMPTY;
            case "wet_cloth" -> new ItemStack(ModItems.WASH_CLOTH.get());
            case "junk" -> new ItemStack(ModItems.JUNK_HEADWEAR.get());
            case "budget_grain" -> new ItemStack(ModItems.GRAIN_BUDGET.get());
            case "premium_grain" -> new ItemStack(ModItems.GRAIN_PREMIUM.get());
            case "orange_juice" -> new ItemStack(ModItems.ORANGE_JUICE.get());
            case "sweet_candy" -> new ItemStack(ModItems.SWEET_CANDY.get());
            case "custard_pudding" -> new ItemStack(ModItems.CUSTARD_PUDDING.get());
            case "spicy_grain" -> new ItemStack(Consumables.ITEMS.get(Consumables.Kind.SPICY).get());
            case "short_grass" -> new ItemStack(Items.SHORT_GRASS);
            case "apple" -> new ItemStack(Items.APPLE);
            case "sweet_berries" -> new ItemStack(Items.SWEET_BERRIES);
            case "brown_mushroom" -> new ItemStack(Items.BROWN_MUSHROOM);
            case "yogurt_drink" -> new ItemStack(Consumables.ITEMS.get(Consumables.Kind.YOGURT).get());
            default -> null;
        };
        if (stack == null) return 0;
        if (stack.is(ModItems.WASH_CLOTH.get())) CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt("Water", 1));
        Player player = FakePlayerFactory.getMinecraft(c.getSource().getLevel());
        if (byOwner) {
            if (!target.pet().ownedBy(TOOL_OPERATOR) || !(c.getSource().getLevel().getPlayerByUUID(TOOL_OPERATOR) instanceof ServerPlayer owner)) return 0;
            player = owner;
            if (OperatorHands.firstPerson()) {
                owner.setItemInHand(InteractionHand.MAIN_HAND, stack);
                OperatorHands.useItem(target);
                return 1;
            }
        }
        player.setPos(target.getX() + 1, target.getY(), target.getZ());
        var previous = player.getMainHandItem();
        try {
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            var result = stack.interactLivingEntity(player, target, InteractionHand.MAIN_HAND);
            if (result == InteractionResult.PASS) result = target.interact(player, InteractionHand.MAIN_HAND);
            return result.consumesAction() ? 1 : 0;
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, previous);
        }
    }

    /** Headless smoke drives the same item interactions a player uses. */
    private static int aftermath(CommandContext<CommandSourceStack> c,int litter) throws CommandSyntaxException {
        var victim=yukkuri(c,"victim");var source=yukkuri(c,"source");
        if(victim==null||source==null)return 0;
        var data=FamilyData.get(c.getSource().getLevel());
        String reason=data.aftermathRefusal(victim,source,litter);
        if(reason!=null)return refused(c.getSource(),victim,"事后茎生场景",reason);
        var brood=data.createAftermath(victim,source,litter);
        if(brood==null)return refused(c.getSource(),victim,"事后茎生场景","状态已改变，未建立新的胎次");
        victim.frightenFrom(source);
        tell(c.getSource().getLevel(),victim.position(),"[试玩场] 茎开始生长。每秒汲取营养，缺馅时消耗母油生命。",ChatFormatting.YELLOW);
        return done(c.getSource(),"事后状态已建立；可读取营养、生命和胎次进度。");
    }

    private static int basketHand(CommandContext<CommandSourceStack> c, ItemStack stack) {
        var player = FakePlayerFactory.getMinecraft(c.getSource().getLevel());
        if (!CarrierContents.tokens(player.getMainHandItem()).isEmpty()) return 0;
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        return 1;
    }

    private static int basketClick(CommandContext<CommandSourceStack> c, boolean spray) throws CommandSyntaxException {
        var target = yukkuri(c, "target");
        if (target == null) return 0;
        var player = FakePlayerFactory.getMinecraft(c.getSource().getLevel());
        player.setPos(target.getX() + 1, target.getY(), target.getZ());
        var hand = spray ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        if (spray) player.setItemInHand(hand, new ItemStack(Consumables.ITEMS.get(Consumables.Kind.RAMUNE).get()));
        var result = player.getItemInHand(hand).interactLivingEntity(player, target, hand);
        if (spray) player.setItemInHand(hand, ItemStack.EMPTY);
        return result.consumesAction() ? 1 : 0;
    }

    /**
     * One real melee swing at a body by a player with a recovered attack cooldown (a fresh fake player, whose ticker never runs):
     * {@code Player#attack} raises the same {@code AttackEntityEvent} a click does, so the chisel entry is the one a player reaches.
     */
    private static int chisel(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var target = yukkuri(c, "target");
        if (target == null) return 0;
        String name = StringArgumentType.getString(c, "tool");
        var tool = switch (name) {
            case "hand" -> ItemStack.EMPTY;
            case "iron_pickaxe" -> new ItemStack(Items.IRON_PICKAXE);
            case "iron_sword" -> new ItemStack(Items.IRON_SWORD);
            default -> null;
        };
        if (tool == null) return refused(c.getSource(), target, "凿击", "tool 须为 hand、iron_pickaxe 或 iron_sword");
        var level = c.getSource().getLevel();
        var player = new FakePlayer(level, FakePlayerFactory.getMinecraft(level).getGameProfile()) { { attackStrengthTicker = 100; } };
        player.setPos(target.getX() + 1, target.getY(), target.getZ());
        player.setItemInHand(InteractionHand.MAIN_HAND, tool);
        GameplayLog.event(target, "scenario", "action=chisel tool={} stiff={}", name, target.coldStiff());
        player.attack(target);
        return 1;
    }

    private static int basketFrame(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var level = c.getSource().getLevel();
        var player = FakePlayerFactory.getMinecraft(level);
        if (!(EntityArgument.getEntity(c, "frame") instanceof ItemFrame frame)
                || !frame.getItem().isEmpty() || !CarrierContents.isBasket(player.getMainHandItem())) return 0;
        frame.interact(player, InteractionHand.MAIN_HAND);
        var displayed = frame.getItem();
        if (displayed.isEmpty()) return 0;
        GameplayLog.world(level, "scenario", "action=basket_frame item={} occupants={}",
                BuiltInRegistries.ITEM.getKey(displayed.getItem()), CarrierContents.tokens(displayed).size());
        return 1;
    }

    private static int basketFear(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var target = yukkuri(c, "target");
        if (target == null) return 0;
        var id = FakePlayerFactory.getMinecraft(c.getSource().getLevel()).getUUID();
        target.life().personality().relationshipChanged(id, 0,
                IntegerArgumentType.getInteger(c, "fear") - target.life().personality().fear(id));
        return 1;
    }

    private static int toolOperatorRelease(CommandContext<CommandSourceStack> c, String name) throws CommandSyntaxException {
        var player = operator(c.getSource(), name);
        if (player == null) return 0;
        var floor = BlockPosArgument.getLoadedBlockPos(c, "floor");
        var tokens = CarrierContents.tokens(player.getMainHandItem());
        if (tokens.isEmpty()) return 0;
        return CarrierRelease.choose(player, InteractionHand.MAIN_HAND, tokens.getFirst(), CarrierRelease.Target.GROUND, floor.above()).consumesAction() ? 1 : 0;
    }

    private static int basketRelease(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var floor = BlockPosArgument.getLoadedBlockPos(c, "floor");
        var player = FakePlayerFactory.getMinecraft(c.getSource().getLevel());
        player.setPos(Vec3.atBottomCenterOf(floor.above().east()));
        var tokens = CarrierContents.tokens(player.getMainHandItem());
        if (tokens.isEmpty()) return 0;
        var result = CarrierRelease.choose(player, InteractionHand.MAIN_HAND, tokens.getFirst(), CarrierRelease.Target.GROUND, floor.above());
        return result.consumesAction() ? 1 : 0;
    }

    private static int basketSwapHands(CommandContext<CommandSourceStack> c) {
        var player = FakePlayerFactory.getMinecraft(c.getSource().getLevel());
        var main = player.getMainHandItem();
        player.setItemInHand(InteractionHand.MAIN_HAND, player.getOffhandItem());
        player.setItemInHand(InteractionHand.OFF_HAND, main);
        return 1;
    }

    private static int basketUpgradeCheck(CommandContext<CommandSourceStack> c) {
        var level = c.getSource().getLevel();
        var basket = FakePlayerFactory.getMinecraft(level).getMainHandItem();
        var holder = level.getRecipeManager().byKey(MCYukkuri.id("yukkuri_carrier_large")).orElse(null);
        if (holder == null || !(holder.value() instanceof CraftingRecipe recipe) || !basket.is(ModItems.FINE_CARRIER.get())) return 0;
        var input = CraftingInput.of(2, 2, List.of(basket, new ItemStack(Items.IRON_INGOT),
                new ItemStack(Items.IRON_INGOT), new ItemStack(Items.GREEN_DYE)));
        boolean matched = recipe.matches(input, level);
        var result = matched ? recipe.assemble(input, level.registryAccess()) : ItemStack.EMPTY;
        GameplayLog.world(level, "carrier", "action=upgrade_check occupants={} matched={} result={}",
                CarrierContents.tokens(basket).size(), matched, BuiltInRegistries.ITEM.getKey(result.getItem()));
        return 1;
    }

    /** {@code scenario afloat}: the owner's real hat set down on water with {@code food} apples stored in it, the listed young and
     *  the owner aboard (ScenarioSetup.afloat); {@code middle} seats the young in the middle of the hollow instead of the front,
     *  {@code stick} gives the hat one real stick to paddle with; its optional facing is the captain's initial local yaw. */
    private static int afloat(CommandContext<CommandSourceStack> c, Collection<? extends Entity> crew, int food, boolean middle, boolean stick, float facing)
            throws CommandSyntaxException {
        var owner = yukkuri(c, "owner");
        if (owner == null) return 0;
        var young = new ArrayList<YukkuriEntity>();
        for (var entity : crew) if (entity instanceof YukkuriEntity y && y != owner) young.add(y);
        String reason = ScenarioSetup.afloat(owner, Vec3Argument.getVec3(c, "water"), BoolArgumentType.getBool(c, "aboard"), young,
                food, middle, stick, facing);
        if (reason != null) return refused(c.getSource(), owner, "帽子入水场景", reason);
        tell(c.getSource().getLevel(), owner.position(), "[试玩场] 帽主的真实帽子已放在水面上" + (food > 0 ? "，帽里有粮" : "") + (stick ? "，帽里有一根木棍" : "")
                + (young.isEmpty() ? "" : "，幼体在帽里") + "；之后的漂浮、挤动、推动、摇晃与翻覆按普通物理发生。", ChatFormatting.GOLD);
        return 1;
    }

    /**
     * {@code /yukkuri clear <from> <to> [tag]}: removes the mod's entities and all dropped items in the box. With a field mark
     * {@code tag} it also clears historical UUIDs and their world records, invalidates old unloaded copies, and loads the entire
     * box for the following terrain rebuild (PlaygroundTools.clear).
     */
    public static LiteralArgumentBuilder<CommandSourceStack> clear() {
        return Commands.literal("clear").requires(s -> s.hasPermission(2))
                .then(Commands.literal("air").then(Commands.argument("from", BlockPosArgument.blockPos())
                        .then(Commands.argument("to", BlockPosArgument.blockPos()).executes(ScenarioCommands::clearAir))))
                .then(Commands.argument("from", BlockPosArgument.blockPos())
                        .then(Commands.argument("to", BlockPosArgument.blockPos())
                                .executes(c -> clearField(c, null))
                                .then(Commands.argument("tag", StringArgumentType.word())
                                        .executes(c -> clearField(c, StringArgumentType.getString(c, "tag"))))));
    }

    /** Register museum history without clearing the field, including after a world reload. */
    public static LiteralArgumentBuilder<CommandSourceStack> field() {
        return Commands.literal("field").requires(s -> s.hasPermission(2))
                .then(Commands.argument("from", BlockPosArgument.blockPos())
                        .then(Commands.argument("to", BlockPosArgument.blockPos())
                                .then(Commands.argument("tag", StringArgumentType.word()).executes(c -> {
                                    var first = BlockPosArgument.getBlockPos(c, "from");
                                    var second = BlockPosArgument.getBlockPos(c, "to");
                                    return PlaygroundFields.register(c.getSource().getLevel(), StringArgumentType.getString(c, "tag"),
                                            new AABB(Vec3.atLowerCornerOf(first), Vec3.atLowerCornerOf(second.offset(1, 1, 1))));
                                }))));
    }

    private static int clearField(CommandContext<CommandSourceStack> c, String tag) {
        int removed = PlaygroundTools.clear(c.getSource().getLevel(),
                BlockPosArgument.getBlockPos(c, "from"), BlockPosArgument.getBlockPos(c, "to"), tag);
        return done(c.getSource(), "已清除 " + removed + " 个实体。") * Math.max(1, removed);
    }

    private static int clearAir(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var first = BlockPosArgument.getLoadedBlockPos(c, "from");
        var second = BlockPosArgument.getLoadedBlockPos(c, "to");
        var level = c.getSource().getLevel();
        var box = BoundingBox.fromCorners(first, second);
        long volume = (long) box.getXSpan() * box.getYSpan() * box.getZSpan();
        int limit = level.getGameRules().getInt(GameRules.RULE_COMMAND_MODIFICATION_BLOCK_LIMIT);
        if (volume > limit) {
            c.getSource().sendFailure(Component.translatable("commands.fill.toobig", limit, volume));
            return 0;
        }
        if (!level.hasChunksAt(box.minX(), box.minZ(), box.maxX(), box.maxZ())) throw BlockPosArgument.ERROR_NOT_LOADED.create();
        return PlaygroundTools.clearAir(level, box);
    }

    /** {@code /yukkuri observe on|off}: status labels over every nearby yukkuri (current behaviour, hunger, sleep, age, pregnancy, injury). */
    public static LiteralArgumentBuilder<CommandSourceStack> observe() {
        return Commands.literal("observe").requires(s -> s.hasPermission(2))
                .then(Commands.literal("on").executes(c -> {
                    PlaygroundTools.observe(true, c.getSource().getServer());
                    return done(c.getSource(), "观察标签已开启：附近油库里头顶显示 行为/动画 饥 困 年龄 孕 伤。");
                }))
                .then(Commands.literal("off").executes(c -> {
                    PlaygroundTools.observe(false, c.getSource().getServer());
                    return done(c.getSource(), "观察标签已关闭，名字已恢复。");
                }));
    }

    /**
     * {@code /yukkuri speed rate <20..400>} and {@code speed sprint <ticks>}: the playground's speed buttons. Vanilla {@code /tick}
     * needs permission level 3, but data-pack functions and command blocks only run at level 2, so the buttons cannot call it.
     */
    public static LiteralArgumentBuilder<CommandSourceStack> speed() {
        return Commands.literal("speed").requires(s -> s.hasPermission(2))
                .then(Commands.literal("rate").then(Commands.argument("rate", FloatArgumentType.floatArg(20f, 400f)).executes(c -> {
                    float rate = FloatArgumentType.getFloat(c, "rate");
                    c.getSource().getServer().tickRateManager().setTickRate(rate);
                    tell(c.getSource().getLevel(), c.getSource().getPosition(), "[试玩场] 游戏速度 " + (int)(rate / 20f) + "x（tick rate " + (int)rate
                            + "）。成长、孕期、筑巢都按这个速度前进。", ChatFormatting.GRAY);
                    return 1;
                })))
                .then(Commands.literal("sprint").then(Commands.argument("ticks", IntegerArgumentType.integer(20, 72000)).executes(c -> {
                    int ticks = IntegerArgumentType.getInteger(c, "ticks");
                    c.getSource().getServer().tickRateManager().requestGameToSprint(ticks);
                    tell(c.getSource().getLevel(), c.getSource().getPosition(), "[试玩场] 快速推进 " + ticks + " tick（约 " + ticks / 1200 + " 分钟游戏时间），完成后恢复原速度。",
                            ChatFormatting.GRAY);
                    return 1;
                })));
    }

    /**
     * {@code /yukkuri relay <command>}: runs another command with its answer sent to the players near the command position.
     * A button runs from a command block whose output nobody sees; the status, shop and household readings would vanish there.
     * The relayed command runs at permission level 2, like the button itself.
     */
    public static LiteralArgumentBuilder<CommandSourceStack> relay() {
        return Commands.literal("relay").requires(s -> s.hasPermission(2))
                .then(Commands.argument("command", StringArgumentType.greedyString()).executes(c -> {
                    var source = c.getSource();
                    var level = source.getLevel();
                    var at = source.getPosition();
                    var sink = new CommandSource() {
                        @Override public void sendSystemMessage(Component message) {
                            var line = message.copy().withStyle(ChatFormatting.WHITE);
                            for (var player : level.players()) if (player.position().distanceToSqr(at) < 96.0 * 96.0) player.sendSystemMessage(line);
                        }
                        @Override public boolean acceptsSuccess() { return true; }
                        @Override public boolean acceptsFailure() { return true; }
                        @Override public boolean shouldInformAdmins() { return false; }
                    };
                    var relayed = new CommandSourceStack(sink, at, source.getRotation(), level, 2, "playground", Component.literal("playground"),
                            source.getServer(), source.getEntity());
                    source.getServer().getCommands().performPrefixedCommand(relayed, StringArgumentType.getString(c, "command"));
                    return 1;
                }));
    }

    /** Like relay, but sends the complete captured result to one player's paginated read-only report. */
    public static LiteralArgumentBuilder<CommandSourceStack> readout() {
        return Commands.literal("readout").requires(s -> s.hasPermission(2))
                .then(Commands.argument("command", StringArgumentType.greedyString()).executes(ReadoutReport.EXECUTOR));
    }

    private ScenarioCommands() {}
}
