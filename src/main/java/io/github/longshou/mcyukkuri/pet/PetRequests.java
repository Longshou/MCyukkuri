package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.entity.DomainHooks;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.life.Duty;
import io.github.longshou.mcyukkuri.life.Sweets;
import io.github.longshou.mcyukkuri.life.WrapStrain;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.life.NeedWarnings;
import io.github.longshou.mcyukkuri.perception.Belief;
import io.github.longshou.mcyukkuri.perception.Knowledge;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath;
import io.github.longshou.mcyukkuri.pet.stage.Staging;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import java.util.Locale;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * A pet that wants something tells its owner (docs/FEATURES.md): near the owner it shows an icon card above its head,
 * voices the need and waits. An answer raises trust and lowers stress; ignoring it repeatedly makes the pet sulk. Server-authoritative and
 * driven by game ticks only. All numbers are project-original.
 */
public final class PetRequests {
    public enum Kind { FOOD, WARM, NUZZLE, PLAY, SNACK, WALK, WATER, HOME_WATER, TOILET, UNCOAT }
    private static final int REQUEST_MASK = (1 << Kind.values().length) - 1;
    /** Ticks between looks for a need, between two requests of one pet, a request's lifetime; requests per pet and per owner and game day. */
    public static final int INTERVAL = 100, COOLDOWN = 2400, LIFETIME = 1200, PER_DAY = 6, PER_OWNER = 12;
    /** Unanswered requests (owner close by) in one day before the pet sulks; metres of walk that answer a walk request; the owner's reach. */
    public static final int SULK_AT = 3, WALK_METERS = 40, RANGE = 16;
    private final YukkuriEntity animal;
    private Kind pending;
    private int left, today, answered, ignoredNear, hinted, expiredNeeds, baseAffection, baseBoredom;
    private long lastAt = Long.MIN_VALUE / 2;
    private boolean sulked;
    private double walked;
    private UUID card;

    public PetRequests(YukkuriEntity animal) { this.animal = animal; }

    public Kind pending() { return pending; }
    public int today() { return today; }
    public int answeredToday() { return answered; }
    public int ignoredToday() { return ignoredNear; }
    public boolean sulking() { return sulked; }
    private ServerLevel level() { return (ServerLevel) animal.level(); }
    private Vec3 markPos() { return animal.position().add(0, animal.getBbHeight() + .75, 0); }
    public static String key(Kind kind) { return kind.name().toLowerCase(Locale.ROOT); }

    /** PetCare.rollDay resets the request budget and yesterday's sulk state. */
    void newDay(boolean continued) {
        today = answered = ignoredNear = hinted = 0; sulked = false;
    }

    public void tick() {
        if (pending != null) {
            if (!animal.isAlive() || !animal.pet().isPet()) {
                GameplayLog.event(animal,"request","cancelled kind={} owner={} alive={} remainingTicks={}",
                        pending,animal.pet().owner(),animal.isAlive(),left);
                clear(); return;
            }
            if (animal.tickCount % 10 == 3) {
                var how = satisfied();
                if (how != null) { resolve(how, how == Closure.FOUND ? "discovered" : "own"); return; }
            }
            if (--left <= 0) expire();
            return;
        }
        if (animal.tickCount % INTERVAL == 37) consider();
    }

