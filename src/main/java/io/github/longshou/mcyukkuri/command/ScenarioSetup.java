package io.github.longshou.mcyukkuri.command;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.random.ModRandom;

import io.github.longshou.mcyukkuri.entity.DomainHooks;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.registry.ModEntities;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import net.minecraft.world.entity.MobSpawnType;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.settlement.BanditLook;
import io.github.longshou.mcyukkuri.settlement.Burrowing;
import io.github.longshou.mcyukkuri.settlement.NaturalShelter;
import io.github.longshou.mcyukkuri.settlement.SettlementData;
import io.github.longshou.mcyukkuri.settlement.SettlementEvents;
import io.github.longshou.mcyukkuri.settlement.ShelterBlock;
import io.github.longshou.mcyukkuri.settlement.ShelterPlacement;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.house.HouseNestBlockEntity;
import io.github.longshou.mcyukkuri.settlement.Homes;
import io.github.longshou.mcyukkuri.settlement.VillageStrays;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import io.github.longshou.mcyukkuri.headwear.HatGeometry;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.motor.Held;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.tags.FluidTags;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.commands.SummonCommand;
import net.minecraft.util.RandomSource;

/**
 * Starting conditions of the playground scenarios that cannot be written into entity NBT: relationships, a claimed
 * nest, a real conception, the independence project. Every method only sets the beginning of an ordinary process and
 * returns a refusal text (or null on success); nothing here controls an entity afterwards.
 */
final class ScenarioSetup {
    private static final DynamicCommandExceptionType INVALID_ROLL = new DynamicCommandExceptionType(
            value -> Component.literal("Invalid scene actor variation: " + value));

    static int summon(CommandSourceStack source, String pool, Vec3 pos, CompoundTag nbt) throws CommandSyntaxException {
        if (!nbt.hasUUID("UUID")) throw INVALID_ROLL.create("summon requires an actor UUID");
        var variants = new ArrayList<YukkuriVariant>();
        for (String key : pool.split(",", -1)) {
            var variant = Arrays.stream(YukkuriVariant.values()).filter(v -> v.assetId().equals(key)).findFirst();
            variants.add(variant.orElseThrow(() -> INVALID_ROLL.create(key)));
        }
        var random = ModRandom.scene(source.getLevel(), nbt.getUUID("UUID"), 0);
        var variant = variants.get(random.nextInt(variants.size()));
        var type = BuiltInRegistries.ENTITY_TYPE.getHolder(MCYukkuri.id(variant.assetId())).orElseThrow();
        var body = (YukkuriEntity) SummonCommand.createEntity(source, type, pos, nbt, false);
        GameplayLog.event(body, "scenario", "summon pool={} species={}", pool, variant.assetId());
        return 1;
    }

    private record Range(double lo, double hi) {
        double roll(RandomSource random) {
            return lo == hi ? lo : lo + random.nextDouble() * (hi - lo);
        }
        int rollInt(RandomSource random) { return random.nextIntBetweenInclusive((int) lo, (int) hi); }
    }

    private static Range range(ListTag list, String key) throws CommandSyntaxException {
        if (list.size() == 2 && list.get(0) instanceof NumericTag a && list.get(1) instanceof NumericTag b) {
            double lo = a.getAsDouble(), hi = b.getAsDouble();
            if (lo >= 0 && hi <= 100 && lo <= hi && (key.equals("energy") || key.equals("nutrition")
                    || lo == Math.rint(lo) && hi == Math.rint(hi))) return new Range(lo, hi);
        }
        throw INVALID_ROLL.create(key);
    }

    private static <E extends Enum<E>> E choice(ListTag pool, E[] values, RandomSource random, String key)
            throws CommandSyntaxException {
        var options = new ArrayList<E>();
        for (var element : pool) {
            if (!(element instanceof StringTag name)) throw INVALID_ROLL.create(key);
            options.add(Arrays.stream(values).filter(value -> value.name().equalsIgnoreCase(name.getAsString()))
                    .findFirst().orElseThrow(() -> INVALID_ROLL.create(name.getAsString())));
        }
        return options.get(random.nextInt(options.size()));
    }

