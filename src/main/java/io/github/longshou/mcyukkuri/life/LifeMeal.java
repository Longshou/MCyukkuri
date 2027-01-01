package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.dialogue.ReactionSpeech;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.pet.rules.HouseRule;

import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.pet.PetAftermath;
import io.github.longshou.mcyukkuri.pet.PetRequests;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath.Feedback;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.Sweetness;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.life.Taste.Verdict;
import io.github.longshou.mcyukkuri.body.BodyEffects;
import io.github.longshou.mcyukkuri.body.BodyFood;
import io.github.longshou.mcyukkuri.body.CorpseFood;
import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import net.minecraft.server.level.ServerLevel;
import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.settlement.ForageChoice;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.family.FamilyFeedingContact;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.human.PicnicFood;
import io.github.longshou.mcyukkuri.life.PlacedDollEntity;
import io.github.longshou.mcyukkuri.motor.Braid;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.MouthGates;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.settlement.PileTheft;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.pet.exam.ExamSession;
import io.github.longshou.mcyukkuri.social.EcologyPresentation;
import io.github.longshou.mcyukkuri.social.Keepsakes;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.pet.social.BadgeSocial;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;

/** Delegated life state; persistence stays in the original YukkuriLife compound. */
final class LifeMeal {
    private final YukkuriLife o;
    LifeMeal(YukkuriLife o) { this.o = o; }

    /** Project design: one portion of droppings soils the eater this much hygiene (its nutrition is in the food table). */
    static final float PIT_MEAL_DIRT = 8;
    private int mealTicks;
    private record TuftMeal(MealRoute route, MealRoute.Serving source, long start, UUID breachOwner) {}
    private TuftMeal tuftMeal;
    private BlockPos tuftReleaseRefusedAt;
    /** The take-food beat ends when chewing or spitting begins. */
    static final int TAKE_TICKS = 10, SWALLOW_TICKS = 10;
    private static final int SWALLOW_TICK = 45, SLOW_SWALLOW_TICK = 65;
    /** Longest extra chewing of a cowed pet's ordinary meal ({@link EmotionCourse#chewDrag()}). */
    private static final int MAX_CHEW_EXTRA = 40;
    /** How far a knocked-out mouthful can still be dropped back onto the remains it was bitten from, mouth to remains box. */
    private static final double BITE_RETURN_REACH = 2.5;
    /** Extra chewing ticks decided once when this meal began and saved with it, so the swallow tick cannot move mid-meal. */
    private int chewExtra;
    /** Poll every three ticks so a brief hop can end while the serving is still held. */
    private static final int MEAL_SIGHT_INTERVAL = 3;
    private Verdict mealVerdict = Verdict.PLAIN;
    private Vec3 refusedSpitAt;
    private final LinkedHashMap<Item, Long> complaints = new LinkedHashMap<>();
    private static final int COMPLAINT_TICKS = 2400;
    // A good meal keeps the feeder familiar through a short break in contact.
    private static final int RECENT_FEED_TICKS = 2400;
    private UUID feeder, lastFeeder;
    private long lastFedAt;
    private boolean sharedMeal, shareTried, preparedMeal, bowlMeal;
    private boolean waitedForTreat;
    /** The serving answered a demand at handoff, even if that request ends before the swallow. */
    private boolean offeredForDemand;
    private Ability sweetFeedback;
    private record CropWarning(UUID guard, int yieldAt) {}
    private CropWarning cropWarning;
    private boolean ranOffWithMouthful;
    private int dollOfferTicks;
    private PlacedDollEntity dollOfferTarget;
    private boolean dollOfferDone;
    /** Nutrition above which it wants no more food: the bite that takes it past this leaves it full. */
    static final float FULL = 75;
    /** This meal left it full and it lets itself melt in contentment after the swallow (meal_content); transient, like the clock below. */
    private boolean content;
    /** A raider that swallowed stolen food: it savours it smugly (meal_bandit), never with the soft melting contentment. */
    private boolean gloating;
    /** Transient swallow state: who gave this serving (for sulking away from them), and whether post-swallow joy_hop is skipped. */
    private UUID swallowGiver;
    private boolean swallowSpicy, swallowSkipHop;
    /** The face this individual melts with and the one it stands up with (see {@link #sated}); null when this meal shows no melt face. */
    private String meltFace, meltTail;
    /** A composed adult never melts, but its meal finish keeps a restrained face instead of the ordinary finish that ends on a broad smile. */
    private String finishFace;
    /** The stand-up beat after the melt: one second of the face it leaves the melt with (project design, no clip authors it). */
    private static final int MELT_TAIL_TICKS = 20;
    /** No contented melt before this tick: a moment after a filling meal, not a habit. */
    private long contentAfter;
    /** Routine unliked grass bites counted per body so swallow performances play now and then instead of every bite. */
    private int grazeSwallowCount;
    private MouthOccupancy occupancy() { return o.entity().component(YukkuriComponents.MOUTH); }
    ItemStack mouth() { return occupancy().stack(Purpose.MEAL); }
    BodyFood.Bite mouthBodyFood() { return occupancy().bite(); }

    boolean hasMouthFood() { return occupancy().purpose() == Purpose.MEAL; }

    /** A blocked release keeps the item in its mouth but gives movement back to competing needs. */
    int mealTicks() { return playingTuftMeal() ? Math.max(1, mealTicks) : refusedSpitAt == null ? mealTicks : 0; }

    boolean playingTuftMeal() { return tuftMeal != null && tuftReleaseRefusedAt == null; }
    boolean braidHasFood() { return tuftMeal != null && mealTicks == 0 && hasMouthFood(); }
    String braidClip() { return playingTuftMeal() ? tuftMeal.route().id() : ""; }
    long braidStart() { return tuftMeal.start(); }
    BlockPos braidMealBin() { return playingTuftMeal() ? tuftMeal.source().bin() : null; }

    boolean beginTuftMeal(MealRoute route, MealRoute.Serving source, UUID breachOwner) {
        var body = o.entity();
        if (tuftMeal != null || !body.onGround() || body.motor().current() != null || !canEat()
                || !Braid.mouthFree(body) || Braid.use(body) != Braid.Use.FREE || !route.reaches(body, source.contact().get())) return false;
        o.beginConsumption();
        SurfaceApproach.halt(body);
        tuftMeal = new TuftMeal(route, source, o.level().getGameTime(), breachOwner);
        return true;
    }

    /** The source is checked and debited at the tuft, and the mouth clock begins at its own contact marker. */
    private boolean tickTuftMeal() {
        if (tuftMeal == null) return true;
        var body = o.entity();
        if (tuftReleaseRefusedAt != null) {
            if (!body.blockPosition().equals(tuftReleaseRefusedAt)) releaseForInterrupt();
            return false;
        }
        var route = tuftMeal.route();
        var source = tuftMeal.source();
        var clip = route.clip();
        long tick = o.level().getGameTime() - tuftMeal.start();
        if (mealTicks == 0 && (!ContactGeometry.braided(body) || !body.onGround() || body.isPassenger() || body.motor().current() != null
                || body.distanceToSqr(route.stand()) > .12 * .12)) {
            if (releaseForInterrupt()) clearTransfer();
            return false;
        }
        if (tick == clip.ticks("pick")) {
            if (!route.reaches(body, source.contact().get()) || Braid.use(body) != Braid.Use.FREE
                    || !source.transfer().hand(one -> canStartSolid(one) && !refuseAtReach(one, null) && occupancy().acquireMeal(one))) {
                GameplayLog.event(body, "meal", "braid pickup refused clip={} contact={}", route.id(), source.contact().get());
                tuftMeal = null;
            }
        } else if (tick == clip.ticks("mouth")) {
            startItemMeal(mouth(), null, false, verdict(mouth(), null));
            if (body.pet().ownedBy(tuftMeal.breachOwner())) body.pet().conscience().breach(HouseRule.NO_EATING_UNASKED);
            if (source.bowl()) bowlMeal();
            GameplayLog.event(body, "meal", "braid handover item={} clip={} tick={}", mouth().getItem(), route.id(), tick);
            return false;
        } else if (tick >= clip.length()) {
            tuftMeal = null;
        }
        return mealTicks > 0;
    }

    boolean fedBy(UUID actor) {
        if (actor.equals(feeder) && mealVerdict != Verdict.REFUSE && kindnessFood(mouth())) return true;
        return actor.equals(lastFeeder) && o.level().getGameTime() - lastFedAt < RECENT_FEED_TICKS
                && o.personality().fear(actor) < BondLevels.AFFECTION_FEAR_LIMIT;
    }

    /** Grief and fright spoil the appetite for a while (mind/EmotionCourse); real hunger below the urgent line still eats. */
    boolean needsFood() {
        return o.nutrition() <= Math.max(30, FULL - (o.entity().life().wrapStuck() ? 20 : 0) - o.entity().mind().feeling().appetiteLoss())
                && !hasMouthFood() && mealTicks == 0;
    }

    boolean edible(ItemStack food){
        var e = o.entity();
        if (food.isEmpty() || Consumables.oral(food)) return false;
        if (Consumables.kind(food) == Consumables.Kind.SPICY) return true;
        if (e.getVariant().isPredator() && !InfantFood.preyBite(food).isEmpty()) return true;
        if (food.is(ModItems.WASTE.get()))
            return e.settlement().duties().pit().eatsWaste()
                    || e.life().nutrition() < Toxins.STARVING && e.forage().desperateForWaste();
        if (food.is(ModItems.FOOD_SCRAP.get())) return e.profile().houseBody();
        var entry = FoodTable.entry(food, e);
        if (entry.toxinDose() > 0) return o.nutrition() < Toxins.STARVING;
        if (e.profile().diet().eats(food)) return true;
        if (food.is(YukkuriEntity.FOOD) && e.profile().diet().plants()) return true;
        return switch (entry.diet()) {
            case PLANT -> e.profile().diet().plants() && FoodTable.recognized(food);
            case ANY -> FoodTable.recognized(food);
            case WATER, MEAT, SCRAP, WASTE -> false;
        };
    }

