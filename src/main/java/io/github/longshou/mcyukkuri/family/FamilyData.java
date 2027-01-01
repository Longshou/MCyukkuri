package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.body.MalnutritionRule;
import io.github.longshou.mcyukkuri.perception.CompanionMemory;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.pose.BirthWay;
import io.github.longshou.mcyukkuri.pose.IndividualLook;
import io.github.longshou.mcyukkuri.random.ModRandom;

import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.status.GameplayLog;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.mind.Naming;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.SpeciesProfile.BreedingPool;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.human.HumanCommerce;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.pet.RaincoatRules;
import io.github.longshou.mcyukkuri.registry.ModEntities;
import io.github.longshou.mcyukkuri.settlement.ShelterBlock;
import io.github.longshou.mcyukkuri.settlement.ShelterBlockEntity;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.life.NestResting;
import io.github.longshou.mcyukkuri.settlement.SettlementData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import io.github.longshou.mcyukkuri.house.HouseNestBlockEntity;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.notebook.SurvivalProgress;
import io.github.longshou.mcyukkuri.settlement.Homes;
import io.github.longshou.mcyukkuri.settlement.VillageStrays;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import java.util.Comparator;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

/** Authoritative ancestry, partnerships, population reservations and births shared by reproduction paths. */
public final class FamilyData extends SavedData {
    public enum Status { UNBORN, ALIVE, DEAD, REMOVED, LOST }
    public enum PartnerState { UNIMPORTED, SINGLE, PARTNERED, WIDOWED, BLOCKED }
    public enum BirthKind { STEM, EGG, LIVE }

    /** Choose the bearing parent for an ordinary mixed pair, before recording or presenting either role. The broker's date pet never bears. */
    public static YukkuriEntity chooseMother(YukkuriEntity first, YukkuriEntity second) {
        if (Custody.view(first).role() == Custody.Role.DATE) return second;
        if (Custody.view(second).role() == Custody.Role.DATE) return first;
        int carrier = StalkRules.forcedCarrierMother(first.family().attachedStalks() > 0, second.family().attachedStalks() > 0);
        if (carrier == 0) return first;
        if (carrier == 1) return second;
        var a = first.getVariant();
        var b = second.getVariant();
        if (a == YukkuriVariant.REIMU && b == YukkuriVariant.MARISA)
            return ModRandom.world(first.level()).nextInt(20) == 0 ? second : first;
        if (a == YukkuriVariant.MARISA && b == YukkuriVariant.REIMU)
            return ModRandom.world(first.level()).nextInt(20) == 0 ? first : second;
        return first;
    }
    public record BadgeAcquisition(int grade, long acquiredAt) {}
    public record Foster(UUID parent, long acceptedAt) {}
    public static final class Person {
        public final UUID id;
        public UUID mother, father, brood;
        /** Biological source of an aftermath birth; never a care parent or household member. */
        public UUID incidentSource;
        private Foster foster;
        public GlobalPos position;
        private GlobalPos village;
        public GlobalPos village() { return village; }
        public Status status = Status.ALIVE;
        public String variant;
        private String lastName = "", lastStage = "";
        private PartnerState partnerState = PartnerState.UNIMPORTED;
        private String unknownPartnerState;
        private UUID partner;
        private final List<UUID> partnerHistory = new ArrayList<>();
        /** The children severed from this parent: the pedigree keeps the relation but marks it severed, and neither side counts the other as family. */
        private final Set<UUID> dismissedChildren = new HashSet<>();
        /** First acquisition of each badge, used by genealogy and the offspring's shop quote. */
        private final List<BadgeAcquisition> badgeAcquisitions = new ArrayList<>(4);
        public PartnerState partnerState() { return partnerState; }
        public UUID partner() { return partner; }
        public Foster foster() { return foster; }
        public String lastName() { return lastName; }
        public String lastStage() { return lastStage; }
        public List<UUID> partnerHistory() { return List.copyOf(partnerHistory); }
        Person(UUID id, String variant, GlobalPos position) { this.id=id; this.variant=variant; this.position=position; }

        private void observeIdentity(YukkuriEntity entity) {
            lastName = Naming.displayName(entity);
            lastStage = entity.family().stageId();
        }
    }
    public static final class Child {
        public UUID id;
        public YukkuriVariant variant;
        public int visibleType(int index) {
            return (variant.ordinal() << (4 * index)) | IndividualLook.litterBits(index, id);
        }
        public int subspeciesFlags;
        public float adultScale;
        public float birthScale;
        /** Fixed five-axis heredity, selected while both ancestry and visible form are known. */
        public YukkuriPersonality.BirthProfile birthProfile;
        public boolean born;
        public boolean landed;
        /** How the birth ended: HAT, CUSHION, GROUND or WATER (empty until it lands). */
        public String landing="";
        // House eggs keep individual custody and time when separated from their clutch.
        public boolean eggManaged, eggLost;
        public int eggElapsed;
        public GlobalPos eggNest;
        public UUID eggNestId, eggToken;
    }
    public static final class Brood {
        public UUID id, mother, father, detachedHolder;
        public UUID incidentSource;
        public BirthKind kind;
        public GlobalPos anchor;
        public int elapsed, duration;
        /** Total unborn children across all attached stalks when this stem brood was conceived. */
        public int motherTotalAtConception;
        boolean fastStem;
        int emptyAt=-1;
        public float variation;
        /** How a live birth of it looks, drawn once with it. */
        public BirthWay way=BirthWay.PARTED;
        /** Which of the faces after a live birth she has then. */
        public int face;
        private void drawBirth(Random random){way=BirthWay.draw(random);face=random.nextInt(FaceRules.birthRest().size());}
        public boolean cancelled;
        /** Whether the brood's mate actually perceived the birth while it ran, and whether its one-time late discovery ran. */
        public boolean fatherAtBirth, fatherMetLate;
        public final List<Child> children = new ArrayList<>();
        public boolean complete() { return children.stream().allMatch(child -> child.born || child.eggLost); }
        public int unborn() { return (int)children.stream().filter(child -> !child.born && !child.eggLost).count(); }
        /** The first child still inside; the last one when none is. */
        public int nextUnborn() { int next = 0; while (next < children.size() - 1 && children.get(next).born) next++; return next; }
        public float progress() { return Math.min(1, elapsed/(float)Math.max(1,duration)); }
        private void startStemClock() { fastStem=true;duration=StemDrain.duration(variation); }
        int drawInterval() { return fastStem?StemDrain.DRAW_TICKS:StemDrain.LEGACY_DRAW_TICKS; }
        float draw(int ticks) { return StemDrain.draw(ticks,children.size(),variation,duration,fastStem); }
        int unpaidTicks() { return duration-elapsed/drawInterval()*drawInterval(); }
    }
    private final Map<UUID, Person> people = new HashMap<>();
    private final PopulationIndex<ResourceKey<Level>, Person> positions = new PopulationIndex<>();
    private final PopulationIndex<ResourceKey<Level>, Person> roots = new PopulationIndex<>();

    private static void index(PopulationIndex<ResourceKey<Level>, Person> index, Person person, GlobalPos pos) {
        if (pos == null) index.remove(person);
        else index.locate(person, pos.dimension(), pos.pos().getX(), pos.pos().getZ());
    }

    public void locate(Person person, GlobalPos position) {
        person.position = position;
        indexPosition(person);
        setDirty();
    }

    private void indexPosition(Person person) {
        index(positions, person, person.status == Status.ALIVE || person.status == Status.UNBORN ? person.position : null);
    }

    public void endPopulation(Person person, Status status) {
        person.status = status;
        positions.remove(person);
        village(person, null);
        setDirty();
    }

    public void village(Person person, GlobalPos village) {
        if (Objects.equals(person.village, village)) return;
        person.village = village;
        index(roots, person, village);
        setDirty();
    }

    public int villageResidents(ServerLevel level, BlockPos centre, int radius) {
        var custody = YukkuriWorldData.get(level);
        return roots.count(level.dimension(), centre.getX(), centre.getZ(), radius, person ->
                person.status == Status.ALIVE && !custody.isCaptured(person.id)
                        && PopulationIndex.within(person.village.pos().getX() - centre.getX(),
                                person.village.pos().getZ() - centre.getZ(), radius));
    }

    /** Calls {@code consumer} for every alive/unborn record indexed in the 32-block buckets overlapping the square around (x, z). */
    public void forEachNear(ResourceKey<Level> dimension, int x, int z, int radius, Consumer<Person> consumer) {
        positions.forEach(dimension, x, z, radius, consumer);
    }