    static int vary(CommandSourceStack source, YukkuriEntity body, CompoundTag spec) throws CommandSyntaxException {
        var random = ModRandom.scene(source.getLevel(), body.getUUID(), 1);
        var kind = body.subspecies().kind();
        var congenital = body.subspecies().congenital();
        var identity = SceneIdentity.UNCHANGED;
        var values = new LinkedHashMap<String, Range>();
        for (String key : spec.getAllKeys().stream().sorted().toList()) {
            if (!(spec.get(key) instanceof ListTag pool) || pool.isEmpty()) throw INVALID_ROLL.create(key);
            switch (key) {
                case "form" -> kind = choice(pool, Arrays.stream(SubspeciesLife.Kind.values())
                        .filter(value -> value.fits(body.getVariant())).toArray(SubspeciesLife.Kind[]::new), random, key);
                case "congenital" -> congenital = choice(pool, SubspeciesLife.Congenital.values(), random, key);
                case "identity" -> identity = choice(pool, SceneIdentity.values(), random, key);
                case "intelligence", "friendliness", "boldness", "attachment", "self_control",
                     "picky", "nutrition", "energy" -> values.put(key, range(pool, key));
                default -> throw INVALID_ROLL.create(key);
            }
        }
        if (spec.contains("form") || spec.contains("congenital")) body.subspecies().set(kind, congenital);
        Map<String, Number> rolled = new LinkedHashMap<>();
        values.forEach((key, limits) -> {
            switch (key) {
                case "nutrition", "energy" -> {
                    float value = (float) limits.roll(random);
                    body.life().setNeed(key, value);
                    rolled.put(key, value);
                }
                case "picky" -> {
                    body.life().setPickiness(limits.rollInt(random));
                    rolled.put(key, body.life().pickiness());
                }
                default -> {
                    var trait = Trait.valueOf(key.toUpperCase(Locale.ROOT));
                    var personality = body.life().personality();
                    personality.setTrait(trait, limits.rollInt(random));
                    rolled.put(key, personality.trait(trait));
                }
            }
        });
        if (identity == SceneIdentity.STRAY) {
            body.pet().markTownRoots();
            VillageStrays.rootInScene(body);
        }
        if (identity == SceneIdentity.WILD_FAMILY) body.pet().leaveTownLife();
        body.body().syncStageHealth();
        GameplayLog.event(body, "scenario", "vary species={} form={} congenital={} identity={} rolled={}",
                body.getVariant().assetId(), kind, congenital, body.status().identity().id(), rolled);
        return 1;
    }

    private enum SceneIdentity { UNCHANGED, WILD_FAMILY, STRAY }

    /** Initial community identity for explicitly summoned households; movement and settlement remain ordinary AI. */
    static int community(YukkuriEntity leader, List<YukkuriEntity> members, BlockPos centre, SettlementData.Kind kind) {
        if (!leader.family().adult() || !members.contains(leader) || members.stream().anyMatch(e -> e.settlement().group() != null)) return 0;
        var level = (ServerLevel) leader.level();
        var group = new SettlementData.Group(ModRandom.identity(leader.getRandom()), kind, centre, leader.getUUID());
        SettlementData.get(level).add(group);
        members.forEach(e -> e.settlement().join(group));
        // A scripted band starts with the real wear a spawned one does (BanditLook); its members' own numbers are the scene's.
        if (kind == SettlementData.Kind.BANDITS) BanditLook.outfit(group, members);
        GameplayLog.event(leader, "settlement", "scenario community initialized group={} centre={} members={}", group.id, centre, members.stream().map(YukkuriEntity::getUUID).toList());
        return members.size();
    }

    /** Parent and child become real kin. With {@code newborn} the baby also keeps its first-stool and movement care. */
    static String kin(YukkuriEntity parent, YukkuriEntity child, boolean newborn) {
        String refusal = kinRefusal(parent, child, newborn);
        if (refusal != null) return refusal;
        if (parent.family().caresFor(child)) {
            if (newborn) child.childhood().newborn();
            return null;
        }
        var level = (ServerLevel)parent.level();
        child.family().linkParents(parent, null);
        if (newborn) child.childhood().newborn();
        FamilyData.get(level).register(child);
        return null;
    }

    /** Read-only gate for callers that need to reserve physical space before committing a real family ledger entry. */
    static String kinRefusal(YukkuriEntity parent, YukkuriEntity child, boolean newborn) {
        if (parent == child || !(parent.level() instanceof ServerLevel level) || parent.level() != child.level()
                || !parent.isAlive() || !child.isAlive() || !parent.family().adult() || child.family().adult())
            return "亲子关系没能建立：亲油要是成年，子油要未成年且在同一维度。";
        if (parent.family().caresFor(child)) {
            if (!newborn) return null;
            if (child.family().stage() != FamilyLife.Stage.BABY || child.childhood().active() || parent.childhood().active()
                    || child.family().active() || parent.family().active()) return "亲子已经建立，且幼体不是新生或双方正忙于照护。";
            return null;
        }
        if (child.family().mother() != null || child.family().father() != null || child.family().birthId() != null)
            return "子油已经有别的亲缘。";
        if (newborn && (child.family().stage() != FamilyLife.Stage.BABY || child.childhood().active() || parent.childhood().active()
                || child.family().active() || parent.family().active())) return "首便/学起跳场景要求幼体仍是新生赤油。";
        return null;
    }