    boolean acceptsFood(ItemStack food){return edible(food);}

    /** A 嗯嗯奴隶 has the lowest palate of any identity (taste 0): it refuses nothing it can eat and grass is no bitterness to it. */
    private int tasteFor(UUID giver) {
        if (o.entity().settlement().duties().pit().eatsWaste()) return 0;
        var pet = o.entity().pet();
        int spoilShift = pet.isPet() ? io.github.longshou.mcyukkuri.pet.SpoilSteps.tasteShift(
                o.personality().friendliness(), o.personality().selfControl(), pet.obedience(), o.pickiness()) : 0;
        return Taste.effective(Math.min(100, o.pickiness() + spoilShift), SocialDisposition.selfEsteem(o.entity()), o.personality().trust(giver));
    }

    private Verdict verdict(ItemStack food, UUID giver) {
        var eater = o.entity();
        if (eater.profile().dangerToYukkuri() || eater.family().needsMash()
                || !(eater.family().adult() || eater.family().subadult()) || InfantFood.isMash(food)
                || Consumables.kind(food) == Consumables.Kind.SPICY) return Verdict.PLAIN;
        return Taste.judge(tasteFor(giver), FoodTaste.grade(food, eater), o.nutrition());
    }

    boolean seeksFood(ItemStack food) {
        return seeksFood(food, null);
    }

    boolean seeksFood(ItemStack food, UUID giver) {
        return acceptsFood(food) && verdict(food, giver) != Verdict.REFUSE;
    }

    /** Automatic offers only show the complaint at contact, once per item type in the refusal window. */
    boolean refuseAtReach(ItemStack food, UUID giver) {
        if (verdict(food, giver) != Verdict.REFUSE) return false;
        Item item = food.getItem();
        if (showComplaint(item)) {
            GameplayLog.event(o.entity(), "meal", "food_complain item={} grade={} verdict=REFUSE nutrition={} pickiness={} taste={} giver={}",
                    item, FoodTaste.grade(food).id(), o.nutrition(), o.pickiness(), tasteFor(giver), giver);
        }
        return true;
    }

    /** Read-only: this body would refuse the serving and has not complained about its kind within the refusal window. */
    boolean complaintDue(ItemStack food) {
        return verdict(food, null) == Verdict.REFUSE && o.level().getGameTime() >= complaints.getOrDefault(food.getItem(), 0L);
    }

    /** Item kinds this free body has already looked over (unsaved, a reload repeats one short pause). */
    private final LinkedHashSet<Item> inspected = new LinkedHashSet<>();
    private static final int INSPECTED_KINDS = 16;
    private Item inspecting;
    private int inspectTicks;

    /** True while this body is already paused beside {@code food} looking it over, so a slight push does not send it walking away. */
    boolean inspecting(ItemEntity food) {
        return inspecting != null && inspecting == food.getItem().getItem() && o.entity().distanceToSqr(food) <= 1.0;
    }

    /**
     * A free individual (stray or wild) at a ground portion of a kind it has not yet looked over pauses, looking at it, for
     * 8..80 ticks (timid ones longer, clever ones shorter), then eats normally. A body below nutrition 30 skips it. The kind is
     * remembered only when the pause ends, so an interruption cannot loop, and nothing here ever blocks the meal for good.
     */
    boolean inspectsStrangeFood(ItemEntity food, boolean faceFood) {
        Item kind = food.getItem().getItem();
        if (!o.entity().status().identity().free() || o.nutrition() < FoodOrder.NO_INSPECTION_BELOW || inspected.contains(kind)) return false;
        var traits = o.personality().temperament();
        int pause = FoodOrder.inspectTicks(traits.timid(), traits.clever());
        if (inspecting != kind) {
            inspecting = kind;
            inspectTicks = 0;
            Performances.play(o.entity(), "neutral.food_inspect", Facts.of("").band(
                    FaceRules.Tier.ofTicks(pause) == FaceRules.Tier.MEDIUM ? "long" : ""));
            GameplayLog.event(o.entity(), "meal", "strange_food_pause item={} ticks={} nutrition={} timid={} clever={}",
                    kind, pause, o.nutrition(), traits.timid(), traits.clever());
        }
        if (++inspectTicks > pause) {
            if (inspected.size() == INSPECTED_KINDS) inspected.removeFirst();
            inspected.add(kind);
            inspecting = null;
            return false;
        }
        SurfaceApproach.halt(o.entity());
        if (faceFood) SurfaceApproach.face(o.entity(), SurfaceApproach.yaw(o.entity().position(), food.position()));
        o.entity().getLookControl().setLookAt(food, 20, 20);
        return true;
    }

    private void rememberComplaint(Item item) {
        complaints.remove(item);
        if (complaints.size() == 16) complaints.pollFirstEntry();
        complaints.put(item, o.level().getGameTime() + COMPLAINT_TICKS);
    }

    private boolean showComplaint(Item item) {
        if (o.level().getGameTime() < complaints.getOrDefault(item, 0L)) return false;
        rememberComplaint(item);
        o.entity().showReactionCue(YukkuriAction.IGNORE, "", "food_complain");
        return true;
    }

    /** In a hand that squeezes it, or has and still holds it, nothing goes into its mouth but what the hand presses up. */
    private boolean mouthForMeal() {
        return !o.entity().operations().squeezedInHand() && !occupancy().kitInMouth() && !o.entity().family().carry().mouthBusy();
    }

    /** The root of every "may it take food" question (eating alone, being fed, a parent's care food): a body frozen stiff takes none. */
    private boolean hasAppetite() { return needsFood() && mouthForMeal() && !o.entity().body().dying() && !o.entity().coldStiff() && !o.entity().mind().nonYukkuri() && !o.entity().family().awaitingLanding() && !o.entity().isPanicking() && !o.entity().isCommandPlaying() && o.entity().isAlive(); }

    private boolean canEatSolid() { return hasAppetite() && o.entity().family().canEatIndependently() && o.entity().childhood().canEatSolid(); }

    private boolean cargoAllowsMeal() {
        return MouthGates.cargoAllowsMeal(occupancy().purpose(), o.nutrition());
    }

    boolean readyForFood() { return hasAppetite() && cargoAllowsMeal(); }

    boolean canEat() { return canEatSolid() && cargoAllowsMeal(); }

    boolean canTakeAnySweet() { return roomForSweet() && cargoAllowsMeal(); }

    private boolean roomForSweet() {
        return o.nutrition() <= Sweets.FULL && mouthForMeal()
                && !hasMouthFood() && mealTicks == 0 && !o.entity().coldStiff() && !o.entity().mind().nonYukkuri() && !o.entity().family().awaitingLanding() && !o.entity().isPanicking()
                && !o.entity().isCommandPlaying() && o.entity().isAlive() && o.entity().family().canEatIndependently() && o.entity().childhood().canEatSolid();
    }

    boolean canTakeSweet(ItemStack food) {
        return Sweets.is(food) && canTakeAnySweet();
    }

    boolean canReceiveCareFood() { return readyForFood(); }

    boolean canReceiveCareFood(ItemStack food) { return canReceiveCareFood() && acceptsFood(food); }

    boolean beginMeal(ItemStack transferred, UUID fromPlayer, boolean alreadyShared) {
        return canStartSolid(transferred) && !refuseAtReach(transferred, fromPlayer)
                && startMeal(transferred, fromPlayer, alreadyShared);
    }

    boolean beginWaitTreat(ItemStack sweet, UUID owner, boolean waited) {
        if (!beginMeal(sweet, owner, false)) return false;
        waitedForTreat = waited;
        o.entity().pet().feedback(owner, Feedback.sweet(waited, offeredForDemand));
        return true;
    }

    /** The bin clip already plays the take-food beat. Its last pose leads straight into chewing. */
    boolean beginBinMeal(ItemStack transferred) {
        if (!beginMeal(transferred, null, false)) return false;
        mealTicks = TAKE_TICKS;
        return true;
    }

    boolean beginOfferedMeal(ItemStack food, UUID giver, boolean transfersItem) {
        if (!canStartSolid(food)) return false;
        Verdict offered = verdict(food, giver);
        if (offered == Verdict.REFUSE) {
            GameplayLog.limited(o.entity(), "meal", "taste_refused/" + food.getItem().getDescriptionId(), 400,
                    "declined serving item={} grade={} pickiness={} taste={} nutrition={} giver={} reason=taste", () -> new Object[]{
                        food.getItem(), FoodTaste.grade(food).id(), o.pickiness(), tasteFor(giver), o.nutrition(), giver});
            if (o.entity().pet().isPet() && (giver == null || o.entity().pet().ownedBy(giver)))
                o.entity().mind().feeling().petAftermath(PetAftermath.Kind.PICKY, o.entity().blockPosition());
            if (!transfersItem || !Taste.spitsBack(o.personality().selfControl(), SocialDisposition.selfEsteem(o.entity()),
                    o.personality().trust(giver))
                    || !ItemContact.hasReleaseSupport(o.entity(), MouthPlacement.position(o.entity()))) {
                showComplaint(food.getItem());
                return false;
            }
        }
        if (!startMeal(food, giver, false, offered)) {
            Performances.play(o.entity(), "neutral.food_muffled", Facts.of("mouth_muffle"));
            return false;
        }
        if (offered != Verdict.REFUSE && Sweets.is(food)) {
            var pet = o.entity().pet();
            sweetFeedback = pet.lessons().offeredReward(giver);
            pet.feedback(giver, Feedback.sweet(sweetFeedback != null, offeredForDemand));
        }
        return true;
    }