    private void forgetPerson(UUID id) {
        var person = people.remove(id);
        if (person != null) {
            positions.remove(person);
            roots.remove(person);
        }
    }
    /** Conservative, session-long retention: identities themselves are never compacted or removed here. */
    private final Set<UUID> cleanupRetained = new HashSet<>();
    final RelationshipCleanup cleanup = new RelationshipCleanup();
    public void retainForCleanup(UUID id) { if(id!=null)cleanupRetained.add(id); }
    public boolean retainedForCleanup(UUID id) { return cleanupRetained.contains(id); }
    public boolean deadForCleanup(UUID id) { return id!=null&&knownDead(id); }
    private void retainPersonReferences(Person person) {
        if(person.status!=Status.DEAD||person.partnerState==PartnerState.UNIMPORTED||person.partnerState==PartnerState.BLOCKED)retainForCleanup(person.id);
        retainForCleanup(person.mother);retainForCleanup(person.father);retainForCleanup(person.incidentSource);retainForCleanup(person.partner);
        if (person.foster != null) retainForCleanup(person.foster.parent());
    }
    /** Derived incoming claims, including unresolved legacy claims and dead claimants. */
    private final Map<UUID, Set<UUID>> partnerClaims = new HashMap<>();
    private boolean partnerIndexDirty = true;
    /** Derived snapshots in the current people traversal order, including every life status. */
    private final Map<UUID, List<UUID>> childrenByParent = new HashMap<>();
    private boolean childrenIndexDirty = true;
    private void putPerson(Person person) {
        forgetPerson(person.id);
        people.put(person.id, person);
        indexPosition(person);
        index(roots, person, person.village);
        retainPersonReferences(person);
        childrenIndexDirty = true;
        partnerIndexDirty = true;
    }
    private void rebuildChildrenIndex() {
        childrenByParent.clear();
        // An unrelated insertion can resize people and reorder another parent's children too.
        for (Person person : people.values()) {
            if (person.mother != null) childrenByParent.computeIfAbsent(person.mother, id -> new ArrayList<>()).add(person.id);
            if (person.father != null && !person.father.equals(person.mother))
                childrenByParent.computeIfAbsent(person.father, id -> new ArrayList<>()).add(person.id);
        }
        childrenByParent.replaceAll((parent, children) -> List.copyOf(children));
        childrenIndexDirty = false;
    }
    /** Every birth route selects form before deriving this one persisted genetic profile. */
    private static YukkuriPersonality.BirthProfile inheritBirthProfile(Child child,YukkuriEntity first,YukkuriEntity second) {
        int ordinal=child.subspeciesFlags&15;
        var kinds=SubspeciesLife.Kind.values();
        var kind=ordinal<kinds.length?kinds[ordinal]:SubspeciesLife.Kind.NORMAL;
        boolean deficient=((child.subspeciesFlags>>>4)&15)!=SubspeciesLife.Congenital.NORMAL.ordinal();
        return YukkuriPersonality.inheritBirth(child.id,child.variant,first.life().personality(),
                second==null?null:second.life().personality(),deficient,kind);
    }
    private static final Factory<FamilyData> FACTORY = new Factory<>(FamilyData::new, FamilyData::load);
    private static final Map<MinecraftServer, FamilyData> CACHE = new IdentityHashMap<>();
    private final Map<UUID, Brood> broods = new HashMap<>();
    private final Set<UUID> spawning = new HashSet<>();
    public static FamilyData get(ServerLevel level) {
        var server = level.getServer();
        var cached = CACHE.get(server);
        if (cached != null) return cached;
        var loaded = server.overworld().getDataStorage().computeIfAbsent(FACTORY, "mcyukkuri_families");
        CACHE.put(server, loaded);
        return loaded;
    }
    public static void stopped(ServerStoppedEvent event) { CACHE.remove(event.getServer()); }
    public Person person(UUID id) { return id == null ? null : people.get(id); }
    int dependents(YukkuriEntity parent) {
        var level = (ServerLevel) parent.level();
        UUID id = parent.getUUID();
        int count = 0;
        for (Person person : people.values()) {
            if (person.status != Status.ALIVE || person.lastStage.equals("adult")) continue;
            if (id.equals(person.mother) || id.equals(person.father)) count++;
            else if (person.foster != null && id.equals(person.foster.parent())
                    && (!(level.getEntity(person.id) instanceof YukkuriEntity child)
                    || child.family().isActiveFoster(parent))) count++;
            if (count == 3) break;
        }
        return count;
    }