    /** Two individuals who know and like each other (both directions), so the ordinary affection logic can pair them. */
    static void bond(YukkuriEntity first, YukkuriEntity second) {
        var data = YukkuriWorldData.get((ServerLevel)first.level());
        data.relate(first.getUUID(), second.getUUID(), 30 - data.affinity(first.getUUID(), second.getUUID()));
        data.relate(second.getUUID(), first.getUUID(), 30 - data.affinity(second.getUUID(), first.getUUID()));
    }

    /** Moves both directions of a pair's affinity by the same amount, so a scene can stage a settled grudge. */
    static void relate(YukkuriEntity first, YukkuriEntity second, int delta) {
        var data = YukkuriWorldData.get((ServerLevel)first.level());
        data.relate(first.getUUID(), second.getUUID(), delta);
        data.relate(second.getUUID(), first.getUUID(), delta);
    }

    /** Sticks go into the doorway stock of the individual's own den through the ordinary deposit (it holds three at most); returns how many were taken. */
    static int twigs(YukkuriEntity y, int count) {
        var shelter = y.habitat().shelter();
        if (shelter == null) return -1;
        int put = 0;
        for (int i = 0; i < count; i++) if (shelter.deposit(new ItemStack(Items.STICK))) put++;
        return put;
    }

    /** The soaked-burrow collapse of the individual's own den, without waiting for the long rain and its odds; false when it has none or the event refuses. */
    static boolean collapse(YukkuriEntity y) {
        var shelter = y.habitat().shelter();
        return shelter != null && y.level() instanceof ServerLevel server && SettlementEvents.tryCollapse(server, shelter);
    }

    /** Dig a hollow through {@link Burrowing#plan} and register it with {@link Homes#recognise}, using the same path as survival excavation. */
    static String burrow(ServerLevel level, BlockPos mouth, String directionName, int want) {
        var dir = Direction.byName(directionName.toLowerCase(Locale.ROOT));
        if (dir == null || !dir.getAxis().isHorizontal()) return "方向须为 north、south、east 或 west。";
        var plan = Burrowing.plan(level, mouth, dir, want);
        if (plan == null) {
            GameplayLog.world(level, "scenario", "burrow refused mouth={} dir={} want={} reason=plan_null", mouth.toShortString(), dir.getName(), want);
            return "该处不能按 Burrowing 规则挖出至少 " + Burrowing.MIN_CELLS + " 格的洞穴。";
        }
        for (var cell : plan.cells()) level.destroyBlock(cell, false);
        var core = Homes.recognise(level, plan.doorway(), plan.facing());
        if (core == null) return "挖出后没能识别为洞穴住所：" + plan.doorway().toShortString();
        core.initializeEncounter(Math.max(1, Math.min(4, core.beds().size() / 2)));
        GameplayLog.world(level, "scenario", "burrow mouth={} dir={} want={} cells={} doorway={} facing={} beds={}",
                mouth.toShortString(), dir.getName(), want, plan.cells().size(), plan.doorway().toShortString(),
                plan.facing().getName(), core.beds().size());
        return null;
    }

    /** The nest (or shelter, or house nest) at {@code pos} becomes this individual's home. */
    static boolean home(YukkuriEntity y, BlockPos pos) {
        if (y.level().getBlockEntity(pos) instanceof HouseNestBlockEntity nest) return y.house().choose(nest);
        var shelter = ShelterBlock.shelter(y.level(), pos);
        // a south-facing cave doorway that qualifies is registered as a home first (terrain untouched), like the generator does
        if (shelter == null && y.level() instanceof ServerLevel server && Homes.canRecognise(server, pos, Direction.SOUTH))
            shelter = Homes.recognise(server, pos, Direction.SOUTH);
        if (shelter != null) return y.habitat().choose(shelter);
        return y.life().assignHome(GlobalPos.of(y.level().dimension(), pos));
    }