    private boolean canStartSolid(ItemStack food) {
        return food.getCount() == 1 && acceptsFood(food) && (canEat() || canTakeSweet(food));
    }

    /** A crop and its serving commit together. A refused world change leaves the mouth empty. */
    boolean beginHarvestMeal(ItemStack serving, BooleanSupplier harvest) {
        if (tuftMeal != null || !canEat() || !acceptsFood(serving) || refuseAtReach(serving, null)
                || !makeRoom("harvest") || !occupancy().acquireMeal(serving)) return false;
        if (!harvest.getAsBoolean()) {
            occupancy().clear(Purpose.MEAL);
            return false;
        }
        startItemMeal(serving, null, false, verdict(serving, null));
        return true;
    }

    /** The unswallowed mouthful stays in the mouth as what it carries: the meal ends and nothing is put down. */
    private boolean runOffWithMouthful() {
        var food = mouth().copy();
        if (food.isEmpty()) return false;
        occupancy().clear(Purpose.MEAL);
        occupancy().add(Purpose.FORAGE, food);
        ranOffWithMouthful = true;
        o.interrupt();
        GameplayLog.event(o.entity(), "meal", "runs off with it item={} count={} holder=mouth", food.getItem(), food.getCount());
        return true;
    }

    boolean ranOffWithMouthful() { return ranOffWithMouthful; }
    void clearRanOffWithMouthful() { ranOffWithMouthful = false; }

    void warnedAtCrop(UUID guard) {
        cropWarning = new CropWarning(guard, HungerDrive.cropYieldTick(o.personality().temperament(), mealTicks, swallowTick()));
    }

    /** A caller checks this before consuming a body's one-shot resource. */
    boolean canAcceptBodyFood() { return tuftMeal == null && canEat() && occupancy().canHold(Purpose.MEAL) && occupancy().freeForExternalWork(); }

    boolean canAcceptBodyFood(BodyFood.Bite bite) { return bite != null && !bite.isEmpty() && canAcceptBodyFood(); }

    /** The bite stays in the mouth until the ordinary swallow tick; nutrition is not granted here. */
    boolean acceptBodyFood(BodyFood.Bite bite) {
        if (!canAcceptBodyFood(bite)) return false;
        o.temperature().stop();
        o.entity().dailyLife().stop();
        if (!occupancy().acquireMeal(bite)) return false;
        boolean predator = o.entity().getVariant().isPredator();
        boolean repulsive = !predator && bite.odor() > 0;
        mealVerdict = repulsive ? Verdict.RELUCTANT : Verdict.PLAIN;
        bowlMeal = false;
        syncBodyFood();
        feeder = null;
        sharedMeal = true;
        preparedMeal = false;
        content = false; gloating = false; meltFace = meltTail = finishFace = null;
        mealTicks = 1; chewExtra = 0;
        o.beginConsumption();
        o.entity().getNavigation().stop();
        o.entity().setPersistenceRequired();
        // A predator's bite keeps the happy face but not the take-food line: that line runs past the swallow and its gap silences
        // the swallow's own line (fed, or the relish of a sweet bite), which is the beat the player must hear.
        if (predator) Performances.play(o.entity(), "joy.meal_joy", Facts.of(""), () -> mealTicks > 0);
        else if (!repulsive && bite.source() == null) Performances.play(o.entity(), "joy.food_notice", Facts.of("take_food"));
        else if (repulsive) Performances.play(o.entity(), "disgust.meal_repulsive", Facts.of(""));
        return true;
    }

    boolean beginPreparedMeal(ItemStack prepared, UUID fromPlayer) {
        var player = fromPlayer == null ? null : o.level().getPlayerByUUID(fromPlayer);
        if ((o.entity().family().stage()==FamilyLife.Stage.BABY && o.entity().childhood().isNewborn())
                || player == null || !player.isAlive() || player.distanceToSqr(o.entity()) > 9 || !player.hasLineOfSight(o.entity())
                || !o.entity().family().needsMash() || !canReceiveCareFood(prepared) || !InfantFood.isMash(prepared) || prepared.getCount() != 1) return false;
        return startMeal(prepared, fromPlayer, true);
    }

    boolean beginStaffMeal(ItemStack portion, UUID staff) {
        return canReceiveCareFood(portion) && startMeal(InfantFood.mash(portion, staff), staff, true);
    }

    boolean beginParentMeal(YukkuriEntity caregiver, ItemStack prepared) {
        if (caregiver == null || caregiver.level() != o.entity().level() || !caregiver.family().caresFor(o.entity())
                || !FamilyFeedingContact.mouthsMeet(caregiver, o.entity())) return false;
        return o.entity().family().needsMash()
                && canReceiveCareFood(prepared) && InfantFood.isMash(prepared) && prepared.getCount() == 1
                && startMeal(prepared, caregiver.getUUID(), true);
    }

    boolean beginKindnessMeal(YukkuriEntity giver, ItemStack item) {
        if (!FamilyFeedingContact.mouthsMeet(giver, o.entity())
                || refusesWhileCarryingStallFood() || !occupancy().canHold(Purpose.MEAL)
                || !canReceiveCareFood(item) || item.getCount() != 1) return false;
        boolean mash = o.entity().family().needsMash();
        return (mash || canEat() && !refuseAtReach(item, giver.getUUID())) && startMeal(mash ? InfantFood.mash(item, giver.getUUID()) : item,
                giver.getUUID(), true);
    }

    boolean prepareKindnessFood() { return prepareKindnessFood(false); }

    /** {@code handFed}: also a bite a person has just put in its mouth, which it otherwise keeps to itself. */
    boolean prepareKindnessFood(boolean handFed) {
        if (!canOfferMeal(handFed) || !occupancy().prepareKindnessFood()) return false;
        clearTransfer();
        o.finishConsumption();
        return true;
    }

    boolean canOfferMeal() { return canOfferMeal(false); }

    boolean canOfferMeal(boolean handFed) {
        var item = mouth();
        return o.raidDen() == null && tuftMeal == null && mealVerdict != Verdict.REFUSE && !sharedMeal && !preparedMeal && !bowlMeal && (handFed || feeder == null)
                && mealTicks > 0 && mealTicks < TAKE_TICKS && kindnessFood(item);
    }

    static boolean kindnessFood(ItemStack item) {
        return !item.isEmpty() && !Consumables.oral(item) && !item.is(ModItems.WASTE.get())
                && Consumables.kind(item) != Consumables.Kind.SPICY && Toxins.dose(item) == 0;
    }

    private boolean startMeal(ItemStack transferred, UUID fromPlayer, boolean alreadyShared) {
        return startMeal(transferred, fromPlayer, alreadyShared, verdict(transferred, fromPlayer));
    }

    private boolean startMeal(ItemStack transferred, UUID fromPlayer, boolean alreadyShared, Verdict verdict) {
        if (tuftMeal != null) return false;
        if (!makeRoom("meal") || !occupancy().acquireMeal(transferred.copy())) return false;
        startItemMeal(transferred, fromPlayer, alreadyShared, verdict);
        return true;
    }

    boolean beginCarriedMeal(Purpose source) {
        return beginCarriedMeal(source, null, false);
    }

    /** A hungry body has the nearest food there is in its own mouth: a load it carried for the household, the store or the way. */
    boolean ownLoadFeeds() {
        var purpose = occupancy().purpose();
        if (purpose == null || !purpose.yieldsToMeal(o.nutrition())) return false;
        var stack = occupancy().stack(purpose);
        return tuftMeal == null && canEatSolid() && !stack.isEmpty() && seeksFood(stack)
                && (stack.getCount() == 1 && occupancy().items(purpose).size() == 1 || occupancy().canReleaseHere());
    }

    /** Chews one portion of its own load after putting the rest down. */
    boolean eatOwnLoad() {
        var purpose = occupancy().purpose();
        if (!ownLoadFeeds()) return false;
        var item = occupancy().stack(purpose).getItem();
        if (!occupancy().leaveOne(purpose) || !beginCarriedMeal(purpose)) return false;
        GameplayLog.event(o.entity(), "meal", "carried meal item={} purpose={} nutrition={}", item, purpose, o.nutrition());
        return true;
    }

    boolean beginCarriedMeal(Purpose source, UUID giver, boolean shared) {
        var stack = occupancy().stack(source);
        if (tuftMeal != null || !canEatSolid() && !(Sweets.is(stack) && roomForSweet()) || stack.isEmpty() || !acceptsFood(stack) || refuseAtReach(stack, giver) || !occupancy().chewCarried(source)) return false;
        startItemMeal(stack, giver, shared, verdict(stack, giver));
        return true;
    }

    boolean passCarriedMeal(YukkuriEntity peer, boolean share) {
        var food = occupancy().stack(Purpose.KINDNESS);
        UUID giver = share ? o.entity().getUUID() : null;
        var receiver = peer.component(YukkuriComponents.MOUTH);
        Predicate<ItemStack> accept = portion -> {
            if (!peer.life().canEat() && !peer.life().canTakeSweet(portion) || !receiver.freeForExternalWork() || !peer.life().seeksFood(portion, giver)) return false;
            receiver.set(Purpose.KINDNESS, portion);
            return true;
        };
        boolean halved = share && (food.is(Items.APPLE) || Sweets.is(food));
        boolean passed = halved
                ? occupancy().splitKindnessFood(food.is(Items.APPLE) ? PicnicFood.split(food) : food.copyWithCount(1), accept)
                : occupancy().offerKindnessFood(accept);
        if (passed && share) {
            if (halved)
                GameplayLog.event(o.entity(), "meal", "serving split input={} input_count=1 output={} output_count=2 recipient={}",
                        food.getItem(), food.getItem(), peer.getUUID());
            o.personality().experienced(Trait.FRIENDLINESS, 1, "shared_food");
            o.personality().decided("share_food");
        }
        return passed;
    }

