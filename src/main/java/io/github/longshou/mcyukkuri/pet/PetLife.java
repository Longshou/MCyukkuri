package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.cognition.SkillMath;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.random.ModRandom;

import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.interaction.InteractionDispatch;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.LearnedFear;
import io.github.longshou.mcyukkuri.status.YukkuriStatus;
import io.github.longshou.mcyukkuri.settlement.VillageStrays;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.status.WeatherReaction;
import io.github.longshou.mcyukkuri.entity.component.Interrupt;
import io.github.longshou.mcyukkuri.human.*;
import io.github.longshou.mcyukkuri.pet.exam.ExamSession;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath;
import io.github.longshou.mcyukkuri.pet.rules.Conscience;
import io.github.longshou.mcyukkuri.pet.rules.Discovery;
import io.github.longshou.mcyukkuri.pet.rules.VigilOffers;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath.Feedback;
import io.github.longshou.mcyukkuri.pet.social.BadgeLedger;
import io.github.longshou.mcyukkuri.pet.social.BadgePraise;
import io.github.longshou.mcyukkuri.pet.social.BadgeSocial;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.OwnerFear;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import java.util.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/** Everything an owner-registered individual carries: grade, real skills, records and owner state. Qualification belongs to the individual. */
public final class PetLife {
    private static final int OWNER_SAMPLE = 10, OWNER_ABSENCE = 600, OWNER_WELCOME = 600;
    private static final int VIGIL_TICKS = 24000;
    private static final double OWNER_SIGHT = 12, OWNER_SIGHT_SQ = OWNER_SIGHT * OWNER_SIGHT;
    public interface Director { void tick(YukkuriEntity animal); default void stop(YukkuriEntity animal) {} }
    private final YukkuriEntity animal;
    private final List<ExamRecord> history = new ArrayList<>();
    // Shop matchmaking only: the paired partner and the end of the one-day permit.
    private final Map<UUID, Long> permits = new HashMap<>();
    // Pets seen living here with this keeper (see housemate()).
    private final Set<UUID> housemates = new HashSet<>();
    private UUID housematesKeeper;
    private BadgeGrade grade = BadgeGrade.NONE;
    private boolean worn = true;
    private long issuedAt;
    private int source, cooldown, dayClock, lockGone;
    private UUID serial, issuer, lockedBy, formerOwner;
    private int neglect, neglectClock, searchClock, abandonedGrade, abandonStage, joyDelay;
    private long lastContact, abandonedAt, dropPos;
    private long nextVigilCheck;
    private final VigilOffers vigilOffers = new VigilOffers();
    private boolean voidBadge, noticeSent, waits, townRoots;
    // Loaded ticks only: positive while away, negative during the welcome window.
    private int ownerAbsence;
    private long welcomeWaivedUntil;
    private String lockKind;
    private Director director;
    private final PetLessons lessons;
    private final BadgeLedger ledger = new BadgeLedger();
    private final PetCare care;
    private final Conscience conscience;
    private int obedienceShift;
    private Discovery discovery = new Discovery();
    private final Set<UUID> learnedDiscoveries = new HashSet<>();
    public Discovery discovery() { return discovery; }
    public void abandonBroodExchange() { discovery.abandon(animal); }
    public PetLife(YukkuriEntity animal) { this.animal = animal; lessons = new PetLessons(animal); care = new PetCare(animal); conscience = new Conscience(animal); }
    public Conscience conscience() { return conscience; }
    public PetLessons lessons() { return lessons; }
    /** What this individual remembers of the badge-holders it has noticed (pet/social). */
    public BadgeLedger badgeLedger() { return ledger; }
    /** Sweets, habits, requests, walks and worn gear (docs/FEATURES.md). */
    public PetCare care() { return care; }

    // ownership
    public UUID owner() { return Custody.view(animal).owner(); }
    public boolean ownedBy(UUID id) { return id != null && id.equals(owner()); }
    public boolean isPet() { return animal.status().identity().companion(); }
    public boolean owned(Player p) { return ownedBy(p.getUUID()); }
    public boolean near(Player p) {
        return !animal.level().isClientSide && p != null && InteractionDispatch.reachRefusal(p,animal,8)==null;
    }

    /**
     * Whether she takes {@code peer} for one she lives with: she has seen or heard it here while seeing their keeper (remembered
     * while the keeper stays the same), or does now. Territory is never guarded against a housemate; any other pet is a stranger.
     */
    public boolean housemate(YukkuriEntity peer) {
        if (!isPet() || owner() == null) return false;
        return owner().equals(housematesKeeper) && housemates.contains(peer.getUUID()) || seesKept(presentOwner(), peer);
    }
    private boolean seesKept(LivingEntity keeper, YukkuriEntity peer) {
        return keeper != null && seesReturningOwner(keeper) && peer.pet().isPet() && peer.pet().nearReturningOwner(keeper)
                && Senses.perceives(animal, peer.getEyePosition(), null, Cue.HOUSEMATE_VOICE) != null;
    }
    private void noteHousemates(LivingEntity keeper) {
        if (!keeper.getUUID().equals(housematesKeeper)) {
            housemates.clear();
            housematesKeeper = keeper.getUUID();
        }
        for (var peer : animal.level().getEntitiesOfClass(YukkuriEntity.class, animal.getBoundingBox().inflate(OWNER_SIGHT),
                peer -> peer != animal && !housemates.contains(peer.getUUID()) && seesKept(keeper, peer))) {
            housemates.add(peer.getUUID());
            GameplayLog.event(animal, "home-claim", "housemate known peer={} keeper={}", peer.getUUID(), housematesKeeper);
        }
    }