    /** A real egg brood in the pair's claimed house nest, ready for the ordinary care and relocation rules. */
    static String eggs(YukkuriEntity mother, YukkuriEntity father) {
        if (!(mother.level() instanceof ServerLevel level) || father.level() != level || mother == father
                || !mother.profile().houseBody() || !father.profile().houseBody()
                || !mother.family().adult() || !father.family().adult()) return "卵生场景需要同一维度的两只成年家油。";
        var nest = mother.house().nest();
        if (nest == null || father.house().nest() != nest) return "双亲要先认下同一个完整家油窝。";
        if (mother.distanceToSqr(father) > 9 || mother.distanceToSqr(Vec3.atCenterOf(nest.getBlockPos())) > 9
                || father.distanceToSqr(Vec3.atCenterOf(nest.getBlockPos())) > 9)
            return "双亲要在窝边三格内相聚。";
        var data = FamilyData.get(level);
        mother.family().arrange(father.getUUID());
        father.family().arrange(mother.getUUID());
        try {
            String reason = data.conceiveRefusal(mother, father, FamilyData.BirthKind.EGG,
                    GlobalPos.of(level.dimension(), nest.getBlockPos()));
            if (reason != null) return "真实产卵条件未满足：" + reason + "（没有创建胎次）。";
            if (!nest.createClutch(mother, father)) return "窝要完整、干净、未被扰动、有四份食物且没有旧卵或残壳。";
        } finally {
            mother.family().arrange(null);
            father.family().arrange(null);
        }
        mother.syncFamily(); father.syncFamily();
        return null;
    }

    /**
     * A real LIVE conception for an adult pair, then the brood is brought to the end of its term. {@code caught}: a Marisa
     * father has time to come over (400 ticks before term; he takes his hat off near term); {@code natural}: the full approach lead before term (the site beat needs more than the nest grace to walk into her nest). Who
     * catches, and whether there is a hat, a nest or her own boat, comes from the real pair and their home (decision R5), never
     * from here.
     * {@code stem}: a new STEM conception (a hatted Marisa father sets the hat under it).
     * {@code near_term}: a live conception shortly before the birth's own lead, so the mother lives in the water first
     * and only then returns ashore.
     */
    static String birth(YukkuriEntity mother, YukkuriEntity father, String outcome) {
        return birth(mother,father,outcome,List.of());
    }
    static String birth(YukkuriEntity mother, YukkuriEntity father, String outcome,List<Float> sizes) {
        if (!(mother.level() instanceof ServerLevel level) || father.level() != level || mother == father
                || !mother.family().adult() || !father.family().adult()) return "接生场景要在同一维度放两只成年个体。";
        if (!Set.of("natural", "caught", "stem", "near_term", "pregnant").contains(outcome)) return "结果必须为 natural、caught、stem、near_term 或 pregnant。";
        if(sizes.size()>5||sizes.stream().anyMatch(size->!Float.isFinite(size)||size<.1f||size>.19f))return "出生体型须为一至五个 0.10–0.19 的数值。";
        boolean stem = outcome.equals("stem");
        if (mother.distanceToSqr(father) > 256) return "父油要在母油十六格内。";
        if (!stem && mother.family().brood() != null) return "母油已经有胎次，不会覆盖。";
        if (stem && !FamilyData.get(level).canCarryMore(mother.getUUID(), FamilyData.BirthKind.STEM))
            return "母油已有非茎胎次或已满三根茎。";
        // Where she lives now: a nest within two blocks, or (aquatic) the boat she rides; the brood is anchored there.
        var home = mother.life().homeStand();
        // Her nest is the home the scene assigned, wherever she wandered in the two seconds before this command.
        if (home == null && mother.life().home() != null && mother.life().home().dimension().equals(level.dimension()))
            home = mother.life().home().pos();
        boolean boat = mother.getVehicle() instanceof PlacedHatEntity hat && hat == PlacedHatEntity.find(mother);
        if (home == null && !boat) return "母油需要两格内可用的窝位，或正乘在自己浮在水上的帽子里。";
        var data = FamilyData.get(level);
        var anchor = GlobalPos.of(level.dimension(), home != null ? home : mother.blockPosition());
        FamilyData.Brood brood;
        // Skip courtship only: fertility, food, health, kinship, population and the ledger all still apply.
        mother.family().arrange(father.getUUID());
        father.family().arrange(mother.getUUID());
        try {
            var kind = stem ? FamilyData.BirthKind.STEM : FamilyData.BirthKind.LIVE;
            String reason = data.conceiveRefusal(mother, father, kind, anchor,sizes);
            if (reason != null) return "真实受孕条件未满足：" + reason + "（没有创建胎次）。";
            brood = data.conceive(mother, father, kind, anchor,sizes);
        } finally {
            mother.family().arrange(null);
            father.family().arrange(null);
        }
        if (brood == null) return "真实受孕没有成功。";
        if (outcome.equals("pregnant")) {
            brood.elapsed = brood.duration / 4;
        } else if (!stem) {
            var helper = FamilyLife.catcher(mother, brood);
            // A catcher joins her at once and takes his hat off only near term (LiveBirth hat_wait); joining her and setting the hat
            // down took 143-358 ticks in ten smoke runs and her labour waits for the hat, so 400 ticks start the scene close to term.
            int lead = outcome.equals("near_term") ? FamilyLife.shoreBirthLead() + 800 : outcome.equals("caught") ? 400 : FamilyLife.shoreBirthLead();
            brood.elapsed = Math.max(0, brood.duration - lead);
            data.setDirty();
            if (outcome.equals("caught") && helper == null)
                return "已进入临产，但没有人能接：父油要是戴帽的魔理沙、认识母油并在十六格内；这一胎会按普通规则发生。";
        }
        mother.setNoAi(false); father.setNoAi(false);
        mother.setPersistenceRequired(); father.setPersistenceRequired();
        mother.syncFamily(); father.syncFamily();
        return null;
    }