    private boolean makeRoom(String cause) {
        var purpose = occupancy().purpose();
        if (purpose == Purpose.CARE) return o.entity().family().releaseCareFood(cause);
        if (purpose == Purpose.DUTY) return o.entity().settlement().duties().putDownLoad();
        if (purpose == Purpose.SWADDLE) return o.entity().leafSwaddle().putDownLeaves();
        if (purpose != null && (purpose.isFieldCargo() || purpose == Purpose.STASH)) {
            if (!occupancy().canSetDownForMeal(o.nutrition()) || !occupancy().canReleaseHere()) return false;
            if (occupancy().releaseItems(purpose, 60)) return true;
            GameplayLog.limited(o.entity(), "meal", "cargo_drop_refused", 200,
                    "meal deferred reason=cargo_drop_refused purpose={}", purpose);
            return false;
        }
        return !refusesWhileCarryingStallFood() && occupancy().canHold(Purpose.MEAL);
    }

    private boolean refusesWhileCarryingStallFood() {
        if (occupancy().purpose() != Purpose.STALL_FOOD) return false;
        Performances.play(o.entity(), "anger.stall_food_guard", Facts.of("refuse"));
        return true;
    }

    /** Sweets and premium grain lift a cowed pet's meal a step instead of dragging it out in tears (design §6.1). */
    private static boolean uplifting(ItemStack food) { return Sweets.is(food) || Sweets.premium(food); }

    private void startItemMeal(ItemStack transferred, UUID fromPlayer, boolean alreadyShared, Verdict verdict) {
        mealVerdict = verdict;
        o.temperature().stop();
        o.entity().dailyLife().stop();
        bowlMeal = false;
        syncBodyFood();
        feeder = fromPlayer; sharedMeal = alreadyShared; preparedMeal = InfantFood.isMash(transferred); content = false; gloating = false;
        offeredForDemand = Sweets.is(transferred) && o.entity().pet().ownedBy(fromPlayer)
                && o.entity().pet().care().requests().pending() == PetRequests.Kind.SNACK;
        meltFace = meltTail = finishFace = null; mealTicks = 1;
        chewExtra = uplifting(transferred) ? 0 : o.entity().mind().feeling().chewDrag();
        if (chewExtra > 0) GameplayLog.event(o.entity(), "meal", "chew slowed extra={} item={} slow=true course={}", chewExtra, transferred.getItem(),
                o.entity().mind().feeling().describe());
        o.entity().social().mealStarted();
        o.beginConsumption(); o.entity().getNavigation().stop(); o.entity().setPersistenceRequired();
        if (preparedMeal) Performances.play(o.entity(), "joy.receive_mash", Facts.of("receive_mash"));
        else switch (mealVerdict) {
            case SAVOUR, PLAIN -> {
                var entry = FoodTable.entry(transferred, o.entity());
                boolean spicy = entry.spicy() || Consumables.kind(transferred) == Consumables.Kind.SPICY;
                boolean guarded = fromPlayer != null
                        && SocialDisposition.wariness(o.entity(), o.personality().relation(fromPlayer)) >= .4;
                boolean receipt = MealFace.sendsReceiptCue(spicy, entry.toxinDose() > 0 && !entry.spoilt(), entry.spoilt(),
                        entry.waste() || transferred.is(ModItems.WASTE.get()), entry.grassLike(), mealVerdict, guarded);
                // The claim already announced this meal. Its real first bite now owns the authored chewing faces.
                if (o.entity().releaseReaction("contest_won_food")) o.entity().beat("take_food", "");
                // A cowed pet eating plain food keeps its lowered, wet eyes instead of a glad take-food beat.
                else if (receipt && chewExtra == 0 && o.raidDen() == null) Performances.play(o.entity(), "joy.food_received", Facts.of("take_food"));
            }
            case REFUSE, GRUMBLE -> Performances.play(o.entity(), "task.meal_grudging", Facts.of(""));
            case RELUCTANT -> Performances.play(o.entity(), "sad.food_reluctant", Facts.of(""));
        }
        GameplayLog.event(o.entity(), "meal", "received item={} count={} holder=mouth feeder={} prepared={} shared={}",
                transferred.getItem(), transferred.getCount(), feeder, preparedMeal, sharedMeal);
    }

    boolean snatchedBy(YukkuriEntity thief) {
        if (!hasMouthFood() || thief == o.entity() || !thief.isAlive()) return false;
        // A body bite cannot become an item or a second eater's serving. Losing it is only a short spit-out performance.
        if (!mouthBodyFood().isEmpty()) {
            loseBodyFood();
            clearTransfer();
            o.finishConsumption();
            return true;
        }
        if (!transferTo(thief, null)) o.interrupt();
        return true;
    }

    private boolean transferTo(YukkuriEntity peer, UUID from) {
        if (!occupancy().releaseMeal(item -> peer.life().beginMeal(item, from, true), bite -> false)) return false;
        clearTransfer();
        return true;
    }

    private boolean weakHandMeal;
    private record GoodFoodSpot(BlockPos pos, long until, int taste, String itemId) {}
    private final java.util.ArrayList<GoodFoodSpot> goodFoodSpots = new java.util.ArrayList<>(4);
    private static final int GOOD_FOOD_MEMORY_TICKS = 6000, GOOD_FOOD_CAP = 4;

    void rememberGoodFood(BlockPos pos, FoodData.Entry entry, Item item) {
        if (entry.taste() < 55 || entry.toxinDose() > 0 || entry.spicy() || entry.waste()) return;
        long now = o.level().getGameTime();
        goodFoodSpots.removeIf(s -> s.until <= now || s.pos.distSqr(pos) <= 4);
        if (goodFoodSpots.size() >= GOOD_FOOD_CAP) goodFoodSpots.removeFirst();
        goodFoodSpots.add(new GoodFoodSpot(pos.immutable(), now + GOOD_FOOD_MEMORY_TICKS, entry.taste(), String.valueOf(item)));
        GameplayLog.event(o.entity(), "meal", "remembered good_food pos={} item={} taste={} nutrition={}",
                pos.toShortString(), item, entry.taste(), entry.nutrition());
    }

    BlockPos recalledGoodFood(int reach) {
        long now = o.level().getGameTime();
        goodFoodSpots.removeIf(s -> s.until <= now);
        BlockPos best = null;
        int bestTaste = -1;
        for (var spot : goodFoodSpots) {
            if (spot.pos.distSqr(o.entity().blockPosition()) <= (double) reach * reach && spot.taste > bestTaste) {
                bestTaste = spot.taste;
                best = spot.pos;
            }
        }
        return best;
    }

    void forgetGoodFood(BlockPos pos) {
        if (goodFoodSpots.removeIf(s -> s.pos.equals(pos)))
            GameplayLog.event(o.entity(), "meal", "forgot good_food pos={} reason=empty", pos.toShortString());
    }

    /** True when this body is injured, dying, starving, or exhausted enough for gentle hand-feeding even through a slump. */
    boolean isWeakForHandFeed() {
        var e = o.entity();
        return e.body().dying() || e.getHealth() < e.getMaxHealth() * 0.5f || o.nutrition() < 20f || o.energy() < 25f;
    }

    /** Gentle hand-feed for a weak or slumped body: bypasses slump/dying gates for soft, juicy, sweet, or fine food. */
    boolean beginWeakHandMeal(ItemStack one, UUID fromPlayer) {
        var e = o.entity();
        if (one.getCount() != 1 || !FoodTable.easyForWeak(one) || !acceptsFood(one)) return false;
        if (!e.isAlive() || e.coldStiff() || e.mind().nonYukkuri() || e.isPanicking() || !mouthForMeal() || !cargoAllowsMeal()) return false;
        if (hasMouthFood() || mealTicks > 0) return false;
        if (!startMeal(one, fromPlayer, false, Verdict.PLAIN)) return false;
        weakHandMeal = true;
        GameplayLog.event(e, "meal", "weak_hand_fed item={} feeder={} hp={} nutrition={} energy={}",
                one.getItem(), fromPlayer, e.getHealth(), o.nutrition(), o.energy());
        return true;
    }

    private void clearTransfer() {
        waitedForTreat = false;
        offeredForDemand = false;
        weakHandMeal = false;
        sweetFeedback = null;
        tuftMeal = null; tuftReleaseRefusedAt = null;
        cropWarning = null;
        dollOfferTicks = 0;
        dollOfferTarget = null;
        dollOfferDone = false;
        swallowGiver = null; swallowSpicy = false; swallowSkipHop = false;
        feeder = null; mealTicks = 0; chewExtra = 0; mealVerdict = Verdict.PLAIN; refusedSpitAt = null; sharedMeal = false; shareTried = false; preparedMeal = false; gloating = false;
    }

    private YukkuriEntity nearbyHungryKin() {
        var donor = o.entity();
        return o.level().getEntitiesOfClass(YukkuriEntity.class, donor.getBoundingBox().inflate(1.5), other ->
                other != o.entity() && other.isAlive() && other.life().canEat() && other.life().nutrition() < o.nutrition() - 15
                        && Bonds.careOrMate(donor, other) && o.canRecognize(other) && donor.hasLineOfSight(other)
                        && !ExamSession.running(other) && ItemContact.mouthsMeet(o.entity(), other)).stream()
                .min(Comparator.comparingDouble(donor::distanceToSqr)).orElse(null);
    }