    // grade
    private long now() { return animal.level().getGameTime(); }
    public BadgeGrade grade() { return grade; }
    public boolean disqualified() { return PetPrivileges.get((ServerLevel) animal.level()).conduct().disqualified(animal.getUUID()); }
    public BadgeGrade effectiveGrade() { return grade == BadgeGrade.NONE || voidBadge || owner() == null || disqualified() ? BadgeGrade.NONE : grade; }
    /** A visible worn badge whose registration no longer holds (void, ownerless stray, or disqualified). */
    public boolean collectible() { return visibleGrade() != BadgeGrade.NONE && (voidBadge || owner() == null || disqualified()); }
    public int talent() {
        var p = animal.life().personality();
        return SkillMath.talent(p.potential(Trait.INTELLIGENCE), p.potential(Trait.SELF_CONTROL),
                p.potential(Trait.FRIENDLINESS), p.potential(Trait.ATTACHMENT));
    }
    public BadgeGrade visibleGrade() { return worn && animal.life().hasAccessory() ? grade : BadgeGrade.NONE; }
    /**
     * A pet of very low quality (presentation/emotions.json scope {@code low_quality_pet}: no badge, and selfish or of intelligence 25 or
     * less): the kind that threatens its own owner with a puff (PERFORMANCE_RULES M1); any other pet sulks or braces at its owner instead.
     */
    public boolean lowQuality() {
        var personality = animal.life().personality();
        return visibleGrade() == BadgeGrade.NONE && (personality.temperament().is(Gate.SELFISH) || personality.intelligence() <= 25);
    }
    /** A puff is a threat (PERFORMANCE_RULES M1): a pet makes it at its own owner when very low quality, arrogant, or spoiled defiant+. */
    public boolean puffsAtOwner() {
        return lowQuality() || animal.life().personality().temperament().is(Gate.PROTESTS_EXILE)
                || spoilStep().atLeast(SpoilSteps.Step.DEFIANT);
    }
    /** Continuous spoiling severity (0..1) from existing values only; zero stored state, zero new meter. */
    public double spoilLevel() {
        if (!isPet()) return 0.0;
        var p = animal.life().personality();
        return SpoilSteps.level(p.friendliness(), p.selfControl(), obedience(), animal.life().pickiness());
    }
    /** Current visible spoiling step derived purely from existing values. */
    public SpoilSteps.Step spoilStep() {
        return isPet() ? SpoilSteps.step(spoilLevel()) : SpoilSteps.Step.NONE;
    }
    public BadgeGrade humanRank() { return effectiveGrade() == BadgeGrade.NONE ? BadgeGrade.NONE : visibleGrade(); }
    public boolean worn() { return worn; }
    public long issuedAt() { return issuedAt; }
    public int source() { return source; }
    public UUID serial() { return serial; }
    public UUID issuer() { return issuer; }
    public void issue(BadgeGrade g, int source, UUID issuer) {
        if (g == null || g == BadgeGrade.NONE) { revoke(); return; }
        BadgeGrade previous = grade;
        grade = g; this.source = source; this.issuer = issuer; serial = ModRandom.identity(animal.getRandom()); issuedAt = now(); worn = true; voidBadge = false;
        GameplayLog.event(animal, "badge", "issued grade={} -> {} issuer={} serial={} source={}", previous, grade, issuer, serial, source);
    }
    public void revoke() {
        BadgeGrade previous = grade; UUID previousSerial = serial;
        grade = BadgeGrade.NONE; source = 0; issuer = null; serial = null; issuedAt = 0; worn = true; voidBadge = false;
        if (previous != BadgeGrade.NONE) GameplayLog.event(animal, "badge", "revoked grade={} serial={}", previous, previousSerial);
    }