    /**
     * Parent and teen are put into one family group in a real shelter at {@code home} (a south-facing cave doorway), and the
     * teen's independence is armed: the next daytime chance it leaves, with a farewell when the parent is near. Nothing else
     * is scripted; the departure, the search for a place and the digging are the ordinary behaviour.
     */
    static String independence(YukkuriEntity parent, YukkuriEntity teen, BlockPos home) {
        if (!(parent.level() instanceof ServerLevel level) || parent == teen || teen.level() != level
                || !parent.family().adult() || teen.family().adult()) return "独立场景要成年和亚成两只都在场。";
        if (!teen.childhood().canLiveIndependently()
                || !parent.getUUID().equals(teen.family().mother()) && !parent.getUUID().equals(teen.family().father()))
            return "亚成还不能独立生活，或两只不是亲子（先用 kin 建立亲子）。";
        if (parent.habitat().hasMemory() || teen.habitat().hasMemory() || parent.settlement().groupId() != null
                || teen.settlement().groupId() != null) return "两只已经有住所或群落。";
        var survey = NaturalShelter.survey(level, home, Direction.SOUTH);
        if (survey == null || survey.beds().size() < 2) return "旧家洞口 " + home.toShortString() + " 不是一个完整的朝南洞穴。";
        if (!level.getBlockState(home).isAir()) return "洞口格子被占用。";
        var plan = new ShelterPlacement.Plan(home, ShelterBlock.Kind.BURROW, Direction.SOUTH);
        if (!ShelterPlacement.canPlace(level, plan)) return "洞口位置放不下住所。";
        var group = new SettlementData.Group(ModRandom.identity(parent.getRandom()), SettlementData.Kind.FAMILY, home, null);
        var placed = ShelterPlacement.place(level, plan);
        if (placed == null) return "住所没能放进洞里。";
        placed.shelter().initializeEncounter(2);
        SettlementData.get(level).add(group);
        parent.settlement().join(group);
        teen.settlement().join(group);
        if (!parent.habitat().choose(placed.shelter()) || !teen.habitat().choose(placed.shelter())) {
            SettlementData.get(level).remove(group.id);
            return "两只没能认下同一个窝。";
        }
        for (var actor : new YukkuriEntity[]{parent, teen}) {
            var life = actor.life().save();
            life.putFloat("Nutrition", 100); life.putFloat("Energy", 100);
            life.putFloat("Bladder", 0); life.putFloat("Urine", 0); life.putFloat("Dryness", 0);
            actor.life().load(life);
        }
        teen.independence().arm();
        return null;
    }