    private void tryOfferToDoll() {
        var donor = o.entity();
        if (donor.family().adult() || mouth().isEmpty() || Consumables.oral(mouth())) return;
        if (dollOfferDone || !donor.keepsake().mealOfferEligible() || !Keepsakes.attachedOrTimid(donor)) return;
        if (!donor.faceReady("open_smile")) return;
        if (Keepsakes.hasAwakePeerNear(o.level(), donor, 6.0)) return;
        PlacedDollEntity doll = Keepsakes.nearestVisibleDoll(o.level(), donor, 3.0, true);
        if (doll == null) return;
        // End any remaining braid-handover tail so OFFER_BITE and its happy face are not overwritten by braid_eat.
        tuftMeal = null;
        Motor.face(donor, SurfaceApproach.yaw(donor.position(), doll.position()));
        int full = ClipMarkers.of(YukkuriAction.OFFER_BITE.id()).length();
        int hold = Math.max(10, Math.round(full * (0.45f + 0.55f * (o.personality().selfControl() / 100f))));
        dollOfferTicks = hold;
        dollOfferTarget = doll;
        dollOfferDone = true;
        Performances.play(donor, "joy.offer_bite", Facts.of("share_doll"));
        donor.keepsake().beat("offer", "share_doll", "mouth", "hold=" + hold + " food=" + mouth().getCount());
    }