    // token
    public ItemStack token() {
        if (grade == BadgeGrade.NONE) return ItemStack.EMPTY;
        if (serial == null) serial = ModRandom.identity(animal.getRandom());
        return token(serial);
    }
    private ItemStack token(UUID id) {
        var stack = new ItemStack(item(grade));
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putUUID("BadgeAnimal", animal.getUUID()); tag.putUUID("BadgeSerial", id); tag.putInt("BadgeTier", grade.id());
        });
        return stack;
    }
    private static Item item(BadgeGrade g) {
        return switch (g) {
            case NONE -> throw new IllegalArgumentException("No token for an unbadged individual");
            case BRONZE -> HumanWorld.BRONZE_BADGE.get();
            case SILVER -> HumanWorld.SILVER_BADGE.get();
            case GOLD -> HumanWorld.GOLD_BADGE.get();
            case PLATINUM -> HumanWorld.PLATINUM_BADGE.get();
        };
    }
    public boolean confiscate(Player p) {
        if (!near(p) || busy() || ExamSession.running(animal) || visibleGrade() == BadgeGrade.NONE) return false;
        boolean own = owned(p) && isPet();
        boolean collect = collectible();
        if (!own && !collect) return false;
        BadgeGrade previousGrade = grade;
        UUID previousSerial = serial;
        Delivery delivery = giveToken(p, token());
        if (delivery == Delivery.REFUSED) return false;
        if (own && !collect) {
            worn = false;
            disciplined(p.getUUID(), false, 8);
            addStress(4);
            // Taken for a broken rule it is the owner's answer, and the penance performs it.
            if (conscience.badgeTaken(p)) learn(p.getUUID(), 2, "badge_taken");
            else PetScenes.confiscated(animal, p, true);
            GameplayLog.event(animal, "badge", "confiscated by=player player={} grade={} serial={} reason=owner_removal delivery={}",
                    p.getUUID(), previousGrade, previousSerial, delivery.name().toLowerCase(Locale.ROOT));
        } else {
            String reason = voidBadge ? "void" : disqualified() ? "disqualified" : "stray";
            revoke();
            animal.life().personality().confiscated(p.getUUID());
            LearnedFear.witnessed(animal, p, "badge_confiscate");
            PetScenes.confiscated(animal, p, false);
            p.displayClientMessage(Component.translatable("pet.mcyukkuri.abandon.revoked", animal.getDisplayName()), true);
            GameplayLog.event(animal, "badge", "confiscated by=player player={} grade={} serial={} reason={} delivery={}",
                    p.getUUID(), previousGrade, previousSerial, reason, delivery.name().toLowerCase(Locale.ROOT));
        }
        return true;
    }
    public boolean attach(Player p, ItemStack stack) {
        if (!near(p) || !owned(p) || busy() || ExamSession.running(animal) || worn || !animal.life().hasAccessory() || grade == BadgeGrade.NONE) return false;
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!stack.is(item(grade)) || !tag.hasUUID("BadgeAnimal") || !tag.getUUID("BadgeAnimal").equals(animal.getUUID()) || !tag.hasUUID("BadgeSerial")
                || serial == null || !serial.equals(tag.getUUID("BadgeSerial"))) return false;
        worn = true; stack.shrink(1); PetScenes.pinned(animal, p);
        GameplayLog.event(animal, "badge", "attached player={} grade={} serial={} remaining={}", p.getUUID(), grade, serial, stack.getCount());
        return true;
    }
    /** A sold animal's badge: new serial (every earlier token dies, detached or not) and the badge is worn again. */
    public void rotateSerial() { if (grade == BadgeGrade.NONE || disqualified()) return; serial = ModRandom.identity(animal.getRandom()); worn = true; }
    public enum Delivery { INVENTORY, GROUND, REFUSED }
    public Delivery reissueToken(Player player) {
        var nextSerial = ModRandom.identity(animal.getRandom());
        var delivery = giveToken(player, token(nextSerial));
        if (delivery != Delivery.REFUSED) {
            serial = nextSerial;
            worn = false;
        }
        return delivery;
    }
    private static Delivery giveToken(Player player, ItemStack token) {
        if (player.getMainHandItem().isEmpty()) {
            player.setItemInHand(InteractionHand.MAIN_HAND, token);
            return Delivery.INVENTORY;
        }
        int slot = player.getInventory().getFreeSlot();
        if (slot >= 0) {
            player.getInventory().setItem(slot, token);
            return Delivery.INVENTORY;
        }
        return ItemContact.release(player, token, player.position(), Vec3.ZERO) != null ? Delivery.GROUND : Delivery.REFUSED;
    }
    public void markAccessory(ItemStack accessory) {
        CustomData.update(DataComponents.CUSTOM_DATA, accessory, tag -> {
            tag.putInt("BadgeTier", worn ? grade.id() : 0);
            tag.putString("BadgeVariant", animal.getVariant().assetId());
        });
    }

    // real skills and shared unease
    /** Existing life completions route here after the facility actually worked. */
    public void routineCompleted(Ability ability) {
        lessons.performed(ability, true);
        care.habit();
    }
    /** A view of the individual's unease (mind/MindLife, docs/FEATURES.md): the pet line reads and writes the one shared value. */
    public int stress() { return animal.mind().stressView(); }
    public void addStress(int d) { animal.mind().add(d, "pet"); }

    private int meekness() {
        var temperament = animal.life().personality().temperament();
        return RulesMath.meekness(temperament.patient(), temperament.timid());
    }
    public int obedience() { return RulesMath.obedience(meekness(), obedienceShift); }

    public void disciplined(UUID actor, boolean hurt, int fearGain) { disciplined(actor, hurt, fearGain, 1f); }
    public void disciplined(UUID actor, boolean hurt, int fearGain, float factor) {
        conscience.ownerIntervened(actor);
        if (ownedBy(actor)) care.tidying().scolded();
        var effect = RulesMath.discipline(ownedBy(actor) && isPet(), hurt, conscience.breachAge(actor));
        int closeness = Math.round(effect.closeness() * factor);
        int learning = Math.round(effect.learning() * factor);
        animal.life().personality().relationshipChanged(actor, closeness, fearGain);
        if (learning != 0) learn(actor, learning, hurt ? "hurt" : "scold");
    }
    public void feedback(UUID actor, Feedback feedback) {
        if (ownedBy(actor) && isPet()) learn(actor, feedback.gain, feedback.name().toLowerCase(Locale.ROOT));
    }
    /** Owner stood firm and did not reward a spoiled snack/food demand: nudges obedience, restraint, and pickiness back. */
    public void demandDenied(UUID actor) {
        if (!isPet() || actor == null || !ownedBy(actor)) return;
        var before = spoilStep();
        learn(actor, 1, "demand_unrewarded");
        animal.life().personality().experienced(Trait.SELF_CONTROL, 1, "demand_unrewarded");
        if (animal.life().pickiness() > 40) animal.life().adjustPickiness(-1);
        var p = animal.life().personality();
        GameplayLog.event(animal, "spoil", "demand_unrewarded before={} after={} pickiness={} obedience={} selfControl={} friendliness={}",
                before.id(), spoilStep().id(), animal.life().pickiness(), obedience(), p.selfControl(), p.friendliness());
    }
    /** One calm game day with no surplus sweets gently recovers a spoiled pet through existing values only. */
    public void recoverCalmDay(int snacksYesterday) {
        if (!isPet() || !SpoilSteps.recoversToday(snacksYesterday, io.github.longshou.mcyukkuri.life.Sweets.DAILY_FREE)) return;
        var before = spoilStep();
        var p = animal.life().personality();
        int pickBefore = animal.life().pickiness();
        int pickAfter = SpoilSteps.pickinessAfterCalmDay(pickBefore, 40);
        if (before == SpoilSteps.Step.NONE && pickAfter == pickBefore && obedienceShift >= 0) return;
        if (pickAfter != pickBefore) animal.life().setPickiness(pickAfter);
        p.experienced(Trait.SELF_CONTROL, 1, "calm_day");
        p.experienced(Trait.FRIENDLINESS, 1, "calm_day");
        if (obedienceShift < 0 && owner() != null) learn(owner(), 1, "calm_day");
        GameplayLog.event(animal, "spoil", "day_recovery before={} after={} snacksYesterday={} pickiness={}->{} obedience={} friendliness={} selfControl={}",
                before.id(), spoilStep().id(), snacksYesterday, pickBefore, animal.life().pickiness(), obedience(), p.friendliness(), p.selfControl());
    }
    public void caught(UUID owner) { learn(owner, 4, "caught"); }
    /** The owner found the breach and let it pass. */
    public void indulged(UUID owner, int loss) { learn(owner, -loss, "indulged"); }
    /** A denial broken by the owner's evidence teaches harder than a plain catch, and the punishment after it harder again. */
    public void exposedLie(UUID owner) { learn(owner, 5, "lie_exposed"); }
    public void punishedLie(UUID owner) {
        learn(owner, 2, "lie_punished");
        animal.life().personality().relationshipChanged(owner, 0, 3);
    }
    /** A same-owner pet that saw or heard a housemate caught or punished learns a fraction of obedience and fear (no closeness loss). */
    public RulesMath.BystanderLearning witnessedDiscipline(UUID actor, boolean punished, boolean blow) {
        var gain = RulesMath.bystanderLearning(punished, blow, animal.life().personality().temperament().timid());
        animal.life().personality().relationshipChanged(actor, 0, gain.fear());
        if (gain.obedience() != 0) learn(actor, gain.obedience(), punished ? (blow ? "witness_blow" : "witness_scold") : "witness_caught");
        return gain;
    }
    private void learn(UUID actor, int gain, String reason) {
        int base = meekness(), before = obedienceShift;
        obedienceShift = RulesMath.capShift(before + gain);
        var bond = animal.life().personality().relation(actor);
        GameplayLog.event(animal, "rules", "obedience reason={} owner={} shift={} -> {} value={} -> {} closeness={} fear={}",
                reason, actor, before, obedienceShift, RulesMath.obedience(base, before), RulesMath.obedience(base, obedienceShift),
                bond.closeness(), bond.fear());
    }

    // records
    public List<ExamRecord> history() { return Collections.unmodifiableList(history); }
    public void record(ExamRecord r) {
        history.add(r);
        if (history.size() > 16) history.removeFirst();
    }
    /** Flavour title derived from the history (nothing saved): 0 none, 1 eternal silver, 2 hidden gold. M02 basis: docs/FEATURES.md. */
    public static final int TITLE_ETERNAL_SILVER = 1, TITLE_HIDDEN_GOLD = 2;
    public int title() { return title(history, grade); }
    public static int title(List<ExamRecord> records, BadgeGrade now) {
        int goldMisses = 0, failures = 0;
        boolean hidden = false;
        for (var r : records) {
            if (r.type() != ExamSession.CERTIFY) continue;
            if (r.outcome() == 2) {
                failures++;
                if (r.result() == BadgeGrade.SILVER) goldMisses++;
            }
            if (r.outcome() == 0 && r.result() == BadgeGrade.GOLD) hidden = failures >= 2;
        }
        return now == BadgeGrade.SILVER && goldMisses >= 3 ? TITLE_ETERNAL_SILVER : now == BadgeGrade.GOLD && hidden ? TITLE_HIDDEN_GOLD : 0;
    }
    public int cooldown() { return cooldown; }
    public void setCooldown(int ticks) { cooldown = Math.max(0, ticks); }
    public boolean breedingPermitted(UUID partner) { return permitUntil(partner) >= 0; }
    public void permitBreeding(UUID partner, long untilGameTime) { permits.put(partner, untilGameTime); }
    public long permitUntil(UUID partner) {
        var until = permits.get(partner);
        if (until == null || now() > until) return -1;
        var conduct = PetPrivileges.get((ServerLevel) animal.level()).conduct();
        return conduct.disqualified(animal.getUUID()) || conduct.disqualified(partner) ? -1 : until;
    }
    // owner line: neglect and abandonment (docs/FEATURES.md)
    public int neglect() { return neglect; }
    public boolean voidBadge() { return voidBadge; }
    /** Former owner while the abandonment record stands; cleared by the next owner. */
    public UUID formerOwner() { return formerOwner; }
    public boolean abandoned() { return formerOwner != null && owner() == null; }
    public boolean waitingAfterAbandonment() { return abandoned() && waits && now() - abandonedAt <= VIGIL_TICKS; }
    public double vigilProgress() { return Math.clamp((now() - abandonedAt) / (double) VIGIL_TICKS, 0, 1); }
    public BlockPos abandonmentSite() { return BlockPos.of(dropPos); }
    public VigilOffers vigilOffers() { return vigilOffers; }
    public void settledAfterInvitation(BlockPos carton, UUID local) {
        endVigil();
        GameplayLog.event(animal, "pet", "vigil ended in invited cover shelter={} local={} former={}", carton, local, formerOwner);
    }
    /** An unkept individual still tied to human-town life, including offspring raised in it. */
    public boolean townRoots() { return townRoots; }
    public void markTownRoots() { townRoots = true; }
    public void leaveTownLife() { townRoots = false; endVigil(); VillageStrays.forget(animal); }

    private void endVigil() { waits = false; vigilOffers.clear(); }
    /** Owner feeding, talking or caring for the pet, or merely being near it. Cruel actions refresh presence only. */
    public void contact(UUID who, boolean care) {
        if (animal.level().isClientSide || !ownedBy(who) || !isPet()) return;
        conscience.ownerIntervened(who);
        lastContact = now(); neglectClock = 0;
        if (!care) {
            this.care.observeNewcomer(who, false);
            return;
        }
        animal.mind().feeling().resolve(EmotionEvent.SEPARATED); // the owner is back: the longing for it ends
        if (presentOwner() instanceof Player player) conscience.tell(player);
        BadgePraise.contacted(animal, who);
        neglect = Math.max(0, neglect - 10); if (neglect < 40) noticeSent = false;
        this.care.observeNewcomer(who, true);
    }
    public LivingEntity presentOwner() {
        var person = ((ServerLevel) animal.level()).getEntity(owner());
        return person instanceof HumanNpc resident && resident.isAlive() ? resident
                : person instanceof Player player && player.isAlive() && !player.isSpectator() ? player : null;
    }

    public boolean seesReturningOwner(LivingEntity person) {
        return nearReturningOwner(person) && animal.hasLineOfSight(person) && person.hasLineOfSight(animal);
    }

    /** The owner is still at greeting range: a gate post between them does not end a welcome already under way. */
    public boolean nearReturningOwner(LivingEntity person) {
        return ownedBy(person.getUUID()) && animal.distanceToSqr(person) <= OWNER_SIGHT_SQ;
    }

    public boolean canWelcomeOwner() {
        return calm() && !animal.life().protectsStep() && !animal.isLeashed() && !animal.house().active()
                && animal.profile().petable() && !animal.profile().aquatic()
                && !animal.childhood().needsNewbornCare() && !animal.family().tendsUnweaned();
    }

    /** Read-only peek matching {@link #takeOwnerWelcome}'s availability check. */
    public boolean hasOwnerWelcome() {
        if (ownerAbsence >= 0 || now() < welcomeWaivedUntil || !canWelcomeOwner()) return false;
        var person = presentOwner();
        return person != null && seesReturningOwner(person);
    }

    /** The social goal spends a welcome once when it can choose an approach. Sleep can outlast the window. */
    public LivingEntity takeOwnerWelcome() {
        if (ownerAbsence >= 0 || now() < welcomeWaivedUntil || !canWelcomeOwner()) return null;
        var person = presentOwner();
        if (person == null || !seesReturningOwner(person)) return null;
        ownerAbsence = 0;
        var personality = animal.life().personality();
        var bond = personality.relation(person.getUUID());
        double affection = SocialDisposition.ramp(animal.dailyLife().affectionNeed(), 40, 80);
        double chance = Math.min(1, .35 + .60 * SocialDisposition.ramp(personality.attachment(), 30, 80) + .25 * affection);
        double wariness = SocialDisposition.humanWariness(animal, person, bond);
        // A pet that dreads its owner hangs back; a torn one (attached yet afraid) steps forward and stops short.
        double dread = SocialDisposition.ownerDread(animal, person.getUUID());
        boolean torn = OwnerFear.stance(personality.attachment(), dread) == OwnerFear.Stance.TORN;
        if (wariness < .50 && (dread < OwnerFear.REFUGE_DREAD || torn) && (neglect >= 30 || torn || animal.getRandom().nextDouble() < chance)) return person;
        Performances.play(animal, "sad.owner_return_declined", Facts.of(declinedWelcome(dread)).to(person));
        animal.life().deferSocial(600);
        GameplayLog.event(animal, "pet", "owner return declined owner={} wariness={} dread={} approachChance={}", person.getUUID(), wariness, dread, chance);
        GameplayLog.event(animal, "greet", "welcome owner={} kind={} dread={} attachment={}", person.getUUID(),
                dread >= OwnerFear.REFUGE_DREAD ? "hang_back" : "aloof", dread, personality.attachment());
        return null;
    }

    /** The words of a welcome it holds back from: a pet that dreads its owner hangs back, a wary or cool one stays aloof. */
    public static String declinedWelcome(double dread) {
        return dread >= OwnerFear.REFUGE_DREAD ? "owner_welcome_hang_back" : "owner_welcome_aloof";
    }

    /**
     * The owner is already here, face to face with a guilty pet: the "owner came home" welcome is spent unplayed, armed or not yet
     * armed (the owner's return may only be noticed a few ticks after the catch), and stays off for a minute after the penance.
     */
    public void waiveWelcome() {
        if (ownerAbsence < 0) ownerAbsence = 0;
        welcomeWaivedUntil = now() + 1200;
    }

    public String ownerWelcomeClip() {
        var personality = animal.life().personality();
        if (owner() != null && SocialDisposition.ownerStance(animal, owner()) == OwnerFear.Stance.TORN) return "shy_torn";
        // A clinging pet leaps whatever its mood; a restrained one bows or nods.
        double joy = Math.max(Math.max(SocialDisposition.ramp(neglect, 20, 40),
                SocialDisposition.ramp(animal.dailyLife().affectionNeed(), 55, 80)),
                SocialDisposition.ramp(personality.attachment(), 70, 90));
        if (animal.getRandom().nextDouble() < joy) return "joy_jump";
        double manners = SocialDisposition.ramp(animal.skills().grade(Ability.GREETING), 1, 3)
                * SocialDisposition.ramp(personality.selfControl(), 45, 65);
        return animal.getRandom().nextDouble() < manners ? "bow" : "greet";
    }

    public void ownerWelcomed(UUID owner, String clip) {
        boolean joyful = clip.equals("joy_jump");
        contact(owner, true);
        animal.dailyLife().comfort(joyful ? 35 : 15);
        if (joyful) animal.life().personality().relationshipChanged(owner, 3, 0);
        else addStress(-2);
    }

    public void startYardBond(UUID owner) {
        animal.life().personality().relationshipChanged(owner, 24, 0);
        animal.skills().startWithGrade(Ability.FOOD_GUARD, 1);
        animal.skills().startWithGrade(Ability.TOILET, 1);
        GameplayLog.event(animal, "pet", "yard bond established owner={} closeness={} bowl={} toilet={}",
                owner, animal.life().personality().trust(owner), animal.skills().grade(Ability.FOOD_GUARD),
                animal.skills().grade(Ability.TOILET));
    }

    /** Ordinary presence pauses neglect. A visible return opens a separate approach window. */
    private void tickOwnerLine() {
        if (!isPet()) { ownerAbsence = 0; return; }
        if (lastContact == 0) lastContact = now();
        if (animal.tickCount % OWNER_SAMPLE == 1) {
            var person = presentOwner();
            if (person != null && seesReturningOwner(person)) {
                noteHousemates(person);
                ownerAbsence = ownerAbsence >= OWNER_ABSENCE ? -OWNER_WELCOME : Math.min(0, ownerAbsence + OWNER_SAMPLE);
            } else {
                ownerAbsence = Math.min(OWNER_ABSENCE, Math.max(0, ownerAbsence) + OWNER_SAMPLE);
            }
            if (animal.tickCount % 100 == 11 && person != null && animal.distanceToSqr(person) <= 256) {
                lastContact = now(); neglectClock = 0;
            }
        }
        if (now() - lastContact <= 72000) { searchClock = 0; return; }
        if (++neglectClock >= 2400) {
            neglectClock = 0; int before = neglect; neglect = Math.min(100, neglect + 1); addStress(2);
            if (before < 50 && neglect >= 50 && !noticeSent) {
                noticeSent = true;
                animal.life().personality().experienced(Trait.ATTACHMENT, -1, "neglect_notice");
                if (animal.level() instanceof ServerLevel level && level.getServer().getPlayerList().getPlayer(owner()) instanceof ServerPlayer sp)
                    sp.displayClientMessage(Component.translatable("pet.mcyukkuri.neglect.notice", animal.getDisplayName()), true);
            }
            if (neglect == 100 && animal.status().identity() == Identity.PET && !busy()) {
                var player = animal.level().getPlayerByUUID(owner());
                if (player == null || player.distanceToSqr(animal) > 256) {
                    Custody.release(animal, Custody.ReleaseReason.LOST_CONTACT, owner());
                    return;
                }
                contact(player.getUUID(), true);
            }
        }
        if (neglect > 0 && --searchClock <= 0) {
            searchClock = 2400 + animal.getRandom().nextInt(2400);
            if (calm()) { var clip = animal.getRandom().nextBoolean() ? YukkuriAction.LOOK_AROUND : YukkuriAction.DROOP; animal.mind().perform(clip.id(), clip.durationTicks()); animal.mind().felt(EmotionEvent.SEPARATED); Performances.play(animal, "sad.search_lost_parent", Facts.of("owner_lost")); }
        }
    }
    /** Called by WildEvents.abandon before the owner is cleared. A worn badge stays on but its registry entry is void. */
    public void abandonedBy(UUID former) {
        conscience.forgetOwner();
        animal.life().personality().experienced(Trait.ATTACHMENT, -1, "abandoned");
        townRoots = true;
        care.ownerChanged(null);
        formerOwner = former; abandonedAt = now(); abandonedGrade = grade.id(); dropPos = animal.blockPosition().asLong(); abandonStage = 0; searchClock = 0;
        nextVigilCheck = 0;
        vigilOffers.clear();
        voidBadge = grade != BadgeGrade.NONE;
        waits = animal.life().personality().temperament().is(Gate.WAITS_FOR_OWNER) || !animal.family().adult();
        neglect = 0; neglectClock = 0; ownerAbsence = 0; noticeSent = false;
    }
    /** HumanCommerce.assign: any new owner ends the abandoned state. The former owner returning gets one tremble then joy, and the registry entry is honoured again; trust is left as it is. */
    public void newOwner(UUID owner) {
        VillageStrays.forget(animal);
        animal.outing().forget();
        care.ownerChanged(owner);
        lastContact = now(); neglect = 0; neglectClock = 0; ownerAbsence = 0; noticeSent = false;
        animal.mind().feeling().resolve(EmotionEvent.SEPARATED); // an owner again: the longing for one ends
        if (formerOwner != null) {
            boolean same = formerOwner.equals(owner);
            formerOwner = null; abandonStage = 0; endVigil();
            if (same) { voidBadge = false; animal.life().wakeForService(); animal.playAction("tremble"); joyDelay = 30; }
        }
        PetPrivileges.note(animal);
    }
    /** End NPC control while voiding any badge registration (a stray cannot hold a valid badge). */
    public void ownerReleased(UUID former) {
        conscience.forgetOwner();
        animal.outing().forget();
        townRoots = true;
        care.ownerChanged(null);
        if (grade != BadgeGrade.NONE) voidBadge = true;
        care.walk().tick(); // no owner/lead: clear only the transient walking position
        if (care.requests().pending() != null) care.requests().tick();
        unlock(null);
        if (director != null) direct(null);
        lastContact = now(); neglect = 0; neglectClock = 0; searchClock = 0;
        ownerAbsence = 0; noticeSent = false; joyDelay = 0;
    }
    public void lostContact() {
        conscience.forgetOwner();
        townRoots = true;
        care.ownerChanged(null);
        if (grade != BadgeGrade.NONE) voidBadge = true;
        neglect = 0; neglectClock = 0; searchClock = 0; ownerAbsence = 0; noticeSent = false;
        animal.mind().felt(EmotionEvent.SEPARATED);
        Performances.play(animal, "sad.owner_abandoned", Facts.of("owner_lost"));
    }
    private void tickAbandoned() {
        if (joyDelay > 0 && --joyDelay == 0) {
            var owner = presentOwner();
            if (calm() && owner != null && Senses.sees(animal, owner) && animal.playAction("joy_jump")) {
                Performances.play(animal, "joy.owner_reunion", Facts.of("owner_reunion").to(owner));
            }
        }
        if (!vigilOffers.isEmpty() && !waitingAfterAbandonment()) vigilOffers.clear();
        if (!townRoots || !abandoned() || now() - abandonedAt < 240 || !calm()) return;
        if (abandonStage == 0) {
            abandonStage = 1;
            if (!waits && !animal.life().personality().temperament().is(Gate.WARM)) { animal.playAction("proud"); Performances.play(animal, "joy.independent_joy", Facts.of("")); }
        }
    }

    /**
     * The return to the drop-off site and the watch there, one offer of the pet's own chooser while the pet has no more pressing work.
     * The offer is a read; {@code begin} sets the next check time first (so a refused or finished vigil is not re-offered at once) and
     * either walks back to the site or pleads where it stands.
     */
    public static final class VigilGoal extends DriveGoal {
        private static final double VIGIL_WANT = 40;
        private final YukkuriEntity animal;
        private BlockPos destination;
        private boolean pleaded;
        private final GoTo.Travel travel = new GoTo.Travel();

        public VigilGoal(YukkuriEntity animal) {
            super(animal);
            this.animal = animal;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        private boolean keepsVigil() {
            var pet = animal.pet();
            return pet.townRoots && pet.waitingAfterAbandonment() && pet.now() - pet.abandonedAt >= 240 && pet.calm()
                    && !animal.isLeashed() && !animal.life().usingFoundCover() && animal.level().isDay()
                    && !animal.status().reactions().threat().responding() && !WeatherReaction.rainAt(animal, animal.blockPosition());
        }

        @Override protected boolean eligible() {
            var held = animal.drive().held();
            return (held != null && held.executor() == this || animal.pet().now() >= animal.pet().nextVigilCheck)
                    && keepsVigil() && !animal.duty().claimed();
        }

        @Override protected List<Desire> wants() {
            var held = animal.drive().held();
            if (held != null && held.executor() == this) return List.of(held.desire());
            var site = animal.pet().abandonmentSite();
            return List.of(Desire.offer("pet", "vigil", site, VIGIL_WANT, Math.sqrt(animal.blockPosition().distSqr(site)), Tier.ORDINARY,
                    () -> List.of(animal.pet().abandonedAt), () -> "site=" + site));
        }

        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
            var pet = animal.pet();
            pet.nextVigilCheck = pet.now() + (animal.family().adult() ? 500 : 250) + animal.getRandom().nextInt(300);
            var drop = pet.abandonmentSite();
            pleaded = false;
            if (animal.blockPosition().distSqr(drop) > 36 && animal.life().dryStand(drop) && !WeatherReaction.rainAt(animal, drop)) {
                destination = drop;
                var result = travel.tick("pet_vigil", animal, Vec3.atBottomCenterOf(drop), .6,
                        () -> animal.blockPosition().distSqr(drop) <= 36);
                if (result != IntentRunner.Result.EXHAUSTED && result != IntentRunner.Result.LOST) {
                    GameplayLog.event(animal, "pet", "vigil return started site={}", destination);
                    return true;
                }
                destination = null;
                return false;
            }
            animal.mind().felt(EmotionEvent.SEPARATED);
            Performances.play(animal, "sad.child_lost_plea", Facts.of("owner_lost"));
            pleaded = true;
            return true;
        }

        @Override public ExecutorGate.Step advance() {
            if (pleaded) return ExecutorGate.Step.DONE;
            if (!keepsVigil() || !animal.level().hasChunkAt(destination) || WeatherReaction.rainAt(animal, destination))
                return ExecutorGate.Step.DONE;
            var result = travel.tick("pet_vigil", animal, Vec3.atBottomCenterOf(destination), .6,
                    () -> animal.blockPosition().distSqr(destination) <= 36);
            return result == IntentRunner.Result.RUNNING ? ExecutorGate.Step.RUNNING : ExecutorGate.Step.DONE;
        }

        @Override public void end(String reason) {
            if (destination != null) {
                travel.stop();
                SurfaceApproach.stopWalking(animal);
                GameplayLog.event(animal, "pet", "vigil return released site={} day={} rain={}", destination,
                        animal.level().isDay(), animal.level().isRaining());
            }
            destination = null;
            pleaded = false;
        }
    }

    /**
     * A pet wrapped up with something it has to get rid of looks for its owner (docs/features/care-and-life.md, 裹久了便秘): it walks to
     * where it sees the owner, or last saw it, and asks there (PetRequests).
     */
    public static final class SeekOwnerGoal extends DriveGoal {
        private static final double NEAR = 2.5;
        private final YukkuriEntity animal;
        private final GoTo.Travel travel = new GoTo.Travel();

        public SeekOwnerGoal(YukkuriEntity animal) {
            super(animal);
            this.animal = animal;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        private boolean coatAsking() {
            return animal.pet().isPet() && animal.pet().care().raincoatBirthAsking() && !animal.isPanicking()
                    && !animal.operations().active() && !animal.family().laboring() && !animal.life().isSleeping()
                    && !animal.isLeashed() && !animal.duty().claimed();
        }

        private boolean calls() {
            return coatAsking() || animal.pet().isPet() && animal.pet().care().swaddled() && animal.life().wrapAsking() && animal.pet().calm()
                    && !animal.life().isSleeping() && !animal.isLeashed() && !animal.duty().claimed();
        }

        private Vec3 ownerAt() {
            var seen = animal.pet().ownerSeen();
            return seen != null && animal.position().distanceToSqr(seen) > NEAR * NEAR ? seen : null;
        }

        @Override protected boolean eligible() { return calls() && ownerAt() != null; }

        @Override protected List<Desire> wants() {
            var at = ownerAt();
            if (at == null) return List.of();
            var held = animal.drive().held();
            if (held != null && held.executor() == this) return List.of(held.desire());
            var cell = BlockPos.containing(at);
            return List.of(Desire.offer("pet", "seek_owner", cell, coatAsking() ? 72 : 62, Math.sqrt(animal.position().distanceToSqr(at)), Tier.ORDINARY,
                    () -> List.of(cell), () -> "owner_at=" + cell));
        }

        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
            var at = ownerAt();
            if (at == null || !travel.admits(animal, at)) return false;
            GameplayLog.event(animal, "pet", "wrap seek owner at={}", GameplayLog.at(at));
            return true;
        }

        @Override public ExecutorGate.Step advance() {
            animal.pet().observeOwner();
            var at = ownerAt();
            if (!calls() || at == null) return ExecutorGate.Step.DONE;
            var result = travel.tick("pet_seek_owner", animal, at, .8, () -> animal.position().distanceToSqr(at) <= NEAR * NEAR);
            if (result == IntentRunner.Result.RUNNING) return ExecutorGate.Step.RUNNING;
            // At the last place with nobody to be seen there, or no way to it: wait until the owner is seen again.
            animal.pet().clearOwnerSeen();
            return ExecutorGate.Step.DONE;
        }

        @Override public void end(String reason) { travel.stop(); }
    }

    /** Where a stray steps away to after its badge was taken, or a pet bolts after a grip release, or chases a departing former owner. */
    private Vec3 stepStand;
    private double stepSpeed;
    private long stepUntil;
    private UUID chaseOwner;
    private long chaseUntil;
    private Vec3 ownerSeen;
    private OwnerHandReaction.Beat abandonBeat;
    private UUID abandonFormer;
    private long gripReleaseUntil;

    void stepAway(Vec3 stand, double speed, long until) { stepStand = stand; stepSpeed = speed; stepUntil = until; }

    /** Records how long the pet's own release-after-grip reaction holds so a parent's comfort waits to follow it. */
    public void recordGripRelease(int ticks) {
        if (ticks > 0) gripReleaseUntil = Math.max(gripReleaseUntil, now() + ticks);
    }

    /** True while the pet is still playing its release-after-grip reaction or bolting away from the hand. */
    public boolean recoveringFromGrip() { return now() < gripReleaseUntil || steppingAway(); }

    boolean steppingAway() {
        return stepStand != null && now() < stepUntil && animal.hurtTime == 0 && !animal.isPanicking();
    }

    public void stepAwayFrom(LivingEntity from, double distance, double speed, int ticks) {
        if (animal.level().isClientSide || from == null) return;
        Vec3 away = animal.position().subtract(from.position()).multiply(1, 0, 1);
        if (away.lengthSqr() < 1e-4) away = new Vec3(animal.getRandom().nextDouble() - 0.5, 0, animal.getRandom().nextDouble() - 0.5);
        Vec3 target = animal.position().add(away.normalize().scale(distance));
        stepAway(target, speed, animal.level().getGameTime() + ticks);
    }

    public void recordAbandonBeat(UUID former, OwnerHandReaction.Beat beat) {
        abandonFormer = former;
        abandonBeat = beat;
    }

    public OwnerHandReaction.Beat abandonBeat(UUID former) {
        return former != null && former.equals(abandonFormer) ? abandonBeat : null;
    }

    public void chaseFormerOwner(UUID owner, long until) {
        if (animal.level().isClientSide || owner == null) return;
        chaseOwner = owner;
        chaseUntil = until;
    }

    /** The stray's step away (or a grip-released pet's bolt, or an abandoned pet's chase), walked in the body's own deciding pass. */
    public static final class StepAwayGoal extends DriveGoal {
        private final YukkuriEntity animal;
        private final GoTo.Travel travel = new GoTo.Travel();

        public StepAwayGoal(YukkuriEntity animal) {
            super(animal);
            this.animal = animal;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        private boolean pendingStep() {
            return animal.pet().steppingAway();
        }

        private Player chasingTarget() {
            var pet = animal.pet();
            if (pet.chaseOwner == null || animal.level().getGameTime() >= pet.chaseUntil || animal.hurtTime > 0 || animal.isPanicking()) return null;
            var player = animal.level().getPlayerByUUID(pet.chaseOwner);
            if (player == null || !player.isAlive() || player.isSpectator()) return null;
            double distSq = animal.distanceToSqr(player);
            return distSq > 1.8 * 1.8 && distSq < 18 * 18 ? player : null;
        }

        @Override protected boolean eligible() { return pendingStep() || chasingTarget() != null; }

        @Override protected List<Desire> wants() {
            var pet = animal.pet();
            if (pendingStep()) {
                var stand = pet.stepStand;
                return List.of(Desire.offer("pet", "step_away", BlockPos.containing(stand), 45, 0, Tier.ORDINARY,
                        () -> List.of(pet.stepUntil), () -> "stand=" + stand));
            }
            var target = chasingTarget();
            if (target == null) return List.of();
            return List.of(Desire.offer("pet", "abandon_chase", target.blockPosition(), 68, 0, Tier.ORDINARY,
                    () -> List.of(pet.chaseUntil), () -> "owner=" + target.getUUID()));
        }

        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
            if (pendingStep()) return travel.admits(animal, animal.pet().stepStand);
            var target = chasingTarget();
            return target != null && travel.admits(animal, target.position());
        }

        @Override public ExecutorGate.Step advance() {
            var pet = animal.pet();
            if (pendingStep()) {
                var stand = pet.stepStand;
                var result = travel.tick("pet_step_away", animal, stand, pet.stepSpeed, () -> SurfaceApproach.arrived(animal, stand));
                return result == IntentRunner.Result.RUNNING ? ExecutorGate.Step.RUNNING : ExecutorGate.Step.DONE;
            }
            var target = chasingTarget();
            if (target == null) return ExecutorGate.Step.DONE;
            Vec3 pos = target.position();
            var result = travel.tick("pet_abandon_chase", animal, pos, 0.9,
                    () -> animal.distanceToSqr(target) <= 1.8 * 1.8 || animal.distanceToSqr(target) >= 18 * 18);
            return result == IntentRunner.Result.RUNNING ? ExecutorGate.Step.RUNNING : ExecutorGate.Step.DONE;
        }

        @Override public void end(String reason) {
            travel.stop();
            var pet = animal.pet();
            pet.stepStand = null;
            if (animal.level().getGameTime() >= pet.chaseUntil || chasingTarget() == null) {
                pet.chaseOwner = null;
                pet.chaseUntil = 0;
            }
        }
    }

    // sessions
    public boolean busy() { return lockKind != null; }
    public String busyWith() { return lockKind == null ? "" : lockKind; }
    public UUID lockedBy() { return lockedBy; }
    public boolean lock(String kind, UUID by) {
        if (busy() || kind == null || kind.isEmpty()) return false;
        animal.interrupt(Interrupt.PET_LOCK);
        lockKind = kind; lockedBy = by; lockGone = 0; animal.setPersistenceRequired(); care.released(); return true;
    }
    public void unlock(String kind) {
        if (lockKind == null || kind != null && !kind.equals(lockKind)) return;
        lockKind = null; lockedBy = null; lockGone = 0;
        if (director != null) { var d = director; director = null; d.stop(animal); }
        animal.getNavigation().stop();
    }
    public void direct(Director d) { if (director != null && director != d) director.stop(animal); director = d; }
    public Director director() { return director; }
    /** Safety gate shared by every owner-side flow. */
    public boolean readyFor(Player p) { return near(p) && settledFor(p); }
    /** {@link #readyFor}, wherever the owner stands. */
    public boolean settledFor(Player p) {
        return owned(p) && !busy() && !animal.inert() && !animal.isPassenger() && !animal.isPanicking()
                && !animal.isCommandPlaying() && !animal.operations().active() && !animal.life().hasUrgentNeed()
                && animal.life().mealTicks() == 0 && !animal.life().isSleeping() && animal.hurtTime == 0
                && animal.life().toiletPressure() < 80 && animal.life().hygiene() >= 30;
    }

    // social
    private UUID faceAt;
    private int faceTicks;
    /** Nothing that a badge performance may interrupt: sleep, meals, sessions, panic, family or daily tasks, command actions. */
    public boolean calm() {
        return !busy() && animal.isAlive() && !animal.inert() && !animal.isPassenger() && !animal.isPanicking() && !animal.isCommandPlaying()
                && !animal.operations().active() && !animal.life().isSleeping() && !animal.life().hasUrgentNeed() && animal.life().mealTicks() == 0
                && !animal.dailyLife().active() && !animal.groupInteraction().active() && !animal.playLife().active() && animal.hurtTime == 0
                && !animal.family().active();
    }
    private void face(YukkuriEntity peer, int ticks) { faceAt = peer.getUUID(); faceTicks = ticks; animal.getLookControl().setLookAt(peer, 30, 30); }
    /** A look toward a peer that costs nothing and takes no control (tier 0 of the badge budget). */
    public void glanceAt(YukkuriEntity peer, int ticks) { face(peer, ticks); }
    private void tickPerformance() {
        if (faceTicks > 0) {
            faceTicks--;
            if (((ServerLevel)animal.level()).getEntity(faceAt) instanceof YukkuriEntity y) {
                animal.getLookControl().setLookAt(y.getX(), y.getEyeY(), y.getZ(), 30, 30);
                if (animal.getNavigation().isDone() && !animal.isPassenger() && animal.motor().current() == null)
                    Motor.face(animal, Mth.approachDegrees(animal.getYRot(), SurfaceApproach.yaw(animal.position(), y.position()),
                            (float) BodyAbility.of(animal).turnRate()));
            }
        }
        if (animal.tickCount % 40 == 7) BadgeSocial.scan(animal);
    }

    /** Passively refreshes the last seen owner position outside read-only goal selection. */
    void observeOwner() {
        var owner = presentOwner();
        if (owner == null) ownerSeen = null;
        else if (Senses.sees(animal, owner)) ownerSeen = owner.position();
    }
    Vec3 ownerSeen() { return ownerSeen; }
    void clearOwnerSeen() { ownerSeen = null; }

    public void tick() {
        if (animal.level().isClientSide) return;
        // Run after all entity/NeoForge data has loaded, before ownership-dependent routines.
        if (animal.tickCount == 1) PetPrivileges.note(animal);
        if (townRoots && animal.tickCount % 100 == 1) VillageStrays.observe(animal);
        if (cooldown > 0) cooldown--;
        if (animal.tickCount % OWNER_SAMPLE == 0) observeOwner();
        lessons.tick(); care.tick(); tickPerformance(); tickOwnerLine(); tickAbandoned();
        conscience.wheelWait().expireCheck();
        discovery.tick(animal);
        if (animal.tickCount % 5 == 0) conscience.tickAct();
        if (animal.tickCount % 20 == 0) {
            var records = PetPrivileges.get((ServerLevel) animal.level()).conduct().cases(animal.getUUID());
            for (var entry : records) if (entry.judged(animal.getUUID()) && learnedDiscoveries.add(entry.brood))
                conscience.broodDiscovered(entry.parents.stream().filter(p -> p.id().equals(animal.getUUID())).findFirst().orElseThrow().owner());
            conscience.react();
        }
        if (++dayClock >= 24000) {
            dayClock = 0;
            permits.values().removeIf(until -> until < now());
        }
        if (lockKind != null) {
            boolean present = lockedBy == null || animal.level().getPlayerByUUID(lockedBy) != null
                    || ((ServerLevel)animal.level()).getEntity(lockedBy) != null;
            if (present) lockGone = 0; else if (++lockGone > 200) unlock(null);
        }
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("Grade", grade.id()); tag.putBoolean("Worn", worn); tag.putLong("IssuedAt", issuedAt); tag.putInt("Source", source);
        tag.putInt("Neglect", neglect); tag.putLong("LastContact", lastContact); tag.putBoolean("NoticeSent", noticeSent);
        tag.putBoolean("VoidBadge", voidBadge); tag.putLong("AbandonedAt", abandonedAt); tag.putInt("AbandonedGrade", abandonedGrade); tag.putLong("DropPos", dropPos);
        tag.putBoolean("Waits", waits); tag.putInt("AbandonStage", abandonStage); if (formerOwner != null) tag.putUUID("FormerOwner", formerOwner);
        if (!vigilOffers.isEmpty()) {
            var answers = new ListTag();
            vigilOffers.snapshot().forEach((site, evidence) -> {
                var answer = new CompoundTag();
                answer.putString("Dimension", site.dimension()); answer.putLong("Pos", site.position());
                answer.putDouble("Need", evidence.need()); answer.putDouble("Bond", evidence.bond());
                answers.add(answer);
            });
            tag.put("VigilAnswers", answers);
        }
        tag.putBoolean("TownRoots", townRoots);
        tag.putInt("Obedience", obedienceShift);
        var learned = new ListTag();
        for (var brood : learnedDiscoveries) learned.add(NbtUtils.createUUID(brood));
        tag.put("LearnedDiscoveries", learned);
        if (housematesKeeper != null) {
            tag.putUUID("HousematesKeeper", housematesKeeper);
            var known = new ListTag();
            for (var id : housemates) known.add(NbtUtils.createUUID(id));
            tag.put("Housemates", known);
        }
        tag.put("Conscience", conscience.save());
        tag.putInt("Cooldown", cooldown); tag.putInt("LessonsToday",
                lessons.today()); tag.putInt("LessonDayClock", lessons.dayClock());
        if (serial != null) tag.putUUID("Serial", serial); if (issuer != null) tag.putUUID("Issuer", issuer);
        var list = new ListTag(); for (var r : history) list.add(r.save()); tag.put("History", list);
        var permitList = new ListTag();
        permits.forEach((id, until) -> { var e = new CompoundTag(); e.putUUID("Partner", id); e.putLong("Until", until); permitList.add(e); });
        tag.put("Permits", permitList); tag.put("BadgeLedger", ledger.save()); tag.put("Care", care.save()); return tag;
    }
    public void load(CompoundTag tag) {
        discovery = new Discovery();
        learnedDiscoveries.clear();
        for (var brood : tag.getList("LearnedDiscoveries", 11)) learnedDiscoveries.add(NbtUtils.loadUUID(brood));
        housematesKeeper = tag.hasUUID("HousematesKeeper") ? tag.getUUID("HousematesKeeper") : null;
        housemates.clear();
        for (var id : tag.getList("Housemates", 11)) housemates.add(NbtUtils.loadUUID(id));
        grade = BadgeGrade.of(tag.getInt("Grade")); worn = !tag.contains("Worn") || tag.getBoolean("Worn");
        issuedAt = tag.getLong("IssuedAt"); source = Math.clamp(tag.getInt("Source"), 0, ExamSession.CERTIFY);
        cooldown = Math.clamp(tag.getInt("Cooldown"), 0, 72000);
        lessons.restore(tag.getInt("LessonsToday"), tag.getInt("LessonDayClock"));
        care.load(tag.getCompound("Care"));
        serial = tag.hasUUID("Serial") ? tag.getUUID("Serial") : null; issuer = tag.hasUUID("Issuer") ? tag.getUUID("Issuer") : null;
        history.clear(); for (var e : tag.getList("History", 10)) { history.add(ExamRecord.load((CompoundTag)e)); }
        while (history.size() > 16) history.remove(0);
        permits.clear(); for (var e : tag.getList("Permits", 10)) { var c = (CompoundTag)e; if (c.hasUUID("Partner")) permits.put(c.getUUID("Partner"), c.getLong("Until")); }
        neglect = Math.clamp(tag.getInt("Neglect"), 0, 100); lastContact = tag.getLong("LastContact"); noticeSent = tag.getBoolean("NoticeSent"); ownerAbsence = 0;
        voidBadge = tag.getBoolean("VoidBadge"); abandonedAt = tag.getLong("AbandonedAt"); abandonedGrade = BadgeGrade.of(tag.getInt("AbandonedGrade")).id(); dropPos = tag.getLong("DropPos");
        waits = tag.getBoolean("Waits"); abandonStage = tag.getInt("AbandonStage"); formerOwner = tag.hasUUID("FormerOwner") ? tag.getUUID("FormerOwner") : null;
        nextVigilCheck = 0;
        vigilOffers.clear();
        for (var raw : tag.getList("VigilAnswers", 10)) {
            var answer = (CompoundTag) raw;
            vigilOffers.answer(new VigilOffers.Site(answer.getString("Dimension"), answer.getLong("Pos")),
                    new VigilOffers.Evidence(answer.getDouble("Need"), answer.getDouble("Bond")));
        }
        townRoots = tag.contains("TownRoots") ? tag.getBoolean("TownRoots") : formerOwner != null;
        obedienceShift = RulesMath.capShift(tag.getInt("Obedience"));
        conscience.load(tag.getCompound("Conscience"));
        ledger.load(tag.getCompound("BadgeLedger"));
        lockKind = null; lockedBy = null; director = null; lockGone = 0;
    }
    public static final class SessionGoal extends Goal {
        private final YukkuriEntity animal;
        public SessionGoal(YukkuriEntity animal) { this.animal = animal; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override public boolean canUse() { return animal.pet().busy(); }
        @Override public boolean canContinueToUse() { return canUse(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() {
            var pet = animal.pet();
            if (pet.director() != null) { pet.director().tick(animal); return; }
            animal.getNavigation().stop();
            if (pet.lockedBy() != null) { var p = animal.level().getPlayerByUUID(pet.lockedBy()); if (p != null) animal.getLookControl().setLookAt(p, 25, 25); }
        }
    }
}
