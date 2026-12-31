package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.geom.Gait;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.settlement.SettlementData;

import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.dialogue.SpeechAddress;
import io.github.longshou.mcyukkuri.dialogue.SpeechCount;
import io.github.longshou.mcyukkuri.entity.SpeciesProfile;
import io.github.longshou.mcyukkuri.entity.SpeciesTraits;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.family.FamilyTetherMath;
import io.github.longshou.mcyukkuri.headwear.Recognition;
import io.github.longshou.mcyukkuri.human.HumanCommerce;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.ThreatReaction;
import io.github.longshou.mcyukkuri.status.WeatherReaction;
import io.github.longshou.mcyukkuri.status.StatusEvents;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;

/**
 * Per-individual side of the species profile (worldview package 4, komicolle 40720 floor 11518905). The coefficients live in
 * {@link SpeciesTraits}; the shared AI reads them through {@link #traits()}. This class owns what has no other home:
 * the move-speed modifier, frail Patchouli's retching, and the speech hooks that were catalogued but never
 * triggered (forms of address, counting "1, 2, 3, lots", self-narration of stealing, fleeing and hiding).
 * Everything runs on the server clock; nothing here depends on the client frame rate. Pressure goes through
 * {@code mind().add}; the counters are registered in the status hub (group {@code species}).
 */
public final class SpeciesLife {
    private static final ResourceLocation SPEED_ID = MCYukkuri.id("species_speed");
    private static final ResourceLocation URGENCY_ID = MCYukkuri.id("urgency_speed");
    private static final ResourceLocation FATIGUE_ID = MCYukkuri.id("fatigue_speed");
    /** Project design: a real emergency lifts walking speed by at most this fraction of the species' own speed. */
    public static final double URGENCY_BOOST = .3;
    private String urgency;
    private static final int VOMIT_COOLDOWN = 3600, FAST_MEAL_TICKS = 600, NARRATE_COOLDOWN = 400, COUNT_COOLDOWN = 2400;
    private static final int SAME_COUNT_COOLDOWN = 24000, EARSHOT_COUNT_COOLDOWN = 1200;
    private record CountNote(long tick, int quantity, String signature) {}
    private final Map<String, CountNote> lastCounts = new HashMap<>();
    private static final float NARRATE_CHANCE = .3f;
    /** Household and blood relations are not "peers"; a companion is an unrelated member of the same group. */
    private static final Set<Bonds.Kin> NOT_PEERS = EnumSet.of(Bonds.Kin.BIO, Bonds.Kin.CARE, Bonds.Kin.MATE, Bonds.Kin.HOUSEHOLD);
    private final YukkuriEntity entity;
    private SpeciesTraits traits;
    private int vomits, chores, addressed, counted, narrated;
    private float fatigueDebt;
    private final SprintStamina stamina = new SprintStamina();
    private int sprintTick = -1;
    private long fatigueSteps, fatigueCost;
    private long lastMeal = Long.MIN_VALUE / 2, vomitReady, lastNarrate = Long.MIN_VALUE / 2, lastCount = Long.MIN_VALUE / 2;
    private final Map<UUID, Long> addressedAt = new HashMap<>();
    private boolean wasPanicking;
    private ThreatReaction.Stage lastStage = ThreatReaction.Stage.NONE;

    public SpeciesLife(YukkuriEntity entity) {
        this.entity = entity;
    }

    /** Looked up on first use: the variant is assigned in the entity constructor, after this component is created. */
    public SpeciesTraits traits() {
        if (traits == null) traits = SpeciesTraits.of(entity.getVariant());
        return traits;
    }
    public int cheekCapacity() { return traits().cheek(); }
    public int vomits() { return vomits; }
    public int chores() { return chores; }
    public boolean catchingBreath() { return stamina.resting(); }
    /** Whether a meal was swallowed within {@code ticks}: the body is fed enough not to complain of hunger so soon. */
    public boolean recentlyAte(long ticks) { return entity.level().getGameTime() - lastMeal < ticks; }

    /** Called at propulsion, leaving the navigation request and its safe retreat path intact. A frail body does not sprint: it
     *  waddles at its walk, spending no stamina it would then have to win back at half pace. */
    public double stride(double request) {
        if (request <= 0 || entity.isInLiquid() || BodyAbility.frail(entity) && !BodyAbility.runsOnAdrenaline(entity)
                || !(Gait.fast(request)
                || entity.getNavigation() instanceof YukkuriGroundNavigation ground
                && (ground.retreating() || entity.isPanicking()
                || entity.status().reactions().threat().stage() == ThreatReaction.Stage.RETREAT))) {
            sprintTick = -1;
            return 1;
        }
        sprintTick = entity.tickCount;
        return stamina.pace();
    }