    void tryShare() { tryShare(true, true); }
    void tryShare(boolean allowKindness, boolean allowDoll) {
        var donor = o.entity();
        var peer = nearbyHungryKin();
        if (peer == null) {
            if (allowKindness && canOfferMeal()) donor.kindness().offerMeal();
            if (allowDoll && !donor.kindness().active()) tryOfferToDoll();
            return;
        }
        if (mouth().isEmpty()) return;
        shareTried = true;
        int score=o.personality().shareScore(o.nutrition(),peer.life().nutrition(),o.entity().family().caresFor(peer),YukkuriWorldData.get(o.level()).affinity(o.entity().getUUID(),peer.getUUID()));
        if(o.entity().getRandom().nextInt(100)>=score){o.personality().decided("keep_food");return;}
        if (transferTo(peer, o.entity().getUUID())) {
            o.personality().experienced(Trait.FRIENDLINESS, 1, "shared_food"); Performances.play(o.entity(), "joy.meal_share", Facts.of("share"));
            o.personality().decided("share_food");
        }
    }
    /** False preserves the old interrupt-and-return from the entire life tick. */
    boolean tickChew() {
        if (bowlMeal && o.guardingDish()) return true;
        if (!tickTuftMeal()) return true;
        if (mealTicks > 0) {
            ItemStack mouth = mouth();
            if (!mouth.isEmpty() && !Consumables.oral(mouth) && !acceptsFood(mouth)) { o.interrupt(); return false; }
            if (mealVerdict == null) restoreVerdict(mouth);
            // A refused interruption keeps the serving, without chewing through the alarm or retrying on micro-drift.
            if (refusedSpitAt != null && mealVerdict != Verdict.REFUSE) {
                if (refusedSpitAt.distanceToSqr(MouthPlacement.position(o.entity())) >= 0.25) o.interrupt();
                return false;
            }
            int swallowAt = swallowTick();
            if (cropWarning != null && mealTicks >= cropWarning.yieldAt()) {
                var guard = o.level().getEntity(cropWarning.guard());
                cropWarning = null;
                var how = guard instanceof HumanNpc speaking ? o.entity().forageTrip().pilfer().warned(speaking) : null;
                // One that talks back goes on eating where it is. Nothing of another's on its mind: it lets go as it is shooed.
                if (how == null || how.flees()) {
                    if (how == null || !how.keepsFood() || !runOffWithMouthful()) o.interrupt();
                    if (guard instanceof HumanNpc resident) o.entity().status().reactions().threat().warnedBy(resident);
                    return false;
                }
            }
            // Chewing what it took from somebody's field as they come: it gives it up, and one that does not say sorry runs.
            if (mealTicks % 10 == 5) {
                var pilfer = o.entity().forageTrip().pilfer();
                var how = pilfer.caught();
                if (how != null && how.flees()) {
                    if (!how.keepsFood() || !runOffWithMouthful()) o.interrupt();
                    // The sorry one only puts it down; the other makes off.
                    if (how.keepsFood()) o.entity().status().reactions().threat().warnedBy(pilfer.caughtBy());
                    return false;
                }
            }
            if (mealVerdict == Verdict.REFUSE && mealTicks >= TAKE_TICKS - 1) {
                mealTicks = TAKE_TICKS;
                Vec3 at = MouthPlacement.position(o.entity());
                if (refusedSpitAt != null && at.distanceToSqr(refusedSpitAt) < 0.25) return true;
                if (!occupancy().releaseMeal(this::spit, bite -> false)) refusedSpitAt = at;
                else o.interrupt();
                return false;
            }
            o.entity().getNavigation().stop();
            if (dollOfferTicks > 0) {
                boolean dollGone = dollOfferTarget == null || !dollOfferTarget.isAlive() || dollOfferTarget.isRemoved();
                dollOfferTicks--;
                if (dollGone || dollOfferTicks == 0) {
                    dollOfferTicks = 0;
                    dollOfferTarget = null;
                    Performances.play(o.entity(), "joy.meal_content", Facts.of(""));
                    o.entity().keepsake().beat("eat_on", "", "mouth", "food=" + mouth().getCount());
                }
                return true;
            }
            mealTicks++;
            if (mealTicks % MEAL_SIGHT_INTERVAL == 0 && canOfferMeal()
                    && (o.entity().kindness().offerMealToWaiter(() -> nearbyHungryKin() == null) || BadgeSocial.mealSeen(o.entity()))) return true;
            if (mealVerdict != Verdict.REFUSE && mealTicks >= 6 && !sharedMeal && !shareTried && o.nutrition() >= 35) {
                if (mealTicks < TAKE_TICKS) tryShare(mealTicks == 6, !dollOfferDone);
                else if (!dollOfferDone && mealTicks < swallowAt - 4) tryOfferToDoll();
            }
            if (mealTicks == swallowAt && !mouthBodyFood().isEmpty()) {
                swallowBodyFood();
            } else if (mealTicks == swallowAt && !mouth.isEmpty()) {
                if(Consumables.oral(mouth)){
                    boolean applied=Consumables.swallow(o.entity(),mouth);
                    var returned=applied?o.doses().returnBottle()?new ItemStack(Items.GLASS_BOTTLE):ItemStack.EMPTY:mouth.copy();
                    GameplayLog.event(o.entity(),"meal","oral dose resolved item={} applied={} feeder={} return_item={} count={}",
                            mouth.getItem(),applied,feeder,returned.getItem(),returned.getCount());
                    occupancy().clear(Purpose.MEAL);
                    if(!returned.isEmpty()){
                        var player=feeder==null?null:o.level().getPlayerByUUID(feeder);
                        if(player==null||!player.isAlive()||player.distanceToSqr(o.entity())>16||!player.getInventory().add(returned))o.entity().spawnAtLocation(returned);
                    }
                    o.doses().clearReturnBottle();feeder=null;o.entity().gameEvent(GameEvent.DRINK);
                }else{
                var eater = o.entity();
                var entry = FoodTable.entry(mouth, eater);
                boolean scrap=mouth.is(ModItems.FOOD_SCRAP.get());
                boolean spicy=entry.spicy() || Consumables.kind(mouth)==Consumables.Kind.SPICY;
                boolean sweet=Sweets.is(mouth) || entry.sweet();
                boolean grass=entry.grassLike();
                // A slave kept in the waste pit eats the droppings lying there (settlement/PitSlave): poor food, foul to the body.
                boolean waste=entry.waste() || mouth.is(ModItems.WASTE.get());
                boolean spoilt=entry.spoilt();
                boolean wasWeakHand = weakHandMeal;
                var grade = entry.grade();
                boolean liked = mealVerdict == Verdict.SAVOUR;
                boolean grudging = mealVerdict == Verdict.GRUMBLE;
                boolean reluctant = mealVerdict == Verdict.RELUCTANT;
                boolean unhappy = grudging || reluctant;
                boolean banditMeal = o.raidDen() != null;
                ItemStack swallowed=mouth.copy();
                float nutritionBefore=o.nutrition();
                int mealTaste=tasteFor(feeder);
                float gain=entry.nutrition();
                int toxic=entry.toxinDose();
                boolean pleasant = !spicy && toxic == 0 && !waste && (!grass || liked);
                if(spicy){o.doses().spicyTicks(240);o.increaseDryness(entry.dryness() > 0 ? entry.dryness() : 45);}
                else if(entry.dryness() > 0) o.increaseDryness(entry.dryness());
                else if(entry.dryness() < 0) o.relieveDryness(-entry.dryness());
                // The held item is retired at the same server step that grants nutrition.
                occupancy().clear(Purpose.MEAL);
                ItemStack emptyContainer = FoodTable.containerAfter(swallowed);
                if (!emptyContainer.isEmpty()) {
                    var holder = feeder == null ? null : o.level().getPlayerByUUID(feeder);
                    if (holder == null || !holder.isAlive() || holder.distanceToSqr(eater) > 16 || !holder.getInventory().add(emptyContainer))
                        eater.spawnAtLocation(emptyContainer);
                    GameplayLog.event(eater, "meal", "container_returned item={} returned={}", swallowed.getItem(), emptyContainer.getItem());
                }
                complaints.remove(mouth.getItem());
                eater.species().ate(o.nutrition(), waste);
                o.addNutrition(gain); o.ate(o.nutrition() - nutritionBefore);
                eater.conditions().ate(grass || "water_plant".equals(entry.category()), scrap, waste,
                        (grade == Taste.Grade.FINE || grade == Taste.Grade.TREAT) && toxic == 0 && !spicy && !waste);
                o.adjustPickiness(Taste.afterMeal(grade, nutritionBefore));
                GameplayLog.event(eater,"meal","swallowed item={} count={} nutrition={} -> {} feeder={} prepared={} shared={} grade={} taste={} filling={} verdict={} pickiness={} category={}",
                        swallowed.getItem(),swallowed.getCount(),nutritionBefore,o.nutrition(),feeder,preparedMeal,sharedMeal,
                        grade.id(),entry.taste(),entry.filling(),mealVerdict.name(),o.pickiness(),entry.category());
                eater.childhood().firstMealSwallowed();
                if (!spicy && toxic == 0 && !waste) {
                    eater.relish(Taste.relish(grade));
                    rememberGoodFood(eater.blockPosition(), entry, swallowed.getItem());
                }
                UUID bondTarget = feeder;
                var bond = o.personality().relation(bondTarget);
                double esteem = SocialDisposition.selfEsteem(eater);
                double wariness = SocialDisposition.wariness(eater, bond);
                boolean ordinaryAdult = eater.family().adult() && !preparedMeal && !scrap && !sweet;
                boolean guarded = ordinaryAdult && pleasant && wariness >= .4;
                boolean defiant = ordinaryAdult && pleasant && feeder != null && !guarded
                        && SocialDisposition.insistence(o.personality(), esteem, wariness, bond) >= .52;
                if (!unhappy) finishFace = guarded ? "teary" : defiant || banditMeal ? "smug" : null;
                // Still cowed after its owner's discipline (F 6.1): plain food is eaten with tears and only a small sigh after, never the
                // melt; a sweet or the fine grain lifts its recovery ladder one rung and shows that small contentment, still with its afterglow.
                var feeling = eater.mind().feeling();
                // A real sweet after a tease-miss soothes even before an owner scold (unscolded() stays gated for other pet aftermaths).
                boolean teaseSweet = sweet && feeling.teaseMiss() && feeling.disciplined()
                        && feeling.stage() != EmotionCourse.Stage.FADING && pleasant && !unhappy;
                boolean chastened = feeling.chastened() && pleasant && !unhappy;
                String chastenedFace = null;
                if (teaseSweet) {
                    chastenedFace = feeling.soothed(EmotionCourse.Kindness.TREAT);
                    if (chastenedFace == null) chastenedFace = "teary_smile";
                    feeling.clearTeaseMiss();
                    finishFace = "closed_smile";
                    GameplayLog.event(eater, "meal", "eat tearful=true ceiling_raised=true smile_after_swallow=true face={} item={} course={}",
                            chastenedFace, swallowed.getItem(), feeling.describe());
                } else if (chastened) {
                    boolean fine = uplifting(swallowed);
                    chastenedFace = fine ? feeling.soothed(EmotionCourse.Kindness.TREAT) : "side_teary";
                    finishFace = fine ? chastenedFace : "pursed";
                    GameplayLog.event(eater, "meal", "eat tearful={} ceiling_raised={} face={} item={} course={}", !fine, fine, chastenedFace,
                            swallowed.getItem(), feeling.describe());
                }
                sated(nutritionBefore, pleasant, unhappy || chastened || teaseSweet, guarded, defiant);
                // A raider that ate stolen food gloats over it: no melting contentment, its own smug swagger instead.
                if (banditMeal && !unhappy) { content = false; meltFace = null; meltTail = null; finishFace = "smug"; gloating = true; }
                if(spicy)eater.body().poisoned(Toxins.SPICY_DOSE);
                else if(toxic>0)eater.body().poisoned(toxic);
                if(waste)o.changeHygiene(-PIT_MEAL_DIRT);
                if(!spicy&&toxic==0&&!waste){
                    eater.heal(wasWeakHand ? 5 : 2 + (entry.heal() && !Sweets.premium(swallowed) ? 2 : 0));
                    if (!sweet && !Sweets.premium(swallowed) && entry.calm() && eater.pet().isPet() && entry.stressDelta() < 0)
                        eater.pet().addStress(entry.stressDelta());
                }
                if (!spicy) { o.personality().fed(feeder, pleasant); WildEvents.fed(eater,feeder); }
                if (wasWeakHand && pleasant && feeder != null) o.personality().relationshipChanged(feeder, 4, 0);
                if (sharedMeal && pleasant && feeder != null) {
                    eater.kindness().swallowed(feeder);
                    o.personality().experienced(Trait.FRIENDLINESS, 1, "received_food");
                }
                eater.pet().contact(feeder, !spicy);
                String treat = Sweets.eaten(eater, swallowed, feeder, nutritionBefore,
                        waitedForTreat || sweetFeedback != null, offeredForDemand);
                if (waitedForTreat) o.personality().experienced(Trait.SELF_CONTROL, 1, "waited");
                if (sweetFeedback != null && eater.pet().ownedBy(feeder)) eater.pet().lessons().ateReward(sweetFeedback);
                sweetFeedback = null;
                waitedForTreat = false;
                offeredForDemand = false;
                eater.pet().lessons().swallowed(feeder, swallowed);
                boolean answered = eater.pet().care().requests().swallowed(feeder, pleasant && !sweet);
                var feedAnswer = feeder != null && pleasant && !banditMeal
                        ? FeedingResponse.answer(new FeedingResponse.Context(
                                eater.pet().ownedBy(feeder), false, nutritionBefore < HungerDrive.STARVING,
                                wasWeakHand, sweet, spicy || toxic > 0, bond.closeness(), wariness, o.nutrition()),
                                o.personality().temperament())
                        : null;
                if (feedAnswer == FeedingResponse.Answer.BOW && feeder != null)
                    o.personality().relationshipChanged(feeder, 1, 0);
                if (feedAnswer != null)
                    GameplayLog.event(eater, "meal", "feed_response answer={} item={} feeder={} nutrition={}",
                            feedAnswer, swallowed.getItem(), feeder, o.nutrition());
                boolean grateful = ordinaryAdult && feeder != null && (bond.closeness() >= 10
                        || feedAnswer == FeedingResponse.Answer.BOW
                        || Sweets.premium(swallowed) && o.personality().temperament().is(Gate.WARM)) && !guarded && !defiant;
                String fedLine = answered ? "request_thanks" : grateful
                        ? (o.level().getEntity(bondTarget) instanceof HumanNpc ? "badge_thanks" : "request_thanks")
                        : feedAnswer == FeedingResponse.Answer.BEG_MORE ? "human_food_ask" : "fed";
                if (pleasant && feeder != null) { lastFeeder = feeder; lastFedAt = o.level().getGameTime(); }
                swallowGiver = feeder;
                // Only a glad swallow comforts: not grudging or reluctant, guarded, or eaten in tears under its owner's discipline.
                eater.mind().ate(swallowed, treat != null, mealTaste, pleasant && !unhappy && !guarded && !chastened); feeder = null;
                eater.gameEvent(GameEvent.EAT);
                boolean harmful = spicy || toxic > 0;
                swallowSpicy = spicy;
                if (!harmful && eater.status().identity() == Identity.STRAY) eater.settlement().noteTownMeal();
                // Caught breaking the eating rule with this very bite: no relish, no thanks, no hearts over the swallow.
                boolean guilty = !harmful && eater.pet().conscience().catchPending();
                boolean dullPlain = !unhappy && !liked && !harmful && !waste && entry.taste() < 30;
                var swallowIn = new MealFace.SwallowInputs(guilty, spicy, toxic > 0 && !spoilt, spoilt, waste,
                        reluctant, grudging, chastenedFace, wasWeakHand, pleasant, guarded, grass, liked,
                        dullPlain, defiant, banditMeal, feedAnswer == FeedingResponse.Answer.BEG_MORE,
                        sweet, grateful, nutritionBefore);
                String face = MealFace.swallow(swallowIn);
                swallowSkipHop = MealFace.skipsFinishHop(swallowIn);
                // Releasing the receipt/care-accept smile stops it from popping back over the swallow face (e.g. plain or bad food).
                eater.releaseReaction(preparedMeal ? "receive_mash" : "take_food");
                if (!preparedMeal) {
                    eater.releaseReaction("parent_feed_care");
                    eater.releaseReaction("parent_accept_care");
                }
                // A plain glad swallow shows the gladdest face this body admits now: a low body shows a small content or tearful smile, not
                // the delight it cannot reach (FaceRules#glad); a carefree one, or one that found the food exceptionally good, still does.
                boolean glad = chastenedFace == null && (face.equals("sparkle") || face.equals("happy"));
                if (glad) {
                    face = eater.gladFace(face);
                }
                boolean softened = glad && !face.equals(liked ? "sparkle" : "happy");
                // A tearful swallow only sniffs a small "tasty" through its tears; a treat keeps its line.
                String line = guilty ? "" : chastened && finishFace.equals("pursed") ? "meal_chastened_sigh" : harmful ? ReactionSpeech.harmfulMeal(spicy, toxic > 0) : waste ? "eat_waste" : reluctant ? "food_reluctant" : grudging ? "food_grudge"
                        : guarded || defiant ? "" : grass && !liked ? "bitter"
                        : banditMeal && pleasant && fedLine.equals("fed") ? "food_delight_bandit"
                        : treat != null ? treat
                        : liked && fedLine.equals("fed") ? "food_delight" : fedLine;
                // Never the delight line over a quieter face: a small content smile says the plain line, a tearful one nothing.
                if (softened) line = face.equals("closed_smile") ? fedLine : "";
                boolean shown;
                if (coughing() || eater.body().sick() && harmful) {
                    shown = false;
                } else if (harmful) {
                    shown = eater.showReaction(face, line, FaceRules.Tier.MEDIUM);
                } else {
                    boolean routineGraze = MealFace.isRoutineGraze(swallowIn, bondTarget != null, preparedMeal, sharedMeal);
                    int offset = eater.getUUID().hashCode();
                    boolean playRow = MealFace.shouldPlaySwallow(routineGraze, offset, grazeSwallowCount);
                    if (routineGraze) grazeSwallowCount++;
                    if (playRow) {
                        String semantic = MealFace.swallowPerformance(swallowIn, false, false);
                        String swallowState = meltFace != null || finishFace != null || line.isEmpty() && !waste && !(grass && !liked && !unhappy) && !preparedMeal
                                ? "swallow" : "";
                        var den = o.raidDen();
                        boolean gloatNormal = line.equals("food_delight_bandit")
                                && eater.subspecies().congenital() == io.github.longshou.mcyukkuri.subspecies.SubspeciesLife.Congenital.NORMAL;
                        var facts = Facts.of("").state(swallowState);
                        shown = Performances.play(eater, semantic, facts);
                        if (shown && !line.isEmpty()) {
                            if (gloatNormal) eater.speakCueThen(line, null, () -> PileTheft.gloated(eater, den));
                            else eater.speakCue(line, null);
                        }
                    } else {
                        shown = eater.showAmbient(face, "", 100);
                    }
                }
                if (bowlMeal) { bowlMeal = false; eater.pet().routineCompleted(Ability.FOOD_GUARD); }
                }
            }
            if (mealTicks == swallowAt + SWALLOW_TICKS && !coughing()) {
                // The after-meal clip now carries the face: this individual's melt, or the composed adult's restraint over the finish.
                if (meltFace != null) o.entity().showAmbient(meltFace, "", EcologyPresentation.duration(Behaviors.MEAL_CONTENT));
                else if (finishFace != null) o.entity().showAmbient(finishFace, "", mealEnd() - mealTicks);
            }
            if (mealTicks >= mealEnd()) {
                clearTransfer(); content = false;
                if (meltTail != null && !coughing()) o.entity().showAmbient(meltTail, "", MELT_TAIL_TICKS);
                meltFace = meltTail = finishFace = null;
                o.releaseDishGuard();
                o.finishMeal();
            }
        }
        return true;
    }

