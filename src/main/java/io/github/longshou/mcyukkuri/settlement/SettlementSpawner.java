package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.random.ModRandom;

import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.DomainHooks;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.family.FamilyConfig;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.human.TownAware;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.registry.ModEntities;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.settlement.site.SiteBuilder;
import io.github.longshou.mcyukkuri.settlement.site.SitePlanner;
import io.github.longshou.mcyukkuri.settlement.site.SiteSlot;
import io.github.longshou.mcyukkuri.settlement.site.SiteTier;
import io.github.longshou.mcyukkuri.settlement.site.SiteWorld;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import org.slf4j.LoggerFactory;

/** Places physical shelters on dry free ground without replacing solid blocks or loading remote chunks. */
public final class SettlementSpawner {
    public enum Preset { WANDERER, FAMILY, FOREST, FOREST_LED, BANDITS }
    public static final TagKey<Biome> FORESTS = TagKey.create(Registries.BIOME, MCYukkuri.id("forest_settlements"));
    /** Wild common species in the natural-spawn order of {@code neoforge/biome_modifier/yukkuri_spawns.json}. */
    private static final YukkuriVariant[] COMMON = {YukkuriVariant.REIMU, YukkuriVariant.MARISA, YukkuriVariant.CHEN,
            YukkuriVariant.ALICE, YukkuriVariant.PATCHOULI, YukkuriVariant.MYON};
    /** The same weights as that spawn list: reimu and marisa 8, the other four 2. */
    private static final int[] COMMON_WEIGHTS = {8, 8, 2, 2, 2, 2};
    private static final int COMMON_WEIGHT_TOTAL = Arrays.stream(COMMON_WEIGHTS).sum();
    /** One weighted draw from {@link #COMMON}: wild settlement members, bands and village strays all share this pick. */
    static YukkuriVariant commonVariant(ServerLevel level) {
        int roll = ModRandom.world(level).nextInt(COMMON_WEIGHT_TOTAL);
        for (int i = 0; i < COMMON.length - 1; i++) if ((roll -= COMMON_WEIGHTS[i]) < 0) return COMMON[i];
        return COMMON[COMMON.length - 1];
    }
    static YukkuriEntity common(ServerLevel level) {
        return ModEntities.forVariant(commonVariant(level)).create(level);
    }
    public static void discover(YukkuriEntity seed) {
        ServerLevel level = (ServerLevel)seed.level();
        if (!YukkuriConfig.NATURAL_SPAWNS.get() || !YukkuriConfig.COMMUNITIES.get() || seed.profile().houseBody()) return;
        if (seed.pet().townRoots()) return;
        if (TownAware.inTown(level, seed.blockPosition())) {
            VillageStrays.discover(seed);
            return;
        }
        // Roll aquatic Marisa here instead of chunkgen finalizeSpawn, because neighbour chunks are loaded and calm water/plants are readable.
        // Aquatic families use the same persisted per-region ledger (own channel so a land group in the tile corner never starves a lake).
        boolean onWater = !level.getFluidState(seed.blockPosition().below()).isEmpty() || seed.isInWater();
        boolean wasAquatic = seed.profile().aquatic();
        BlockPos bank = seed.getVariant() == YukkuriVariant.MARISA ? calmWaterBank(level, seed.blockPosition(), 28) : null;
        if (bank != null && (wasAquatic || seed.subspecies().kind() == SubspeciesLife.Kind.NORMAL)) {
            int regionSize = YukkuriConfig.DISCOVER_REGION_SIZE.get();
            var data = SettlementData.get(level);
            boolean noAquaticNear = level.getEntitiesOfClass(YukkuriEntity.class, new AABB(bank).inflate(64),
                    y -> y != seed && y.profile().aquatic()).isEmpty();
            if (noAquaticNear && data.discoverAquatic(bank, regionSize)) {
                int plants = countWaterPlants(level, bank, 16);
                int adultNeed = 2 * WATER_PLANTS_PER_ADULT;
                var biome = level.getBiome(seed.blockPosition());
                int oneIn = biome.is(Biomes.RIVER) || biome.is(Biomes.SWAMP) ? 1 : 2;
                if (plants >= adultNeed && (wasAquatic || seed.getRandom().nextInt(oneIn) == 0)) {
                    if (!wasAquatic) seed.subspecies().set(SubspeciesLife.Kind.AQUATIC_MARISA, SubspeciesLife.Congenital.NORMAL);
                    var aqua = spawnAquaticFamily(level, bank, plants, seed);
                    if (!aqua.isEmpty()) return;
                    if (!wasAquatic) seed.subspecies().set(SubspeciesLife.Kind.NORMAL, SubspeciesLife.Congenital.NORMAL);
                } else {
                    trace("aquatic family skipped: plants=" + plants + "/" + adultNeed + " at " + bank.toShortString());
                }
            }
        }
        if (seed.profile().aquatic()) {
            if (!onWater) seatIfAquatic(seed);
            else seed.discard();
            return;
        }
        // Chunk generation bypasses SpawnPlacements; never leave a land kind stranded on river or swamp water.
        if (onWater) {
            seed.discard();
            return;
        }
        if (!SettlementData.get(level).discover(seed.blockPosition(), YukkuriConfig.DISCOVER_REGION_SIZE.get())) {
            // Chunk generation bypasses SpawnPlacements; drop most extra ungrouped spawns inside an already-discovered region
            // so lone wild singles stay the exception rather than crowding beside existing groups.
            var person = FamilyData.get(level).person(seed.getUUID());
            if (!seed.getVariant().isPredator() && seed.settlement().group() == null
                    && (person == null || person.partner() == null)
                    && seed.getRandom().nextInt(10) != 0) {
                seed.discard();
            }
            return;
        }
        int spacing = YukkuriConfig.SETTLEMENT_MIN_SPACING.get();
        Preset preset = Preset.WANDERER;
        if (level.getBiome(seed.blockPosition()).is(FORESTS) && !nearSettlement(level, seed.blockPosition(), spacing)
                && seed.getRandom().nextInt(100) < YukkuriConfig.FOREST_CHANCE.get()) {
            preset = seed.getRandom().nextInt(100) < YukkuriConfig.LEADER_CHANCE.get() ? Preset.FOREST_LED : Preset.FOREST;
        } else {
            int roll = seed.getRandom().nextInt(100);
            if (roll < YukkuriConfig.FAMILY_CHANCE.get()) preset = Preset.FAMILY;
            else if (roll < Math.min(100, YukkuriConfig.FAMILY_CHANCE.get() + YukkuriConfig.BANDIT_CHANCE.get())) preset = Preset.BANDITS;
        }
        if (preset == Preset.FOREST || preset == Preset.FOREST_LED) {
            var built = spawnNaturalSettlement(level, seed.blockPosition(), preset, seed);
            if (!built.isEmpty()) return;
            preset = Preset.FAMILY;
        }
        spawn(level, seed.blockPosition(), preset, seed);
        seatIfAquatic(seed);
    }
    private static void seatIfAquatic(YukkuriEntity seed) {
        if (seed.profile().aquatic() && !seed.isPassenger()) DomainHooks.spawned(seed, "settlement");
    }
    private static boolean nearSettlement(ServerLevel level, BlockPos pos, int spacing) {
        double maxSqr = (double)spacing * spacing;
        for (var group : SettlementData.get(level).groups())
            if (group.kind == SettlementData.Kind.FOREST && group.center.distSqr(pos) < maxSqr) return true;
        return SiteLife.vacantNear(level, pos, Math.max(48, spacing / 2)) != null;
    }
    public static List<YukkuriEntity> spawn(ServerLevel level, BlockPos origin, Preset preset) {
        return spawn(level, origin, preset, null);
    }
    /**
     * Populates a planned site (settlement/site): a leader in the longhouse if the composition has one, every household in
     * its own burrow, the first stock on the granary piles. Fails without side effects when the site cannot take the group.
     */
    public static List<YukkuriEntity> spawnAtSite(ServerLevel level, SettlementData.Site site, SettlementComposition composition) {
        return spawnAtSite(level, site, composition, false);
    }
    /**
     * @param forced true for an explicit administrator or exhibit placement: the density cap meant for natural generation
     *               (people within 32 blocks, so neighbouring plots would crowd each other out) does not apply
     */
    public static List<YukkuriEntity> spawnAtSite(ServerLevel level, SettlementData.Site site, SettlementComposition composition, boolean forced) {
        var plaza = site.first(SiteSlot.Kind.PLAZA);
        if (plaza == null || !site.vacant()) return fail("the site has no plaza or is already occupied");
        return seated(spawn(level, plaza.anchor(), composition.leader() ? Preset.FOREST_LED : Preset.FOREST, null, site, composition, forced), null);
    }
    private static List<YukkuriEntity> spawn(ServerLevel level, BlockPos origin, Preset preset, YukkuriEntity seed) {
        return seated(spawn(level, origin, preset, seed, null, null, false), seed);
    }
    /** A generated member joins the world by nature too: an add-on may seat it at home, parents before their young (the order of
     *  the members); the seed already had its own natural spawn. */
    private static List<YukkuriEntity> seated(List<YukkuriEntity> members, YukkuriEntity seed) {
        for (var member : members) if (member != seed) DomainHooks.spawned(member, "settlement");
        return members;
    }
    private static List<YukkuriEntity> spawn(ServerLevel level, BlockPos origin, Preset preset, YukkuriEntity seed,
                                             SettlementData.Site site, SettlementComposition fixed, boolean forced) {
        if (preset == Preset.BANDITS) return spawnBandits(level, origin, seed);
        boolean forest = preset == Preset.FOREST || preset == Preset.FOREST_LED;
        FAILURE.remove();
        var composition = fixed != null ? fixed : SettlementComposition.sample(preset, ModRandom.world(level));
        int count = preset == Preset.WANDERER ? 1 : composition.size();
        int cap = forest ? Math.min(YukkuriConfig.COMMUNITY_SPAWN_CAP.get(), YukkuriConfig.COMMUNITY_POPULATION_CAP.get())
                : Math.min(YukkuriConfig.LOCAL_SPAWN_CAP.get(), FamilyConfig.POPULATION_CAP.get());
        if (!level.hasChunkAt(origin) || !forced && FamilyData.get(level).population(level,
                origin) + count - (seed == null ? 0 : 1) > cap) return fail("population cap "+cap+" within 32 blocks reached");
        YukkuriEntity probe = ModEntities.REIMU.get().create(level);
        if (probe == null || site == null && !probe.life().dryStand(origin)) return fail("the plaza "+origin.toShortString()+" is not a dry standing place");
        boolean seedLeader = seed != null && composition.leader() && seed.getVariant() == YukkuriVariant.PATCHOULI;
        List<Integer> units = new ArrayList<>();
        if (seedLeader) units.add(1);
        composition.households().forEach(h -> units.add(h.size()));
        if ((composition.leader() && !seedLeader) || preset == Preset.WANDERER) units.add(1);
        // Town strays look for cartons that are already on the street, placed by the village template or a player.
        if (seed == null && preset == Preset.WANDERER && TownAware.inTown(level, origin)) {
            var stray = common(level);
            if (stray==null) return List.of();
            Motor.relocate(stray,Vec3.atBottomCenterOf(origin),stray.getYRot(),"settlement_spawn");
            if (!level.noCollision(stray)||!level.addFreshEntity(stray)) return List.of();
            stray.pet().markTownRoots();
            return List.of(stray);
        }
        Map<BlockPos, BlockState> dugBackup = null;
        var plans=site!=null?SiteLife.allocate(level,site,units,composition,seedLeader):plans(probe,origin,units,forest?24:12);
        if(plans.size()!=units.size()&&site==null&&preset==Preset.FAMILY&&units.size()==1) {
            var dug=digFamilyPlan(level,probe,origin,units.getFirst());
            if(dug!=null){plans=List.of(dug.plan());dugBackup=dug.before();}
            else return spawnSurfaceFamily(level,origin,composition,seed);
        }
        if(plans.size()!=units.size()){trace("No complete set of sites: "+preset+" "+units);return List.of();}
        List<BlockPos> sites=new ArrayList<>();List<Integer> rooms=new ArrayList<>();
        for(int room=0;room<plans.size();room++) {
            var beds=plans.get(room).beds(level);
            for(int i=0;i<units.get(room);i++){sites.add(beds.get(i));rooms.add(room);}
        }
        List<YukkuriEntity> members = new ArrayList<>();
        List<List<YukkuriEntity>> households = new ArrayList<>();
        if (seedLeader) members.add(seed);
        for (var household : composition.households()) {
            List<YukkuriEntity> family = new ArrayList<>();
            // An aquatic marisa seeds an aquatic family: the species only pairs with its own kind (species fact, no boats here).
            boolean aquaticFamily = members.isEmpty() && seed != null && seed.profile().aquatic();
            // Most two-parent households are a Reimu–Marisa pair [original 4/5]; the rest stay mixed.
            boolean couple = household.parents() == 2 && ModRandom.world(level).nextInt(5) != 0;
            for (int i = 0; i < household.size(); i++) {
                YukkuriVariant variant = aquaticFamily ? YukkuriVariant.MARISA
                        : i < household.parents() ? couple ? (i == 0 ? YukkuriVariant.REIMU
                        : family.getFirst().getVariant() == YukkuriVariant.MARISA ? YukkuriVariant.REIMU : YukkuriVariant.MARISA) : commonVariant(level)
                        : family.get(ModRandom.world(level).nextInt(household.parents())).getVariant();
                YukkuriEntity member = members.isEmpty() && seed != null ? seed : ModEntities.forVariant(variant).create(level);
                if (member == null) return List.of();
                if (aquaticFamily && member != seed && i < household.parents())
                    member.subspecies().set(seed.subspecies().kind(), SubspeciesLife.Congenital.NORMAL);
                family.add(member); members.add(member);
            }
            households.add(family);
        }
        if ((composition.leader() && !seedLeader) || preset == Preset.WANDERER) {
            YukkuriEntity member = preset == Preset.WANDERER && seed != null ? seed
                    : ModEntities.forVariant(composition.leader() ? YukkuriVariant.PATCHOULI : commonVariant(level)).create(level);
            if (member == null) return List.of();
            members.add(member);
        }
        List<ShelterPlacement.Placed> homes=new ArrayList<>();
        for(var plan:plans){var placed=ShelterPlacement.place(level,plan);if(placed==null){trace("Site changed during placement: "+plan);homes.forEach(home->home.rollback(level));
                restoreBlocks(level,dugBackup);return List.of();}homes.add(placed);}
        List<YukkuriEntity> added = new ArrayList<>();
        var seedPartner=seed==null?null:FamilyData.get(level).snapshotPartner(seed.getUUID());
        var seedSnapshot=new CompoundTag();if(seed!=null)seed.saveWithoutId(seedSnapshot);
        for (int i = 0; i < members.size(); i++) {
            YukkuriEntity member = members.get(i);
            if (member == seed) {
                if (site != null) { Motor.relocate(member, Vec3.atBottomCenterOf(sites.get(i)), member.getYRot(), "settlement_spawn"); member.setOnGround(true); }
                continue;
            }
            // Generated members of a wild community are born to its life: coarse palate and the higher self-control bell.
            if (preset != Preset.WANDERER) member.subspecies().settlementBirth();
            BlockPos start = sites.get(i);
            Motor.relocate(member, Vec3.atBottomCenterOf(start), member.getYRot(), "settlement_spawn"); member.setOnGround(true);
            member.tickCount = member.getRandom().nextInt(200); // spread every "tickCount % N" job over the colony
            if (!level.noCollision(member) || !level.addFreshEntity(member)) {
                trace("Member collision at "+start);
                rollback(level,added,homes,seed,seedSnapshot,seedPartner);restoreBlocks(level,dugBackup);return List.of();
            }
            added.add(member);
        }
        if(preset==Preset.WANDERER) {
            homes.getFirst().shelter().initializeEncounter(1);
            if(!members.getFirst().habitat().choose(homes.getFirst().shelter())){rollback(level,added,homes,seed,seedSnapshot,seedPartner);restoreBlocks(level,dugBackup);return List.of();}
            return List.copyOf(members);
        }
        var leader = composition.leader() ? members.get(seedLeader ? 0 : members.size() - 1).getUUID() : null;
        var group = new SettlementData.Group(ModRandom.identity(ModRandom.world(level)), forest ? SettlementData.Kind.FOREST : SettlementData.Kind.FAMILY,
                origin, leader);
        if (site != null) group.siteId = site.id;
        SettlementData.get(level).add(group);
        for (int i = 0; i < members.size(); i++) {
            YukkuriEntity member = members.get(i);
            member.settlement().join(group);

            FamilyData.get(level).register(member);
        }
        for (int i = 0; i < households.size(); i++) {
            var family = households.get(i); var plan = composition.households().get(i);
            YukkuriEntity first = family.getFirst(), second = plan.parents() == 2 ? family.get(1) : null;
            if (second != null && FamilyData.chooseMother(first, second) == second) { var swap = first; first = second; second = swap; }
            if (second != null && !first.family().introduce(second)) {
                rollback(level,added,homes,seed,seedSnapshot,seedPartner);restoreBlocks(level,dugBackup);SettlementData.get(level).remove(group.id);return List.of();
            }
            for (int j = plan.parents(); j < family.size(); j++) {
                family.get(j).family().generatedChild(first, second);
                // Start within the baby stage so a whole exhibit window fits before the juvenile transition.
                if (j - plan.parents() < plan.babies()) family.get(j).family().initializeGrowthAge(18_000);
                if (first.profile().aquatic())
                    SubspeciesLife.onBirth(family.get(j), first, second);
                FamilyData.get(level).register(family.get(j));
            }
        }
        for(int i=0;i<homes.size();i++) {
            int room=i, sum=0, adults=0;
            for(int m=0;m<members.size();m++)if(rooms.get(m)==room&&members.get(m).family().adult()) {
                var p=members.get(m).life().personality();
                sum+=(p.selfControl()+p.intelligence())/2;adults++;
            }
            homes.get(i).shelter().initializeEncounter(units.get(i),adults>0?sum/adults:50);
        }
        // Members keep the constructor's wild draw; their young inherit below.
        for(int i=0;i<members.size();i++) {
            if(!members.get(i).habitat().choose(homes.get(rooms.get(i)).shelter())) {
                trace("Claim failed: member "+i+" site "+homes.get(rooms.get(i)).shelter().getBlockPos()+" capacity "+homes.get(rooms.get(i)).shelter().capacity());
                rollback(level,added,homes,seed,seedSnapshot,seedPartner);restoreBlocks(level,dugBackup);
                SettlementData.get(level).remove(group.id);return List.of();
            }
        }
        if(site!=null)SiteLife.found(level,site,group,members.size());
        return List.copyOf(members);
    }
    /** A rare band of 3-4 adult common yukkuri with no shelter and no family records; only some groups behave this way, wanderers in general do not. */
    private static List<YukkuriEntity> spawnBandits(ServerLevel level, BlockPos origin, YukkuriEntity seed) {
        int count = 3 + ModRandom.world(level).nextInt(2);
        int cap = Math.min(YukkuriConfig.LOCAL_SPAWN_CAP.get(), FamilyConfig.POPULATION_CAP.get());
        if (!level.hasChunkAt(origin) || FamilyData.get(level).population(level, origin) + count - (seed == null ? 0 : 1) > cap) return List.of();
        if (seed != null && !Arrays.asList(COMMON).contains(seed.getVariant())) return List.of();
        YukkuriEntity probe = ModEntities.REIMU.get().create(level);
        if (probe == null || !probe.life().dryStand(origin)) return List.of();
        List<BlockPos> candidates = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-5, -2, -5), origin.offset(5, 2, 5)))
            if (pos.distSqr(origin) <= 25 && probe.life().dryStand(pos)) candidates.add(pos.immutable());
        candidates.sort(Comparator.comparingDouble(pos -> pos.distSqr(origin)));
        List<BlockPos> sites = new ArrayList<>();
        sites.add(origin.immutable());
        for (BlockPos pos : candidates) {
            if (sites.size() >= count) break;
            if (sites.stream().allMatch(site -> site.distSqr(pos) >= 4)) sites.add(pos);
        }
        if (sites.size() < count) return List.of();
        List<YukkuriEntity> members = new ArrayList<>();
        List<YukkuriEntity> added = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            YukkuriEntity member = i == 0 && seed != null ? seed : ModEntities.forVariant(commonVariant(level)).create(level);
            if (member == null) { added.forEach(YukkuriEntity::discard); return List.of(); }
            if (member != seed) {
                Motor.relocate(member, Vec3.atBottomCenterOf(sites.get(i)), member.getYRot(), "settlement_bandit_spawn"); member.setOnGround(true);
            member.tickCount = member.getRandom().nextInt(200); // spread every "tickCount % N" job over the colony
                if (!level.noCollision(member) || !level.addFreshEntity(member)) { added.forEach(YukkuriEntity::discard); return List.of(); }
                added.add(member);
            }
            members.add(member);
        }
        for (YukkuriEntity member : members) member.subspecies().banditBirth();
        var group = new SettlementData.Group(ModRandom.identity(ModRandom.world(level)), SettlementData.Kind.BANDITS, origin, BanditLook.boss(members));
        SettlementData.get(level).add(group);
        for (YukkuriEntity member : members) { member.settlement().join(group);  }
        BanditLook.outfit(group, members);
        return List.copyOf(members);
    }
    private static void rollback(ServerLevel level,List<YukkuriEntity> added,List<ShelterPlacement.Placed> homes,
                                 YukkuriEntity seed,CompoundTag snapshot,FamilyData.PartnerSnapshot seedPartner) {
        var allocated=added.stream().map(YukkuriEntity::getUUID).collect(Collectors.toSet());
        added.forEach(YukkuriEntity::discard);homes.forEach(home->home.rollback(level));
        FamilyData.get(level).rollbackEncounter(allocated,seedPartner);
        YukkuriWorldData.get(level).rollbackEncounter(allocated);
        if(seed!=null){seed.load(snapshot);var old=seed.habitat().shelter();if(old!=null)old.claim(seed);}
    }
    private record DugPlan(ShelterPlacement.Plan plan, Map<BlockPos, BlockState> before) {}
    private static void restoreBlocks(ServerLevel level, Map<BlockPos, BlockState> backup) {
        if (backup != null) backup.forEach((pos, state) -> level.setBlock(pos, state, 3));
    }
    /** Finds a soft bank and excavates one real hollow via {@link Burrowing#plan} when no natural cave exists. */
    private static DugPlan digFamilyPlan(ServerLevel level, YukkuriEntity probe, BlockPos origin, int size) {
        if (!EventHooks.canEntityGrief(level, probe)) return null;
        int want = Math.max(Burrowing.MIN_CELLS, Math.min(NaturalShelter.MAX_CELLS - 2, size + 3));
        var plans = new ArrayList<Burrowing.Plan>();
        for (var face : Burrowing.faces(level, origin, 24)) {
            if (occupiedHomeDist(level, face) < 14.0) continue;
            Burrowing.Plan atFace = null;
            for (var dir : Direction.Plane.HORIZONTAL) {
                if (!Burrowing.soft(level, face.relative(dir))) continue;
                var candidate = Burrowing.plan(level, face, dir, want);
                if (candidate != null && (atFace == null || candidate.cells().size() > atFace.cells().size())) atFace = candidate;
            }
            if (atFace != null) plans.add(atFace);
        }
        plans.sort(Comparator.comparingDouble((Burrowing.Plan p) ->
                Math.sqrt(p.mouth().distSqr(origin)) - p.cells().size() * 4.0 - (hasFoodNear(level, p.mouth(), 10) ? 10.0 : 0.0)));
        for (int i = 0; i < Math.min(4, plans.size()); i++) {
            var dig = plans.get(i);
            var backup = new LinkedHashMap<BlockPos, BlockState>();
            for (var cell : dig.cells()) backup.put(cell, level.getBlockState(cell));
            for (var cell : dig.cells()) level.destroyBlock(cell, false);
            var placement = new ShelterPlacement.Plan(dig.doorway(), ShelterBlock.Kind.BURROW, dig.facing());
            if (ShelterPlacement.canPlace(level, placement) && placement.beds(level).size() >= size
                    && SiteAccess.verifyCave(level, placement, origin)) {
                trace("dug family burrow at " + dig.doorway().toShortString() + " cells=" + dig.cells().size());
                return new DugPlan(placement, backup);
            }
            restoreBlocks(level, backup);
        }
        return null;
    }
    /** Last shelter resort for a terrestrial family: a covered windfall or canopy nest (never open sky meadow). */
    private static List<YukkuriEntity> spawnSurfaceFamily(ServerLevel level, BlockPos origin, SettlementComposition composition, YukkuriEntity seed) {
        var probe = ModEntities.REIMU.get().create(level);
        if (probe == null || !EventHooks.canEntityGrief(level, probe)) return List.of();
        BlockPos bestPos = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (var pos : BlockPos.betweenClosed(origin.offset(-24, -4, -24), origin.offset(24, 4, 24))) {
            if (!level.hasChunkAt(pos) || !ShelterPlacement.surfaceClear(level, pos)) continue;
            var roof = ShelterPlacement.surfaceRoof(level, pos);
            if (roof == HomesteadScore.Roof.NONE) continue;
            var eval = evaluateHomeSpot(level, pos, roof, origin);
            if (!HomesteadScore.acceptableHome(eval)) continue;
            double score = HomesteadScore.score(eval);
            if (score > bestScore) { bestScore = score; bestPos = pos.immutable(); }
        }
        if (bestPos == null) { trace("family_no_cover near " + origin.toShortString()); return List.of(); }
        if (!ShelterPlacement.placeSurfaceNest(level, bestPos)) return List.of();
        var household = composition.households().getFirst();
        int parents = household.parents();
        int children = Math.min(2, household.children());
        boolean couple = parents == 2 && ModRandom.world(level).nextInt(5) != 0;
        var family = new ArrayList<YukkuriEntity>();
        var added = new ArrayList<YukkuriEntity>();
        var seedPartner = seed == null ? null : FamilyData.get(level).snapshotPartner(seed.getUUID());
        var seedSnapshot = new CompoundTag(); if (seed != null) seed.saveWithoutId(seedSnapshot);
        var stand = bestPos.south(2);
        for (int i = 0; i < parents + children; i++) {
            YukkuriVariant variant = i < parents ? couple ? (i == 0 ? YukkuriVariant.REIMU
                    : family.getFirst().getVariant() == YukkuriVariant.MARISA ? YukkuriVariant.REIMU : YukkuriVariant.MARISA) : commonVariant(level)
                    : family.get(ModRandom.world(level).nextInt(parents)).getVariant();
            YukkuriEntity member = i == 0 && seed != null ? seed : ModEntities.forVariant(variant).create(level);
            if (member == null) { rollbackSurface(level, bestPos, added, seed, seedSnapshot, seedPartner); return List.of(); }
            var spot = i == 0 ? stand : stand.offset(i == 1 ? 1 : i == 2 ? -1 : 0, 0, i >= 3 ? 1 : 0);
            if (member != seed) {
                member.subspecies().settlementBirth();
                Motor.relocate(member, Vec3.atBottomCenterOf(spot), member.getYRot(), "settlement_spawn"); member.setOnGround(true);
                member.tickCount = member.getRandom().nextInt(200);
                if (!level.noCollision(member) || !level.addFreshEntity(member)) {
                    Motor.relocate(member, Vec3.atBottomCenterOf(stand), member.getYRot(), "settlement_spawn"); member.setOnGround(true);
                    if (!level.noCollision(member) || !level.addFreshEntity(member)) {
                        rollbackSurface(level, bestPos, added, seed, seedSnapshot, seedPartner); return List.of();
                    }
                }
                added.add(member);
            } else {
                Motor.relocate(member, Vec3.atBottomCenterOf(stand), member.getYRot(), "settlement_spawn"); member.setOnGround(true);
            }
            family.add(member);
        }
        var group = new SettlementData.Group(ModRandom.identity(ModRandom.world(level)), SettlementData.Kind.FAMILY, bestPos, null);
        SettlementData.get(level).add(group);
        for (var member : family) { member.settlement().join(group); FamilyData.get(level).register(member); }
        var first = family.getFirst();
        var second = parents == 2 ? family.get(1) : null;
        if (second != null && FamilyData.chooseMother(first, second) == second) { var swap = first; first = second; second = swap; }
        if (second != null && !first.family().introduce(second)) {
            rollbackSurface(level, bestPos, added, seed, seedSnapshot, seedPartner);
            SettlementData.get(level).remove(group.id); return List.of();
        }
        for (int j = parents; j < family.size(); j++) {
            family.get(j).family().generatedChild(first, second);
            // Match NestOccupancy's large-nest rule (adults share with babies, not mixed juveniles).
            family.get(j).family().initializeGrowthAge(18_000);
            FamilyData.get(level).register(family.get(j));
        }
        var homePos = GlobalPos.of(level.dimension(), bestPos);
        for (var member : family) {
            if (!member.life().assignHome(homePos)) {
                trace("surface family home claim refused at " + bestPos.toShortString());
                rollbackSurface(level, bestPos, added, seed, seedSnapshot, seedPartner);
                SettlementData.get(level).remove(group.id);
                return List.of();
            }
        }
        return seated(List.copyOf(family), seed);
    }
    private static void rollbackSurface(ServerLevel level, BlockPos nest, List<YukkuriEntity> added,
                                        YukkuriEntity seed, CompoundTag snapshot, FamilyData.PartnerSnapshot seedPartner) {
        ShelterPlacement.removeSurfaceNest(level, nest);
        rollback(level, added, List.of(), seed, snapshot, seedPartner);
    }
    private static boolean allChunksLoaded(ServerLevel level, int minX, int minZ, int maxX, int maxZ) {
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++)
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++)
                if (!level.hasChunk(cx, cz)) return false;
        return true;
    }
    /** Discovers a real settlement: natural caves if available, else a planned site (trodden ground, store den, downwind pit). */
    private static List<YukkuriEntity> spawnNaturalSettlement(ServerLevel level, BlockPos origin, Preset preset, YukkuriEntity seed) {
        var natural = spawn(level, origin, preset, seed);
        if (!natural.isEmpty()) return natural;
        var tier = seed.getRandom().nextInt(3) == 0 ? SiteTier.VILLAGE : SiteTier.BAND;
        int ox = origin.getX(), oz = origin.getZ(), r = tier.bound + 2;
        int shift = allChunksLoaded(level, ox - r - 16, oz - r - 16, ox + r + 16, oz + r + 16) ? 16 : 0;
        if (shift == 0 && !allChunksLoaded(level, ox - r, oz - r, ox + r, oz + r)) {
            trace("natural site deferred: chunks unloaded near " + origin.toShortString());
            return List.of();
        }
        var terrain = new SiteBuilder.LevelTerrain(level);
        var built = SiteAccess.buildVerified(level, tier, ModRandom.world(level).nextLong(), ox, oz,
                SiteWorld.palette(level.getBiome(origin)), terrain, shift);
        if (built == null) {
            trace("natural site failed: " + SitePlanner.lastFailure());
            return List.of();
        }
        var plan = built.plan();
        var data = SettlementData.get(level);
        if (data.siteAt(plan.ox, plan.oz) != null) {
            built.result().before().forEach((at, state) -> level.setBlock(at, state, 3));
            return List.of();
        }
        int cap = Math.min(YukkuriConfig.COMMUNITY_SPAWN_CAP.get(), YukkuriConfig.COMMUNITY_POPULATION_CAP.get());
        if (FamilyData.get(level).population(level, new BlockPos(plan.ox, plan.level, plan.oz)) > cap - 6) {
            built.result().before().forEach((at, state) -> level.setBlock(at, state, 3));
            return List.of();
        }
        var site = data.addSite(plan, false);
        boolean leader = preset == Preset.FOREST_LED && tier.hall;
        var comp = SettlementComposition.forTier(tier, ModRandom.world(level), leader);
        var plaza = site.first(SiteSlot.Kind.PLAZA);
        if (plaza == null) {
            data.removeSite(site.id);
            built.result().before().forEach((at, state) -> level.setBlock(at, state, 3));
            return List.of();
        }
        var spawned = seated(spawn(level, plaza.anchor(), comp.leader() ? Preset.FOREST_LED : Preset.FOREST, seed, site, comp, false), seed);
        if (spawned.isEmpty()) {
            data.removeSite(site.id);
            built.result().before().forEach((at, state) -> level.setBlock(at, state, 3));
        }
        return spawned;
    }
    // Carrying capacity from seagrass regrowth (~1.6 plants/day/cell vs ~7.5 plants/day/adult): ~5 cells/adult, ~2/young.
    private static final int WATER_PLANTS_PER_ADULT = 5, WATER_PLANTS_PER_YOUNG = 2;
    private static boolean calmWater(ServerLevel level, BlockPos p) {
        if (!level.hasChunkAt(p) || !level.hasChunkAt(p.above())) return false;
        var fs = level.getFluidState(p);
        return fs.is(FluidTags.WATER) && fs.isSource() && fs.getFlow(level, p).lengthSqr() < 1e-4
                && level.getFluidState(p.above()).isEmpty()
                && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty();
    }
    /** True when a surface water plant is reachable from calm water (in a calm cell itself, or a lily pad beside one). */
    private static boolean calmSurfaceReach(ServerLevel level, BlockPos plant) {
        if (level.getBlockState(plant).is(Blocks.LILY_PAD)) {
            var under = plant.below();
            for (var d : Direction.Plane.HORIZONTAL) if (calmWater(level, under.relative(d))) return true;
            return false;
        }
        return calmWater(level, plant);
    }
    /** Counts calm-water surface-reachable edible plant cells (seagrass, tall seagrass tips, kelp heads, lily pads) within {@code radius} of {@code bank}. */
    private static int countWaterPlants(ServerLevel level, BlockPos bank, int radius) {
        int[] count = {0};
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int x = bank.getX() + dx, z = bank.getZ() + dz;
                if (!level.hasChunkAt(x, z)) continue;
                Diet.AQUATIC.column(level, x, z, level.getSeaLevel(), plant -> {
                    if (calmSurfaceReach(level, plant)) count[0]++;
                });
            }
        }
        return count[0];
    }
    /** Calm source water cell with a dry standing bank beside it within {@code radius} blocks. */
    private static BlockPos calmWaterBank(ServerLevel level, BlockPos origin, int radius) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (var p : BlockPos.betweenClosed(origin.offset(-radius, -3, -radius), origin.offset(radius, 3, radius))) {
            if (!calmWater(level, p)) continue;
            for (var dir : Direction.Plane.HORIZONTAL) {
                for (int dy = 0; dy <= 1; dy++) {
                    var bank = p.relative(dir).above(dy);
                    if (!level.hasChunkAt(bank) || !level.getFluidState(bank).isEmpty() || !level.getFluidState(bank.below()).isEmpty()) continue;
                    if (!level.getBlockState(bank.below()).isFaceSturdy(level, bank.below(), Direction.UP)) continue;
                    if (!level.getBlockState(bank).getCollisionShape(level, bank).isEmpty()
                            || !level.getBlockState(bank.above()).getCollisionShape(level, bank.above()).isEmpty()) continue;
                    double d = bank.distSqr(origin);
                    if (d < bestDist) { bestDist = d; best = bank.immutable(); }
                    break;
                }
            }
        }
        return best;
    }
    /** Spawns an aquatic Marisa couple (+ 0-2 young) seated on calm water with a bank when plants can carry them; no terrestrial cave required. */
    private static List<YukkuriEntity> spawnAquaticFamily(ServerLevel level, BlockPos bank, int plants, YukkuriEntity seed) {
        int adultNeed = 2 * WATER_PLANTS_PER_ADULT;
        if (plants < adultNeed) return List.of();
        int maxChildren = Math.min(2, (plants - adultNeed) / WATER_PLANTS_PER_YOUNG);
        int children = ModRandom.world(level).nextInt(maxChildren + 1);
        int cap = Math.min(YukkuriConfig.LOCAL_SPAWN_CAP.get(), FamilyConfig.POPULATION_CAP.get());
        if (FamilyData.get(level).population(level, bank) + 2 + children - 1 > cap) return List.of();
        var second = ModEntities.MARISA.get().create(level);
        if (second == null) return List.of();
        second.subspecies().set(SubspeciesLife.Kind.AQUATIC_MARISA, SubspeciesLife.Congenital.NORMAL);
        second.subspecies().settlementBirth();
        var seedSnapshot = new CompoundTag(); seed.saveWithoutId(seedSnapshot);
        var seedPartner = FamilyData.get(level).snapshotPartner(seed.getUUID());
        if (seed.blockPosition().distSqr(bank) > 16) {
            Motor.relocate(seed, Vec3.atBottomCenterOf(bank), seed.getYRot(), "settlement_spawn"); seed.setOnGround(true);
        }
        var secondSpot = bank;
        for (var dir : Direction.Plane.HORIZONTAL) {
            var alt = bank.relative(dir);
            if (level.hasChunkAt(alt) && level.getFluidState(alt).isEmpty()
                    && level.getBlockState(alt.below()).isFaceSturdy(level, alt.below(), Direction.UP)
                    && level.getBlockState(alt).getCollisionShape(level, alt).isEmpty()) { secondSpot = alt; break; }
        }
        Motor.relocate(second, Vec3.atBottomCenterOf(secondSpot), second.getYRot(), "settlement_spawn"); second.setOnGround(true);
        second.tickCount = second.getRandom().nextInt(200);
        var added = new ArrayList<YukkuriEntity>();
        if (!level.noCollision(second) || !level.addFreshEntity(second)) return List.of();
        added.add(second);
        var family = new ArrayList<YukkuriEntity>();
        family.add(seed); family.add(second);
        for (int i = 0; i < children; i++) {
            var child = ModEntities.MARISA.get().create(level);
            if (child == null) break;
            Motor.relocate(child, Vec3.atBottomCenterOf(bank), child.getYRot(), "settlement_spawn"); child.setOnGround(true);
            child.tickCount = child.getRandom().nextInt(200);
            if (!level.noCollision(child) || !level.addFreshEntity(child)) { child.discard(); break; }
            added.add(child); family.add(child);
        }
        var group = new SettlementData.Group(ModRandom.identity(ModRandom.world(level)), SettlementData.Kind.FAMILY, bank, null);
        SettlementData.get(level).add(group);
        for (var member : family) { member.settlement().join(group); FamilyData.get(level).register(member); }
        YukkuriEntity first = seed, mate = second;
        if (FamilyData.chooseMother(first, mate) == mate) { var swap = first; first = mate; mate = swap; }
        if (!first.family().introduce(mate)) {
            rollback(level, added, List.of(), seed, seedSnapshot, seedPartner);
            SettlementData.get(level).remove(group.id); return List.of();
        }
        for (int i = 2; i < family.size(); i++) {
            family.get(i).family().generatedChild(first, mate);
            SubspeciesLife.onBirth(family.get(i), first, mate);
            FamilyData.get(level).register(family.get(i));
        }
        // Seat parents before young so each child boards its parent's already-floating hat (seed refused chunk_generation earlier).
        for (var member : family) if (!member.isPassenger()) DomainHooks.spawned(member, "settlement");
        return List.copyOf(family);
    }
    private static double occupiedHomeDist(ServerLevel level, BlockPos pos) {
        double dist = 64.0;
        for (var core : Homes.loadedWithin(level, pos.offset(-20, -4, -20), pos.offset(21, 4, 21)))
            if (!core.residentIds().isEmpty()) dist = Math.min(dist, Math.sqrt(core.getBlockPos().distSqr(pos)));
        return dist;
    }
    private static boolean hasFoodNear(ServerLevel level, BlockPos pos, int radius) {
        for (var p : BlockPos.betweenClosed(pos.offset(-radius, -2, -radius), pos.offset(radius, 2, radius))) {
            if (!level.hasChunkAt(p)) continue;
            var st = level.getBlockState(p);
            if (Grazing.edible(st) || st.is(Blocks.SWEET_BERRY_BUSH)) return true;
        }
        return false;
    }
    private static HomesteadScore.Site evaluateHomeSpot(ServerLevel level, BlockPos pos, HomesteadScore.Roof roof, BlockPos origin) {
        int windBanks = 0;
        for (var dir : Direction.Plane.HORIZONTAL) {
            var wall = pos.relative(dir);
            if (level.hasChunkAt(wall) && NaturalShelter.earth(level, wall)) windBanks++;
        }
        int waterDist = 5;
        boolean drinkWaterNear = false;
        for (var p : BlockPos.betweenClosed(pos.offset(-10, -2, -10), pos.offset(10, 2, 10))) {
            if (!level.hasChunkAt(p) || !level.getFluidState(p).is(FluidTags.WATER)) continue;
            int d = Math.max(Math.abs(p.getX() - pos.getX()), Math.abs(p.getZ() - pos.getZ()));
            waterDist = Math.min(waterDist, d); drinkWaterNear = true;
            if (waterDist <= 1) break;
        }
        int foodNear = 0;
        for (var p : BlockPos.betweenClosed(pos.offset(-10, -2, -10), pos.offset(10, 2, 10))) {
            if (!level.hasChunkAt(p)) continue;
            var st = level.getBlockState(p);
            if ((Grazing.edible(st) || st.is(Blocks.SWEET_BERRY_BUSH)) && ++foodNear >= 8) break;
        }
        return new HomesteadScore.Site(roof, true, windBanks, waterDist, drinkWaterNear, foodNear,
                occupiedHomeDist(level, pos), Math.sqrt(pos.distSqr(origin)));
    }
    /** Reserve complete household footprints before changing blocks or adding members. */
    private static List<ShelterPlacement.Plan> plans(YukkuriEntity probe,BlockPos origin,List<Integer> units,int radius) {
        ServerLevel level=(ServerLevel)probe.level();
        var kind=ShelterBlock.Kind.BURROW;
        var candidates=new ArrayList<BlockPos>();
        for(var pos:BlockPos.betweenClosed(origin.offset(-radius,-3,-radius),origin.offset(radius,3,radius)))
            // A burrow centre must itself be an enclosed cavity cell: filtering once here spares every household
            // (and every facing) a full cavity survey of each flat meadow cell, the main cost of a colony start.
            if(pos.distSqr(origin)<=radius*radius&&NaturalShelter.enclosed(level,pos)&&probe.life().dryStand(pos))candidates.add(pos.immutable());
        var scores = new LinkedHashMap<BlockPos, Double>();
        for (var pos : candidates) scores.put(pos, HomesteadScore.score(evaluateHomeSpot(level, pos, HomesteadScore.Roof.SOLID, origin)));
        candidates.sort(Comparator.comparingDouble((BlockPos pos) -> scores.getOrDefault(pos, 0.0)).reversed());
        var result=new ArrayList<ShelterPlacement.Plan>();var occupied=new HashSet<BlockPos>();
        var failedPaths=new HashSet<List<BlockPos>>();int paths=0;
        for(int size:units) {
            if(size>kind.capacity)return List.of();
            ShelterPlacement.Plan selected=null;
            for(var center:candidates) {

                if(occupied.contains(center))continue;
                if(result.stream().anyMatch(plan->Math.abs(center.getX()-plan.center().getX())<kind.radius*2+2
                        &&Math.abs(center.getZ()-plan.center().getZ())<kind.radius*2+2))continue;
                for(var facing:Direction.Plane.HORIZONTAL) {
                    var plan=new ShelterPlacement.Plan(center,kind,facing);
                    if(!ShelterPlacement.canPlace(level,plan))continue;
                    var beds=plan.beds(level);
                    if(beds.size()<size||beds.stream().anyMatch(occupied::contains))continue;
                    var sources=new ArrayList<BlockPos>();sources.add(origin);result.forEach(home->sources.add(home.entrance(level)));
                    sources.sort(Comparator.comparingDouble(pos->pos.distSqr(plan.entrance(level))));
                    int alternatives=0;
                    for(var from:sources) {
                        if(from.distSqr(plan.entrance(level))>16*16||failedPaths.contains(List.of(from,plan.entrance(level))))continue;
                        if(++alternatives>4)break;
                        Motor.relocate(probe, Vec3.atBottomCenterOf(from), probe.getYRot(), "settlement_probe");probe.setOnGround(true);
                        if(++paths>128){trace("Path budget after "+result.size()+" homes");return List.of();}
                        if(probe.life().reachable(plan.entrance(level),false)&&SiteAccess.verifyCave(level,plan,origin)){selected=plan;break;}
                        failedPaths.add(List.of(from,plan.entrance(level)));
                    }
                    if(selected!=null)break;
                }
                if(selected!=null)break;
            }
            if(selected==null){trace("No site for household "+result.size()+" of size "+size+" after "+paths+" paths");return List.of();}
            result.add(selected);occupied.addAll(selected.beds(level));
            for(var bed:selected.beds(level))for(var dir:Direction.Plane.HORIZONTAL)occupied.add(bed.relative(dir));
        }
        return result;
    }

    private static final ThreadLocal<String> FAILURE = new ThreadLocal<>();
    /** Why the last spawn on this thread returned nobody (shown by the settlement command). */
    public static String lastFailure() { String s = FAILURE.get(); return s == null ? "unknown" : s; }
    static void failed(String reason) { trace(reason); }
    private static List<YukkuriEntity> fail(String reason) { trace(reason); return List.of(); }
    private static void trace(String message) {
        FAILURE.set(message);
        LoggerFactory.getLogger(SettlementSpawner.class).info("[settlement] {}", message);
    }
    private SettlementSpawner() {}
}