    // choosing a need
    private boolean ownerHas(Player owner, ItemStack match) {
        var inv = owner.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) if (inv.getItem(i).is(match.getItem())) return true;
        return false;
    }
    private Kind pick(Player owner) {
        var life = animal.life(); var daily = animal.dailyLife(); var pet = animal.pet();
        // A pregnant pet wearing a raincoat asks for help taking it off before birth.
        if (ready(Kind.UNCOAT) && pet.care().raincoatBirthAsking()) return Kind.UNCOAT;
        // A body wrapped up with a load it cannot get rid of asks to be let out before anything else.
        if (ready(Kind.TOILET) && pet.care().swaddled() && life.wrapAsking()) return Kind.TOILET;
        if (ready(Kind.FOOD) && life.nutrition() < 45
                && animal.family().canEatIndependently() && animal.childhood().canEatSolid() && !life.hasBowlFood(Knowledge.WORTH_A_LOOK)) return Kind.FOOD;
        // A body checks its own fixtures before it begs: a bowl or waterer it believes stocked, or has not looked at, is worth a walk first.
        if (ready(Kind.WATER) && life.dryness() >= YukkuriLife.THIRST_THRESHOLD && !life.hasDrink(Knowledge.WORTH_A_LOOK)) return Kind.WATER;
        if (ready(Kind.WARM) && life.temperature().cold() && !pet.care().swaddled()) return Kind.WARM;
        // Kept off the water it lives on: it tells its keeper long before that begins to weigh on its mind.
        if (ready(Kind.HOME_WATER) && DomainHooks.longAway(animal)) return Kind.HOME_WATER;
        // Survival needs still voice, while casual asks wait until any undecided secret-brood case resolves.
        if (pet.discovery().hasOpenCase()) return null;
        if (ready(Kind.NUZZLE) && daily.affectionNeed() >= 65) return Kind.NUZZLE;
        if (ready(Kind.PLAY) && daily.boredom() >= 65) return Kind.PLAY;
        if (ready(Kind.SNACK) && (life.personality().temperament().is(Gate.SELFISH) || pet.spoilStep().atLeast(SpoilSteps.Step.DEMANDING))
                && RulesMath.demandsSnack(pet.obedience())
                && life.nutrition() <= Sweets.FULL
                && pet.care().snacksToday() < Sweets.DAILY_FREE) return Kind.SNACK;
        if (ready(Kind.WALK) && daily.boredom() >= 50 && level().isDay() && !level().isRaining()
                && animal.family().adult() && !animal.isLeashed()
                && ownerHas(owner, new ItemStack(Items.LEAD))) return Kind.WALK;
        return null;
    }
    private boolean ready(Kind kind) { return (expiredNeeds & 1 << kind.ordinal()) == 0; }
    private void relieved(Kind kind) { expiredNeeds &= ~(1 << kind.ordinal()); }
    private static boolean waterAnswered(YukkuriLife life) { return life.dryness() <= 25 || life.hasDrink(Knowledge.KNOWN_STOCKED); }

    /** Sample the existing need values at the request cadence, even during cooldown or while the owner is away. */
    private void observeRelief() {
        if (expiredNeeds == 0) return;
        var life = animal.life();
        var daily = animal.dailyLife();
        if (life.nutrition() >= 55) relieved(Kind.FOOD);
        if (!life.wrapAsking()) relieved(Kind.TOILET);
        else if (!ready(Kind.TOILET) && animal.pet().care().swaddled()
                && animal.level().getGameTime() - lastAt >= WrapStrain.petToiletRepeatDelay(life.personality().temperament(), life.wrapStuck()))
            relieved(Kind.TOILET);
        if (!animal.pet().care().raincoatBirthAsking()) relieved(Kind.UNCOAT);
        if (!ready(Kind.WATER) && waterAnswered(life)) relieved(Kind.WATER);
        if (!life.temperature().cold() || animal.pet().care().swaddled()) relieved(Kind.WARM);
        if (daily.affectionNeed() <= 50) relieved(Kind.NUZZLE);
        if (daily.boredom() <= 50) relieved(Kind.PLAY);
        if (life.nutrition() > Sweets.FULL) relieved(Kind.SNACK);
        if (!DomainHooks.longAway(animal)) relieved(Kind.HOME_WATER);
        if (daily.boredom() <= 40 || animal.isLeashed()) relieved(Kind.WALK);
    }
    private int ownerTotal(Player owner) {
        int sum = 0;
        for (var y : level().getEntitiesOfClass(YukkuriEntity.class, owner.getBoundingBox().inflate(48), o -> o.isAlive() && o.pet().ownedBy(owner.getUUID())))
            sum += y.pet().care().requests().today;
        return sum;
    }
    public boolean ownerListening() { return ownerNear() != null; }
    private Player ownerNear() {
        var pet = animal.pet(); var owner = pet.owner() == null ? null : animal.level().getPlayerByUUID(pet.owner());
        return owner != null && owner.isAlive() && !owner.isSpectator() && owner.distanceToSqr(animal) <= RANGE * RANGE && owner.hasLineOfSight(animal) ? owner : null;
    }
    private void consider() {
        var pet = animal.pet();
        if (!pet.isPet()) { expiredNeeds = 0; return; }
        observeRelief();
        if (pet.busy() || !pet.calm() || pet.lessons().awaitingFeedback() || pet.care().habitWindow()
                || pet.conscience().answeringRule() || animal.duty().holds(Duty.Kind.RULES)) return;
        long now = animal.level().getGameTime();
        var life = animal.life();
        boolean stuckWrap = pet.care().swaddled() && life.wrapStuck();
        boolean askWrap = pet.care().swaddled() && life.wrapAsking();
        int cooldown = (int) Math.round(COOLDOWN * (sulked ? 3 : 1) * SpoilSteps.requestCooldownFactor(pet.spoilLevel()));
        boolean ordinaryReady = now - lastAt >= cooldown && today < PER_DAY;
        boolean toiletReady = askWrap && now - lastAt >= WrapStrain.petToiletRepeatDelay(life.personality().temperament(), stuckWrap)
                && (today < PER_DAY || stuckWrap);
        if (!ordinaryReady && !toiletReady) return;
        var owner = ownerNear();
        if (owner == null) return;
        boolean canOrdinary = ordinaryReady && ownerTotal(owner) < PER_OWNER;
        boolean canToilet = toiletReady && (ownerTotal(owner) < PER_OWNER || stuckWrap);
        if (!canOrdinary && !canToilet) return;
        var kind = canOrdinary ? pick(owner) : ready(Kind.TOILET) ? Kind.TOILET : null;
        if (kind == Kind.TOILET && !canToilet) return;
        if (kind != null) start(kind, owner);
    }

    private static boolean isCasual(Kind kind) {
        return kind == Kind.NUZZLE || kind == Kind.PLAY || kind == Kind.SNACK || kind == Kind.WALK;
    }
    // the request itself
    private boolean start(Kind kind, Player owner) {
        // One outcome per ask: the request exists only with its voice. A voice the body's own face refused leaves nothing behind (no
        // budget spent, no cooldown), and the next look tries again.
        if (!voice(kind)) return false;
        pending = kind; left = LIFETIME; lastAt = animal.level().getGameTime(); today++; walked = 0;
        baseAffection = animal.dailyLife().affectionNeed(); baseBoredom = animal.dailyLife().boredom();
        if (kind == Kind.WARM) animal.mind().felt(EmotionEvent.CHILLED);
        if ((hinted & 1 << kind.ordinal()) == 0) {
            hinted |= 1 << kind.ordinal();
            owner.displayClientMessage(Component.translatable("pet.mcyukkuri.request." + key(kind), animal.getDisplayName()), true);
        }
        GameplayLog.event(animal,"request","started kind={} owner={} today={} nutrition={} affectionNeed={} boredom={} dryness={}",
                kind,owner.getUUID(),today,animal.life().nutrition(),baseAffection,baseBoredom,animal.life().dryness());
        return true;
    }
    /** Action, face, speech and the icon card of the request (also repeated by "ask"); false when the face was refused and nothing was shown. */
    private boolean voice(Kind kind) {
        String event = switch (kind) {
            case FOOD -> "ask_food";
            case WATER -> "ask_water";
            case WARM -> "cold_ask_warm";
            case NUZZLE -> "want_nuzzle";
            case PLAY -> "ask_play";
            case SNACK -> "ask_snack";
            case WALK -> "ask_walk";
            case HOME_WATER -> "want_water_home";
            case TOILET -> animal.life().wrapStuck() ? "wrap_stuck" : "wrap_ask";
            case UNCOAT -> "raincoat_birth_ask";
        };
        var personality = animal.life().personality();
        var bond = personality.relation(animal.pet().owner());
        double esteem = SocialDisposition.selfEsteem(animal);
        double wary = SocialDisposition.wariness(animal, bond);
        double insistence = SocialDisposition.insistence(personality, esteem, wary, bond);
        boolean predator = animal.getVariant().isPredator();
        boolean threatens = !predator && animal.pet().puffsAtOwner();
        boolean demand = threatens && (kind == Kind.FOOD || kind == Kind.SNACK) && wary < .5
                && (NeedWarnings.insistence(personality.temperament()) >= .75 || animal.pet().spoilStep().atLeast(SpoilSteps.Step.DEMANDING));
        String band = kind == Kind.WATER ? animal.life().dryness() >= 70 ? "thirsty" : "water"
                : kind == Kind.WARM ? wary >= .5 ? "wary" : "warm"
                : wary >= .5 ? predator || kind == Kind.HOME_WATER ? "water" : "wary"
                : threatens && insistence >= .52 ? "insist"
                : switch (kind) { case FOOD -> predator ? "water" : "food"; case WALK -> "walk"; case HOME_WATER -> "water"; default -> "plain"; };
        var facts = Facts.of(event).band(demand ? "demand" : band).to(animal.pet().presentOwner());
        // the insulting demand line is for strays facing strangers; a pet asks its keeper
        String moment = kind == Kind.TOILET ? (animal.life().wrapStuck() ? "sad.wrap_stuck" : "sad.need_care")
                : kind == Kind.UNCOAT ? "sad.need_care" : "anger.request_voice";
        boolean shown = kind == Kind.TOILET
                ? (animal.life().wrapStuck() ? Performances.play(animal, "sad.wrap_stuck", facts)
                        : Performances.play(animal, "sad.need_care", facts))
                : kind == Kind.UNCOAT ? Performances.play(animal, "sad.need_care", facts)
                : Performances.play(animal, "anger.request_voice", facts);
        if (!shown) return false;
        GameplayLog.event(animal,"request","beat=ask face={} line={} kind={}",
                Performances.face(moment, facts),event,kind);
        dropCard();
        var at = markPos();
        card = switch (kind) {
            case FOOD -> Staging.itemCard(level(), at, new ItemStack(ModItems.FOOD_BOWL.get()), 100, .55f);
            case WATER -> Staging.itemCard(level(), at, new ItemStack(ModItems.WATERER.get()), 100, .55f);
            case WARM -> Staging.itemCard(level(), at, new ItemStack(ModItems.SWADDLE_CLOTH.get()), 100, .55f);
            case NUZZLE -> Staging.card(level(), at, Component.literal("♥"), 100, 1.5f);
            case PLAY -> Staging.itemCard(level(), at, new ItemStack(ModItems.TOY.get()), 100, .55f);
            case SNACK -> Staging.itemCard(level(), at, new ItemStack(ModItems.SWEET_CANDY.get()), 100, .55f);
            case WALK -> Staging.itemCard(level(), at, new ItemStack(Items.LEAD), 100, .55f);
            case HOME_WATER -> Staging.itemCard(level(), at, new ItemStack(Items.WATER_BUCKET), 100, .55f);
            case TOILET -> Staging.itemCard(level(), at, new ItemStack(ModItems.TOILET.get()), 100, .55f);
            case UNCOAT -> Staging.itemCard(level(), at, new ItemStack(ModItems.RAINCOAT.get()), 100, .55f);
        };
        return true;
    }
    private void dropCard() { if (card != null) Staging.removeCard(level(), card); card = null; }
    private void clear() { pending = null; left = 0; dropCard(); }

    /**
     * How the request ended, if it has: food or water the body now knows is in reach (it saw the fixture stocked), warmth, comfort, play,
     * a treat or the walk. Null while it is still open.
     */
    private Closure satisfied() {
        var life = animal.life(); var daily = animal.dailyLife();
        return switch (pending) {
            case FOOD -> life.nutrition() >= 60 ? Closure.MET : life.hasBowlFood(Knowledge.KNOWN_STOCKED) ? Closure.FOUND : null;
            case WATER -> life.dryness() <= 25 ? Closure.MET : life.hasDrink(Knowledge.KNOWN_STOCKED) ? Closure.FOUND : null;
            case WARM -> !life.temperature().cold() || animal.pet().care().swaddled() ? Closure.GIVEN : null;
            case NUZZLE -> daily.affectionNeed() <= baseAffection - 15 ? Closure.GIVEN : null;
            case PLAY -> daily.boredom() <= baseBoredom - 15 ? Closure.GIVEN : null;
            case WALK -> walked >= WALK_METERS ? Closure.GIVEN : null;
            case SNACK -> null; // answered by the sweet itself (PetCare.snackEaten)
            case HOME_WATER -> DomainHooks.longAway(animal) ? null : Closure.GIVEN;
            case TOILET -> !animal.pet().care().swaddled() ? Closure.GIVEN : !life.wrapAsking() ? Closure.MET : null;
            case UNCOAT -> !animal.pet().care().raincoated() || !animal.pet().care().raincoatBirthAsking() ? Closure.MET : null;
        };
    }

    /** Whether the need behind a water or food request is met in the world, seen or not: scores the owner, never moves the body. */
    private boolean metUnseen(Kind kind) {
        var life = animal.life();
        return switch (kind) {
            case FOOD -> life.nutrition() >= 60 || life.hasBowlFood(Knowledge.ACTUAL);
            case WATER -> life.dryness() <= 25 || life.hasDrink(Knowledge.ACTUAL);
            default -> false;
        };
    }
    /** The body has just seen a fixture stocked that it did not know, or thought empty, for a need it feels. An open request of that kind closes through {@link #satisfied()}; with none open, only the beat. */
    public void found(Kind kind) {
        if (animal.pet().isPet() && pending != kind) pleased(kind, "discovered");
    }
    /** Another source answered the pending request of this kind (a sweet, a gentle word, ...). */
    public void answer(Kind kind) {
        relieved(kind);
        if (pending == kind) resolve(Closure.GIVEN, "own");
    }
    /**
     * The body saw or heard its water or food being put out (CareBlockEntity). Heard counts as seen: the owner is thanked as if it had
     * been in view; a pour by someone else, or none, is only the body's own pleasure at the supply.
     */
    public void witnessed(Kind kind, Entity actor, Senses.Via via) {
        if (pending != kind) return;
        boolean owner = actor != null && animal.pet().ownedBy(actor.getUUID());
        resolve(owner ? Closure.THANKED : Closure.FOUND, via.name().toLowerCase(Locale.ROOT));
    }
    /** Mouth occupancy and nutrition have already committed; only that meal writes its feeder's relationship. */
    public boolean swallowed(UUID feeder, boolean ordinaryFood) {
        if (!ordinaryFood || !animal.pet().isPet()) return false;
        if (animal.life().nutrition() >= 55) relieved(Kind.FOOD);
        boolean ownerFed = animal.pet().ownedBy(feeder);
        if (pending != Kind.FOOD || !ownerFed && animal.life().nutrition() < 60) return false;
        resolve(Closure.GIVEN, "own");
        return ownerFed;
    }
    /** The owner walked the pet on the lead for this many blocks. */
    public void walked(double metres) { if (pending == Kind.WALK) walked += metres; }

    /** How a request ended. Only the owner's own answer (given, or perceived being done) is credited to the owner. */
    private enum Closure {
        /** The owner answered it. */ GIVEN,
        /** The body saw or heard the owner put the water or food out. */ THANKED,
        /** The body found the supply stocked (or heard it filled by no one it knows): pleased at the supply, nothing owed. */ FOUND,
        /** The need was met some other way (it drank, it ate, rain): quiet relief. */ MET
    }

    private void resolve(Closure how, String via) {
        var owner = animal.pet().owner();
        var kind=pending; int remaining=left,stressBefore=animal.pet().stress();
        clear(); answered++;
        var pet = animal.pet();
        boolean meal = kind == Kind.FOOD || kind == Kind.SNACK, credited = how == Closure.GIVEN || how == Closure.THANKED;
        if (credited && owner != null && !meal) { animal.life().personality().answeredRequest(owner); pet.contact(owner, true); }
        pet.addStress(-2);
        if (credited && !meal) {
            Performances.play(animal, "joy.request_thanks", Facts.of("request_thanks").to(animal.pet().presentOwner()));
            GameplayLog.event(animal,"request","beat=thanks face=happy line=request_thanks kind={} via={}",kind,via);
        }
        if (credited) Staging.sparkle(level(), markPos());
        if (how == Closure.FOUND) pleased(kind, via);
        GameplayLog.event(animal,"request","satisfied kind={} owner={} remainingTicks={} walked={} answeredToday={} stress={} -> {} via={}",
                kind,owner,remaining,walked,answered,stressBefore,pet.stress(),via);
    }

    /**
     * The pleased beat of a body that found its water or food stocked: about the supply, not about the owner. A hungry body drools
     * and cheers the food; a mild thirst is content, a parched one only sighs with relief (no existing water line fits it).
     */
    private void pleased(Kind kind, String via) {
        var life = animal.life();
        boolean food = kind == Kind.FOOD;
        boolean pressing = (food ? Belief.foodUrgency(life.nutrition()) : Belief.waterUrgency(life.dryness())) >= .5;
        boolean drool = food && pressing;
        boolean calm = animal.pet().calm() && !animal.strongMoment() && !animal.mind().feeling().subdued();
        if (!drool && !calm) return;
        String line = food ? "food_found_bowl" : pressing || !calm ? "" : "mood_good";
        var facts = Facts.of(line).band(pressing ? "pressing" : "");
        String face = Performances.face(drool ? "body.supply_found_drool" : "joy.supply_found", facts);
        if (drool) Performances.play(animal, "body.supply_found_drool", facts);
        else Performances.play(animal, "joy.supply_found", facts);
        GameplayLog.event(animal,"request","beat=discovered face={} line={} kind={} via={}",face,line.isEmpty() ? "-" : line,kind,via);
    }
    private void expire() {
        var kind=pending; int stressBefore=animal.pet().stress();
        if (metUnseen(kind)) {
            // Filled behind its back: the owner did answer, so no ignored count, no sulk and no stress.
            clear();
            GameplayLog.event(animal,"request","expired kind={} owner={} outcome=answered_unseen stress={}",kind,animal.pet().owner(),stressBefore);
            return;
        }
        clear();
        expiredNeeds |= 1 << kind.ordinal();
        var pet = animal.pet();
        if (kind == Kind.UNCOAT) pet.care().delayUncoat();
        pet.addStress(1);
        var nearbyOwner=ownerNear();
        if (nearbyOwner == null) {
            GameplayLog.event(animal,"request","expired kind={} owner={} ownerNearby=false stress={} -> {}",
                    kind,pet.owner(),stressBefore,pet.stress());
            return; // nobody was there to hear it
        }
        if (kind == Kind.SNACK || (kind == Kind.FOOD && animal.life().nutrition() >= 55)) {
            pet.demandDenied(nearbyOwner.getUUID());
        }
        if (++ignoredNear >= SULK_AT && !sulked) {
            sulked = true;
            Performances.play(animal, "anger.request_sulk", Facts.of("request_sulk").to(nearbyOwner));
        }
        GameplayLog.event(animal,"request","expired kind={} owner={} ownerNearby=true ignoredToday={} sulking={} stress={} -> {}",
                kind,nearbyOwner.getUUID(),ignoredNear,sulked,stressBefore,pet.stress());
    }

    /**
     * Urgent pre-birth plea while wearing a raincoat: follows pauses (busy/rules/lessons/sleep/panic),
     * preempts an open casual request without counting it ignored, leaves other urgent requests intact,
     * and repeats its voice without resetting lifetime so an ignored plea expires like other requests.
     * Counts toward daily totals via {@link #start(Kind, Player)}; opening skips the casual {@link #COOLDOWN}
     * and {@link #PER_DAY}/{@link #PER_OWNER} caps.
     */
    public void askUncoat() {
        var pet = animal.pet();
        if (!pet.isPet() || !pet.care().raincoatBirthAsking() || pet.busy() || pet.lessons().awaitingFeedback()
                || pet.care().habitWindow() || pet.conscience().answeringRule() || animal.duty().holds(Duty.Kind.RULES)
                || animal.life().isSleeping() || animal.isPanicking()) return;
        var owner = ownerNear();
        if (owner == null) return;
        switch (RaincoatRules.uncoatAction(pending != null, pending == Kind.UNCOAT, pending != null && isCasual(pending))) {
            case SKIP -> {}
            case REPEAT_VOICE -> voice(Kind.UNCOAT);
            case OPEN -> {
                if (start(Kind.UNCOAT, owner)) relieved(Kind.UNCOAT);
            }
            case PREEMPT -> {
                var replaced = pending;
                int remaining = left;
                if (start(Kind.UNCOAT, owner)) {
                    relieved(Kind.UNCOAT);
                    GameplayLog.event(animal, "request", "preempted kind={} by=UNCOAT owner={} remainingTicks={}",
                            replaced, owner.getUUID(), remaining);
                }
            }
        }
    }

    /** Owner can explicitly refuse an open snack or spoiled-food demand to avoid rewarding shouting. */
    public boolean canDeclineDemand(Player player) {
        return player != null && animal.pet().owned(player) && pending != null
                && (pending == Kind.SNACK || pending == Kind.FOOD && animal.life().nutrition() >= 55);
    }
    public boolean declineDemand(Player player) {
        if (!canDeclineDemand(player)) return false;
        var kind = pending;
        clear();
        expiredNeeds |= 1 << kind.ordinal();
        animal.pet().demandDenied(player.getUUID());
        Performances.play(animal, "anger.request_sulk", Facts.of("request_sulk"));
        GameplayLog.event(animal, "request", "declined kind={} owner={} step={}",
                kind, player.getUUID(), animal.pet().spoilStep().id());
        return true;
    }

    /** "Ask how it is" with a request open: the pet says it again. Returns whether there was one. */
    public boolean repeat() {
        if (pending == null) return false;
        voice(pending);
        return true;
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("Today", today); tag.putInt("Answered", answered); tag.putInt("Ignored", ignoredNear); tag.putInt("Hinted", hinted);
        tag.putLong("LastAt", lastAt); tag.putBoolean("Sulked", sulked); tag.putInt("ExpiredNeeds", expiredNeeds);
        return tag;
    }
    public void load(CompoundTag tag) {
        clearQuiet();
        today = Math.clamp(tag.getInt("Today"), 0, 99); answered = Math.clamp(tag.getInt("Answered"), 0, 99);
        ignoredNear = Math.clamp(tag.getInt("Ignored"), 0, 99); hinted = tag.getInt("Hinted") & REQUEST_MASK;
        expiredNeeds = tag.getInt("ExpiredNeeds") & REQUEST_MASK;
        lastAt = tag.contains("LastAt") ? tag.getLong("LastAt") : Long.MIN_VALUE / 2; sulked = tag.getBoolean("Sulked");
    }
    private void clearQuiet() { pending = null; left = 0; card = null; }
}