    public boolean sprintRequested() { return sprintTick == entity.tickCount; }

    /** One charge per tick of actual driven travel. A blocked, carried or resting body catches its breath. */
    public void finishStride(boolean driven) {
        boolean ran = driven && !entity.isPassenger() && !stamina.resting();
        if (!ran && stamina.debt() == 0) return;
        var build = SprintStamina.Build.of(entity.getVariant());
        boolean resting = stamina.resting();
        var personality = entity.life().personality();
        double constitution = SprintStamina.constitution(personality.boldness(), personality.selfControl());
        double growth = BodyAbility.growthPace(entity);
        if (ran) stamina.run(SprintStamina.capacity(build, BodyAbility.fitness(entity), growth,
                entity.growthScale() * entity.getScale(), entity.life().nutrition(), entity.pet().isPet(), constitution));
        else stamina.recover(SprintStamina.restTicks(build, growth, constitution));
        if (resting != stamina.resting())
            GameplayLog.event(entity, "move", "sprint {} build={} flying={} nutrition={} energy={}",
                    stamina.resting() ? "spent" : "recovered", build, entity.predatorFlying(), entity.life().nutrition(), entity.life().energy());
    }
    /** Portions currently held in the cheeks/mouth for the household chores or a foraging trip. */
    public int cheekLoad() { return Math.max(entity.habitat().carrying().getCount(), entity.forageTrip() == null ? 0 : entity.forageTrip().carried()); }
    public String speechHooks() { return "address=" + addressed + ",count=" + counted + ",narrate=" + narrated; }
    public void chore() { chores++; }

    /** Metabolic costs returned since loading; other energy costs and the caller's zero-energy clamp are separate. */
    public String fatigueDetail() {
        return "factor=" + traits().fatigue() + " steps=" + fatigueSteps + " cost=" + fatigueCost + " remainder=" + fatigueDebt;
    }

    /** Carry fractional surcharges and discounts between server-side metabolic steps. */
    public int drain() {
        fatigueDebt += traits().fatigue() - 1;
        // Truncate toward zero so a whole discount skips one step, retaining the remaining signed fraction.
        int adjustment = (int) fatigueDebt;
        fatigueDebt -= adjustment;
        int cost = 1 + adjustment;
        fatigueSteps++;
        fatigueCost += cost;
        if (fatigueSteps % 20 == 0)
            GameplayLog.event(entity, "needs", "metabolic drain summary steps={} cost={} factor={} remainder={}",
                    fatigueSteps, fatigueCost, traits().fatigue(), fatigueDebt);
        return cost;
    }

    // ---- hooks called by the shared life code ---------------------------------------------------------------

    /** A meal was swallowed. Gulping one meal after another can bring the filling back up in a species that retches easily. */
    public void ate(float nutritionBefore, boolean wasteMeal) {
        long now = entity.level().getGameTime();
        boolean fast = now - lastMeal < FAST_MEAL_TICKS || nutritionBefore < 15;
        lastMeal = now;
        if (fast) vomit(.4f, "gulped", wasteMeal);
    }

    /** One of the narrations the lecture describes ("they say aloud what they are doing"); about 30% of the time. */
    public void narrate(String kind) {
        speakNarration("narrate_" + kind);
    }

    /** Theft narration: a bold thief witnessed in the act says the bold open-theft line; an unseen or non-bold one stays silent. */
    public void narrateTheft(boolean seen) {
        speakNarration(theftLine(entity, seen));
    }

    /** The line event of a theft narration for this thief in this situation (empty when unseen or non-bold). */
    public static String theftLine(YukkuriEntity thief, boolean seen) {
        return seen && boldThief(thief) ? "narrate_steal_bold" : "";
    }

    /** A den raid is witnessed when any body outside the thief's own band saw or heard it (accomplices do not make a raid covert). */
    public static boolean witnessedTheft(YukkuriEntity thief, BlockPos site) {
        if (!(thief.level() instanceof ServerLevel level)) return false;
        var group = thief.settlement().groupId();
        return Senses.witnesses(level, Vec3.atCenterOf(site), site, Cue.DEN_RAID, thief).stream()
                .anyMatch(w -> group == null || !group.equals(w.body().settlement().groupId()));
    }