    static boolean bioParentNear(YukkuriEntity child, YukkuriEntity parent) {
        return parent != null && parent.isAlive() && !parent.isRemoved()
                && child.distanceToSqr(parent) <= 16 * 16
                && (child.hasLineOfSight(parent) || FamilySeparation.near(child, parent));
    }
    static void inheritFromParent(YukkuriEntity child, YukkuriEntity mother, YukkuriEntity father) {
        HumanCommerce.inheritPet(child, mother, father);
        if ((mother != null && mother.status().identity() == Identity.STRAY)
                || (father != null && father.status().identity() == Identity.STRAY)) child.pet().markTownRoots();
        boolean joined = mother != null && child.settlement().inherit(mother);
        if (!joined && father != null) child.settlement().inherit(father);
        boolean inheritedHome = mother != null && child.habitat().inherit(mother);
        if (!inheritedHome && father != null) child.habitat().inherit(father);
    }
    void recordFoster(YukkuriEntity child, YukkuriEntity parent) {
        var record = people.get(child.getUUID());
        if (record == null) record = register(child);
        record.foster = new Foster(parent.getUUID(), child.level().getGameTime());
        retainForCleanup(parent.getUUID());
        setDirty();
    }
    /** An opaque preimage used only by the settlement generation transaction. */
    public static final class PartnerSnapshot {
        private final UUID id;
        private final boolean existed;
        private final PartnerState state;
        private final String unknownState;
        private final UUID partner;
        private final List<UUID> history;
        private PartnerSnapshot(UUID id, Person person) {
            this.id=id;existed=person!=null;
            state=person==null?PartnerState.UNIMPORTED:person.partnerState;
            unknownState=person==null?null:person.unknownPartnerState;
            partner=person==null?null:person.partner;
            history=person==null?List.of():List.copyOf(person.partnerHistory);
        }
    }
    public PartnerSnapshot snapshotPartner(UUID id) { return new PartnerSnapshot(id,people.get(id)); }
    /** Used only to undo members allocated by a failed encounter transaction. */
    public void rollbackEncounter(Set<UUID> allocated) {
        rollbackEncounter(allocated,null);
    }
    /** Restore the seed's authority explicitly; loading its old entity mirror must never do this. */
    public void rollbackEncounter(Set<UUID> allocated, PartnerSnapshot seed) {
        allocated.forEach(this::forgetPerson);
        if(seed!=null) {
            if(!seed.existed)forgetPerson(seed.id);
            else {
                Person person=people.get(seed.id);
                if(person==null)throw new IllegalStateException("Encounter removed its pre-existing seed");
                person.partnerState=seed.state;person.unknownPartnerState=seed.unknownState;person.partner=seed.partner;
                person.partnerHistory.clear();person.partnerHistory.addAll(seed.history);
            }
        }
        childrenIndexDirty=true;partnerIndexDirty=true;setDirty();
    }
    /** Records the first real acquisition of each badge level, independently of later loss. */
    public void recordBadge(UUID identity, int grade, long acquiredAt) {
        Person person = people.get(identity);
        if (person == null || grade < 1 || grade > 4
                || person.badgeAcquisitions.stream().anyMatch(record -> record.grade() == grade)) return;
        person.badgeAcquisitions.add(new BadgeAcquisition(grade, Math.max(0, acquiredAt)));
        setDirty();
    }
    /** -1 means missing parent data; zero means no recorded badge acquisition. */
    public int badgeAcquired(UUID identity) {
        Person person = identity == null ? null : people.get(identity);
        return person == null ? -1 : person.badgeAcquisitions.stream().mapToInt(BadgeAcquisition::grade).max().orElse(0);
    }
    public List<BadgeAcquisition> badgeAcquisitions(UUID identity) {
        Person person = identity == null ? null : people.get(identity);
        return person == null ? List.of() : List.copyOf(person.badgeAcquisitions);
    }
    /** Live aftermath broods this mother has not yet taken up (not in her current gestations and not detached). */
    List<Brood> unreceivedAftermaths(UUID mother, Set<UUID> received) {
        var out = new ArrayList<Brood>();
        for (var brood : broods.values())
            if (mother.equals(brood.mother) && brood.kind == BirthKind.STEM && brood.incidentSource != null && !brood.cancelled
                    && brood.detachedHolder == null && !brood.complete() && !received.contains(brood.id)) out.add(brood);
        return out;
    }
    /** Active, non-cancelled, incomplete attached broods carried by {@code mother}. */
    public List<Brood> attachedBroods(UUID mother) {
        var out = new ArrayList<Brood>();
        for (var brood : broods.values())
            if (mother.equals(brood.mother) && brood.detachedHolder == null && !brood.cancelled && !brood.complete()) out.add(brood);
        return out;
    }
    public int attachedUnbornChildren(UUID mother) {
        int total = 0;
        for (var brood : attachedBroods(mother)) if (brood.kind == BirthKind.STEM) total += brood.unborn();
        return total;
    }
    public float unpaidStemDraw(UUID mother) {
        float owed = 0f;
        for (var brood : attachedBroods(mother))
            if (brood.kind == BirthKind.STEM) owed += brood.draw(Math.max(0, brood.unpaidTicks()));
        return owed;
    }
    private void rebalanceAttachedStalks(UUID mother, Brood added) {
        if (added.kind != BirthKind.STEM) return;
        var attached = attachedBroods(mother);
        if (attached.size() <= 1) return;
        int motherTotal = attachedUnbornChildren(mother);
        for (var b : attached) {
            if (!b.id.equals(added.id) && b.kind == BirthKind.STEM) GrowthSize.shrinkUnbornSizes(b, motherTotal);
        }
    }
    public boolean canCarryMore(UUID mother, BirthKind kind) {
        var active = attachedBroods(mother);
        if (active.isEmpty()) return true;
        return kind == BirthKind.STEM && active.stream().allMatch(b -> b.kind == BirthKind.STEM)
                && active.size() < StalkRules.MAX_STALKS;
    }
    boolean fatherHasExclusiveBrood(UUID father, UUID mother) {
        for (var b : broods.values()) {
            if (b.cancelled || b.complete()) continue;
            if (father.equals(b.mother) && b.detachedHolder == null) return true;
            if (father.equals(b.father) && (!mother.equals(b.mother) || b.kind != BirthKind.STEM)) return true;
        }
        return false;
    }
    public Brood brood(UUID id) { return id == null ? null : broods.get(id); }
    /** Marks that the brood's mate perceived the birth while it ran (persisted so a return does not replay late discovery). */
    public void markFatherAtBirth(Brood brood) {
        if (brood == null || brood.fatherAtBirth) return;
        brood.fatherAtBirth = true;
        setDirty();
    }
    /** Marks that the brood's mate already began its one-time late discovery reaction. */
    public void markFatherMetLate(Brood brood) {
        if (brood == null || brood.fatherMetLate) return;
        brood.fatherMetLate = true;
        setDirty();
    }
    /** Completed, non-cancelled broods for {@code fatherId} that he neither witnessed at birth nor already discovered late. */
    public List<Brood> unseenCompletedBroodsFor(UUID fatherId) {
        var out = new ArrayList<Brood>();
        for (var b : broods.values()) {
            if (!b.cancelled && b.complete() && !b.fatherAtBirth && !b.fatherMetLate && fatherId.equals(b.father)) out.add(b);
        }
        return out;
    }
    public Person register(YukkuriEntity entity) {
        GlobalPos position = GlobalPos.of(entity.level().dimension(), entity.blockPosition());
        // computeIfAbsent can resize before finding even an existing record; parent backfill also invalidates the index.
        childrenIndexDirty = true;
        Person record = people.computeIfAbsent(entity.getUUID(), id -> new Person(id,entity.getVariant().assetId(),position));
        if (record.status == Status.REMOVED) record.status = Status.ALIVE;
        locate(record, position);
        record.observeIdentity(entity);
        if (record.mother == null && entity.family().mother() != null) {
            record.mother=entity.family().mother(); record.father=entity.family().father(); record.brood=entity.family().birthId();
        }
        importPartner(record,entity);
        retainPersonReferences(record);
        setDirty(); return record;
    }
    private boolean admitted(YukkuriEntity entity) {
        return entity.level() instanceof ServerLevel level&&!entity.isRemoved()
                &&level.getEntity(entity.getUUID())==entity&&!YukkuriWorldData.get(level).isCaptured(entity.getUUID());
    }
    /** Called after admission, never while deserializing an entity or accepting a join event. */
    void importPartner(YukkuriEntity entity) {
        Person person=people.get(entity.getUUID());
        if(person!=null&&person.partnerState!=PartnerState.UNIMPORTED)return;
        if(!admitted(entity))return;
        if(person==null)register(entity);
        else importPartner(person,entity);
    }
    private void importPartner(Person person,YukkuriEntity entity) {
        if(person.partnerState!=PartnerState.UNIMPORTED||!admitted(entity))return;
        person.partner=entity.family().legacyPartner();
        person.partnerState=person.partner==null?PartnerState.SINGLE:PartnerState.PARTNERED;
        if(person.id.equals(person.partner))person.partnerState=PartnerState.BLOCKED;
        normalizeWidow(person);
        retainForCleanup(person.partner);
        partnerIndexDirty=true;setDirty();
    }
    boolean knownDead(UUID id) {
        Person person=people.get(id);
        return person!=null&&person.status==Status.DEAD;
    }
    /** Uses only this ledger, including during load; absence is never evidence of death. */
    private void normalizeWidow(Person person) {
        if(person.partner==null||!knownDead(person.partner))return;
        boolean changed=false;
        // Preserve BLOCKED/unknown schemas, but retain the confirmed death in their readable history too.
        if(person.partnerState==PartnerState.PARTNERED) { person.partnerState=PartnerState.WIDOWED;changed=true; }
        if(!person.partnerHistory.contains(person.partner)) { person.partnerHistory.add(person.partner);changed=true; }
        retainForCleanup(person.partner);
        if(changed)setDirty();
    }
    private void rebuildPartnerIndex() {
        partnerClaims.clear();
        for(Person person:people.values())if(person.partner!=null)
            partnerClaims.computeIfAbsent(person.partner,id->new HashSet<>()).add(person.id);
        partnerIndexDirty=false;
    }
    private boolean availableFor(Person person,UUID other,boolean allowWidow,boolean ignoreStandingPartner) {
        // An admitted returning entity may still be REMOVED until its periodic register; this is not death.
        if(person==null||person.status==Status.DEAD||person.status==Status.LOST||person.status==Status.UNBORN
                ||person.partnerState==PartnerState.UNIMPORTED||person.partnerState==PartnerState.BLOCKED)return false;
        if(!ignoreStandingPartner&&person.partner!=null&&!person.partner.equals(other)&&!(allowWidow&&knownDead(person.partner)))return false;
        for(UUID claimant:partnerClaims.getOrDefault(person.id,Set.of()))
            if(!ignoreStandingPartner&&!claimant.equals(other)&&!knownDead(claimant))return false;
        return true;
    }
    /** Pure read-only counterpart of {@link #canPair(YukkuriEntity, YukkuriEntity, boolean)}: never registers, imports or marks dirty. */
    public boolean canPairReadOnly(YukkuriEntity first, YukkuriEntity second, boolean allowWidow) {
        if (first == second || !first.isAlive() || !second.isAlive() || first.level() != second.level()
                || !admitted(first) || !admitted(second)) return false;
        return availableReadOnly(first, second.getUUID(), allowWidow)
                && availableReadOnly(second, first.getUUID(), allowWidow);
    }
    private boolean availableReadOnly(YukkuriEntity entity, UUID other, boolean allowWidow) {
        UUID id = entity.getUUID();
        Person person = people.get(id);
        UUID partner;
        PartnerState state;
        if (person == null) {
            partner = entity.family().legacyPartner();
            state = id.equals(partner) ? PartnerState.BLOCKED : partner == null ? PartnerState.SINGLE : PartnerState.PARTNERED;
        } else {
            if (person.status == Status.DEAD || person.status == Status.LOST || person.status == Status.UNBORN) return false;
            if (person.partnerState == PartnerState.UNIMPORTED) {
                partner = entity.family().legacyPartner();
                state = id.equals(partner) ? PartnerState.BLOCKED : partner == null ? PartnerState.SINGLE : PartnerState.PARTNERED;
            } else {
                partner = person.partner;
                state = person.partnerState;
            }
        }
        if (state == PartnerState.BLOCKED) return false;
        if (partner != null && !partner.equals(other) && !(allowWidow && knownDead(partner))) return false;
        if (partnerIndexDirty) {
            for (Person candidate : people.values()) {
                if (id.equals(candidate.partner) && !candidate.id.equals(other) && !knownDead(candidate.id)) return false;
            }
        } else {
            for (UUID claimant : partnerClaims.getOrDefault(id, Set.of())) {
                if (!claimant.equals(other) && !knownDead(claimant)) return false;
            }
        }
        return true;
    }
    /** Read eligibility after one-time migration; a single own slot may still have incoming claims. */
    public boolean canPair(YukkuriEntity first,YukkuriEntity second,boolean allowWidow) {
        return canPair(first,second,allowWidow,false);
    }
    /** Same admission/ledger checks; a declined court alone may ask despite the standing partner. */
    boolean canPair(YukkuriEntity first,YukkuriEntity second,boolean allowWidow,boolean ignoreStandingPartner) {
        if(first==second||!first.isAlive()||!second.isAlive()||first.level()!=second.level()||!admitted(first)||!admitted(second))return false;
        importPartner(first);importPartner(second);
        if(partnerIndexDirty)rebuildPartnerIndex();
        return availableFor(people.get(first.getUUID()),second.getUUID(),allowWidow,ignoreStandingPartner)
                &&availableFor(people.get(second.getUUID()),first.getUUID(),allowWidow,ignoreStandingPartner);
    }
    /** Both checks precede both writes; only successful introduce/conceive commits call this. */
    boolean pair(YukkuriEntity first,YukkuriEntity second,boolean allowWidow) {
        if(!canPair(first,second,allowWidow))return false;
        Person a=people.get(first.getUUID()),b=people.get(second.getUUID());
        normalizeWidow(a);normalizeWidow(b);
        boolean changed=!b.id.equals(a.partner)||!a.id.equals(b.partner)||a.partnerState!=PartnerState.PARTNERED||b.partnerState!=PartnerState.PARTNERED;
        a.partner=b.id;b.partner=a.id;a.partnerState=b.partnerState=PartnerState.PARTNERED;
        retainForCleanup(a.id);retainForCleanup(b.id);
        partnerIndexDirty=true;setDirty();
        if(changed)GameplayLog.event(first,"family","partnership formed partner={} allowWidow={}",second.getUUID(),allowWidow);
        return true;
    }
    /** Biological close kin, including incident ancestry, for reproductive compatibility checks. */
    public boolean related(UUID first, UUID second) {
        if (first.equals(second)) return true;
        Person a=people.get(first), b=people.get(second);
        if (a==null || b==null) return false;
        UUID aFather=a.father!=null?a.father:a.incidentSource, bFather=b.father!=null?b.father:b.incidentSource;
        if (first.equals(b.mother) || first.equals(bFather) || second.equals(a.mother) || second.equals(aFather)) return true;
        return a.mother!=null && (a.mother.equals(b.mother)||a.mother.equals(bFather))
                || aFather!=null && (aFather.equals(b.mother)||aFather.equals(bFather));
    }
    /** Family treatment follows recorded care parents; incident ancestry alone grants no social relationship. */
    public Set<UUID> dismissedChildren(UUID parent){var person=people.get(parent);return person==null?Set.of():Set.copyOf(person.dismissedChildren);}
    /** False once the tie between {@code parent} and {@code child} is severed (always both ways: neither counts the other as family). */
    public boolean acknowledgesChild(UUID parent, UUID child) {
        var person=people.get(parent);
        return person==null||!person.dismissedChildren.contains(child);
    }
    /** Callers go through {@code Bonds.sever}. */
    public void dismissChild(YukkuriEntity parent, UUID child, String reason) {
        register(parent);
        parent.family().headcount().forget(child);
        if(people.get(parent.getUUID()).dismissedChildren.add(child)){
            setDirty();
            GameplayLog.event(parent,"family","parent dismissed child={} direction=both reason={}",child,reason);
        }
    }
    /** Cut when the parent entity is unloaded or dead: still records the severance in the ledger. */
    public void dismissChild(ServerLevel level, UUID parentId, UUID child, String reason) {
        var person=people.computeIfAbsent(parentId,id->new Person(id,"",null));
        if(person.dismissedChildren.add(child)){
            setDirty();
            GameplayLog.world(level,"family","parent dismissed parent={} child={} direction=both reason={}",parentId,child,reason);
        }
    }
    /** Whether the recorded parent-child tie between the two (either way round) or a tie through a shared parent is severed. */
    public boolean severed(UUID first, UUID second) {
        Person a=people.get(first), b=people.get(second);
        if (a==null || b==null) return false;
        if (second.equals(a.mother)||second.equals(a.father)) return !acknowledgesChild(second,first);
        if (first.equals(b.mother)||first.equals(b.father)) return !acknowledgesChild(first,second);
        return sharedParentSevered(a,b);
    }
    private boolean sharedParentSevered(Person a, Person b) {
        for (UUID parent : new UUID[]{a.mother,a.father})
            if (parent!=null && (parent.equals(b.mother)||parent.equals(b.father))
                    && (!acknowledgesChild(parent,a.id)||!acknowledgesChild(parent,b.id))) return true;
        return false;
    }
    /** Positions of active unhatched eggs belonging to {@code parent} in {@code level}. */
    public List<BlockPos> activeEggPositions(ServerLevel level, UUID parent) {
        var out = new ArrayList<BlockPos>();
        for (var brood : broods.values()) {
            if (brood.kind != BirthKind.EGG || brood.cancelled || brood.complete()
                    || !parent.equals(brood.mother) && !parent.equals(brood.father)) continue;
            for (var child : brood.children) {
                if (child.born || child.eggLost) continue;
                var pos = child.eggManaged && child.eggNest != null ? child.eggNest : brood.anchor;
                if (pos != null && pos.dimension().equals(level.dimension())) out.add(pos.pos());
            }
        }
        return out;
    }
    /** True when the two share a non-severed parent and neither is a recorded parent of the other. */
    public boolean siblingOf(UUID first, UUID second) {
        Person a = people.get(first), b = people.get(second);
        if (a == null || b == null) return false;
        boolean direct = first.equals(b.mother) || first.equals(b.father) || second.equals(a.mother) || second.equals(a.father);
        boolean shares = a.mother != null && (a.mother.equals(b.mother) || a.mother.equals(b.father))
                || a.father != null && (a.father.equals(b.mother) || a.father.equals(b.father));
        return HeldCourse.isSibling(first.equals(second), shares, direct, sharedParentSevered(a, b), false);
    }
    public boolean socialKin(UUID first, UUID second) {
        if (first.equals(second)) return true;
        Person a=people.get(first), b=people.get(second);
        if (a==null || b==null) return false;
        if (first.equals(b.mother) || first.equals(b.father)) return acknowledgesChild(first,second);
        if (second.equals(a.mother) || second.equals(a.father)) return acknowledgesChild(second,first);
        return !sharedParentSevered(a,b) && (a.mother!=null && (a.mother.equals(b.mother)||a.mother.equals(b.father))
                || a.father!=null && (a.father.equals(b.mother)||a.father.equals(b.father)));
    }
    public List<UUID> children(UUID parent) {
        if (childrenIndexDirty) rebuildChildrenIndex();
        if (people.isEmpty()) return List.of();
        Objects.requireNonNull(parent);
        return childrenByParent.getOrDefault(parent, List.of());
    }
    public boolean busyParent(UUID parent) {
        return broods.values().stream().anyMatch(b->!b.cancelled&&!b.complete()&&(parent.equals(b.mother)||parent.equals(b.father)));
    }
    public int population(ServerLevel level, BlockPos position) {
        for(var entity:level.getEntitiesOfClass(YukkuriEntity.class,new AABB(position).inflate(32))) register(entity);
        var custody=YukkuriWorldData.get(level);
        return positions.count(level.dimension(), position.getX(), position.getZ(), 32,
                p -> p.position.pos().distSqr(position) <= 32*32
                        && !custody.isCaptured(p.id));
    }
    public int reservedInside(ServerLevel level,Predicate<BlockPos> inside) {
        return (int)people.values().stream().filter(p->p.status==Status.UNBORN&&p.position!=null
                &&p.position.dimension().equals(level.dimension())&&inside.test(p.position.pos())).count();
    }
    /** A mother's outing must not release the sleeping places reserved for her unborn children. */
    public int reservedForResidents(Predicate<UUID> resident) {
        return (int)people.values().stream().filter(p->p.status==Status.UNBORN&&p.mother!=null&&resident.test(p.mother)).count();
    }
    /** A size-dependent distribution. The random seed is fixed until a conception actually commits. */
    public static int offspringCount(float maternalScale, long seed, BreedingPool pool) {
        Random random=new Random(seed);
        double influence=FamilyConfig.OFFSPRING_SIZE_INFLUENCE.get();
        double size=Math.clamp((maternalScale-.8)/.4,0,1);
        // Keep the old default arithmetic exact; center other settings on p=.5 (mean three).
        double probability=Math.clamp(.15+influence*size+(FamilyConfig.DEFAULT_OFFSPRING_SIZE_INFLUENCE-influence)*.5,0,1);
        return Litter.size(probability,pool,random);
    }
    private record PopulationBudget(BlockPos center, int limit) {}
    private PopulationBudget birthBudget(ServerLevel level, BlockPos position, UUID parentId) {
        if (level.getEntity(parentId) instanceof YukkuriEntity parent) {
            var group = parent.settlement().group();
            if (group != null && group.kind == SettlementData.Kind.FOREST && position.distSqr(group.center) <= 32 * 32)
                return new PopulationBudget(group.center, YukkuriConfig.COMMUNITY_POPULATION_CAP.get());
        }
        return new PopulationBudget(position, FamilyConfig.POPULATION_CAP.get());
    }
    /** Wild land parents may consolidate only in the mother's ordinary natural burrow. */
    public static boolean ordinaryWildBurrow(YukkuriEntity mother, YukkuriEntity father, ShelterBlockEntity shelter) {
        return shelter != null && shelter.kind() == ShelterBlock.Kind.BURROW
                && !mother.profile().houseBody() && !father.profile().houseBody()
                && !mother.profile().dangerToYukkuri() && !father.profile().dangerToYukkuri()
                && mother.status().identity().free() && father.status().identity().free();
    }
    /** The one shared wear check for every mating and conception path; returns "raincoat" or null. */
    public static String mateWearRefusal(YukkuriEntity a, YukkuriEntity b) {
        return RaincoatRules.canMate(a != null && a.pet().care().raincoated(),
                b != null && b.pet().care().raincoated()) ? null : "raincoat";
    }
    /** The checked facts of a prospective conception; refusal is null when every gate passes. */
    private record Plan(String refusal,long seed,int count,int motherTotal,ShelterBlockEntity shelter,boolean joinMother,float cost){}
    private static Plan refused(String reason){return new Plan(reason,0,0,0,null,false,0);}
    private Plan plan(ServerLevel level,YukkuriEntity mother,YukkuriEntity father,BirthKind kind,GlobalPos anchor){
        return plan(level,mother,father,kind,anchor,List.of());
    }
    private Plan plan(ServerLevel level,YukkuriEntity mother,YukkuriEntity father,BirthKind kind,GlobalPos anchor,List<Float> sizes){
        if(mateWearRefusal(mother,father)!=null)return refused("raincoat");
        if(kind==BirthKind.EGG != mother.profile().houseBody())return refused("kind");
        if(mother.profile().pool()==BreedingPool.PREDATOR&&kind!=BirthKind.LIVE)return refused("kind");
        if(!mother.family().canConceive(kind))return refused("cannot_conceive");
        if(!mother.family().canReproduceWith(father))return refused("pair");
        if(!canCarryMore(mother.getUUID(),kind)||fatherHasExclusiveBrood(father.getUUID(),mother.getUUID()))return refused("busy");
        long seed=mother.getUUID().getMostSignificantBits()^father.getUUID().getLeastSignificantBits()^mother.family().conceptions();
        var pool=mother.profile().pool();
        if (pool == BreedingPool.PREDATOR && sizes.size() > pool.maxYoung) return refused("litter_size");
        int count=!sizes.isEmpty()?sizes.size():kind!=BirthKind.EGG?offspringCount(mother.family().adultScale(),seed,pool):2+new Random(seed).nextInt(3);
        int motherTotal=kind==BirthKind.STEM?attachedUnbornChildren(mother.getUUID())+count:count;
        var shelter=mother.habitat().shelter();
        boolean joinMother=ordinaryWildBurrow(mother,father,shelter);
        if(joinMother) {
            int incoming=count+(shelter.owns(father.getUUID())?0:1);
            if(!shelter.suitableForYoung(incoming))return refused("shelter");
        } else if(shelter!=null&&!shelter.suitableForYoung(count))return refused("shelter");
        else if(shelter==null&&kind!=BirthKind.EGG&&!Homes.petBedFits(mother,count))return refused("bed");
        var budget = birthBudget(level, anchor.pos(), mother.getUUID());
        if(population(level,budget.center())+count>budget.limit())return refused("crowded");
        float cost=10+count*2;
        boolean carrierCommitted=kind==BirthKind.STEM&&mother.family().carrierAffordedWith(father);
        if(mother.life().nutrition()<(carrierCommitted?cost:cost+45))return refused("hungry_mother");
        if(father.life().nutrition()<50)return refused("hungry_father");
        return new Plan(null,seed,count,motherTotal,shelter,joinMother,cost);
    }
    /** Why conceive() would return null right now, or null when it would succeed. Changes nothing. */
    public String conceiveRefusal(YukkuriEntity mother, YukkuriEntity father, BirthKind kind, GlobalPos anchor) {
        return plan((ServerLevel)mother.level(),mother,father,kind,anchor).refusal();
    }
    public String conceiveRefusal(YukkuriEntity mother,YukkuriEntity father,BirthKind kind,GlobalPos anchor,List<Float> sizes) {
        return plan((ServerLevel)mother.level(),mother,father,kind,anchor,sizes).refusal();
    }
    public Brood conceive(YukkuriEntity mother, YukkuriEntity father, BirthKind kind, GlobalPos anchor) {
        return conceive(mother,father,kind,anchor,List.of());
    }
    /** An external setup may specify unborn sizes; population, parent cost and all birth steps remain real. */
    public Brood conceive(YukkuriEntity mother, YukkuriEntity father, BirthKind kind, GlobalPos anchor,List<Float> sizes) {
        ServerLevel level=(ServerLevel)mother.level();register(mother);register(father);
        Plan plan=plan(level,mother,father,kind,anchor,sizes);
        if(plan.refusal()!=null){
            GameplayLog.limited(mother,"family","conceive."+plan.refusal(),200,
                    "conceive refused father={} kind={} reason={}",father.getUUID(),kind,plan.refusal());return null;
        }
        if(!pair(mother,father,true)){
            GameplayLog.limited(mother,"family","conceive.pair",200,"conceive refused father={} kind={} reason=pair",father.getUUID(),kind);return null;
        }
        long seed=plan.seed();int count=plan.count();var shelter=plan.shelter();boolean joinMother=plan.joinMother();float cost=plan.cost();
        Brood brood=new Brood();brood.id=ModRandom.identity(mother.getRandom());brood.mother=mother.getUUID();brood.father=father.getUUID();brood.kind=kind;brood.anchor=anchor;
        Random random=new Random(seed);brood.variation=.93f+random.nextFloat()*.14f;
        if(kind==BirthKind.LIVE)brood.drawBirth(new Random(seed^brood.id.getLeastSignificantBits()));
        if(kind==BirthKind.STEM)brood.startStemClock();
        else brood.duration=kind==BirthKind.LIVE?FamilyConfig.GESTATION.get():FamilyConfig.EGG_INCUBATION.get();
        for(int i=0;i<count;i++) {
            Child child=new Child();child.id=ModRandom.identity(mother.getRandom());child.variant=random.nextBoolean()?mother.getVariant():father.getVariant();
            child.subspeciesFlags=SubspeciesLife.birthFlags(child.id,child.variant,mother.subspecies().kind(),father.subspecies().kind());
            child.adultScale=Math.clamp((mother.family().adultScale()+father.family().adultScale())*.5f+(random.nextFloat()-.5f)*.12f,.8f,1.2f);
            child.birthProfile=inheritBirthProfile(child,mother,father);
            brood.children.add(child);
            Person person=new Person(child.id,child.variant.assetId(),anchor);person.mother=brood.mother;person.father=brood.father;person.brood=brood.id;
                    person.status=Status.UNBORN;person.partnerState=PartnerState.SINGLE;
            putPerson(person);
        }
        brood.motherTotalAtConception=plan.motherTotal();
        GrowthSize.assignBirthSizes(brood,plan.motherTotal());
        for(int i=0;i<sizes.size();i++)brood.children.get(i).birthScale=sizes.get(i)/GrowthSize.physicalBirth(1,brood.children.get(i).subspeciesFlags);
        broods.put(brood.id,brood);rebalanceAttachedStalks(mother.getUUID(),brood);mother.life().spendNutrition(cost);father.life().spendNutrition(5);
        mother.family().conceived(brood.id,father.getUUID());father.family().partnerConceived(mother.getUUID());
        // This is a normal reachability-checked claim.  A failed path leaves both homes intact;
        // the father retries while the brood is pending from FamilyLife.tick().
        if(joinMother&&!shelter.owns(father.getUUID()))father.habitat().choose(shelter);
        setDirty();
        GameplayLog.event(mother,"family","conceived brood={} father={} kind={} children={} motherTotal={} stalks={} nutritionCost={} fatherCost=5",
                brood.id,brood.father,kind,count,plan.motherTotal(),attachedBroods(mother.getUUID()).size(),cost);
        return brood;
    }
    /**
     * Checked aftermath reservation for explicit scenarios or AgitationLife's single-use offscreen event.
     * Proximity or a presentation phase alone is never evidence that such an event occurred.
     * An adult victim may already be hungry: low nutrition is a consequence to care for, not an immunity.
     */
    public String aftermathRefusal(YukkuriEntity victim,YukkuriEntity source) {
        return aftermathRefusal(victim,source,0);
    }
    public String aftermathRefusal(YukkuriEntity victim,YukkuriEntity source,int startingCount) {
        if(!(victim.level() instanceof ServerLevel level)||victim.level()!=source.level())return "双方必须在同一服务端维度";
        if(source.getVariant()!=YukkuriVariant.ALICE||!source.status().identity().canConceive()||!source.isAlive()||!source.family().adult()
                ||source.body().dying()||!source.body().coreIntact())return "来源必须是未濒死、核心完好的存活成年爱丽丝";
        if(mateWearRefusal(victim,source)!=null)return "穿雨衣时无法繁殖";
        register(victim);register(source);
        if(!victim.family().canReceiveAftermath())return "受影响者必须是存活成体，不能处于濒死、核心损伤、已有非茎胎次或满三根茎、恢复期、未落定或不育／已断茎生状态";
        if(!victim.family().compatibleWith(source))return "双方种类或生理状态不兼容，或存在亲缘关系";
        if(!canCarryMore(victim.getUUID(),BirthKind.STEM)||busyParent(source.getUUID()))return "已有未完成胎次或已满三根茎，不能叠加或覆盖";
        int count=startingCount==0?offspringCount(victim.family().adultScale(),aftermathSeed(victim,source),victim.profile().pool()):startingCount;
        var shelter=victim.habitat().shelter();
        if(shelter!=null&&!shelter.suitableForYoung(count))return "当前住所的子代容量不足";
        if(shelter==null&&!Homes.petBedFits(victim,count))return "当前宠物床的子代空间不足";
        var budget=birthBudget(level,victim.blockPosition(),victim.getUUID());
        if(population(level,budget.center())+count>budget.limit())return "附近实际人口与未出生预留已达上限";
        return null;
    }
    private long aftermathSeed(YukkuriEntity victim,YukkuriEntity source) {
        return victim.getUUID().getMostSignificantBits()^source.getUUID().getLeastSignificantBits()^victim.family().conceptions()^0x41465445524cL;
    }
    /** A real STEM reservation with biological ancestry but no invented partnership, care father or source reward. It records the brood only; the victim takes its own side from it in its deciding pass ({@link #unreceivedAftermath}). */
    public Brood createAftermath(YukkuriEntity victim,YukkuriEntity source) {
        return createAftermath(victim,source,0);
    }
    public Brood createAftermath(YukkuriEntity victim,YukkuriEntity source,int startingCount) {
        if(aftermathRefusal(victim,source,startingCount)!=null)return null;
        var level=(ServerLevel)victim.level();
        long seed=aftermathSeed(victim,source);
        int count=startingCount==0?offspringCount(victim.family().adultScale(),seed,victim.profile().pool()):startingCount;
        var brood=new Brood();brood.id=ModRandom.identity(victim.getRandom());brood.mother=victim.getUUID();brood.incidentSource=source.getUUID();
        brood.kind=BirthKind.STEM;brood.anchor=GlobalPos.of(level.dimension(),victim.blockPosition());
        var random=new Random(seed);brood.variation=.93f+random.nextFloat()*.14f;
        brood.startStemClock();
        for(int i=0;i<count;i++) {
            var child=new Child();child.id=ModRandom.identity(victim.getRandom());child.variant=random.nextBoolean()?victim.getVariant():source.getVariant();
            child.subspeciesFlags=SubspeciesLife.birthFlags(child.id,child.variant,victim.subspecies().kind(),source.subspecies().kind());
            child.adultScale=Math.clamp((victim.family().adultScale()+source.family().adultScale())*.5f+(random.nextFloat()-.5f)*.12f,.8f,1.2f);
            child.birthProfile=inheritBirthProfile(child,victim,source);brood.children.add(child);
            var person=new Person(child.id,child.variant.assetId(),brood.anchor);
            person.mother=brood.mother;person.incidentSource=brood.incidentSource;person.brood=brood.id;person.status=Status.UNBORN;person.partnerState=PartnerState.SINGLE;
            putPerson(person);
        }
        int motherTotal=attachedUnbornChildren(victim.getUUID())+count;
        brood.motherTotalAtConception=motherTotal;
        GrowthSize.assignBirthSizes(brood,motherTotal);
        broods.put(brood.id,brood);
        rebalanceAttachedStalks(victim.getUUID(),brood);
        setDirty();
        GameplayLog.event(victim,"family","aftermath reserved brood={} source={} children={} motherTotal={} stalks={}",
                brood.id,source.getUUID(),count,motherTotal,attachedBroods(victim.getUUID()).size());
        return brood;
    }
    /** A manufactured dose has no known individual father. Never substitute a nearby animal. */
    public boolean canAssist(YukkuriEntity mother){
        if(!(mother.level() instanceof ServerLevel level)||mateWearRefusal(mother,null)!=null||!mother.family().readyForAssistance()||busyParent(mother.getUUID()))return false;
        var custody=Custody.view(mother);
        // Known NPC identity survives unloading; legacy UNKNOWN keeps the old positive-entity check.
        if(custody.hasPendingStaffRole()
                ||custody.owner()!=null&&(custody.role()==Custody.Role.LOST
                ||custody.ownerKind()==Custody.OwnerKind.NPC
                ||custody.ownerKind()==Custody.OwnerKind.UNKNOWN&&level.getEntity(custody.owner()) instanceof HumanNpc))return false;
        int count=offspringCount(mother.family().adultScale(),mother.getUUID().getMostSignificantBits()^mother.family().conceptions(),mother.profile().pool());
        var shelter=mother.habitat().shelter();if(shelter!=null&&!shelter.suitableForYoung(count))return false;
        var budget=birthBudget(level,mother.life().homeStand(),mother.getUUID());
        return mother.life().nutrition()>=55+count*2&&population(level,budget.center())+count<=budget.limit();
    }
    public Brood assist(YukkuriEntity mother){
        if(!canAssist(mother))return null;
        var level=(ServerLevel)mother.level();register(mother);
        long seed=mother.getUUID().getMostSignificantBits()^mother.family().conceptions();var random=new Random(seed);
        int count=offspringCount(mother.family().adultScale(),seed,mother.profile().pool());
        var brood=new Brood();brood.id=ModRandom.identity(mother.getRandom());brood.mother=mother.getUUID();brood.father=null;brood.kind=BirthKind.LIVE;
        brood.anchor=GlobalPos.of(level.dimension(),mother.life().homeStand());brood.duration=FamilyConfig.GESTATION.get();brood.variation=1;brood.drawBirth(new Random(seed^brood.id.getLeastSignificantBits()));
        for(int i=0;i<count;i++){
            var child=new Child();child.id=ModRandom.identity(mother.getRandom());child.variant=mother.getVariant();child.adultScale=Math.clamp(mother.family().adultScale()+(random.nextFloat()-.5f)*.12f,.8f,1.2f);
            child.subspeciesFlags=SubspeciesLife.birthFlags(child.id,child.variant,mother.subspecies().kind(),null);
            child.birthProfile=inheritBirthProfile(child,mother,null);
            brood.children.add(child);var person=new Person(child.id,child.variant.assetId(),brood.anchor);person.mother=brood.mother;person.brood=brood.id;
                    person.status=Status.UNBORN;person.partnerState=PartnerState.SINGLE;putPerson(person);
        }
        GrowthSize.assignBirthSizes(brood);
        broods.put(brood.id,brood);mother.life().spendNutrition(10+count*2);mother.family().assisted(brood.id);setDirty();
        GameplayLog.event(mother,"family","assisted conception brood={} kind={} children={} nutritionCost={}",brood.id,brood.kind,count,10+count*2);
        return brood;
    }
    public boolean relocate(Brood brood, ServerLevel level, BlockPos destination) {
        if(brood.anchor.dimension().equals(level.dimension())&&brood.anchor.pos().distSqr(destination)<16)return true;
        var budget = birthBudget(level, destination, brood.mother);
        int own=(int)brood.children.stream().filter(child->!child.born).map(child->people.get(child.id))
                .filter(p->p.position.dimension().equals(level.dimension())&&p.position.pos().distSqr(budget.center())<=32*32).count();
        if(population(level,budget.center())-own+brood.unborn()>budget.limit())return false;
        brood.anchor=GlobalPos.of(level.dimension(),destination);
        for(Child child:brood.children)if(!child.born)locate(people.get(child.id), brood.anchor);
        setDirty();return true;
    }
    private final Map<UUID,String> refusals=new HashMap<>();
    private YukkuriEntity refuse(Brood brood,ServerLevel level,String why){
        refusals.put(brood.id,why);
        GameplayLog.worldLimited(level,"family","birth."+brood.id+"."+why,200,
                "birth refused brood={} mother={} kind={} reason={} elapsed={}/{} unborn={} anchor={}", () -> new Object[]{
                    brood.id,brood.mother,brood.kind,why,brood.elapsed,brood.duration,brood.unborn(),brood.anchor.pos()});
        return null;
    }
    /** Why the last birth attempt of this brood was refused (diagnostic; empty when none or since succeeded). */
    public String birthBlock(Brood brood){return brood==null?"":refusals.getOrDefault(brood.id,"");}
    public YukkuriEntity birth(Brood brood, int index, ServerLevel level, Vec3 position) { return birth(brood,index,level,position,null,null); }