    /** Real initial seats: captain first, then admitted young. A refusal leaves already seated riders in place.
     *  Food uses the same counted store as a player's click. Everything afterwards is ordinary physics and AI. */
    static String afloat(YukkuriEntity owner, Vec3 at, boolean aboard, List<YukkuriEntity> young, int food, boolean middle, boolean stick, float facing) {
        if (!(owner.level() instanceof ServerLevel level) || !owner.isAlive()) return "帽主要是活着的魔理沙。";
        var water = BlockPos.containing(at);
        if (!level.getFluidState(water).is(FluidTags.WATER) || !level.getFluidState(water.above()).isEmpty())
            return "目标格 " + water.toShortString() + " 不是水面（要是水，且上方不是水）。";
        for (var child : young) {
            if (child == owner || child.isPassenger() || child.isVehicle()) return child.getName().getString() + " 已经在乘坐或背着别的个体。";
            String refusal = kinRefusal(owner, child, false);
            if (refusal != null) return refusal;
        }
        var hat = PlacedHatEntity.setDown(owner, at, owner.getYRot(), HatGeometry.Role.HELPER);
        if (hat == null) return "帽子没能放下：" + PlacedHatEntity.lastRefusal() + "。水面托不住整顶帽体时（吃水不够或帽檐压到岸），把落点往水里挪一格。";
        if (stick && !hat.stow(new ItemStack(Items.STICK))) return takeBack(owner, hat, "帽子没能收下木棍，帽子已收回。");
        // The stick starts in her own grip, as one she took up herself.
        if (stick) owner.life().custody().placeKit(Held.Place.GRIP, null, null, "scenario");
        for (var child : young) kin(owner, child, false);
        var riders = new ArrayList<YukkuriEntity>();
        if (aboard) riders.add(owner);
        riders.addAll(young.stream().sorted(Comparator.comparingDouble((YukkuriEntity y) -> -y.growthScale() * y.getScale())).toList());
        for (var body : riders) {
            float yaw = hat.getYRot() + (body == owner ? facing : 0);
            Motor.placementFacing(body, yaw);
            var seat = hat.restSpot(body);
            if (seat == null) return body.getName().getString() + " 没有合适座位（no_room），已入座者保留原位。";
            Motor.relocate(body, seat.world(), yaw, "scenario_initial_seat");
            if (!seat.land(body, "scenario_afloat")) return body.getName().getString() + " 没能坐上帽子。";
            GameplayLog.event(body, "hat", "scenario place hat={} place={} local={}", hat.getUUID(), seat.kind(), GameplayLog.at(seat.local()));
        }
        if (food != 0) {
            food = hat.behavior().stock(hat, new ItemStack(Items.APPLE), food);
            if (food == 0) {
                for (var aboardNow : List.copyOf(hat.getPassengers()))
                    if (aboardNow instanceof YukkuriEntity y) Motor.dismount(y, y.position(), Vec3.ZERO, "scenario_undo");
                return takeBack(owner, hat, "帽子没能装粮（原因见日志 [hat] stores refused），帽子已收回。");
            }
        }
        GameplayLog.event(owner, "hat", "scenario afloat prepared hat={} water={} owner_aboard={} young={} young_at={} food={} owner_local_hat_units={}",
                hat.getUUID(), water.toShortString(), aboard, young.size(), middle ? "middle" : "front", food,
                aboard ? GameplayLog.at(hat.riders().local(owner.getUUID())) : "ashore");
        return null;
    }

    /**
     * {@code count} adult aquatic marisa join the world beside {@code at} (two blocks apart along z) the way a natural spawn places
     * them: an ordinary creation, then the natural-spawn hook ({@code DomainHooks.spawned}, cause natural) before they are added,
     * so one by calm water rides her own hat from her first tick and one with no water near stays ashore and logs why. The
     * settlement discovery a vanilla natural spawn can also start is not part of it.
     */
    static String spawn(ServerLevel level, BlockPos at, int count) {
        for (int i = 0; i < count; i++) {
            var pos = at.offset(0, 0, 2 * i);
            // vanilla's creation places and initialises it (as /summon does); the kind is set the way a settlement sets an aquatic family's
            if (!(ModEntities.forVariant(YukkuriVariant.MARISA).create(level, null, pos, MobSpawnType.COMMAND, false, false) instanceof YukkuriEntity body))
                return "实体没能创建。";
            body.subspecies().set(SubspeciesLife.Kind.AQUATIC_MARISA, SubspeciesLife.Congenital.NORMAL);
            body.addTag("scn");
            DomainHooks.spawned(body, "natural");
            level.addFreshEntityWithPassengers(body);
        }
        return null;
    }

    private static String takeBack(YukkuriEntity owner, PlacedHatEntity hat, String reason) {
        owner.life().returnAccessory(owner.getUUID(), hat.launchToken(), null);
        hat.state(PlacedHatEntity.State.RESCUED);
        return reason;
    }

    private ScenarioSetup() {}
}
