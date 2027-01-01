package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.body.BodyWound;
import io.github.longshou.mcyukkuri.body.SqueezeMarks;
import io.github.longshou.mcyukkuri.body.BodyFood;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.headwear.PlacedHatView;
import io.github.longshou.mcyukkuri.life.NestLayout;
import io.github.longshou.mcyukkuri.motor.geom.SeparationStep.Turn;
import io.github.longshou.mcyukkuri.motor.Held;
import io.github.longshou.mcyukkuri.pose.BrimTip;
import io.github.longshou.mcyukkuri.pose.Clips;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Client presentation boundary: synchronized values and ordinary entity geometry only.
 * No server component, original entity, navigation or mutator is exposed. */
public interface YukkuriView {
    YukkuriVariant getVariant();
    SpeciesProfile profile();
    int subspeciesFlags();
    default String assetId() { return SubspeciesLife.assetId(getVariant(), subspeciesFlags()); }
    default SubspeciesLife.Kind subspeciesKind() {
        return SubspeciesLife.kindFromFlags(subspeciesFlags());
    }
    default SubspeciesLife.Congenital congenitalForm() {
        return SubspeciesLife.congenitalFromFlags(subspeciesFlags());
    }
    int lifeStage();
    boolean isBaby();
    default boolean adult() { return lifeStage() == FamilyLife.Stage.ADULT.ordinal(); }
    float growthScale();
    float toiletVolume();
    float getScale();
    int getId();
    UUID getUUID();
    Level level();
    Vec3 position();
    Vec3 getPosition(float partial);
    Vec3 getDeltaMovement();
    double getX();
    double getY();
    double getZ();
    float getYRot();
    float getYHeadRot();
    float getBbWidth();
    float getBbHeight();
    AABB getBoundingBox();
    AABB getBoundingBoxForCulling();
    BlockPos blockPosition();
    boolean isAlive();
    boolean isRemoved();
    boolean isDeadOrDying();
    float getHealth();
    float getMaxHealth();
    boolean isInvisible();
    boolean isSilent();
    boolean isPassenger();
    boolean isVehicle();
    boolean onGround();
    boolean hasCustomName();
    Component getCustomName();
    Component getTypeName();
    Component getDisplayName();
    float bodyYaw();
    float previousBodyYaw();
    float previousHeadYaw();
    float previousYaw();
    int ageTicks();
    int hurtTicks();
    int deathTicks();
    /** -1 when there is no vehicle; entity IDs are used only within this view's world. */
    int vehicleId();
    YukkuriView vehicleYukkuri();
    /** The set-down hat this body rides, or null: its synced pose is the floor the body stands on. */
    PlacedHatView vehicleHat();
    /** The yukkuri riding this one, in boarding order; several carried babies are laid out from this list. */
    List<YukkuriView> passengerViews();
    boolean hasPassengerId(UUID passenger);
    /** Native line-of-sight query, without exposing the entity behind another view. */
    boolean hasSightTo(YukkuriView other);
    /** COLLIDER/NONE block ray using this actor's original collision context. */
    boolean clearColliderPath(Vec3 from, Vec3 to);
    default YukkuriView yukkuriView(int id) { return level().getEntity(id) instanceof YukkuriView view ? view : null; }
    default double distanceToSqr(Vec3 at) { return position().distanceToSqr(at); }