    /** One child into the world; a mother's LIVE or STEM child also draws its one launch, into {@code hat} when the outlet is aimed
     *  at it (first real contact decides). Cabin space is shaped; other births need dry world clearance. */
    public YukkuriEntity birth(Brood brood, int index, ServerLevel level, Vec3 position, PlacedHatEntity hat, BirthLaunch.Nominal nominal) {
        return birth(brood,index,level,position,hat,nominal,false,false,null);
    }

    YukkuriEntity birth(Brood brood,int index,ServerLevel level,Vec3 position,PlacedHatEntity hat,BirthLaunch.Nominal nominal,boolean aimedCatch){
        return birth(brood,index,level,position,hat,nominal,aimedCatch,false,null);
    }

    YukkuriEntity birthEarly(Brood brood,int index,ServerLevel level,Vec3 position,String earlyReason){
        return birth(brood,index,level,position,null,null,false,true,earlyReason);
    }

    private YukkuriEntity birth(Brood brood,int index,ServerLevel level,Vec3 position,PlacedHatEntity hat,BirthLaunch.Nominal nominal,boolean aimedCatch,boolean early,String earlyReason){
        if(brood.cancelled||index<0||index>=brood.children.size())return null;
        var mother=brood.detachedHolder==null&&brood.kind!=BirthKind.EGG&&level.getEntity(brood.mother) instanceof YukkuriEntity m?m:null;
        Child child=brood.children.get(index);if(child.born||child.eggLost)return null;
        int elapsed=brood.kind==BirthKind.EGG&&child.eggManaged?child.eggElapsed:brood.elapsed;
        if(early){
            if(brood.kind!=BirthKind.STEM||!StalkRules.survivesEarlyFall(brood.progress()))return null;
        }else if(elapsed<brood.duration+(brood.kind==BirthKind.STEM?StemDrop.release(index):brood.kind==BirthKind.LIVE?LiveBirthGeometry.birthTick(index):0))return null;
        if(brood.kind==BirthKind.EGG&&child.eggManaged
                &&(child.eggToken!=null||child.eggNest==null||!child.eggNest.dimension().equals(level.dimension())
                ||child.eggNest.pos().distToCenterSqr(position)>4
                ||!(level.getBlockEntity(child.eggNest.pos()) instanceof HouseNestBlockEntity nest)
                ||!nest.identity().equals(child.eggNestId)))return null;
        if(brood.kind==BirthKind.LIVE){
            if(mother==null)return refuse(brood,level,"mother_missing");
            if(!mother.family().deliverySupported())return refuse(brood,level,"must_go_ashore");
            for(int earlier=0;earlier<index;earlier++)if(!brood.children.get(earlier).born)return refuse(brood,level,"earlier_sibling_unborn");
        }
        for(ServerLevel dimension:level.getServer().getAllLevels())if(dimension.getEntity(child.id) instanceof YukkuriEntity existing) {
            if(brood.id.equals(existing.family().birthId())) { child.born=true;people.get(child.id).status=Status.ALIVE;setDirty();trackStemCompletion(brood,level); }
            return null;
        }
        if(YukkuriWorldData.get(level).isCaptured(child.id)) { child.born=true;people.get(child.id).status=Status.ALIVE;setDirty();trackStemCompletion(brood,level);return null; }
        if(!level.hasChunkAt(BlockPos.containing(position)))return null;
        // Moving one egg must never move its siblings' population reservations to the new nest.
        if(brood.kind!=BirthKind.EGG||!child.eggManaged) {
            if(!relocate(brood,level,BlockPos.containing(position)))return refuse(brood,level,"population_limit");
        }
        Boolean bodyClear=brood.kind==BirthKind.LIVE?mother.family().deliveryClear(brood,index):null;
        if(Boolean.FALSE.equals(bodyClear))return refuse(brood,level,"outlet_blocked");
        YukkuriEntity entity=ModEntities.forVariant(child.variant).create(level);if(entity==null)return null;
        entity.setUUID(child.id);entity.subspecies().initializeBirth(child.subspeciesFlags);entity.family().newborn(child,brood);
        entity.subspecies().refreshStage();
        entity.life().personality().applyBirthProfile(child.birthProfile);
        // The newborn joins the world where the birth put it; its facing comes from the birth kind, never from a walk.
        float facing = brood.detachedHolder != null ? 180 : mother != null ? mother.yBodyRot : 0;
        Motor.relocate(entity, position, facing, "birth_spawn");
        entity.setPersistenceRequired();
        boolean cabin=mother!=null&&mother.family().cabinBirth();
        if(cabin?level.getBlockCollisions(entity,entity.getBoundingBox()).iterator().hasNext()
                :!level.noCollision(entity)||level.containsAnyLiquid(entity.getBoundingBox()))return refuse(brood,level,"newborn_space_blocked");
        spawning.add(child.id);boolean added=false;
        try { added=level.addFreshEntity(entity); }
        finally { spawning.remove(child.id); }
        if(!added)return refuse(brood,level,"entity_rejected");
        if(mother!=null&&brood.kind==BirthKind.LIVE&&mother.pet().care().raincoated())entity.family().coatCrushed(mother);
        // One drawn impulse, then physics. A steady, lined-up catch narrows the departure from the qualified arc.
        double spread=aimedCatch?BirthLaunch.CATCH_SPREAD:1;
        if(mother!=null&&brood.kind==BirthKind.LIVE)entity.family().launch(hat!=null
                ?BirthLaunch.intoHat(entity,hat,nominal,cabin?1:1+(BirthLaunch.push(entity.getRandom())-1)*spread,cabin?0:BirthLaunch.yaw(entity.getRandom())*spread)
                :BirthLaunch.live(entity.getRandom(),mother,entity,entity.position()),brood,index,hat);
        else if(mother!=null&&brood.kind==BirthKind.STEM){
            var centre=early?null:FamilyNest.largeCentre(mother);double half=NestResting.LARGE.half();
            entity.family().launch(BirthLaunch.stem(entity.getRandom(),position,hat!=null?BirthLaunch.Target.HAT:centre!=null&&Math.abs(position.x-centre.x)<half
                    &&Math.abs(position.z-centre.z)<half?BirthLaunch.Target.NEST:BirthLaunch.Target.GROUND),brood,index,hat);
        }
        int currentTotal=brood.kind==BirthKind.STEM?Math.max(brood.motherTotalAtConception,attachedUnbornChildren(brood.mother)):brood.children.size();
        boolean crowded=brood.kind==BirthKind.STEM&&StalkRules.isCrowdedBirth(brood.children.size(),currentTotal);
        if(early)entity.conditions().spike(MalnutritionRule.ID,MalnutritionRule.EARLY_FALL_SPIKE,MalnutritionRule.CAUSE_EARLY_FALL);
        if(crowded)entity.conditions().spike(MalnutritionRule.ID,MalnutritionRule.crowdedStalkSpike(brood.children.size(),currentTotal),MalnutritionRule.CAUSE_CROWDED_STALK);
        String stuntedCause=entity.conditions().cause(MalnutritionRule.ID);
        YukkuriEntity actualMother=level.getEntity(brood.mother) instanceof YukkuriEntity parent?parent:null;
        YukkuriEntity actualFather=brood.father!=null&&level.getEntity(brood.father) instanceof YukkuriEntity parent?parent:null;
        boolean detached = brood.detachedHolder != null;
        boolean bioParentNear = !detached || bioParentNear(entity, actualMother) || bioParentNear(entity, actualFather);
        if (bioParentNear) inheritFromParent(entity, actualMother, actualFather);
        for(var parent:new YukkuriEntity[]{actualMother,actualFather})if(parent!=null){
            var custody=Custody.view(parent);
            if(custody.owner()!=null&&level.getServer().getPlayerList().getPlayer(custody.owner()) instanceof ServerPlayer owner)
                SurvivalProgress.award(owner,"family_birth");
        }
        refusals.remove(brood.id);
        child.born=true;Person person=people.get(child.id);person.status=Status.ALIVE;locate(person,GlobalPos.of(level.dimension(),entity.blockPosition()));
        if (actualMother != null && actualMother == mother) actualMother.family().headcount().memory().born(entity.getUUID());
        if (actualFather != null && Senses.awake(actualFather)
                && (Senses.sees(actualFather, entity)
                        || actualFather.getVehicle() != null && actualFather.getVehicle() == entity.getVehicle()
                        || FamilyNest.hears(actualFather, entity)
                        || actualFather.family().birthRole() != null)) {
            brood.fatherAtBirth = true;
        }
        CompanionMemory.changedCompany(entity, false);
        if(!early)trackStemCompletion(brood,level);
        if (bioParentNear) {
            YukkuriWorldData.get(level).relate(child.id,brood.mother,30);YukkuriWorldData.get(level).relate(brood.mother,child.id,35);
            if(brood.father!=null){YukkuriWorldData.get(level).relate(child.id,brood.father,25);YukkuriWorldData.get(level).relate(brood.father,child.id,30);}
        }
        if (detached) entity.family().markDetachedBirth(bioParentNear);
        setDirty();
        GameplayLog.event(entity,"family","born brood={} index={} kind={} mother={} father={} hat={} flying={} unborn={} stage={} scale={} width={} height={} subspecies={} motherGrounded={} bodyClear={} early={} crowded={} cause={}",
                brood.id,index,brood.kind,brood.mother,brood.father,hat==null?null:hat.getUUID(),entity.family().flying(),brood.unborn(),
                entity.family().stage(),entity.family().scale(),entity.getBbWidth(),entity.getBbHeight(),entity.subspecies().kind(),
                mother!=null&&mother.family().deliveryGrounded(),bodyClear,early,crowded,earlyReason!=null?earlyReason:stuntedCause);
        return entity;
    }
    private void trackStemCompletion(Brood brood,ServerLevel level) {
        if(brood.complete()&&level.getEntity(brood.mother) instanceof YukkuriEntity mother)
            ShedStemDrops.get(level).queue(mother,brood);
    }
    /** Landing is distinct from successful entity insertion, and survives mother or child unloading. */
    public void landed(YukkuriEntity entity) {
        var brood=brood(entity.family().birthId());
        if(brood==null||!entity.isAlive()||entity.family().awaitingLanding()||entity.family().flying()
                ||!(entity.onGround()||entity.isInWaterOrBubble()||entity.isPassenger()))return;
        for(var child:brood.children)if(child.id.equals(entity.getUUID())&&child.born&&!child.landed){
            child.landed=true;child.landing=entity.family().landingOutcome();setDirty();
            double fromAim=entity.family().landingFromAim();
            GameplayLog.event(entity,"family","birth landed brood={} vehicle={} water={} ground={} bumped={} outcome={} at={} fromAim={} impactVy={}",brood.id,
                    entity.getVehicle()==null?null:entity.getVehicle().getUUID(),entity.isInWaterOrBubble(),entity.onGround(),entity.family().bumped(),
                    child.landing.isEmpty()?"UNKNOWN":child.landing,entity.position(),Double.isNaN(fromAim)?"n/a":String.format(java.util.Locale.ROOT,"%.2f",fromAim),
                    String.format(java.util.Locale.ROOT,"%.3f",entity.family().landingImpactVy()));return;
        }
    }
    /** Unloaded ALIVE children remain pending. Only recorded landing or a known terminal outcome resolves a birth. */
    public boolean birthsResolved(Brood brood,ServerLevel level) {
        if(!brood.complete())return false;
        var custody=YukkuriWorldData.get(level);
        for(var child:brood.children) {
            if(child.landed)continue;
            // Reconcile only against a real loaded child's completed landing state.
            for(var dimension:level.getServer().getAllLevels())
                if(dimension.getEntity(child.id) instanceof YukkuriEntity loaded)landed(loaded);
            if(child.landed)continue;
            var person=people.get(child.id);
            if(person!=null&&(person.status==Status.DEAD||person.status==Status.REMOVED||person.status==Status.LOST))continue;
            if(custody.isCaptured(child.id))continue;
            return false;
        }
        return true;
    }
    /** Only known adult or terminal young close a conduct case. Basketed and unloaded young keep it open. */
    public boolean youngResolved(UUID id) {
        var brood = brood(id);
        return brood != null && brood.children.stream().allMatch(child -> {
            var person = people.get(child.id);
            return person.status == Status.LOST || person.status == Status.DEAD || "adult".equals(person.lastStage());
        });
    }
    public void cancel(Brood brood) {
        cancel(brood,null,"unspecified");
    }
    /** Callers with a real actor retain the cancellation reason without adding another ledger owner. */
    public void cancel(Brood brood,Entity source,String reason) {
        if(brood==null||brood.cancelled)return;
        int unborn=brood.unborn();
        brood.cancelled=true;for(Child child:brood.children)if(!child.born)endPopulation(people.get(child.id),Status.LOST);
        setDirty();
        GameplayLog.event(source,"family","brood cancelled brood={} kind={} mother={} unborn={} reason={}",
                brood.id,brood.kind,brood.mother,unborn,reason);
    }
    public void died(YukkuriEntity entity) {
        Person p=register(entity);endPopulation(p,Status.DEAD);
        for(Person person:people.values())if(p.id.equals(person.partner))normalizeWidow(person);
        for(Brood brood:broods.values())if(brood.kind!=BirthKind.EGG&&brood.detachedHolder==null&&brood.mother.equals(entity.getUUID())&&!brood.complete())cancel(brood,entity,"mother_died");
        setDirty();
    }
    public static void joining(EntityJoinLevelEvent event) {
        if(!(event.getEntity() instanceof YukkuriEntity entity)||!(event.getLevel() instanceof ServerLevel level))return;
        var data=get(level);Person person=data.person(entity.getUUID());
        if(person!=null&&(person.status==Status.DEAD||person.status==Status.LOST||person.status==Status.UNBORN&&!data.spawning.contains(person.id))) {
            event.setCanceled(true);return;
        }
        for(ServerLevel dimension:level.getServer().getAllLevels()) {
            var existing=dimension.getEntity(entity.getUUID());
            if(existing!=null&&existing!=entity) { event.setCanceled(true);return; }
        }
        data.retainForCleanup(entity.getUUID());
    }
    public static void leaving(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof YukkuriEntity entity) || !(event.getLevel() instanceof ServerLevel level)) return;
        var data = get(level);
        var person = data.person(entity.getUUID());
        if (person == null || person.status != Status.ALIVE) return;
        person.observeIdentity(entity);
        data.locate(person, GlobalPos.of(level.dimension(), entity.blockPosition()));
        if (person.village != null && !VillageStrays.rooted(entity))
            entity.pet().leaveTownLife();
        if (entity.getRemovalReason() == Entity.RemovalReason.DISCARDED && !YukkuriWorldData.get(level).isCaptured(person.id))
            data.endPopulation(person, Status.REMOVED);
        data.setDirty();
    }
    /** People and broods dropped by {@link #forgetPlayground}. */
    public record Forgotten(Set<UUID> people, Set<UUID> broods) {}
    /**
     * Playground field clear only (command/PlaygroundTools): forgets the records of {@code removed} individuals, of everybody last
     * registered inside {@code box}, and the broods those mothers carried or that are anchored inside the box, together with their
     * children. A cleared scene can then start again from the same ledger state, including scenes that reuse fixed UUIDs and
     * individuals that died or entered custody during the previous run.
     * Ordinary play never calls this: absence and unloading are still no evidence of death.
     */
    public Forgotten forgetPlayground(ServerLevel level,AABB box,Set<UUID> removed) {
        var dimension=level.dimension();
        Set<UUID> forget=new HashSet<>(removed);
        for(Person person:people.values())
            if(person.position!=null&&person.position.dimension().equals(dimension)&&box.contains(Vec3.atCenterOf(person.position.pos())))
                forget.add(person.id);
        Set<UUID> dropped=new HashSet<>();
        for(Brood brood:broods.values())
            if(forget.contains(brood.mother)||forget.contains(brood.father)||forget.contains(brood.detachedHolder)
                    ||brood.children.stream().anyMatch(child->forget.contains(child.id))
                    ||brood.anchor!=null&&brood.anchor.dimension().equals(dimension)
                    &&box.contains(Vec3.atCenterOf(brood.anchor.pos()))) {
                dropped.add(brood.id);
                for(Child child:brood.children)forget.add(child.id);
            }
        broods.keySet().removeAll(dropped);
        forget.forEach(this::forgetPerson);
        spawning.removeAll(forget);
        childrenIndexDirty=true;partnerIndexDirty=true;
        if(!forget.isEmpty()||!dropped.isEmpty())setDirty();
        return new Forgotten(Set.copyOf(forget),Set.copyOf(dropped));
    }
    public static void putPosition(CompoundTag tag, String name, GlobalPos position) {
        if(position==null)return;CompoundTag value=new CompoundTag();value.putString("Dimension",position.dimension().location().toString());value.putLong("Pos",
                position.pos().asLong());tag.put(name,value);
    }
    public static GlobalPos position(CompoundTag tag,String name) {
        if(!tag.contains(name,Tag.TAG_COMPOUND))return null;CompoundTag value=tag.getCompound(name);ResourceLocation id=ResourceLocation.tryParse(value.getString("Dimension"));
        return id==null?null:GlobalPos.of(ResourceKey.create(Registries.DIMENSION,id),BlockPos.of(value.getLong("Pos")));
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("Version",7);ListTag persons=new ListTag(),pregnancies=new ListTag();
        for(Person person:people.values()) {
            CompoundTag value=new CompoundTag();value.putUUID("Id",person.id);value.putString("Variant",person.variant);value.putString("Status",person.status.name());
            if (!person.lastName.isEmpty()) value.putString("LastName", person.lastName);
            if (!person.lastStage.isEmpty()) value.putString("LastStage", person.lastStage);
            if(person.mother!=null)value.putUUID("Mother",person.mother);if(person.father!=null)value.putUUID("Father",person.father);if(person.brood!=null)value.putUUID("Brood",person.brood);
            if(person.incidentSource!=null)value.putUUID("IncidentSource",person.incidentSource);
            if (person.foster != null) {
                value.putUUID("FosterParent", person.foster.parent());
                value.putLong("FosterSince", person.foster.acceptedAt());
            }
            savePartner(person,value);
            ListTag dismissed=new ListTag();
            for(UUID child:person.dismissedChildren){var entry=new CompoundTag();entry.putUUID("Child",child);dismissed.add(entry);}
            value.put("DismissedChildren",dismissed);
            ListTag badges = new ListTag();
            for (var acquisition : person.badgeAcquisitions) {
                CompoundTag badge = new CompoundTag(); badge.putInt("Grade", acquisition.grade()); badge.putLong("AcquiredAt", acquisition.acquiredAt()); badges.add(badge);
            }
            value.put("BadgeAcquisitions", badges);
            putPosition(value,"Position",person.position);putPosition(value,"Village",person.village);persons.add(value);
        }
        for(Brood brood:broods.values()) {
            CompoundTag value=new CompoundTag();value.putUUID("Id",brood.id);value.putUUID("Mother",brood.mother);if(brood.father!=null)value.putUUID("Father",brood.father);
            if(brood.incidentSource!=null)value.putUUID("IncidentSource",brood.incidentSource);
            value.putString("Kind",brood.kind.name());putPosition(value,"Anchor",brood.anchor);value.putInt("Elapsed",brood.elapsed);value.putInt("Duration",brood.duration);
            if(brood.fastStem)value.putBoolean("FastStem",true);
            if(brood.motherTotalAtConception>0)value.putInt("MotherTotal",brood.motherTotalAtConception);
            if(brood.emptyAt>=0)value.putInt("StemEmptyAt",brood.emptyAt);
            if(brood.detachedHolder!=null)value.putUUID("DetachedHolder",brood.detachedHolder);
            value.putFloat("Variation",brood.variation);value.putString("Way",brood.way.id);value.putInt("Face",brood.face);value.putBoolean("Cancelled",brood.cancelled);
            if(brood.fatherAtBirth)value.putBoolean("FatherAtBirth",true);
            if(brood.fatherMetLate)value.putBoolean("FatherMetLate",true);
            ListTag children=new ListTag();
            for(Child child:brood.children) {
                CompoundTag c=new CompoundTag();c.putUUID("Id",child.id);c.putString("Variant",child.variant.name());c.putFloat("AdultScale",child.adultScale);c.putFloat("BirthScale",child.birthScale);
                c.putInt("SubspeciesFlags",child.subspeciesFlags);
                if(child.eggManaged){
                    c.putBoolean("EggManaged",true);c.putBoolean("EggLost",child.eggLost);c.putInt("EggElapsed",child.eggElapsed);
                    putPosition(c,"EggNest",child.eggNest);
                    if(child.eggNestId!=null)c.putUUID("EggNestId",child.eggNestId);
                    if(child.eggToken!=null)c.putUUID("EggToken",child.eggToken);
                }
                c.putIntArray("BirthProfile",child.birthProfile.innateValues());
                        c.putBoolean("Born",child.born);c.putBoolean("Landed",child.landed);if(!child.landing.isEmpty())c.putString("Landing",child.landing);children.add(c);
            }
            value.put("Children",children);pregnancies.add(value);
        }
        tag.put("People",persons);tag.put("Broods",pregnancies);return tag;
    }
    public static FamilyData load(CompoundTag tag, HolderLookup.Provider registries) {
        FamilyData data=new FamilyData();
        for(Tag entry:tag.getList("People",Tag.TAG_COMPOUND)) {
            CompoundTag value=(CompoundTag)entry;if(!value.hasUUID("Id"))continue;
            Person person=new Person(value.getUUID("Id"),value.getString("Variant"),position(value,"Position"));
            person.village=position(value,"Village");
            person.lastName = value.getString("LastName");
            person.lastStage = value.getString("LastStage");
            try { person.status=Status.valueOf(value.getString("Status")); }catch(IllegalArgumentException ignored){person.status=Status.REMOVED;}
            if(value.hasUUID("Mother"))person.mother=value.getUUID("Mother");if(value.hasUUID("Father"))person.father=value.getUUID("Father");
                    if(value.hasUUID("Brood"))person.brood=value.getUUID("Brood");
            if(value.hasUUID("IncidentSource"))person.incidentSource=value.getUUID("IncidentSource");
            if (value.hasUUID("FosterParent")) person.foster = new Foster(value.getUUID("FosterParent"), value.getLong("FosterSince"));
            data.loadPartner(person,value);
            for(var raw:value.getList("DismissedChildren",Tag.TAG_COMPOUND)){var dismissedEntry=(CompoundTag)raw;if(dismissedEntry.hasUUID("Child")){person.dismissedChildren.add(dismissedEntry.getUUID("Child"));}}
            for (Tag badgeEntry : value.getList("BadgeAcquisitions", Tag.TAG_COMPOUND)) {
                CompoundTag badge = (CompoundTag) badgeEntry; int grade = badge.getInt("Grade");
                if (grade >= 1 && grade <= 4 && person.badgeAcquisitions.stream().noneMatch(record -> record.grade() == grade))
                    person.badgeAcquisitions.add(new BadgeAcquisition(grade, Math.max(0, badge.getLong("AcquiredAt"))));
            }
            data.putPerson(person);
        }
        for(Person person:data.people.values())data.normalizeWidow(person);
        for(Tag entry:tag.getList("Broods",Tag.TAG_COMPOUND)) {
            CompoundTag value=(CompoundTag)entry;
            if(!value.hasUUID("Id")||!value.hasUUID("Mother"))continue;
            try {
                Brood brood=new Brood();brood.id=value.getUUID("Id");brood.mother=value.getUUID("Mother");brood.father=value.hasUUID("Father")?value.getUUID("Father"):null;
                        brood.kind=BirthKind.valueOf(value.getString("Kind"));
                brood.incidentSource=value.hasUUID("IncidentSource")?value.getUUID("IncidentSource"):null;
                if(brood.incidentSource!=null&&(brood.kind!=BirthKind.STEM||brood.father!=null||brood.incidentSource.equals(brood.mother)))continue;
                if(brood.father==null&&brood.kind!=BirthKind.LIVE&&brood.incidentSource==null)continue;
                brood.anchor=position(value,"Anchor");if(brood.anchor==null)continue;
                brood.duration=Math.max(1,value.getInt("Duration"));brood.elapsed=Math.clamp(value.getInt("Elapsed"),0,brood.duration+600);
                brood.fastStem=value.getBoolean("FastStem");
                if(value.contains("StemEmptyAt",Tag.TAG_INT))brood.emptyAt=Math.clamp(value.getInt("StemEmptyAt"),0,brood.elapsed);
                brood.detachedHolder=value.hasUUID("DetachedHolder")?value.getUUID("DetachedHolder"):null;
                brood.variation=Math.clamp(value.getFloat("Variation"),.85f,1.15f);brood.way=BirthWay.byId(value.getString("Way"));brood.face=value.getInt("Face");brood.cancelled=value.getBoolean("Cancelled");
                brood.fatherAtBirth=value.getBoolean("FatherAtBirth");brood.fatherMetLate=value.getBoolean("FatherMetLate");
                for(Tag childEntry:value.getList("Children",Tag.TAG_COMPOUND)) {
                    CompoundTag c=(CompoundTag)childEntry;Child child=new Child();child.id=c.getUUID("Id");child.variant=YukkuriVariant.valueOf(c.getString("Variant"));
                    child.subspeciesFlags=Math.clamp(c.getInt("SubspeciesFlags"),0,255);
                    child.eggManaged=c.getBoolean("EggManaged");child.eggLost=c.getBoolean("EggLost");
                    child.eggElapsed=Math.clamp(c.getInt("EggElapsed"),0,brood.duration+600);
                    child.eggNest=position(c,"EggNest");child.eggNestId=c.hasUUID("EggNestId")?c.getUUID("EggNestId"):null;
                    child.eggToken=c.hasUUID("EggToken")?c.getUUID("EggToken"):null;
                    child.adultScale=Math.clamp(c.getFloat("AdultScale"),.8f,1.2f);child.birthScale=c.getFloat("BirthScale");child.birthProfile=YukkuriPersonality.BirthProfile.fromInnateValues(c.getIntArray("BirthProfile"));
                            child.born=c.getBoolean("Born");child.landed=child.born&&c.getBoolean("Landed");child.landing=child.landed?c.getString("Landing"):"";
                    if(!data.people.containsKey(child.id))throw new IllegalArgumentException("Incomplete child record");
                    brood.children.add(child);
                    data.retainForCleanup(child.id);
                }
                if(!brood.children.isEmpty()&&brood.children.size()<=5) {
                    brood.motherTotalAtConception=Math.max(brood.children.size(),value.getInt("MotherTotal"));
                    data.broods.put(brood.id,brood);
                    data.retainForCleanup(brood.mother);data.retainForCleanup(brood.father);data.retainForCleanup(brood.incidentSource);
                }
            } catch(IllegalArgumentException ignored) { /* Malformed records never invent a child. */ }
        }
        return data;
    }
    private static void savePartner(Person person,CompoundTag tag) {
        tag.putString("PartnerState",person.unknownPartnerState!=null?person.unknownPartnerState:person.partnerState.name());
        if(person.partner!=null)tag.putUUID("Partner",person.partner);
        if(!person.partnerHistory.isEmpty()) {
            ListTag history=new ListTag();
            for(UUID id:person.partnerHistory) { CompoundTag entry=new CompoundTag();entry.putUUID("Id",id);history.add(entry); }
            tag.put("PartnerHistory",history);
        }
    }
    private void loadPartner(Person person,CompoundTag tag) {
        if(tag.hasUUID("Partner"))person.partner=tag.getUUID("Partner");
        boolean malformed=tag.contains("Partner")&&!tag.hasUUID("Partner")
                ||tag.contains("PartnerHistory")&&!tag.contains("PartnerHistory",Tag.TAG_LIST);
        if(tag.get("PartnerHistory") instanceof ListTag history)for(Tag entry:history) {
            if(!(entry instanceof CompoundTag value)||!value.hasUUID("Id")) { malformed=true;continue; }
            UUID id=value.getUUID("Id");if(!person.partnerHistory.contains(id))person.partnerHistory.add(id);
            retainForCleanup(id);
        }
        if(!tag.contains("PartnerState")) {
            // Only genuinely old records are eligible for entity import.
            if(tag.contains("Partner")||tag.contains("PartnerHistory"))malformed=true;
        } else {
            String state=tag.getString("PartnerState");
            try { person.partnerState=PartnerState.valueOf(state); }
            catch(IllegalArgumentException ignored) { person.partnerState=PartnerState.BLOCKED;person.unknownPartnerState=state; }
        }
        if(person.id.equals(person.partner)
                ||person.partnerState==PartnerState.UNIMPORTED&&(person.partner!=null||!person.partnerHistory.isEmpty())
                ||person.partnerState==PartnerState.SINGLE&&person.partner!=null
                ||(person.partnerState==PartnerState.PARTNERED||person.partnerState==PartnerState.WIDOWED)&&person.partner==null)malformed=true;
        if(malformed)person.partnerState=PartnerState.BLOCKED;
    }
}