    /** Restore an interrupted chewing phase after all saved traits, custody and life stages have loaded. */
    private void restoreVerdict(ItemStack held) {
        Verdict restored = verdict(held, feeder);
        mealVerdict = restored != Verdict.REFUSE ? restored : o.nutrition() <= 30 ? Verdict.RELUCTANT : Verdict.GRUMBLE;
        mealTicks = Math.min(mealTicks, swallowTick() - 1);
    }

    private MealFace.ChewMode currentChewMode() {
        ItemStack held = mouth();
        if (held.isEmpty() || Consumables.oral(held) || !mouthBodyFood().isEmpty()) {
            return MealFace.chewMode(false, false, false, false, false, mealVerdict, chewExtra);
        }
        var entry = FoodTable.entry(held, o.entity());
        boolean spicy = entry.spicy() || Consumables.kind(held) == Consumables.Kind.SPICY;
        boolean spoilt = entry.spoilt();
        boolean waste = entry.waste() || held.is(ModItems.WASTE.get());
        return MealFace.chewMode(spicy, entry.toxinDose() > 0 && !spoilt, spoilt, waste, entry.grassLike(), mealVerdict, chewExtra);
    }

    int swallowTick() {
        return (currentChewMode() != MealFace.ChewMode.NORMAL ? SLOW_SWALLOW_TICK : SWALLOW_TICK) + chewExtra;
    }

    String chewActivity() {
        return switch (currentChewMode()) {
            case GRUDGE -> Behaviors.CHEW_GRUDGE;
            case RELUCTANT -> Behaviors.CHEW_RELUCTANT;
            case NORMAL -> Behaviors.CHEW;
        };
    }

    boolean activeEatingMouth() {
        return mealTicks >= TAKE_TICKS && mealTicks < swallowTick() && !preparedMeal && dollOfferTicks == 0
                && mealVerdict != Verdict.REFUSE && !coughing();
    }

    UUID swallowGiver() { return swallowGiver; }

    String afterActivity() {
        if (gloating) return Behaviors.MEAL_BANDIT;
        if (content) return Behaviors.MEAL_CONTENT;
        if (finishFace != null) return Behaviors.MEAL_FINISH;
        return switch (mealVerdict) {
            case SAVOUR -> Behaviors.MEAL_DELIGHT;
            case GRUMBLE -> Behaviors.MEAL_GRUDGE;
            case RELUCTANT -> Behaviors.MEAL_RELUCTANT;
            case null, default -> Behaviors.MEAL_FINISH;
        };
    }

    int mealEnd() {
        // A bite taken against the house rule under the owner's eyes ends with the swallow: no savouring or bliss clip after it,
        // the bound penance takes the body at once.
        if (o.entity().pet().conscience().catchPending() || swallowSpicy) return swallowTick() + SWALLOW_TICKS;
        String after = afterActivity();
        if (after.equals(Behaviors.MEAL_FINISH) && swallowSkipHop) return swallowTick() + SWALLOW_TICKS;
        return swallowTick() + SWALLOW_TICKS + (after.equals(Behaviors.MEAL_FINISH) ? 11 : EcologyPresentation.duration(after));
    }

    private boolean coughing() { return o.entity().reactionAction() == YukkuriAction.COUGH_MUKYU; }

    /**
     * The bite that takes it past {@link #FULL}: it melts in place a moment (しあわせー, project design), unless the food was unpleasant,
     * it rides a host, it is a {@link Gate#COMPOSED} adult, or it melted not long ago (a young one sooner again).
     */
    private void sated(float before, boolean pleasant, boolean unhappy, boolean guarded, boolean defiant) {
        if (before > FULL || o.nutrition() <= FULL) return;
        var e = o.entity();
        long now = o.level().getGameTime();
        boolean young = !e.family().adult();
        var t = o.personality().temperament();
        int composure = t.selfControl();
        String reason = !pleasant ? "unpleasant" : unhappy ? "reluctant" : guarded ? "guarded" : e.isPassenger() ? "aboard"
                : !young && t.is(Gate.COMPOSED) ? "composed" : now < contentAfter ? "recent" : null;
        content = reason == null;
        if (content) {
            contentAfter = now + 1200 + (young ? 0 : 24 * composure);
            // The melt face is this body's own, from values it already has (bands, not scene literals):
            // an overshoot or a body under the tired line (25, the same line EcologyPresentation draws the tired face at) drowses off;
            // one that was starving before the bite is moved by it; greedy young ones drool; a bold loner is pleased with itself.
            if (o.nutrition() >= 95 || o.energy() < 25) { meltFace = "sleepy"; meltTail = "yawn"; }
            else if (before < 25 && !e.getVariant().isPredator()) { meltFace = "teary_smile"; meltTail = "satisfied"; }
            else if (young) { meltFace = "drool"; meltTail = "open_smile"; }
            else if (t.is(Gate.IMPULSIVE)) { meltFace = "open_drool"; meltTail = "open_smile"; }
            else if (defiant) { meltFace = "smug"; meltTail = "closed_smile"; }
            else { meltFace = "satisfied"; meltTail = "closed_smile"; }
        } else if (reason.equals("composed")) finishFace = StateOverrides.activity("meal.composed");
        GameplayLog.event(e, "meal", "full nutrition={} -> {} content={} reason={} selfControl={} face={} patient={}", before, o.nutrition(), content,
                reason == null ? "melt" : reason, composure, meltFace != null ? meltFace : finishFace != null ? finishFace : "-",
                String.format(Locale.ROOT, "%.2f", t.patient()));
    }