    String getAnimationId();
    long getAnimationStartTick();
    default Clips.Frame bodyFrame(float elapsed) { return bodyFrame(getAnimationId(), elapsed, elapsed); }
    default Clips.Frame bodyFrame(String action, float elapsed, float clipTime) {
        return action.equals(YukkuriAction.COWER.id())
                ? Clips.Frame.cower(action, elapsed, (float) YukkuriAction.COWER.duration(), growthScale(), getUUID())
                : new Clips.Frame(action, clipTime);
    }
    /** Synchronized presentation row; its clock is the animation start tick. */
    String getMomentId();
    /** Synchronized current action id of the body driver ("" when idle); never read from the server component. */
    String motorAction();
    /** Synchronized start tick of the current action (clip phase). */
    long motorStart();
    /** Entity whose displacement paces the current clip; 0 uses this body or its vehicle. */
    int motorMotionSource();
    /** Synchronized attachment kind: 0 Free, 1 Airborne, 2 OnHost, 3 Held. */
    byte attachKind();
    /** Synchronized carry record: which hold each carried child is in (ParentCarry.HOLDS). */
    CompoundTag carryHolds();
    String getExpressionId();
    long getExpressionStartTick();
    long leakTraceAt();
    long leakFlowAt();
    String identityTranslationKey();
    String outlookId();
    CompoundTag moodReadout();
    String getBehaviorId();
    default boolean usesCrowdSpacing() {
        return !isPassenger() && !isVehicle() && nuzzlePartnerId() < 0 && carePartnerId() < 0 && contactPose().equals("NONE")
                && Behaviors.standsAbout(getBehaviorId(), getAnimationId(), motorAction().isEmpty());
    }
    long getBehaviorStartTick();
    /** Entity id of the owner from whom the real forbidden song is held back behind a wall, or {@code -1}. */
    default int silencedOwnerId() { return -1; }
    String getDialogueKey();
    long speechStart();
    long speechEnd();
    int speechSequence();
    String speechVoiceTier();
    /** True when the current line is muffled from hiding cover: no bubble text, quieter voice from the body's place. */
    default boolean speechMuffled() { return false; }
    /** The real item presented at the lips, including food held between bites. */
    ItemStack getMouthItem();
    boolean foodOnBraid();
    BlockPos braidMealBin();
    Vec3 dishContact();
    /** How far over the feet the mouth is down now at what it eats, drinks or takes; NaN while it is up. */
    float mouthDown();
    /** A transient, non-item mouthful from a successful body-food bite. */
    BodyFood.Bite getMouthBodyFood();
    /** House hair-grip, forage or habitat load. */
    ItemStack getCarriedItem();
    int nuzzlePartnerId();
    boolean pairedContact();
    /** In the nuzzle side by side, whose clips keep the two from entering each other. */
    default boolean cheekToCheek() { return getAnimationId().startsWith("snuggle_"); }
    /** Lying against another: cheek to cheek, or a parent and its young in a hug. The only time a hat gives way to another body. */
    default boolean embracing() { return BrimTip.embrace(getAnimationId()); }
    int carePartnerId();
    BlockPos occupiedBed();
    float boardingDistance(BlockPos bed);
    default Turn bedTurn(BlockPos bed, float distance, YukkuriView peer) {
        return bed != null && bed.equals(peer.occupiedBed())
                ? NestLayout.turn(distance, peer.boardingDistance(bed), Integer.compare(getId(), peer.getId()))
                : Turn.ORDINARY;
    }
    boolean careContact();
    boolean isCrawling();
    long getCrawlStartTick();
    boolean predatorFlying();
    boolean hasVisibleAccessory();
    boolean visibleKanroken();
    /** The stack she holds (her hat's kit); empty when she holds none. */
    ItemStack getHeldItem();
    /** Where that stack physically is (her grip, her mouth, lying in her set-down hat) and the beat moving it, as synchronized. */
    Held heldPlace();
    int visibleMedal();
    boolean visibleDisqualified();
    Optional<UUID> reservedBy();
    int visibleHeadwear();
    /** Packed end game time (bits 6+) and duration ticks (bits 0-5) of the shell shudder after a blow. */
    long shellShake();
    int visibleWear();
    int visibleHairLoss();
    int visibleWound();
    int visibleFilling();
    int visibleSigns();
    /** Packed cold-stiff display bits (bit 0 stiff, bits 1-2 chisel crack 0..3, bit 3 rewarming). */
    int visibleColdStiff();
    /** Game tick when the current stiffening began (0 after reload, so the ice shell is already full height). */
    long coldStiffStartTick();
    default boolean visibleStiff() { return (visibleColdStiff() & 1) != 0; }
    default int visibleStiffCrack() { return (visibleColdStiff() >> 1) & 3; }
    default boolean visibleStiffRewarming() { return (visibleColdStiff() & 8) != 0; }
    boolean visibleSyndromePrevention();
    List<BodyWound> visibleWounds();
    List<BodyWound> visibleMarks();
    default List<SqueezeMarks.Mark> visibleSqueezeMarks() { return List.of(); }
    default float keptGrip() { return 0f; }
    default float keptClamp() { return 0f; }
    default float squeezeCheekFill() { return 0f; }
    default float squeezeStruggle() { return 0f; }
    default int squeezeStruggleFlags() { return 0; }
    default float squeezeMouthSmear() { return 0f; }
    /** Whether the filling at its mouth is coming off again. */
    default boolean mouthSmearGoes() { return false; }
    default int contactOperator() { return -1; }
    String contactPose();
    /** True when an empty hand may reach for her kotatsu stew pot (not pinned, on a table, carried, or frozen stiff). */
    default boolean kotatsuPotAccessible() {
        if (isPassenger() || visibleStiff()) return false;
        String contact = contactPose();
        return !contact.equals("PIN") && !contact.equals("FIXED") && !contact.equals("LIFT") && !contact.equals("GRIP");
    }
    float contactTurn();
    /** In a hand that is setting it down: no longer held up to anybody's face. */
    default boolean lowered() { return contactTurn() > 0 && (contactPose().equals("LIFT") || contactPose().equals("GRIP")); }
    /** The hand taking the hat off or putting it back ("HAT_REMOVE", "HAT_RETURN" or "") and its progress 0-1, whatever holds the body. */
    String hatMotion();
    float hatPhase();
    /** The phase to draw between two client ticks. */
    float hatPhase(float partial);
    BlockPos contactAnchor();
    UUID contactWound();
    String tableTool();
    /** Synced {@code FamilyLife.drainStage()}: 0 none, 1 carrying an active aftermath stem. */
    int aftermathDrain();
    /** Synced bitmask of active long-term conditions ({@code Conditions.ACTIVE_MASK}). */
    int conditionMask();
    /** Synced sterilization and vibration-prep bits ({@code FertilityRules}). */
    default int sterilization() { return 0; }
    default boolean stalkCut() { return (sterilization() & io.github.longshou.mcyukkuri.family.FertilityRules.CUT_STALK) != 0; }
    default boolean bellyCut() { return (sterilization() & io.github.longshou.mcyukkuri.family.FertilityRules.CUT_BELLY) != 0; }
    default boolean stimulated() { return (sterilization() & io.github.longshou.mcyukkuri.family.FertilityRules.STIMULATED) != 0; }
    default boolean deficient() { return congenitalForm() != SubspeciesLife.Congenital.NORMAL; }
    default boolean malnourished() {
        return (conditionMask() & io.github.longshou.mcyukkuri.body.ConditionTable.current()
                .maskOf(io.github.longshou.mcyukkuri.body.MalnutritionRule.ID)) != 0;
    }
    /** Visual dry-face grade for renderer and model: condition dry look (2 for malnutrition) or 1 while carrying an aftermath stem. */
    default int dryGrade() {
        return Math.max(io.github.longshou.mcyukkuri.body.ConditionTable.dryGrade(conditionMask()), aftermathDrain() > 0 ? 1 : 0);
    }
    boolean stemDepletionWarning();
    CompoundTag agitationState();
    CompoundTag courtshipState();
    String waterDistressPhase();
    long waterDistressStartTick();
    boolean waterDistressEffort();
    record StalkView(int count, int born, int types, float progress, float variation, float stemTicks, int[] scales, int seed) {
        public float childScale(int index) {
            return index >= 0 && index < scales.length && scales[index] > 0
                    ? scales[index] / 10000f : io.github.longshou.mcyukkuri.family.GrowthSize.STEM;
        }
    }
    default java.util.List<StalkView> stalks(float partialTick) { return java.util.List.of(); }
    default boolean hasUnbornStem() {
        for (var stalk : stalks(0)) if (stalk.count() > Integer.bitCount(stalk.born())) return true;
        return broodCount() > Integer.bitCount(broodBornMask());
    }
    int broodCount();
    int broodBornMask();
    float broodProgress();
    float broodProgress(float partialTick);
    float broodVariation();
    YukkuriVariant broodVariant(int index);
    boolean hasSpentStem();
    float livePregnancyProgress();
    int liveDeliveryTicks();
    /** The same between two ticks, while it runs. */
    float liveDeliveryTicks(float partialTick);
    float stemTicks(float partialTick);
    int liveChildCount();
    float birthChildScale(int index);
    YukkuriSyncState.LiveChildren liveChildrenSync();
    int liveBornMask();
    YukkuriVariant liveChildVariant(int index);
    String liveChildAssetId(int index);
}