    private static boolean boldThief(YukkuriEntity thief) {
        return thief.life().personality().temperament().is(Gate.BOLDISH);
    }

    private void speakNarration(String event) {
        long now = entity.level().getGameTime();
        if (event.isEmpty() || entity.level().isClientSide || now - lastNarrate < NARRATE_COOLDOWN || entity.getRandom().nextFloat() >= NARRATE_CHANCE) return;
        if (NativeDialogue.choices(entity.getVariant().dialogueSpecies(), entity.speechTier(), entity.myon().quirk(), event).isEmpty()) return;
        // Incidental narration must not take the speech slot of the act's own delayed line.
        if (!entity.hasDelayedLine() && entity.speak(event)) { lastNarrate = now; narrated++; }
    }

    /** True if this body actually announced the same count and roster within {@code withinTicks}. */
    public boolean recentlyCounted(String base, int quantity, String signature, long withinTicks) {
        var note = lastCounts.get(base);
        if (note == null) return false;
        long age = entity.level().getGameTime() - note.tick();
        return age >= 0 && age < withinTicks && note.quantity() == quantity && note.signature().equals(signature);
    }

    private boolean count(String base, int quantity, String signature) {
        long now = entity.level().getGameTime();
        if (quantity < 1 || now - lastCount < COUNT_COOLDOWN) return false;
        if (recentlyCounted(base, quantity, signature, SAME_COUNT_COOLDOWN)) return false;
        if (SpeechCount.event(base, quantity, entity.skills().speechCap()) == null) return false;
        if (!entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(12),
                other -> other != entity && other.isAlive()
                        && other.species().recentlyCounted(base, quantity, signature, EARSHOT_COUNT_COOLDOWN)).isEmpty())
            return false;
        // Start the cooldown on the attempt itself: a line queued behind another speaker returns false and must not fire again every feeding.
        lastCount = now;
        boolean spoken = entity.speakCount(base, quantity);
        if (spoken) {
            counted++;
            lastCounts.put(base, new CountNote(now, quantity, signature));
        }
        if (StatusEvents.trace()) GameplayLog.event(entity, "speech", "count base={} quantity={} spoken={}", base, quantity, spoken);
        return spoken;
    }

    /** A successful deposit gives the speaker a reason to count the real store. */
    public void countStock(int quantity) {
        if (canChat() && entity.getRandom().nextFloat() < .4f) count(SpeechCount.STOCK, quantity, Integer.toString(quantity));
    }

    private boolean canChat() {
        return !entity.life().isSleeping() && !entity.isPassenger() && !entity.isPanicking()
                && !entity.status().reactions().threat().holdingStance() && !entity.pet().busy()
                && entity.status().reactions().threat().stage() == ThreatReaction.Stage.NONE
                && !entity.mind().feeling().subdued()
                && entity.life().mealTicks() <= 0;
    }

    /** A cry can linger after its cause. Only casual greetings wait for it to pass. */
    private boolean canGreet() {
        var feeling = entity.mind().feeling().kind();
        if (entity.waterDistress().active() || feeling == EmotionCourse.Kind.GRIEF || feeling == EmotionCourse.Kind.PARTING) return false;
        return switch (FaceRules.Mood.of(entity.getExpressionId())) {
            case SAD, FEAR, BITTERSWEET -> false;
            default -> true;
        };
    }

    /**
     * Count the children this adult is actually caring for, on an occasion that calls for it (coming home, starting
     * to feed). Only children it can recognise and see count; a hatless child is not silently recognised by blood.
     */
    public void countChildren() {
        if (!entity.family().adult() || !canChat()) return;
        var ids = entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(12),
                c -> c != entity && c.isAlive() && entity.family().caresFor(c) && Recognition.recognizes(entity, c)
                        && Senses.sees(entity, c)).stream().map(YukkuriEntity::getUUID).sorted().toList();
        if (ids.size() >= 2) count(SpeechCount.CHILDREN, ids.size(), ids.toString());
    }

    /** Retch when frightened, gulping or strained; the body owns the visible event and energy cost. */
    public boolean vomit(float chance, String cause, boolean slavePressure) {
        long now = entity.level().getGameTime();
        if (traits().vomit() <= 0 || entity.level().isClientSide || now < vomitReady || !entity.isAlive()
                || entity.getRandom().nextFloat() >= chance * traits().vomit()) return false;
        if (!entity.body().vomit()) return false;
        vomitReady = now + VOMIT_COOLDOWN; vomits++;
        String eventId = "vomit:" + now;
        if (slavePressure) entity.mind().feltSlavePressure(EmotionEvent.BITTER_TASTE, 3, eventId);
        else entity.mind().felt(EmotionEvent.BITTER_TASTE, 3, eventId);
        Performances.play(entity, "sad.gulp_sick", Facts.of("gulp_sick")); // gulping hungry made it sick, not a bitter taste
        return true;
    }

    // ---- the clock -------------------------------------------------------------------------------------------

    public void tick() {
        if (entity.level().isClientSide || !entity.isAlive() || entity.inert()) return;
        int t = entity.tickCount;
        if (t == 1 || t % 400 == 3) speed();
        if (t % 10 == 4) urgencySpeed();
        boolean panic = entity.isPanicking();
        if (panic && !wasPanicking) { vomit(.25f, "fright", false); speakNarration("afraid_threat"); }
        wasPanicking = panic;
        var stage = entity.status().reactions().threat().stage();
        if (stage != lastStage) {
            if (stage == ThreatReaction.Stage.HIDE) narrate("hide");
            else if (stage == ThreatReaction.Stage.RETREAT) speakNarration(entity.getHealth() < entity.getMaxHealth() ? "hurt_flee" : "afraid_threat");
            else if (stage == ThreatReaction.Stage.WATCH && lastStage == ThreatReaction.Stage.NONE) greetPredator();
            lastStage = stage;
        }
        if (t % 400 == 211 && entity.mind().unease() >= BondLevels.UNEASE_DISTRESS) vomit(.2f, "strain", false);
        if (t % 60 != 13 && t % 120 != 37 && t % 600 != 91) return;
        boolean rulesDuty = entity.duty().holds(Duty.Kind.RULES);
        boolean chat = canChat() && !rulesDuty && !entity.family().active() && !entity.habitat().active()
                && (entity.forageTrip() == null || !entity.forageTrip().outing());
        if (t % 60 == 13 && !rulesDuty && !entity.life().isSleeping() && !entity.isPassenger()) addressHuman(chat && canGreet());
        if (!chat) return;
        if (t % 120 == 37 && canGreet()) greetKin();
        if (t % 600 == 91) talkCounts();
    }

    /** The emergency now pressing this animal, or null: fleeing, just hurt, retreating from a threat, or starving in the rain. */
    private String urgentReason() {
        if (entity.life().isSleeping() || entity.isPassenger()) return null;
        if (entity.status().reactions().threat().holdingStance()) return null;
        if (entity.isPanicking()) return "panic";
        if (entity.status().reactions().threat().stage() == ThreatReaction.Stage.RETREAT) return "retreat";
        if (!entity.newbornStage() && entity.getLastHurtByMob() != null && entity.tickCount - entity.getLastHurtByMobTimestamp() < 200) return "hurt";
        if (entity.status().reactions().weather().stage() == WeatherReaction.Stage.RUN) return "rain_run";
        if (entity.life().nutrition() < 20 && entity.level().isRainingAt(entity.blockPosition())) return "rain_hunger";
        return null;
    }
    private void urgencySpeed() {
        var attribute = entity.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attribute == null) return;
        // A worn body has nothing to give: tiredness slows it, and no emergency lifts it past its ordinary walk.
        double fatigue = BodyAbility.fatigue(entity);
        if (fatigue < 1) attribute.addOrUpdateTransientModifier(new AttributeModifier(FATIGUE_ID, fatigue - 1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        else attribute.removeModifier(FATIGUE_ID);
        String reason = BodyAbility.frail(entity) ? null : urgentReason();
        double boost = URGENCY_BOOST * (entity.family().adult() ? 1 : FamilyTetherMath.ramp(entity.family().maturity()));
        if (reason != null && boost >= 1e-4) {
            attribute.addOrUpdateTransientModifier(new AttributeModifier(URGENCY_ID, boost, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            if (urgency == null) GameplayLog.limited(entity, "urgency", "on", 100,
                    "urgency speed on reason={} boost={} speed={} nutrition={} health={}", () -> new Object[]{reason, boost,
                    attribute.getValue(), entity.life().nutrition(), entity.getHealth()});
        } else if (urgency != null || attribute.hasModifier(URGENCY_ID)) {
            attribute.removeModifier(URGENCY_ID);
            if (urgency != null) GameplayLog.limited(entity, "urgency", "off", 100,
                    "urgency speed off previous={} speed={}", () -> new Object[]{urgency, attribute.getValue()});
        }
        urgency = reason;
    }

    private void speed() {
        var attribute = entity.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attribute == null || traits().speed() == 1 || attribute.hasModifier(SPEED_ID)) return;
        attribute.addTransientModifier(new AttributeModifier(SPEED_ID, traits().speed() - 1, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
    }

    private boolean fresh(UUID id) {
        Long last = addressedAt.get(id);
        return last == null || entity.level().getGameTime() - last >= 2400;
    }
    private boolean address(Entity target, String event) {
        if (!entity.speak(event)) return false;
        long now = entity.level().getGameTime();
        if (addressedAt.size() > 24) addressedAt.values().removeIf(at -> now - at >= 2400);
        addressedAt.put(target.getUUID(), now);
        addressed++;
        if (StatusEvents.trace()) GameplayLog.event(entity, "speech", "address event={} target={} distance={}",
                event, target.getUUID(), entity.distanceTo(target));
        return true;
    }

    private void addressHuman(boolean chat) {
        if (entity.getRandom().nextFloat() >= .25f) return;
        Entity best = null; double bestD = 36;
        for (var p : entity.level().players()) {
            if (p.isSpectator() || !p.isAlive() || entity.distanceToSqr(p) >= bestD || !fresh(p.getUUID()) || !Senses.sees(entity, p)
                    || !engaged(p)) continue;
            best = p; bestD = entity.distanceToSqr(p);
        }
        for (var npc : entity.level().getEntitiesOfClass(HumanNpc.class, entity.getBoundingBox().inflate(5),
                n -> n.isAlive() && entity.distanceToSqr(n) <= 25 && fresh(n.getUUID()) && Senses.sees(entity, n) && engaged(n))) {
            if (entity.distanceToSqr(npc) < bestD) { best = npc; bestD = entity.distanceToSqr(npc); }
        }
        if (best == null) return;
        var relation = entity.humanRelation(best);
        if (relation == null || !chat && !relation.hostile()
                || relation.hostile() && entity.mind().feeling().ragesAt(best.getUUID())) return;
        // Babies have no insult of their own.
        boolean insolent = entity.family().stage() != FamilyLife.Stage.BABY && "insolent".equals(SocialDisposition.tone(entity, best));
        address(best, SpeechAddress.human(relation, insolent));
    }

    /** Close contact or a human looking this way makes an occasion to address them. */
    private boolean engaged(Entity human) {
        double distance = entity.distanceToSqr(human);
        if (distance < 9) return true;
        Vec3 toward = entity.getEyePosition().subtract(human.getEyePosition()).normalize();
        return human.getViewVector(1f).dot(toward) > .8;
    }

    private void greetKin() {
        if (entity.getRandom().nextFloat() >= .15f) return;
        for (var other : entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(4),
                o -> o != entity && o.isAlive() && !o.life().isSleeping() && !o.isPanicking()
                        && o.profile().ecology() != SpeciesProfile.Ecology.PREDATOR
                        && o.status().reactions().threat().stage() == ThreatReaction.Stage.NONE
                        && Recognition.recognizes(entity, o) && Senses.sees(entity, o))) {
            var kin = kinAddress(entity, other);
            if (kin == null || !fresh(other.getUUID())) continue;
            if (address(other, SpeechAddress.kin(kin))) return;
        }
    }

    public static SpeechAddress.Kin kinAddress(YukkuriEntity speaker, YukkuriEntity other) {
        var id = other.getUUID();
        var family = speaker.family();
        // A severed parent is no longer addressed as one (Bonds.sever); the same ledger check rules out its remaining siblings.
        if ((id.equals(family.mother()) || id.equals(family.father())) && family.expectsCare(id))
            return id.equals(family.mother()) ? SpeechAddress.Kin.MOTHER : SpeechAddress.Kin.FATHER;
        if (id.equals(family.partner()) || speaker.getUUID().equals(other.family().partner())) return SpeechAddress.Kin.PARTNER;
        if (Bonds.parentOf(speaker, other)) return SpeechAddress.Kin.CHILD;
        var group = speaker.settlement().group();
        if (group != null && id.equals(group.leader))
            return group.kind == SettlementData.Kind.BANDITS ? SpeechAddress.Kin.BAND_BOSS : SpeechAddress.Kin.LEADER;
        if (Bonds.careKin(speaker, other)) return siblingKin(speaker, other);
        return null;
    }

    /** Whether {@code sibling} is the speaker's elder or younger sister: the larger body is the elder; a tie counts as the elder. */
    public static SpeechAddress.Kin siblingKin(YukkuriEntity speaker, YukkuriEntity sibling) {
        return sibling.growthScale() >= speaker.growthScale() ? SpeechAddress.Kin.ELDER_SIBLING : SpeechAddress.Kin.YOUNGER_SIBLING;
    }

    private void greetPredator() {
        if (!(entity.status().reactions().threat().perceived() instanceof YukkuriEntity predator)) return;
        if (predator.getVariant().dialogueSpecies().equals(entity.getVariant().dialogueSpecies())) return;
        String event = SpeechAddress.predator(predator.getVariant().dialogueSpecies());
        if (event != null && fresh(predator.getUUID())) address(predator, event);
    }

    /** Occasional counting among real companions, or of food actually in sight; children have their own occasions. */
    private void talkCounts() {
        if (entity.getRandom().nextFloat() >= .15f) return;
        if (entity.getRandom().nextBoolean()) countPeers(); else countFood();
    }

    private void countPeers() {
        var level = (ServerLevel) entity.level();
        var ids = level.getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(8),
                o -> o != entity && o.isAlive() && !o.isPassenger() && !o.life().isSleeping() && !o.isPanicking()
                        && o.profile().ecology() != SpeciesProfile.Ecology.PREDATOR
                        && o.status().reactions().threat().stage() == ThreatReaction.Stage.NONE
                        && Bonds.sameGroupId(entity, o) && !Bonds.kin(entity, o, NOT_PEERS)
                        && Recognition.recognizes(entity, o) && Senses.sees(entity, o))
                .stream().map(YukkuriEntity::getUUID).sorted().toList();
        if (ids.size() >= 2) count(SpeechCount.PEERS, ids.size(), ids.toString());
    }

    private void countFood() {
        if (!entity.life().needsFood()) return;
        var level = (ServerLevel) entity.level();
        int food = level.getEntitiesOfClass(ItemEntity.class, entity.getBoundingBox().inflate(5),
                i -> i.isAlive() && i.getItem().is(YukkuriEntity.FOOD) && Senses.sees(entity, i, Cue.Need.FOOD))
                .stream().mapToInt(i -> i.getItem().getCount()).sum();
        if (food >= 2) count(SpeechCount.FOOD, food, Integer.toString(food));
    }

    // ---- persistence ---------------------------------------------------------------------------------------

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putDouble("SprintDebt", stamina.debt()); tag.putBoolean("CatchingBreath", stamina.resting());
        tag.putInt("Vomits", vomits); tag.putInt("Chores", chores);
        tag.putInt("Addressed", addressed); tag.putInt("Counted", counted); tag.putInt("Narrated", narrated);
        if (lastCount >= 0) tag.putLong("LastCount", lastCount);
        if (!lastCounts.isEmpty()) {
            var counts = new CompoundTag();
            lastCounts.forEach((base, note) -> {
                var entry = new CompoundTag();
                entry.putLong("T", note.tick());
                entry.putInt("Q", note.quantity());
                entry.putString("S", note.signature());
                counts.put(base, entry);
            });
            tag.put("LastCounts", counts);
        }
        return tag;
    }
    public void load(CompoundTag tag) {
        stamina.restore(tag.getDouble("SprintDebt"), tag.getBoolean("CatchingBreath"));
        vomits = Math.max(0, tag.getInt("Vomits")); chores = Math.max(0, tag.getInt("Chores"));
        addressed = Math.max(0, tag.getInt("Addressed")); counted = Math.max(0, tag.getInt("Counted")); narrated = Math.max(0, tag.getInt("Narrated"));
        lastCount = tag.contains("LastCount") ? tag.getLong("LastCount") : Long.MIN_VALUE / 2;
        lastCounts.clear();
        if (tag.contains("LastCounts")) {
            var counts = tag.getCompound("LastCounts");
            for (String base : counts.getAllKeys()) {
                var entry = counts.getCompound(base);
                lastCounts.put(base, new CountNote(entry.getLong("T"), entry.getInt("Q"), entry.getString("S")));
            }
        }
        fatigueDebt = 0; fatigueSteps = fatigueCost = 0;
    }
}