    private void swallowBodyFood() {
        BodyFood.Bite swallowed = mouthBodyFood();
        float nutritionBefore=o.nutrition();
        occupancy().clear(Purpose.MEAL);
        syncBodyFood();
        float gain = swallowed.nutrition();
        o.entity().species().ate(o.nutrition(), false);
        o.addNutrition(gain);
        o.ate(o.nutrition() - nutritionBefore);
        GameplayLog.event(o.entity(),"meal","swallowed bodyFood portions={} odor={} nutrition={} -> {}",swallowed.portions(),swallowed.odor(),nutritionBefore,o.nutrition());
        o.entity().childhood().firstMealSwallowed();
        sated(nutritionBefore, swallowed.odor() < 40, mealVerdict == Verdict.RELUCTANT, false, false);
        o.entity().pet().contact(null, true);
        WildEvents.fed(o.entity(), null);
        o.entity().mind().ate(swallowed);
        // Same rule as an item meal: a melting body keeps the swallow face only to the end of the swallow.
        o.entity().gameEvent(GameEvent.EAT);
        // Yukkuri flesh (a corpse or a live bite) gives an ordinary body no comfort (MindLife#ate): the swallow is quiet and guilty, not glad;
        // a rotten bite is a bad taste, not a blow.
        boolean flesh = o.entity().cannibalism().eatingFlesh();
        // A predator's own tasted sweetness (never choosePrey, never nutrition, #137): at and above RELISH_TASTY the swallow visibly
        // relishes it instead of the plain happy/fed every other fresh bite gets (the activityFace yield above lets this face through).
        boolean tasty = o.entity().getVariant().isPredator() && swallowed.sweetness() >= Sweetness.RELISH_TASTY;
        if (tasty) GameplayLog.event(o.entity(), "meal", "predator relish sweetness={} tasty={} relief={} nutrition={} -> {}",
                swallowed.sweetness(), tasty, Math.round(Sweetness.relish(swallowed.sweetness()) * 100) / 100f, nutritionBefore, o.nutrition());
        if (!coughing()) {
            if (tasty) Performances.play(o.entity(), "joy.meal_tasty",
                    Facts.of(o.entity().mind().pick("predator_meal_tasty", "fed")).state(content ? "swallow" : ""), () -> !coughing());
            else if (swallowed.odor() >= 40 || flesh) Performances.play(o.entity(), "sad.bitter_swallow",
                    Facts.of(flesh ? "" : "bitter").state(content ? "swallow" : ""));
            else Performances.play(o.entity(), "joy.meal_swallow", Facts.of("fed").state(content ? "swallow" : ""));
        }
        if (bowlMeal) { bowlMeal = false; o.entity().pet().routineCompleted(Ability.FOOD_GUARD); }
    }
    boolean preparedMeal() { return preparedMeal; }
    void bowlMeal() { bowlMeal = true; }
    boolean fromBowl() { return bowlMeal; }
    boolean beginDose(ItemStack one, UUID player, boolean returnBottle) {
        if (!mouthForMeal() || !makeRoom("dose") || !occupancy().acquireMeal(one.copy())) return false;
        o.temperature().stop();
        syncBodyFood();
        mealVerdict = Verdict.PLAIN;
        feeder=player;sharedMeal=true;content=false; meltFace = meltTail = finishFace = null; o.doses().returnBottle(returnBottle);mealTicks=1;chewExtra=0;
        return true;
    }
    private boolean spit(ItemStack item) {
        var dropped = ItemContact.releaseSupported(o.entity(), item, 60);
        if (dropped == null) {
            GameplayLog.limited(o.entity(), "meal", "spit_refused", 200, "spit release refused item={} count={}", item.getItem(), item.getCount());
            return false;
        }
        rememberComplaint(item.getItem());
        Performances.play(o.entity(), "disgust.food_spit", Facts.of("food_spit").band(feeder != null ? "offered" : "alone"));
        GameplayLog.event(o.entity(), "meal", "spat item={} grade={} pickiness={} taste={} nutrition={} verdict=REFUSE feeder={} tick={} drop={}",
                item.getItem(), FoodTaste.grade(item).id(), o.pickiness(), tasteFor(feeder), o.nutrition(), feeder, mealTicks, dropped.getUUID());
        return true;
    }
    boolean releaseForInterrupt() {
        if (braidHasFood()) {
            var body = o.entity();
            var route = tuftMeal.route();
            var tip = tuftReleaseRefusedAt == null
                    ? route.tip(body, (o.level().getGameTime() - tuftMeal.start()) / 20f) : ContactGeometry.braidTip(body);
            boolean released = occupancy().releaseMeal(one -> {
                if (tuftMeal.source().restore().test(one)) {
                    GameplayLog.event(body, "meal", "braid returned item={} clip={}", one.getItem(), route.id());
                    return true;
                }
                var drop = ItemContact.hasReleaseSupport(body, tip) ? ItemContact.release(body, one, tip, Vec3.ZERO) : null;
                if (drop == null) return false;
                GameplayLog.event(body, "meal", "braid interrupted item={} drop={} clip={}", one.getItem(), drop.getUUID(), route.id());
                return true;
            }, bite -> false);
            if (released) clearTransfer();
            else {
                tuftReleaseRefusedAt = body.blockPosition();
                GameplayLog.limited(body, "meal", "braid_release_refused", 200, "braid release refused item={} tip={}", mouth().getItem(), tip);
            }
            return released;
        }
        return !hasMouthFood() || occupancy().releaseMeal(mouth -> {
            ItemEntity dropped = ItemContact.releaseSupported(o.entity(), mouth, 60);
            if (dropped == null && (o.entity().isInWaterOrBubble() || o.entity().operations().squeezedInHand()))
                dropped = ItemContact.release(o.entity(), mouth, 60);
            if (dropped == null) {
                refusedSpitAt = MouthPlacement.position(o.entity());
                GameplayLog.limited(o.entity(),"meal","release_refused",200,"interrupt release refused item={} count={} phaseTick={}",mouth.getItem(),mouth.getCount(),mealTicks);
                return false; // Retain the owned serving if spawning was rejected.
            }
            GameplayLog.event(o.entity(),"meal","interrupted item={} count={} phaseTick={} drop={}",mouth.getItem(),mouth.getCount(),mealTicks,dropped.getUUID());
            return true;
        }, bite -> {
            releaseBite(bite, "interrupted");
            return true;
        });
    }
    void clearInterrupted() {
        syncBodyFood();
        clearTransfer();
        content = false; gloating = false; meltFace = meltTail = finishFace = null;
    }
    void save(CompoundTag tag) {
        if (waitedForTreat) tag.putBoolean("WaitedForTreat", true);
        if (offeredForDemand) tag.putBoolean("OfferedForDemand", true);
        if (sweetFeedback != null) tag.putString("SweetFeedback", sweetFeedback.key());
        tag.putInt("MealTicks", mealTicks); tag.putInt("ChewExtra", chewExtra); tag.putBoolean("SharedMeal", sharedMeal); tag.putBoolean("PreparedMeal",preparedMeal); tag.putBoolean("BowlMeal",
                bowlMeal); if (feeder != null) tag.putUUID("Feeder", feeder);
        if (lastFeeder != null && o.level().getGameTime() - lastFedAt < RECENT_FEED_TICKS) {
            tag.putUUID("LastFeeder", lastFeeder);
            tag.putLong("LastFedAt", lastFedAt);
        }
        if (mealVerdict == Verdict.REFUSE) tag.putBoolean("SpitMeal", true);
        if (refusedSpitAt != null) {
            tag.putDouble("RefusedSpitX", refusedSpitAt.x);
            tag.putDouble("RefusedSpitY", refusedSpitAt.y);
            tag.putDouble("RefusedSpitZ", refusedSpitAt.z);
        }
        if (cropWarning != null) {
            tag.putUUID("CropGuard", cropWarning.guard());
            tag.putInt("CropYieldAt", cropWarning.yieldAt());
        }
    }
    void load(CompoundTag tag) {
        waitedForTreat = tag.getBoolean("WaitedForTreat");
        offeredForDemand = tag.getBoolean("OfferedForDemand");
        sweetFeedback = null;
        String feedback = tag.getString("SweetFeedback");
        for (Ability skill : Ability.values()) if (skill.key().equals(feedback)) sweetFeedback = skill;
        ItemStack held = mouth();
        chewExtra = Math.clamp(tag.getInt("ChewExtra"), 0, MAX_CHEW_EXTRA);
        mealTicks = hasMouthFood() ? Math.clamp(tag.getInt("MealTicks"), 1, SLOW_SWALLOW_TICK + chewExtra - 1) : 0;
        if (held.isEmpty() || Consumables.oral(held)) {
            mealVerdict = Verdict.PLAIN;
            mealTicks = Math.min(mealTicks, SWALLOW_TICK + chewExtra - 1);
        } else {
            mealVerdict = tag.getBoolean("SpitMeal") ? Verdict.REFUSE : null;
        }
        content = false; gloating = false; meltFace = meltTail = finishFace = null;
        refusedSpitAt = tag.contains("RefusedSpitX")
                ? new Vec3(tag.getDouble("RefusedSpitX"), tag.getDouble("RefusedSpitY"), tag.getDouble("RefusedSpitZ")) : null;
        cropWarning = tag.hasUUID("CropGuard") ? new CropWarning(tag.getUUID("CropGuard"), tag.getInt("CropYieldAt")) : null;
        sharedMeal=tag.getBoolean("SharedMeal"); preparedMeal=tag.getBoolean("PreparedMeal")
                || InfantFood.isMash(mouth()); bowlMeal=tag.getBoolean("BowlMeal"); feeder=tag.hasUUID("Feeder")?tag.getUUID("Feeder"):null;
        lastFeeder = tag.hasUUID("LastFeeder") ? tag.getUUID("LastFeeder") : null;
        lastFedAt = tag.getLong("LastFedAt");
        syncBodyFood();
    }

    private void loseBodyFood() {
        BodyFood.Bite bodyFood = mouthBodyFood();
        if (bodyFood.isEmpty()) return;
        releaseBite(bodyFood, "snatched");
        occupancy().clear(Purpose.MEAL);
        syncBodyFood();
    }

    /**
     * A mouthful leaves the mouth unswallowed. If it came out of world remains that are still within reach of the mouth it goes back
     * into them (the spit flies to the remains and their filling is restored); otherwise it is spat out and lost, as a live bite always is.
     */
    private void releaseBite(BodyFood.Bite bite, String why) {
        var body = o.entity();
        Vec3 mouth = MouthPlacement.position(body);
        RemainsEntity remains = bite.source() != null && o.level() instanceof ServerLevel server
                && server.getEntity(bite.source()) instanceof RemainsEntity found ? found : null;
        boolean returned = remains != null && remains.getBoundingBox().distanceToSqr(mouth) <= BITE_RETURN_REACH * BITE_RETURN_REACH
                && CorpseFood.give(remains, bite);
        BodyEffects.emit(body, "spit", bite.portions(), mouth, returned ? remains.position().add(0, remains.getBbHeight(), 0).subtract(mouth) : body.getLookAngle());
        GameplayLog.event(body, "meal", "{} bodyFood portions={} phaseTick={} source={} returned={}",
                why, bite.portions(), mealTicks, bite.source(), returned);
    }

    private void syncBodyFood() { o.entity().syncMouthBodyFood(mouthBodyFood()); }

}
