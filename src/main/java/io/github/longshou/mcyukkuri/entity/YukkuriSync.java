package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.body.BodyFood;
import io.github.longshou.mcyukkuri.body.DetachedItems;
import io.github.longshou.mcyukkuri.body.BodyWound;
import io.github.longshou.mcyukkuri.body.SqueezeMarks;
import io.github.longshou.mcyukkuri.body.SqueezeMarksTags;
import io.github.longshou.mcyukkuri.body.WoundTags;
import io.github.longshou.mcyukkuri.entity.YukkuriSyncState.Field;
import io.github.longshou.mcyukkuri.entity.component.SyncSlot;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.FertilityRules;
import io.github.longshou.mcyukkuri.family.GrowthSize;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.family.StemDrop;
import io.github.longshou.mcyukkuri.life.NestLayout;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Held;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.social.PairContact.Pose;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Marks;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Synchronized schema, values and decoded caches for exactly one entity. */
final class YukkuriSync {
    private static final EntityDataAccessor<String> ANIMATION = YukkuriEntity.defineSyncedValue( EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Long> ANIMATION_START = YukkuriEntity.defineSyncedValue( EntityDataSerializers.LONG);
    private static final EntityDataAccessor<String> MOMENT = YukkuriEntity.defineSyncedValue(EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> EXPRESSION = YukkuriEntity.defineSyncedValue( EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> BEHAVIOR = YukkuriEntity.defineSyncedValue( EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Long> BEHAVIOR_START = YukkuriEntity.defineSyncedValue( EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> NUZZLE_PARTNER = YukkuriEntity.defineSyncedValue( EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> PAIR_PEER = YukkuriEntity.defineSyncedValue(EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> PAIR_POSE = YukkuriEntity.defineSyncedValue(EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> PAIR_START = YukkuriEntity.defineSyncedValue(EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> CARE_PARTNER = YukkuriEntity.defineSyncedValue( EntityDataSerializers.INT);
    private static final EntityDataAccessor<Optional<BlockPos>> OCCUPIED_BED = YukkuriEntity.defineSyncedValue(EntityDataSerializers.OPTIONAL_BLOCK_POS);
    private static final EntityDataAccessor<Float> BOARDING_DISTANCE = YukkuriEntity.defineSyncedValue(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> CARE_CONTACT = YukkuriEntity.defineSyncedValue(EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> TOILET_VOLUME = YukkuriEntity.defineSyncedValue(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> CRAWLING = YukkuriEntity.defineSyncedValue( EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Long> CRAWL_START = YukkuriEntity.defineSyncedValue( EntityDataSerializers.LONG);
    private static final EntityDataAccessor<String> DIALOGUE = YukkuriEntity.defineSyncedValue( EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Long> SPEECH_START = YukkuriEntity.defineSyncedValue( EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> SPEECH_END = YukkuriEntity.defineSyncedValue( EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> SPEECH_SEQUENCE = YukkuriEntity.defineSyncedValue( EntityDataSerializers.INT);
    private static final EntityDataAccessor<ItemStack> MOUTH = YukkuriEntity.defineSyncedValue( EntityDataSerializers.ITEM_STACK);
    private static final EntityDataAccessor<Boolean> FOOD_ON_BRAID = YukkuriEntity.defineSyncedValue(EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Vector3f> DISH_CONTACT = YukkuriEntity.defineSyncedValue(EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Float> MOUTH_DOWN = YukkuriEntity.defineSyncedValue(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Optional<BlockPos>> BRAID_MEAL_BIN = YukkuriEntity.defineSyncedValue(EntityDataSerializers.OPTIONAL_BLOCK_POS);
    /** A body-food bite is display-only transport, deliberately separate from real mouth items. */
    private static final EntityDataAccessor<CompoundTag> MOUTH_BODY_FOOD = YukkuriEntity.defineSyncedValue(EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<Integer> MEDAL = YukkuriEntity.defineSyncedValue( EntityDataSerializers.INT);
    private static final EntityDataAccessor<Optional<UUID>> RESERVED_BY = YukkuriEntity.defineSyncedValue(EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Boolean> ACCESSORY = YukkuriEntity.defineSyncedValue( EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> GROWTH_SCALE = YukkuriEntity.defineSyncedValue( EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> LIFE_STAGE = YukkuriEntity.defineSyncedValue( EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> BROOD_COUNT = YukkuriEntity.defineSyncedValue( EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> BROOD_BORN = YukkuriEntity.defineSyncedValue( EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> BROOD_TYPES = YukkuriEntity.defineSyncedValue( EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> BROOD_PROGRESS = YukkuriEntity.defineSyncedValue( EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> BROOD_VARIATION = YukkuriEntity.defineSyncedValue( EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> SPENT_STEM = YukkuriEntity.defineSyncedValue( EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> AFTERMATH_STATE = YukkuriEntity.defineSyncedValue( EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> STERILIZATION = YukkuriEntity.defineSyncedValue(EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> LIVE_PROGRESS = YukkuriEntity.defineSyncedValue( EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> LIVE_DELIVERY = YukkuriEntity.defineSyncedValue( EntityDataSerializers.INT);
    /** Ticks since the first fruit of a ripe stem let go, before it from {@link StemDrop#HEAVY} on. */
    private static final EntityDataAccessor<Integer> STEM_TICKS = YukkuriEntity.defineSyncedValue( EntityDataSerializers.INT);
    private static final EntityDataAccessor<CompoundTag> LIVE_CHILDREN = YukkuriEntity.defineSyncedValue( EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> STALKS = YukkuriEntity.defineSyncedValue(EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<Boolean> PREDATOR_FLIGHT = YukkuriEntity.defineSyncedValue( EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> SUBSPECIES = YukkuriEntity.defineSyncedValue( EntityDataSerializers.INT);
    private static final EntityDataAccessor<CompoundTag> AGITATION = YukkuriEntity.defineSyncedValue( EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> COURTSHIP = YukkuriEntity.defineSyncedValue( EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> WATER_DISTRESS = YukkuriEntity.defineSyncedValue( EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<Integer> HEADWEAR = YukkuriEntity.defineSyncedValue( EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> SHELL_SHAKE = YukkuriEntity.defineSyncedValue( EntityDataSerializers.LONG);
    private static final EntityDataAccessor<CompoundTag> MARKS=YukkuriEntity.defineSyncedValue(EntityDataSerializers.COMPOUND_TAG);
    private List<BodyWound> marksCache=List.of();
    private static final EntityDataAccessor<CompoundTag> SQUEEZE_MARKS=YukkuriEntity.defineSyncedValue(EntityDataSerializers.COMPOUND_TAG);
    private List<SqueezeMarks.Mark> squeezeMarksCache=List.of();
    private float keptGripCache,keptClampCache,cheekFillCache,struggleCache,mouthSmearCache;
    private boolean mouthSmearGoes;
    private int struggleFlagsCache;
    private static final EntityDataAccessor<Integer> WOUND=YukkuriEntity.defineSyncedValue(EntityDataSerializers.INT);
    private static final EntityDataAccessor<CompoundTag> WOUNDS=YukkuriEntity.defineSyncedValue(EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<Integer> BODY_SIGNS=YukkuriEntity.defineSyncedValue(EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> SYNDROME_PREVENTED = YukkuriEntity.defineSyncedValue(EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<ItemStack> CARRYING=YukkuriEntity.defineSyncedValue(EntityDataSerializers.ITEM_STACK);
    private static final EntityDataAccessor<String> CONTACT_POSE=YukkuriEntity.defineSyncedValue(EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Float> CONTACT_TURN=YukkuriEntity.defineSyncedValue(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> CONTACT_OPERATOR=YukkuriEntity.defineSyncedValue(EntityDataSerializers.INT);
    /** The hat coming off or going back on in a hand ("HAT_REMOVE", "HAT_RETURN" or ""), and how far (0-1): over a free body or a held one alike. */
    private static final EntityDataAccessor<String> HAT_MOTION=YukkuriEntity.defineSyncedValue(EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Float> HAT_PHASE=YukkuriEntity.defineSyncedValue(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Optional<BlockPos>> CONTACT_ANCHOR=YukkuriEntity.defineSyncedValue(EntityDataSerializers.OPTIONAL_BLOCK_POS);
    private static final EntityDataAccessor<Optional<UUID>> CONTACT_WOUND=YukkuriEntity.defineSyncedValue(EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Integer> HAIR_LOSS=YukkuriEntity.defineSyncedValue(EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> WEAR=YukkuriEntity.defineSyncedValue(EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> KANROKEN=YukkuriEntity.defineSyncedValue(EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<ItemStack> HELD_ITEM=YukkuriEntity.defineSyncedValue(EntityDataSerializers.ITEM_STACK);
    /** Where that stack physically is ({@link Held}): the client draws it there and nowhere else. */
    private static final EntityDataAccessor<CompoundTag> HELD_PLACE=YukkuriEntity.defineSyncedValue(EntityDataSerializers.COMPOUND_TAG);
    /** The server's body facing (the motor owns it): the client draws the body at it instead of estimating its own. */
    private static final EntityDataAccessor<Float> BODY_YAW=YukkuriEntity.defineSyncedValue(EntityDataSerializers.FLOAT);
    /** When the last leak turns from the first spurt into a stream, and when nothing more comes and what lies on the skin begins to go. */
    private static final EntityDataAccessor<Long> LEAK_FLOW_AT=YukkuriEntity.defineSyncedValue(EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> LEAK_TRACE_AT=YukkuriEntity.defineSyncedValue(EntityDataSerializers.LONG);
    private static final EntityDataAccessor<String> SPEECH_VOICE_TIER = YukkuriEntity.defineSyncedValue(EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> TABLE_TOOL=YukkuriEntity.defineSyncedValue(EntityDataSerializers.STRING);
    /** Packed cold-stiff display state (bit 0 stiff, bits 1-2 crack 0..3, bit 3 rewarming) and freeze start tick. */
    private static final EntityDataAccessor<Integer> COLD_STIFF = YukkuriEntity.defineSyncedValue(EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> COLD_STIFF_START = YukkuriEntity.defineSyncedValue(EntityDataSerializers.LONG);
    /** Entity id of the owner currently hearing this pet's forbidden song behind a wall (client hides real song/bubble/voice from them), or -1. */
    private static final EntityDataAccessor<Integer> SILENCED_OWNER_ID = YukkuriEntity.defineSyncedValue(EntityDataSerializers.INT);
    /** True when the current line is spoken muffled from cover (client hides the bubble and plays the voice quieter at the body). */
    private static final EntityDataAccessor<Boolean> SPEECH_MUFFLED = YukkuriEntity.defineSyncedValue(EntityDataSerializers.BOOLEAN);
    private Held heldSnapshot = Held.NONE;
    private final LastSent<Held> sentHeld = new LastSent<>();
    private YukkuriSyncState.Agitation agitationSnapshot;
    private YukkuriSyncState.WaterDistress waterDistressSnapshot;
    private YukkuriSyncState.LiveChildren liveChildrenSnapshot;
    private List<BodyWound> woundsSnapshot;
    private List<BodyWound> sentWounds;
    private YukkuriSyncState.LiveChildren sentLiveChildren;
    private List<YukkuriView.StalkView> sentStalks;
    private List<YukkuriView.StalkView> stalksSnapshot = List.of();
    private final Map<Integer, float[]> stalkProgress = new HashMap<>();
    private final Map<Integer, Long> stalkRecvAt = new HashMap<>();
    private final Map<Integer, Long> stalkTicksAt = new HashMap<>();

    private final YukkuriEntity owner;
    YukkuriSync(YukkuriEntity owner) { this.owner = owner; }
    /** Called before the entity installs component slots; invoking this forces all legacy IDs first. */
    static void initializeLegacySchema() {}
    int visibleHeadwear() { return owner.getEntityData().get(HEADWEAR); }
    void syncHeadwear(int packed) { if (owner.getEntityData().get(HEADWEAR) != packed) owner.getEntityData().set(HEADWEAR, packed); }
    long shellShake() { return owner.getEntityData().get(SHELL_SHAKE); }
    void triggerShellShake(int duration) {
        int ticks = Math.clamp(duration, 1, 63);
        long end = owner.level().getGameTime() + ticks;
        owner.getEntityData().set(SHELL_SHAKE, (end << 6) | ticks);
    }
    <T> T componentData(SyncSlot<T> slot) { return slot.copy(owner.getEntityData().get(slot.accessor())); }
    <T> void syncComponentData(SyncSlot<T> slot, T value) {
        if (!owner.level().isClientSide) owner.getEntityData().set(slot.accessor(), slot.copy(value));
    }
    CompoundTag agitationState() { return owner.getEntityData().get(AGITATION); }
    CompoundTag courtshipState() { return owner.getEntityData().get(COURTSHIP); }
    private static final int STEM_WARNING=4;
    int aftermathDrain() { return owner.getEntityData().get(AFTERMATH_STATE)&3; }
    int sterilization() { return owner.getEntityData().get(STERILIZATION); }
    boolean stemDepletionWarning() { return (owner.getEntityData().get(AFTERMATH_STATE)&STEM_WARNING)!=0; }
    String waterDistressPhase() { return waterDistressSync().phase().orElse("IDLE"); }
    long waterDistressStartTick() { return waterDistressSync().start().value(); }
    boolean waterDistressEffort() { return waterDistressSync().effort().value(); }
    YukkuriSyncState.Agitation agitationSync() {
        if (agitationSnapshot == null) agitationSnapshot = YukkuriSyncState.Agitation.read(owner.getEntityData().get(AGITATION));
        return agitationSnapshot;
    }
    YukkuriSyncState.WaterDistress waterDistressSync() {
        if (waterDistressSnapshot == null) waterDistressSnapshot = YukkuriSyncState.WaterDistress.read(owner.getEntityData().get(WATER_DISTRESS));
        return waterDistressSnapshot;
    }
    YukkuriSyncState.LiveChildren liveChildrenSync() {
        if (liveChildrenSnapshot == null) liveChildrenSnapshot = YukkuriSyncState.LiveChildren.read(owner.getEntityData().get(LIVE_CHILDREN));
        return liveChildrenSnapshot;
    }
    void syncWaterDistress() {
        YukkuriSyncState.WaterDistress water;
        if (owner.waterDistress().airbornePlunge()) {
            water = new YukkuriSyncState.WaterDistress(Field.of("FALLING"),
                    Field.of(owner.level().getGameTime() - owner.waterDistress().airbornePlungeTicks()), Field.of(false));
        } else if (owner.waterDistress().active()) {
            water = new YukkuriSyncState.WaterDistress(Field.of(owner.waterDistress().phase().name()),
                    Field.of(owner.level().getGameTime() - owner.waterDistress().phaseTicks()), Field.of(owner.waterDistress().effort()));
        } else water = YukkuriSyncState.NO_WATER_DISTRESS;
        setChanged(WATER_DISTRESS, water.encode());
    }
    boolean predatorFlying() { return owner.getEntityData().get(PREDATOR_FLIGHT); }
    String getMomentId() { return owner.getEntityData().get(MOMENT); }
    void moment(String id) { owner.getEntityData().set(MOMENT, id); }
    String getAnimationId() { return owner.getEntityData().get(ANIMATION); }
    long getAnimationStartTick() { return owner.getEntityData().get(ANIMATION_START); }
    private long expressionStartTick;
    long getExpressionStartTick() { return expressionStartTick; }
    String getExpressionId() { return owner.getEntityData().get(EXPRESSION); }
    long leakFlowAt() { return owner.getEntityData().get(LEAK_FLOW_AT); }
    long leakTraceAt() { return owner.getEntityData().get(LEAK_TRACE_AT); }
    void leakTrace(long flowAt, long at) { owner.getEntityData().set(LEAK_FLOW_AT, flowAt); owner.getEntityData().set(LEAK_TRACE_AT, at); }
    String getBehaviorId() { return owner.getEntityData().get(BEHAVIOR); }
    long getBehaviorStartTick() { return owner.getEntityData().get(BEHAVIOR_START); }
    int nuzzlePartnerId() {
        int peer = owner.getEntityData().get(PAIR_PEER);
        return peer >= 0 ? peer : owner.getEntityData().get(NUZZLE_PARTNER);
    }
    long pairStart() { return owner.getEntityData().get(PAIR_START); }
    Pose pairedPose() {
        var data = owner.getEntityData();
        var pose = Pose.of(data.get(PAIR_POSE));
        if (pose == Pose.NONE || !owner.isAlive()
                || !(owner.level().getEntity(data.get(PAIR_PEER)) instanceof YukkuriEntity peer) || !peer.isAlive()) return Pose.NONE;
        var other = peer.getEntityData();
        // Tracking packets can arrive separately. Both draws opt in from the same reciprocal publication.
        return other.get(PAIR_PEER) == owner.getId() && other.get(PAIR_START).longValue() == pairStart()
                && other.get(PAIR_POSE) == pose.opposite().ordinal() ? pose : Pose.NONE;
    }
    int carePartnerId() { return owner.getEntityData().get(CARE_PARTNER); }
    BlockPos occupiedBed() { return owner.getEntityData().get(OCCUPIED_BED).orElse(null); }
    float boardingDistance() { return owner.getEntityData().get(BOARDING_DISTANCE); }
    boolean careContact() { return owner.getEntityData().get(CARE_CONTACT); }
    float toiletVolume() { return owner.getEntityData().get(TOILET_VOLUME); }
    boolean isCrawling() { return owner.getEntityData().get(CRAWLING); }
    long getCrawlStartTick() { return owner.getEntityData().get(CRAWL_START); }
    void syncCrawl(boolean active) {
        if (owner.level().isClientSide) return;
        active &= owner.crawler();
        if (active && !isCrawling()) {
            owner.getEntityData().set(CRAWL_START, owner.level().getGameTime());
            if (owner.body().weak() || owner.body().footBurned())
                GameplayLog.limited(owner, "move", "hurt_crawl", 100, "gait crawl cause={} health={}/{} behavior={}",
                        owner.body().footBurned() ? "sole" : "weak", owner.getHealth(), owner.getMaxHealth(), owner.getBehaviorId());
        }
        owner.getEntityData().set(CRAWLING, active);
    }
    String getDialogueKey() { return owner.getEntityData().get(DIALOGUE); }
    long speechStart() { return owner.getEntityData().get(SPEECH_START); }
    long speechEnd() { return owner.getEntityData().get(SPEECH_END); }
    int speechSequence() { return owner.getEntityData().get(SPEECH_SEQUENCE); }
    String speechVoiceTier() { return owner.getEntityData().get(SPEECH_VOICE_TIER); }
    boolean speechMuffled() { return owner.getEntityData().get(SPEECH_MUFFLED); }
    ItemStack getMouthItem() { return owner.getEntityData().get(MOUTH); }
    boolean foodOnBraid() { return owner.getEntityData().get(FOOD_ON_BRAID); }
    float mouthDown() { return owner.getEntityData().get(MOUTH_DOWN); }
    Vec3 dishContact() { return new Vec3(owner.getEntityData().get(DISH_CONTACT)); }
    BlockPos braidMealBin() { return owner.getEntityData().get(BRAID_MEAL_BIN).orElse(null); }
    BodyFood.Bite getMouthBodyFood() { return BodyFood.Bite.load(owner.getEntityData().get(MOUTH_BODY_FOOD)); }
    void syncMouthBodyFood(BodyFood.Bite bite) {
        if (owner.level().isClientSide) return;
        var value = bite == null || bite.isEmpty() ? new CompoundTag() : bite.save();
        setChanged(MOUTH_BODY_FOOD, value);
    }
    int visibleMedal() { return owner.getEntityData().get(MEDAL) & 7; }
    boolean visibleDisqualified() { return (owner.getEntityData().get(MEDAL) & 8) != 0; }
    Optional<UUID> reservedBy() { return owner.getEntityData().get(RESERVED_BY); }
    void showReservation(UUID player) { owner.getEntityData().set(RESERVED_BY, Optional.ofNullable(player)); }
    boolean hasVisibleAccessory() { return owner.getEntityData().get(ACCESSORY); }
    boolean visibleKanroken() { return owner.getEntityData().get(KANROKEN); }
    ItemStack getHeldItem() { return owner.getEntityData().get(HELD_ITEM); }
    Held held() { return heldSnapshot; }
    float bodyYaw() { return owner.getEntityData().get(BODY_YAW); }
    void syncBodyYaw(float yaw) { setChanged(BODY_YAW, yaw); }
    int subspeciesFlags() { return owner.getEntityData().get(SUBSPECIES); }
    void syncSubspecies(int flags) { if (!owner.level().isClientSide) owner.getEntityData().set(SUBSPECIES, flags); }
    void previewSubspecies(int flags){owner.getEntityData().set(SUBSPECIES,flags);}
    ItemStack getCarriedItem(){return owner.getEntityData().get(CARRYING);}
    List<BodyWound> visibleMarks(){return marksCache;}
    void syncMarks(CompoundTag marks){if(owner.level().isClientSide)return;owner.getEntityData().set(MARKS,marks);marksCache=Marks.read(marks);}
    List<SqueezeMarks.Mark> visibleSqueezeMarks(){return squeezeMarksCache;}
    float keptGrip(){return keptGripCache;}
    float keptClamp(){return keptClampCache;}
    float squeezeCheekFill(){return cheekFillCache;}
    float squeezeStruggle(){return struggleCache;}
    int squeezeStruggleFlags(){return struggleFlagsCache;}
    float squeezeMouthSmear(){return mouthSmearCache;}
    /** Client: the filling at the mouth is coming off again, not running down. */
    boolean mouthSmearGoes(){return mouthSmearGoes;}
    void syncSqueezeMarks(CompoundTag marks){
        if(owner.level().isClientSide)return;
        owner.getEntityData().set(SQUEEZE_MARKS,marks);
        squeezeMarksCache=SqueezeMarksTags.read(marks);
        keptGripCache=SqueezeMarksTags.readKeptGrip(marks);
        keptClampCache=SqueezeMarksTags.readKeptClamp(marks);
        cheekFillCache=SqueezeMarksTags.readCheekFill(marks);
        struggleCache=SqueezeMarksTags.readStruggle(marks);
        struggleFlagsCache=SqueezeMarksTags.readStruggleFlags(marks);
        mouthSmearCache=SqueezeMarksTags.readMouthSmear(marks);
    }
    String contactPose(){return owner.getEntityData().get(CONTACT_POSE);}
    float contactTurn(){return owner.getEntityData().get(CONTACT_TURN);}
    int contactOperator(){return owner.getEntityData().get(CONTACT_OPERATOR);}
    int visibleHairLoss(){return owner.getEntityData().get(HAIR_LOSS);}
    void syncOperation(String pose,float turn){
        owner.getEntityData().set(CONTACT_POSE,pose);
        owner.getEntityData().set(CONTACT_TURN,turn);
        if(pose.equals("NONE")){syncOperationAnchor(null);syncOperationWound(null);syncOperationOperator(-1);}
    }
    void syncOperationOperator(int entityId){setChanged(CONTACT_OPERATOR,entityId);}
    void syncOperationAnchor(BlockPos anchor){owner.getEntityData().set(CONTACT_ANCHOR,Optional.ofNullable(anchor));}
    String hatMotion(){return owner.getEntityData().get(HAT_MOTION);}
    float hatPhase(){return owner.getEntityData().get(HAT_PHASE);}
    private float hatPhaseBefore,hatPhaseNow;
    void tickHatPhase(){hatPhaseBefore=hatPhaseNow;hatPhaseNow=hatPhase();}
    /** Client: the phase between the last two ticks, never past the synced one, so a motion that starts over starts at its own beginning. */
    float hatPhase(float partial){return Math.min(Mth.lerp(partial,hatPhaseBefore,hatPhaseNow),hatPhase());}
    void syncHatMotion(String motion,float phase){owner.getEntityData().set(HAT_MOTION,motion);owner.getEntityData().set(HAT_PHASE,phase);}
    BlockPos contactAnchor(){return owner.getEntityData().get(CONTACT_ANCHOR).orElse(null);}
    void syncOperationWound(UUID wound){owner.getEntityData().set(CONTACT_WOUND,Optional.ofNullable(wound));}
    UUID contactWound(){return owner.getEntityData().get(CONTACT_WOUND).orElse(null);}
    void syncTableTool(String pose){owner.getEntityData().set(TABLE_TOOL,pose);}
    String tableTool(){return owner.getEntityData().get(TABLE_TOOL);}
    int visibleWound(){return owner.getEntityData().get(WOUND);}
    List<BodyWound> visibleWounds() {
        if (woundsSnapshot == null) woundsSnapshot = WoundTags.read(owner.getEntityData().get(WOUNDS));
        return woundsSnapshot;
    }
    /** Legacy display scale only; health remains the sole synchronized survival value. */
    int visibleFilling(){
        float maximum=owner.getMaxHealth();
        return maximum<=0?0:Math.clamp(Math.round(owner.getHealth()/maximum*12),0,12);
    }
    void syncBody() {
        if (owner.body() == null || owner.level().isClientSide) return;
        setChanged(WOUND, Math.max(owner.body().wound(), owner.body().burns()));
        // BodyLife returns an immutable copy; ordered record equality includes emission clocks.
        var wounds = owner.body().wounds();
        if (!wounds.equals(sentWounds)) {
            setChanged(WOUNDS, WoundTags.write(wounds));
            sentWounds = wounds;
        }
        setChanged(HAIR_LOSS, owner.body().hairLoss());
        setChanged(BODY_SIGNS, owner.body().signs());
        setChanged(SYNDROME_PREVENTED, owner.mind().preventionRemaining() > 0);
    }
    <T> void setChanged(EntityDataAccessor<T> key, T value) {
        if (!Objects.equals(owner.getEntityData().get(key), value)) owner.getEntityData().set(key, value);
    }
    int visibleSigns(){return owner.getEntityData().get(BODY_SIGNS);}
    int visibleColdStiff(){return owner.getEntityData().get(COLD_STIFF);}
    long coldStiffStartTick(){return owner.getEntityData().get(COLD_STIFF_START);}
    int silencedOwnerId() { return owner.getEntityData().get(SILENCED_OWNER_ID); }
    void silencedOwnerId(int id) { setChanged(SILENCED_OWNER_ID, id); }
    void syncColdStiff(){
        if(owner.life()==null||owner.level().isClientSide)return;
        var temp=owner.life().temperature();
        int packed=owner.isAlive()?temp.packedStiffDisplay():0;
        setChanged(COLD_STIFF,packed);
        setChanged(COLD_STIFF_START,packed!=0?temp.stiffStartTick():0L);
    }
    boolean visibleSyndromePrevention() { return owner.getEntityData().get(SYNDROME_PREVENTED); }
    float growthScale() { return owner.getEntityData().get(GROWTH_SCALE)*((subspeciesFlags()&SubspeciesLife.DEIBU_FLAG)!=0?1.5f:1); }
    int lifeStage() { return owner.getEntityData().get(LIFE_STAGE); }
    int broodCount() { return owner.getEntityData().get(BROOD_COUNT); }
    int broodBornMask() { return owner.getEntityData().get(BROOD_BORN); }
    float broodProgress() { return owner.getEntityData().get(BROOD_PROGRESS); }
    private float previousBroodProgress, receivedBroodProgress;
    private long receivedBroodTick=Long.MIN_VALUE;
    private int broodSampleTicks=1;
    float broodProgress(float partialTick) {
        if(receivedBroodTick==Long.MIN_VALUE)return broodProgress();
        float fraction=Math.clamp((owner.level().getGameTime()-receivedBroodTick+partialTick)/broodSampleTicks,0,1);
        return previousBroodProgress+(receivedBroodProgress-previousBroodProgress)*fraction;
    }
    float broodVariation() { return owner.getEntityData().get(BROOD_VARIATION); }
    boolean hasSpentStem() { return owner.getEntityData().get(SPENT_STEM); }
    float livePregnancyProgress() { return owner.getEntityData().get(LIVE_PROGRESS); }
    int liveDeliveryTicks() { return owner.getEntityData().get(LIVE_DELIVERY); }
    /** The clocks of a birth between two ticks, for as long as they run: a held birth stands still. */
    private long deliveryAt=Long.MIN_VALUE,stemAt=Long.MIN_VALUE;
    float liveDeliveryTicks(float partial) { return liveDeliveryTicks()+running(deliveryAt,partial); }
    float stemTicks(float partial) {
        float best = owner.getEntityData().get(STEM_TICKS) + running(stemAt, partial);
        for (var stalk : stalks(partial)) best = Math.max(best, stalk.stemTicks());
        return best;
    }
    List<YukkuriView.StalkView> stalks(float partialTick) {
        if (stalksSnapshot.isEmpty() || !owner.level().isClientSide) return stalksSnapshot;
        long now = owner.level().getGameTime();
        var out = new ArrayList<YukkuriView.StalkView>(stalksSnapshot.size());
        for (var stalk : stalksSnapshot) {
            float progress = stalk.progress();
            var interp = stalkProgress.get(stalk.seed());
            Long at = stalkRecvAt.get(stalk.seed());
            if (interp != null && at != null) {
                float fraction = Math.clamp((now - at + partialTick) / interp[2], 0f, 1f);
                progress = interp[0] + (interp[1] - interp[0]) * fraction;
            }
            Long ticksAt = stalkTicksAt.get(stalk.seed());
            float ticks = stalk.stemTicks() + (ticksAt != null ? running(ticksAt, partialTick) : 0f);
            out.add(new YukkuriView.StalkView(stalk.count(), stalk.born(), stalk.types(), progress, stalk.variation(), ticks, stalk.scales(), stalk.seed()));
        }
        return out;
    }
    private float running(long at,float partial) { return owner.level().getGameTime()-at<=1?partial:0; }
    /** Each unborn child's own physical birth size, as packed into {@code LIVE_DELIVERY}'s litter: its birth size times its
     *  form scale, the size its entity will have, so an emerging body is never drawn at the shared default. */
    float birthChildScale(int index) {
        float size=liveChildrenSync().scaleAt(index);
        return size>0?size:GrowthSize.LIVE;
    }
    int liveChildCount() { return liveChildrenSync().count().value(); }
    int liveBornMask() { return liveChildrenSync().born().value(); }
    YukkuriVariant liveChildVariant(int index) {
        int ordinal=(liveChildrenSync().types().value()>>(index*4))&15;
        return YukkuriVariant.values()[Math.min(ordinal,YukkuriVariant.values().length-1)];
    }
    String liveChildAssetId(int index) {
        int flags=liveChildrenSync().morphAt(index);
        return SubspeciesLife.assetId(liveChildVariant(index),flags);
    }
    YukkuriVariant broodVariant(int index) { return YukkuriVariant.values()[(owner.getEntityData().get(BROOD_TYPES)>>(index*4))&15]; }
    void syncFamily() {
        if(owner.family()==null||owner.level().isClientSide)return;
        setChanged(COURTSHIP,owner.family().courtshipState());
        setChanged(GROWTH_SCALE,owner.family().scale());setChanged(LIFE_STAGE,owner.family().stage().ordinal());
        var brood=owner.isAlive()?owner.family().brood():null;int count=owner.isAlive()?owner.family().spentStemCount():0,born=(1<<count)-1,
                types=0;float progress=1,variation=owner.family().spentStemVariation();
        syncDrain();
        if(brood!=null&&!brood.cancelled&&brood.kind==FamilyData.BirthKind.STEM) {
            count=brood.children.size();born=0;progress=brood.progress();variation=brood.variation;
            for(int i=0;i<count;i++){var child=brood.children.get(i);if(child.born)born|=1<<i;types|=child.variant.ordinal()<<(i*4);}
        }
        setChanged(BROOD_COUNT,count);setChanged(BROOD_BORN,born);setChanged(BROOD_TYPES,types);
        setChanged(BROOD_PROGRESS,progress);setChanged(BROOD_VARIATION,variation);setChanged(SPENT_STEM,owner.isAlive()&&owner.family().spentStemCount()>0);
        boolean activeLive=brood!=null&&!brood.cancelled&&!brood.complete()&&brood.kind==FamilyData.BirthKind.LIVE;
        int delivery=-1;
        if (activeLive||brood!=null&&!brood.cancelled&&!brood.complete()&&brood.kind==FamilyData.BirthKind.STEM) {
            int liveCount=brood.children.size(),liveBorn=0,liveTypes=0;
            // The litter carries each child's physical birth size (birth size times form scale), not its raw one.
            var sizes=brood.children.stream().map(c->Math.round(GrowthSize.physicalBirth(brood.kind,c)*10000)).toList();
            boolean changed=sentLiveChildren==null||!sentLiveChildren.count().present()
                    ||sentLiveChildren.count().value()!=liveCount;
            for(int i=0;i<liveCount;i++){
                var child=brood.children.get(i);
                if(child.born)liveBorn|=1<<i;
                liveTypes|=child.variant.ordinal()<<(i*4);
                if(!changed&&(sentLiveChildren.morphAt(i)!=child.subspeciesFlags||sentLiveChildren.scaleAt(i)!=sizes.get(i)/10000f))changed=true;
            }
            if(changed||sentLiveChildren.born().value()!=liveBorn||sentLiveChildren.types().value()!=liveTypes){
                var morphs=new ArrayList<Integer>(liveCount);
                for(var child:brood.children)morphs.add(child.subspeciesFlags);
                var live=YukkuriSyncState.LiveChildren.active(liveCount,morphs,liveBorn,liveTypes,sizes,brood.way);
                setChanged(LIVE_CHILDREN,live.encode());
                sentLiveChildren=live;
            }
            if(activeLive)delivery=Math.max(-1,brood.elapsed-brood.duration);
        } else if(sentLiveChildren==null||sentLiveChildren.count().present()){
            var live=YukkuriSyncState.LiveChildren.inactive();
            setChanged(LIVE_CHILDREN,live.encode());
            sentLiveChildren=live;
        }
        int maxStemTicks=brood!=null&&!brood.cancelled&&brood.kind==FamilyData.BirthKind.STEM?Math.max(StemDrop.HEAVY,brood.elapsed-brood.duration):StemDrop.HEAVY;
        var stalkBroods=owner.isAlive()?owner.family().stemBroods():List.<FamilyData.Brood>of();
        if(!stalkBroods.isEmpty()){
            var nextStalks=new ArrayList<YukkuriView.StalkView>(stalkBroods.size());
            for(var sb:stalkBroods){
                int sc=sb.children.size(),sborn=0,stypes=0;
                int[] sscales=new int[sc];
                for(int i=0;i<sc;i++){
                    var child=sb.children.get(i);
                    if(child.born)sborn|=1<<i;
                    stypes|=child.variant.ordinal()<<(i*4);
                    sscales[i]=Math.round(GrowthSize.physicalBirth(sb.kind,child)*10000);
                }
                int sticks=Math.max(StemDrop.HEAVY,sb.elapsed-sb.duration);
                maxStemTicks=Math.max(maxStemTicks,sticks);
                nextStalks.add(new YukkuriView.StalkView(sc,sborn,stypes,sb.progress(),sb.variation,sticks,sscales,sb.id.hashCode()));
            }
            if(!stalksEqual(sentStalks,nextStalks)){
                var tag=new CompoundTag();var list=new ListTag();
                for(var s:nextStalks){
                    var entry=new CompoundTag();
                    entry.putInt("Count",s.count());entry.putInt("Born",s.born());entry.putInt("Types",s.types());
                    entry.putFloat("Progress",s.progress());entry.putFloat("Variation",s.variation());
                    entry.putInt("StemTicks",(int)s.stemTicks());entry.putIntArray("Scales",s.scales());entry.putInt("Seed",s.seed());
                    list.add(entry);
                }
                tag.put("List",list);
                setChanged(STALKS,tag);
                sentStalks=List.copyOf(nextStalks);
            }
        } else if(sentStalks==null||!sentStalks.isEmpty()){
            setChanged(STALKS,new CompoundTag());
            sentStalks=List.of();
        }
        setChanged(STEM_TICKS,maxStemTicks);
        setChanged(STERILIZATION,owner.isAlive()
                ?FertilityRules.pack(owner.family().stalkCut(),owner.family().bellyCut(),owner.family().stimulation()>0):0);
        setChanged(LIVE_DELIVERY,delivery);setChanged(LIVE_PROGRESS,owner.isAlive()?owner.family().liveBelly():0f);
    }
    private static boolean stalksEqual(List<YukkuriView.StalkView> a,List<YukkuriView.StalkView> b){
        if(a==null||a.size()!=b.size())return false;
        for(int i=0;i<a.size();i++){
            var x=a.get(i);var y=b.get(i);
            if(x.count()!=y.count()||x.born()!=y.born()||x.types()!=y.types()||x.progress()!=y.progress()
                    ||x.variation()!=y.variation()||x.stemTicks()!=y.stemTicks()||x.seed()!=y.seed()||!Arrays.equals(x.scales(),y.scales()))return false;
        }
        return true;
    }
    /** The stem drain stage: its one transition log sits where the synced value changes, so eating and sleeping back are seen too. */
    private void syncDrain() {
        int was=aftermathDrain();
        int now=owner.isAlive()?owner.family().drainStage():0;
        setChanged(AFTERMATH_STATE,now|(owner.isAlive()&&owner.family().stemDepletionWarning()?STEM_WARNING:0));
        if(was==now)return;
        var brood=owner.family().brood();
        GameplayLog.event(owner,"family","stem drain stage {}->{} brood={} unborn={} nutrition={} energy={}",
                was,now,brood==null?null:brood.id,brood==null?0:brood.unborn(),owner.life().nutrition(),owner.life().energy());
    }
    /**
     * The one gate every written clip passes (behaviour, requested action, greeting, stance): only what the body can do changes the
     * clip (a predator never puffs, a body that cannot spring plays idle in place of a hop clip); the clip a row or caller wrote is
     * otherwise the clip shown, whatever face goes with it.
     */
    private String clipFor(String id) {
        // A predator never puffs (user 12-13): its threat is its wings and stare, so a puff clip asked of it plays as standing still.
        if (owner.getVariant().isPredator() && YukkuriAction.puffClip(id)) id = YukkuriAction.IDLE.id();
        var action = YukkuriAction.byId(id);
        if (owner.level().isClientSide || action.isEmpty() || !action.get().hops() || !BodyAbility.cannotSpring(owner)) return id;
        GameplayLog.limited(owner, "body", "frail_clip", 100, "frail body withholds hop beat=frail_clip clip={} behavior={} face={} line={} energy={} nutrition={} health={}",
                id, getBehaviorId(), getExpressionId(), getDialogueKey(), owner.life().energy(), owner.life().nutrition(), owner.getHealth());
        return YukkuriAction.IDLE.id();
    }
    void setAnimation(YukkuriAction action, boolean restart) {
        String id = clipFor(action.id());
        if (restart || !getAnimationId().equals(id)) {
            owner.getEntityData().set(ANIMATION_START, owner.level().getGameTime());
            owner.getEntityData().set(ANIMATION, id);
        }
    }
    void setBehavior(String behavior) {
        if (!getBehaviorId().equals(behavior)) {
            owner.getEntityData().set(BEHAVIOR, behavior); owner.getEntityData().set(BEHAVIOR_START, owner.level().getGameTime());
        }
    }
    int visibleWear() { return owner.getEntityData().get(WEAR); }
    void setWear(int bits) { owner.getEntityData().set(WEAR, bits); }
    void syncKanroken() { owner.getEntityData().set(KANROKEN, owner.myon().hasKanroken()); }
    void syncAgitation() { owner.getEntityData().set(AGITATION, owner.agitation().state()); }
    void syncHairLoss() { owner.getEntityData().set(HAIR_LOSS, owner.body().hairLoss()); }
    /** Releasing the contact layer reveals both bodies' ordinary poses immediately. */
    void showPairContact(YukkuriEntity peer, Pose pose, long start) {
        var data = owner.getEntityData();
        data.set(PAIR_PEER, peer.getId());
        data.set(PAIR_POSE, pose.ordinal());
        data.set(PAIR_START, start);
    }
    void clearPairContact() {
        var data = owner.getEntityData();
        data.set(PAIR_PEER, -1);
        data.set(PAIR_POSE, Pose.NONE.ordinal());
    }
    void syncCare() {
        setChanged(TOILET_VOLUME, owner.life().urinating() ? 0f : (float) DetachedItems.wasteAmount(owner));
        owner.getEntityData().set(NUZZLE_PARTNER,owner.dailyLife().nuzzlePartnerId());
        int careTarget = owner.family().careTargetId();
        boolean careContact = owner.careApproach().acting();
        if (owner.childhood().active() && owner.childhood().careTargetId() != null) {
            var partner = ((ServerLevel) owner.level()).getEntity(owner.childhood().careTargetId());
            careTarget = partner == null ? -1 : partner.getId();
        }
        if (owner.leafSwaddle().caring()) {
            var partner = owner.leafSwaddle().careTarget();
            careTarget = partner == null ? -1 : partner.getId();
        }
        if (owner.woundComfort().licking()) { careTarget = owner.woundComfort().victimId(); careContact = owner.woundComfort().inContact(); }
        if (careTarget < 0) {
            int orphanPeer = owner.component(YukkuriComponents.ORPHAN).pairPartnerId();
            if (orphanPeer >= 0) { careTarget = orphanPeer; careContact = true; }
        }
        owner.getEntityData().set(CARE_PARTNER, careTarget);
        var bed = owner.occupiedBed();
        owner.getEntityData().set(OCCUPIED_BED, Optional.ofNullable(bed));
        owner.getEntityData().set(BOARDING_DISTANCE, owner.boardingDistance(bed));
        owner.getEntityData().set(CARE_CONTACT, careContact);
    }
    void syncAppearance() {
        var oral = owner.component(YukkuriComponents.MOUTH);
        // The carry renderer uses the authored grip for house work and field cargo.
        var purpose = oral.purpose();
        boolean carryPose = purpose != null && (purpose == Purpose.HOUSE || purpose.isFieldCargo());
        var carried = carryPose ? oral.displayStack() : ItemStack.EMPTY;
        var mouth = carryPose ? ItemStack.EMPTY : oral.displayStack();
        if (!ItemStack.matches(owner.getEntityData().get(MOUTH), mouth)) owner.getEntityData().set(MOUTH, mouth.copy());
        owner.getEntityData().set(FOOD_ON_BRAID, owner.life().braidHasFood());
        owner.getEntityData().set(BRAID_MEAL_BIN, Optional.ofNullable(owner.life().braidMealBin()));
        syncDishContact();
        setChanged(MOUTH_DOWN, owner.life().mouthDown());
        if (!ItemStack.matches(owner.getEntityData().get(CARRYING), carried)) owner.getEntityData().set(CARRYING, carried.copy());
        owner.getEntityData().set(MEDAL, owner.pet().visibleGrade().id() | (owner.pet().disqualified() ? 8 : 0));
        owner.getEntityData().set(ACCESSORY, owner.life().hasAccessory());
        owner.getEntityData().set(WEAR, owner.wornBits());
    }
    private void syncDishContact() {
        var contact = owner.life().dishContactPoint();
        var origin = owner.blockPosition();
        float x = contact == null ? 0f : (float) (contact.x - origin.getX());
        float y = contact == null ? 0f : (float) (contact.y - origin.getY());
        float z = contact == null ? 0f : (float) (contact.z - origin.getZ());
        if (!owner.getEntityData().get(DISH_CONTACT).equals(x, y, z))
            owner.getEntityData().set(DISH_CONTACT, new Vector3f(x, y, z));
    }
    void syncHeldItem() {
        var kit = owner.hatKit();
        if (!ItemStack.matches(owner.getEntityData().get(HELD_ITEM), kit)) owner.getEntityData().set(HELD_ITEM, kit.copy());
        var held = owner.heldRecord(kit);
        if (sentHeld.changed(held)) setChanged(HELD_PLACE, held.write());
    }
    void resetDeathPresentation() {
        setAnimation(YukkuriAction.IDLE, true);
        owner.getEntityData().set(EXPRESSION, "neutral");
        owner.getEntityData().set(HELD_ITEM, ItemStack.EMPTY);
        owner.getEntityData().set(HELD_PLACE, new CompoundTag());
        sentHeld.invalidate();
    }
    void resetLoadedPresentation(CompoundTag tag) {
        // The terror course survives unload. Resume its actual clip age, including an unfinished first peek.
        if (tag.contains("YukkuriCowerTicks")) {
            animationId(YukkuriAction.COWER.id());
            animationStart(owner.level().getGameTime() - tag.getLong("YukkuriCowerTicks"));
        } else setAnimation(YukkuriAction.IDLE, true);
        owner.getEntityData().set(EXPRESSION, "neutral");
        leakTrace(-1, -1);
        syncAppearance();
    }
    static void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(SUBSPECIES, 0);
        builder.define(ANIMATION, "idle");
        builder.define(ANIMATION_START, 0L);
        builder.define(MOMENT, "");
        builder.define(EXPRESSION, "neutral");
        builder.define(BEHAVIOR, "idle"); builder.define(DIALOGUE, "");
        builder.define(SPEECH_START, 0L); builder.define(SPEECH_END, 0L); builder.define(SPEECH_SEQUENCE, 0);
        builder.define(BEHAVIOR_START, 0L);
        builder.define(NUZZLE_PARTNER, -1);
        builder.define(PAIR_PEER, -1); builder.define(PAIR_POSE, Pose.NONE.ordinal()); builder.define(PAIR_START, -1L);
        builder.define(CARE_PARTNER, -1); builder.define(CARE_CONTACT, false);
        builder.define(OCCUPIED_BED, Optional.empty());
        builder.define(BOARDING_DISTANCE, NestLayout.INACTIVE);
        builder.define(TOILET_VOLUME,0f);
        builder.define(CRAWLING, false); builder.define(CRAWL_START, 0L);
        builder.define(PREDATOR_FLIGHT, false);
        builder.define(MEDAL, 0); builder.define(MOUTH, ItemStack.EMPTY); builder.define(MOUTH_BODY_FOOD, new CompoundTag()); builder.define(ACCESSORY, true);
        builder.define(RESERVED_BY, Optional.empty());
        builder.define(FOOD_ON_BRAID, false);
        builder.define(BRAID_MEAL_BIN, Optional.empty());
        builder.define(DISH_CONTACT, new Vector3f());
        builder.define(MOUTH_DOWN, Float.NaN);
        builder.define(CARRYING,ItemStack.EMPTY);
        builder.define(WOUND,0);
        builder.define(WOUNDS,new CompoundTag());builder.define(BODY_SIGNS,0);
        builder.define(SYNDROME_PREVENTED, false);
        builder.define(CONTACT_POSE,"NONE");builder.define(CONTACT_TURN,0f);builder.define(CONTACT_OPERATOR,-1);builder.define(HAIR_LOSS,0);builder.define(CONTACT_ANCHOR,Optional.empty());
        builder.define(CONTACT_WOUND,Optional.empty());
        builder.define(HAT_MOTION,"");builder.define(HAT_PHASE,0f);
        builder.define(GROWTH_SCALE,1f);builder.define(LIFE_STAGE,FamilyLife.Stage.ADULT.ordinal());
        builder.define(BROOD_COUNT,0);builder.define(BROOD_BORN,0);builder.define(BROOD_TYPES,0);
        builder.define(BROOD_PROGRESS,0f);builder.define(BROOD_VARIATION,1f);builder.define(SPENT_STEM,false);
        builder.define(AFTERMATH_STATE,0);
        builder.define(STERILIZATION,0);
        builder.define(LIVE_PROGRESS,0f);builder.define(LIVE_DELIVERY,-1);builder.define(STEM_TICKS,StemDrop.HEAVY);builder.define(LIVE_CHILDREN,new CompoundTag());builder.define(STALKS,new CompoundTag());
        builder.define(WATER_DISTRESS,new CompoundTag());
        builder.define(AGITATION,new CompoundTag());
        builder.define(COURTSHIP,new CompoundTag());
        builder.define(WEAR,0);builder.define(MARKS,new CompoundTag());builder.define(SQUEEZE_MARKS,new CompoundTag());builder.define(HEADWEAR,100<<4);builder.define(SHELL_SHAKE,0L);builder.define(KANROKEN,false);
        builder.define(HELD_ITEM,ItemStack.EMPTY);builder.define(HELD_PLACE,new CompoundTag());builder.define(BODY_YAW,0f);
        builder.define(LEAK_TRACE_AT,-1L);
        builder.define(LEAK_FLOW_AT,-1L);
        builder.define(SPEECH_VOICE_TIER, "");
        builder.define(TABLE_TOOL,"NONE");
        builder.define(COLD_STIFF,0);
        builder.define(COLD_STIFF_START,0L);
        builder.define(SILENCED_OWNER_ID, -1);
        builder.define(SPEECH_MUFFLED, false);
    }
    void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        if (EXPRESSION.equals(key)) expressionStartTick = owner.level().getGameTime();
        if(BROOD_PROGRESS.equals(key)&&owner.level().isClientSide){
            long now=owner.level().getGameTime();
            float next=broodProgress();
            boolean continuous=receivedBroodTick!=Long.MIN_VALUE&&next>=receivedBroodProgress&&next-receivedBroodProgress<.1f;
            previousBroodProgress=continuous?broodProgress(0):next;
            broodSampleTicks=continuous?(int)Math.clamp(now-receivedBroodTick,1,5):1;
            receivedBroodProgress=next;
            receivedBroodTick=now;
        }
        if(owner.level().isClientSide){if(LIVE_DELIVERY.equals(key))deliveryAt=owner.level().getGameTime();if(STEM_TICKS.equals(key))stemAt=owner.level().getGameTime();}
        // set() calls this on the server too. Replace only this accessor's decoded value.
        if (AGITATION.equals(key)) agitationSnapshot = YukkuriSyncState.Agitation.read(owner.getEntityData().get(AGITATION));
        else if (WATER_DISTRESS.equals(key)) waterDistressSnapshot = YukkuriSyncState.WaterDistress.read(owner.getEntityData().get(WATER_DISTRESS));
        else if (LIVE_CHILDREN.equals(key)) liveChildrenSnapshot = YukkuriSyncState.LiveChildren.read(owner.getEntityData().get(LIVE_CHILDREN));
        else if (STALKS.equals(key)) decodeStalks();
        else if (WOUNDS.equals(key)) woundsSnapshot = WoundTags.read(owner.getEntityData().get(WOUNDS));
        else if (MARKS.equals(key)) marksCache=Marks.read(owner.getEntityData().get(MARKS));
        else if (SQUEEZE_MARKS.equals(key)) {
            var tag=owner.getEntityData().get(SQUEEZE_MARKS);
            squeezeMarksCache=SqueezeMarksTags.read(tag);
            float ng=SqueezeMarksTags.readKeptGrip(tag),nc=SqueezeMarksTags.readKeptClamp(tag);
            boolean keptChanged=SqueezeMarks.keptVisualChanged(keptGripCache,keptClampCache,ng,nc);
            keptGripCache=ng;keptClampCache=nc;cheekFillCache=SqueezeMarksTags.readCheekFill(tag);
            float smear=SqueezeMarksTags.readMouthSmear(tag);
            if(smear!=mouthSmearCache)mouthSmearGoes=smear<mouthSmearCache;
            mouthSmearCache=smear;
            struggleCache=SqueezeMarksTags.readStruggle(tag);struggleFlagsCache=SqueezeMarksTags.readStruggleFlags(tag);
            if(keptChanged)owner.refreshDimensions();
        }
        else if (HELD_PLACE.equals(key)) heldSnapshot = Held.read(owner.getEntityData().get(HELD_PLACE));
        if(GROWTH_SCALE.equals(key)||LIVE_PROGRESS.equals(key)||SUBSPECIES.equals(key))owner.refreshDimensions();
    }
    void invalidateSentStructures() {
        sentWounds = null;
        sentLiveChildren = null;
        sentStalks = null;
        sentHeld.invalidate();
    }
    private void decodeStalks() {
        var tag = owner.getEntityData().get(STALKS);
        if (!tag.contains("List", Tag.TAG_LIST)) {
            stalksSnapshot = List.of();
            stalkProgress.clear();
            stalkRecvAt.clear();
            stalkTicksAt.clear();
            return;
        }
        long now = owner.level().getGameTime();
        var list = tag.getList("List", Tag.TAG_COMPOUND);
        var next = new ArrayList<YukkuriView.StalkView>(list.size());
        var seen = new java.util.HashSet<Integer>(list.size());
        for (Tag raw : list) {
            var entry = (CompoundTag) raw;
            int seed = entry.getInt("Seed");
            float progress = entry.getFloat("Progress");
            int ticks = entry.getInt("StemTicks");
            seen.add(seed);
            if (owner.level().isClientSide) {
                var prev = stalkProgress.get(seed);
                Long prevAt = stalkRecvAt.get(seed);
                boolean continuous = prev != null && prevAt != null && progress >= prev[1] && progress - prev[1] < .1f;
                float start = continuous ? prev[0] + (prev[1] - prev[0]) * Math.clamp((now - prevAt) / prev[2], 0f, 1f) : progress;
                float span = continuous ? Math.clamp(now - prevAt, 1f, 5f) : 1f;
                stalkProgress.put(seed, new float[]{start, progress, span});
                stalkRecvAt.put(seed, now);
                stalkTicksAt.put(seed, now);
            }
            next.add(new YukkuriView.StalkView(entry.getInt("Count"), entry.getInt("Born"), entry.getInt("Types"),
                    progress, entry.getFloat("Variation"), ticks, entry.getIntArray("Scales"), seed));
        }
        stalkProgress.keySet().retainAll(seen);
        stalkRecvAt.keySet().retainAll(seen);
        stalkTicksAt.keySet().retainAll(seen);
        stalksSnapshot = List.copyOf(next);
    }
    void animationId(String value) { owner.getEntityData().set(ANIMATION, clipFor(value)); }
    void animationStart(long value) { owner.getEntityData().set(ANIMATION_START, value); }
    /** The one door of every shown face: a predator body never shows a puffed-cheek face (user 12-13), whoever asked (arbiter, preview, scene). */
    void expression(String value) { owner.getEntityData().set(EXPRESSION, visible(value)); }
    /** The face the body really shows for a requested one (the face history records this one, not the request). */
    String visible(String value) {
        return owner.getVariant().isPredator() && YukkuriAction.puffFace(value) ? StateOverrides.activity("hunt.stare") : value;
    }
    void predatorFlight(boolean value) { owner.getEntityData().set(PREDATOR_FLIGHT, value); }
    void dialogue(String value) { owner.getEntityData().set(DIALOGUE, value); }
    void speechStart(long value) { owner.getEntityData().set(SPEECH_START, value); }
    void speechEnd(long value) { owner.getEntityData().set(SPEECH_END, value); }
    void speechSequence(int value) { owner.getEntityData().set(SPEECH_SEQUENCE, value); }
    void speechVoiceTier(String value) { owner.getEntityData().set(SPEECH_VOICE_TIER, value); }
    void speechMuffled(boolean value) { setChanged(SPEECH_MUFFLED, value); }
}
