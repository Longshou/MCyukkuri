package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.mind.Sweetness;
import io.github.longshou.mcyukkuri.human.HumanNpc;

import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.interaction.AnswerBeat;
import io.github.longshou.mcyukkuri.interaction.CareAction;
import io.github.longshou.mcyukkuri.interaction.OperationLife;
import io.github.longshou.mcyukkuri.item.SwaddleStyle;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath.Feedback;
import io.github.longshou.mcyukkuri.pet.stage.Staging;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Moments;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * Everyday care of an owner's pet that is not part of the badge record: sweets, habit praise, requests, walks and swaddle
 * (docs/FEATURES.md). Server-authoritative; it only ticks while the pet is loaded and nothing here depends on frame rate.
 * All counters are per game day (24000 ticks of game time) and reset the first time the pet notices a new day.
 */
public final class PetCare {
    public static final long DAY = 24000L;
    /** Habit praise: ticks the owner has to react, praise gains per game day and owner distance. */
    public static final int HABIT_WINDOW = 80, HABITS_PER_DAY = 6, HABIT_RANGE = 12;
    /** Ticks after one "ask how it is" before the pet's spoken answer and the repeat of its open request are given again. */
    public static final int ASK_COOLDOWN = 100;
    private final YukkuriEntity animal;
    private final PetRequests requests;
    private final PetWalk walk;
    private final PetCommands commands;
    private final Tidying tidying;
    private UUID wearOwner;
    private int swaddleClock;
    private long swaddleOnAt = Long.MIN_VALUE / 2, swaddlePeerAt = Long.MIN_VALUE / 2;
    private int swaddleShrinks, swaddleWrapId;
    private boolean swaddleUnnoticed;
    private final Set<UUID> swaddleShownPeers = new HashSet<>();
    private int day = Integer.MIN_VALUE, snacks, habits, habitLeft;
    /** Wear bit for a fitted raincoat (above paper cover bit 13; never collides with swaddle or leaf bits). */
    public static final int RAINCOAT_WEAR_BIT = 1 << 14;
    private boolean swaddle, raincoat;
    private long nextUncoatAt;
    private SwaddleStyle swaddleStyle = SwaddleStyle.KNIT;
    /** The habit was just done and the pet has not yet looked up for a word about it. */
    private boolean habitAsks;
    /** Non-null when the open habit window came from a home-guard encounter: true reinforces obedience on praise. */
    private Boolean guardPraiseWorthy;
    /** The last wheel click this pet answered (not saved): the same click again close behind it continues a run. */
    private long clickAt = Long.MIN_VALUE / 2;
    private CareAction clickAction;
    /** Transient last observed newcomer settling stage (read-only cache for stage-change logging; never an input). */
    private NewcomerSettling.Stage lastNewcomerStage;

    public PetCare(YukkuriEntity animal) { this.animal = animal; requests = new PetRequests(animal); walk = new PetWalk(animal); commands = new PetCommands(animal); tidying = new Tidying(animal); }
    public PetRequests requests() { return requests; }
    /** A wheel click is answered now; true when it repeats the click before it close behind (the answer then escalates, the stats never do). */
    public boolean clickContinues(long now, CareAction action) {
        boolean continues = action == clickAction && AnswerBeat.continuesRun(now - clickAt);
        clickAt = now;
        clickAction = action;
        return continues;
    }
    /** The owner's voice command this pet is under (come, follow, stay, nest), if any. */
    public PetCommands commands() { return commands; }
    /** Carrying what lies about to a box for the owner. */
    public Tidying tidying() { return tidying; }
    public PetWalk walk() { return walk; }

    // worn gear: the swaddle (a warming cloth for any age) and the raincoat (grown only, rain protection)
    public boolean swaddled() { return swaddle; }
    public boolean raincoated() { return raincoat; }
    /** True while wearing a raincoat with an active live brood close enough to term to ask the owner to remove it. */
    public boolean raincoatBirthAsking() {
        if (!raincoat || animal.level().isClientSide || !animal.pet().isPet()) return false;
        var brood = animal.family().brood();
        if (brood == null || brood.cancelled || brood.complete() || brood.kind != FamilyData.BirthKind.LIVE) return false;
        return RaincoatRules.shouldAskBirthHelp(true, true, brood.duration - brood.elapsed, animal.life().personality().temperament());
    }
    /**
     * Bit 1 swaddle, bits 6-8 the swaddle's style, bit 14 raincoat: what the client draws (the leaf swaddle adds its own bits, YukkuriEntity.wornBits).
     */
    public int wearBits() { return (swaddle ? 2 | swaddleStyle.ordinal() << 6 : 0) | (raincoat ? RAINCOAT_WEAR_BIT : 0); }
    private void syncWear() { animal.syncWear(); }
    private void say(Player player, String key) { player.displayClientMessage(Component.translatable("pet.mcyukkuri." + key, animal.getDisplayName()), true); }
    /** Right-click with the swaddle cloth: wrap the owner's own pet at any growth stage. */
    public boolean putOnSwaddle(Player player, ItemStack stack) {
        var pet = animal.pet();
        String why = swaddle ? "already"
                : raincoat ? "raincoat"
                : animal.isInWaterOrBubble() || animal.isOnFire() || animal.isPanicking() ? "not_calm" : null;
        if (why != null) { say(player, "swaddle.refuse." + why); return false; }
        swaddle = true; swaddleStyle = SwaddleStyle.of(stack); wearOwner = player.getUUID(); swaddleClock = 0;
        animal.life().beginWrap();
        swaddleOnAt = animal.level().getGameTime(); swaddlePeerAt = swaddleOnAt + 120;
        swaddleShrinks = 0; swaddleWrapId++; swaddleShownPeers.clear(); swaddleUnnoticed = false;
        syncWear();
        if (!player.getAbilities().instabuild) stack.shrink(1);
        var feeling = swaddleFeeling(player.getUUID());
        GameplayLog.event(animal, "interaction", "swaddle on player={} style={} feeling={}", player.getUUID(), swaddleStyle.id, feeling.id());
        pet.contact(player.getUUID(), true);
        if (swaddleBeatState().canPerform()) playSwaddlePutOn(feeling, player);
        else if (animal.life().isSleeping() && !animal.body().dying() && animal.hurtTime == 0 && !animal.family().birthDuty())
            swaddleUnnoticed = true;
        requests.answer(PetRequests.Kind.WARM);
        return true;
    }
    private SwaddleReaction.BeatState swaddleBeatState() {
        boolean calm = !animal.isPanicking() && !animal.fleeing() && !animal.mind().feeling().terrified()
                && !animal.isInWaterOrBubble() && !animal.isOnFire();
        boolean carried = animal.isPassenger() || animal.family().carry().bound()
                || animal.operations().pose() == OperationLife.Pose.LIFT
                || animal.operations().pose() == OperationLife.Pose.GRIP;
        return new SwaddleReaction.BeatState(animal.isAlive(), swaddle, !animal.life().isSleeping(), calm,
                !animal.operations().active(), animal.hurtTime > 0, animal.body().dying(),
                animal.family().birthDuty(), carried);
    }
    private void clearSwaddleRun() {
        swaddleWrapId++; swaddleUnnoticed = false; swaddleShownPeers.clear();
    }
    private void thenSwaddle(int wrapId, Runnable next) {
        String expected = animal.reactionMoment();
        int wait = expected.isEmpty() ? 0 : Math.max(1, Moments.ticks(expected) - 1);
        PetScenes.later(animal, wait, () -> {
            if (SwaddleReaction.canContinue(swaddleBeatState(), wrapId, swaddleWrapId, expected, animal.reactionMoment()))
                next.run();
        });
    }
    private void playSwaddlePutOn(SwaddleReaction.Feeling feeling, Player player) {
        int wrapId = swaddleWrapId;
        switch (feeling) {
            case ASHAMED -> {
                if (!Performances.play(animal, "shy.swaddled_look", Facts.of("").to(player))) return;
                thenSwaddle(wrapId, () -> {
                    if (!Performances.play(animal, "shy.swaddled_ashamed", Facts.of(feeling.line).to(player))) return;
                    thenSwaddle(wrapId, () -> Performances.play(animal, "fear.swaddled_peep", Facts.of("").to(player)));
                });
            }
            case PROUD -> {
                if (!Performances.play(animal, "neutral.swaddled_look", Facts.of("").to(player))) return;
                thenSwaddle(wrapId, () -> {
                    if (!Performances.play(animal, "joy.swaddled_puff", Facts.of("").to(player))) return;
                    thenSwaddle(wrapId, () -> {
                        if (!Performances.play(animal, "joy.swaddled_proud", Facts.of(feeling.line).to(player))) return;
                        thenSwaddle(wrapId, () -> Performances.play(animal, "joy.swaddled_hop", Facts.of("").to(player)));
                    });
                });
            }
            case WARM -> Performances.play(animal, "joy.swaddled", Facts.of(feeling.line).to(player));
        }
    }
    private void playSwaddleShrink(YukkuriEntity peer) {
        int wrapId = swaddleWrapId;
        if (!Performances.play(animal, "shy.swaddled_shrink", Facts.of(SwaddleReaction.Feeling.ASHAMED.laterLine).to(peer))) return;
        GameplayLog.event(animal, "interaction", "swaddle shrink peer={} style={} kin={}", peer.getUUID(), swaddleStyle.id, Bonds.careOrMate(animal, peer));
        thenSwaddle(wrapId, () -> Performances.play(animal, "fear.swaddled_peep", Facts.of("").to(peer)));
    }
    private void playSwaddleShow(YukkuriEntity peer, int affinity) {
        int wrapId = swaddleWrapId;
        if (!Performances.play(animal, "joy.swaddled_puff", Facts.of("").to(peer))) return;
        GameplayLog.event(animal, "interaction", "swaddle show peer={} style={} affinity={}", peer.getUUID(), swaddleStyle.id, affinity);
        thenSwaddle(wrapId, () -> {
            if (!Performances.play(animal, "joy.swaddled_show", Facts.of(SwaddleReaction.Feeling.PROUD.laterLine).to(peer))) return;
            thenSwaddle(wrapId, () -> Performances.play(animal, "joy.swaddled_hop", Facts.of("").to(peer)));
        });
    }
    private boolean swaddleGrown() { return animal.family().adult() || animal.family().subadult(); }
    private SwaddleReaction.Feeling swaddleFeeling(UUID ownerId) {
        boolean wary = ownerId != null && SocialDisposition.ownerDread(animal, ownerId) >= 0.30;
        return SwaddleReaction.choose(swaddleGrown(), swaddleStyle.id, animal.life().personality().temperament(),
                animal.life().temperature().cold(), wary);
    }
    private void tickSwaddlePeer() {
        if (!swaddleBeatState().canPerform() || animal.hasReaction() || animal.faceHeld()) return;
        UUID ownerId = wearOwner != null ? wearOwner : animal.pet().owner();
        if (swaddleUnnoticed) {
            swaddleUnnoticed = false;
            Player owner = ownerId == null ? null : animal.level().getPlayerByUUID(ownerId);
            playSwaddlePutOn(swaddleFeeling(ownerId), owner);
            return;
        }
        if (!swaddleGrown()) return;
        long now = animal.level().getGameTime();
        if (now < swaddlePeerAt) return;
        var feeling = swaddleFeeling(ownerId);
        if (feeling == SwaddleReaction.Feeling.WARM) return;
        if (feeling == SwaddleReaction.Feeling.ASHAMED && swaddleShrinks > 0) return;
        var world = YukkuriWorldData.get(level());
        var peers = animal.level().getEntitiesOfClass(YukkuriEntity.class, animal.getBoundingBox().inflate(5.0),
                p -> p != animal && p.isAlive() && !p.life().isSleeping() && animal.hasLineOfSight(p));
        for (var peer : peers) {
            boolean kin = Bonds.careOrMate(animal, peer);
            int affinity = world.affinity(animal.getUUID(), peer.getUUID());
            boolean stranger = !kin && affinity < BondLevels.AFFINITY_ACQUAINTED;
            boolean friend = !kin && affinity >= BondLevels.AFFINITY_ACQUAINTED;
            if (SwaddleReaction.wantsShrink(true, feeling, kin || stranger, swaddleShrinks)) {
                if (now - swaddleOnAt < 200 || animal.getRandom().nextFloat() >= SwaddleReaction.SHRINK_CHANCE) {
                    swaddlePeerAt = now + 200;
                    return;
                }
                swaddleShrinks++;
                swaddlePeerAt = now + 1800;
                playSwaddleShrink(peer);
                return;
            }
            if (SwaddleReaction.wantsShow(true, feeling, friend, swaddleShownPeers.contains(peer.getUUID()))) {
                swaddleShownPeers.add(peer.getUUID());
                swaddlePeerAt = now + 900;
                playSwaddleShow(peer, affinity);
                return;
            }
        }
    }
    /** Right-click with the raincoat: fit the owner's own grown pet (subadult or adult). */
    public boolean putOnRaincoat(Player player, ItemStack stack) {
        boolean notCalm = animal.isOnFire() || animal.isPanicking();
        String why = RaincoatRules.canWear(swaddleGrown(), swaddle, raincoat, notCalm);
        if (why != null) { say(player, "raincoat.refuse." + why); return false; }
        raincoat = true; wearOwner = player.getUUID(); nextUncoatAt = 0; syncWear();
        if (!player.getAbilities().instabuild) stack.shrink(1);
        GameplayLog.event(animal, "interaction", "raincoat on player={} wetness={}", player.getUUID(), Math.round(animal.life().wetness()));
        animal.pet().contact(player.getUUID(), true);
        if (!animal.life().isSleeping() && !animal.operations().active() && !animal.body().dying() && animal.hurtTime == 0 && !animal.family().birthDuty())
            animal.showReaction(YukkuriAction.NOD, "open_smile", "", YukkuriAction.NOD.durationTicks(), FaceRules.Tier.MEDIUM, player);
        return true;
    }
    /** CareAction.REMOVE_RAINCOAT. */
    public boolean takeOffRaincoat(Player player) {
        if (!raincoat) return false;
        raincoat = false; nextUncoatAt = 0; syncWear();
        giveRaincoatBack(player);
        requests.answer(PetRequests.Kind.UNCOAT);
        GameplayLog.event(animal, "interaction", "raincoat off reason=owner player={}", player.getUUID());
        return true;
    }
    /** CareAction.UNWRAP. */
    public boolean takeOffSwaddle(Player player) {
        swaddle = false; clearSwaddleRun(); syncWear();
        giveBack(swaddleStyle.stack(), player);
        GameplayLog.event(animal, "interaction", "swaddle off reason=owner player={} style={}", player.getUUID(), swaddleStyle.id);
        return true;
    }
    /** The lead goes back to the player who held it (nothing for creative mode); at a fence post or for a dead holder it drops at the pet. */
    public void returnLead(Entity holder) {
        var lead = new ItemStack(Items.LEAD);
        if (holder instanceof Player p && p.isAlive()) { if (!p.hasInfiniteMaterials() && !p.getInventory().add(lead)) p.drop(lead, false); }
        else animal.spawnAtLocation(lead);
    }
    private void giveBack(ItemStack stack, Player preferred) {
        Player to = preferred != null ? preferred : wearOwner == null ? null : animal.level().getPlayerByUUID(wearOwner);
        if (to != null && to.isAlive() && to.level() == animal.level()) { if (!to.getInventory().add(stack)) to.drop(stack, false); }
        else animal.spawnAtLocation(stack);
    }
    private void giveRaincoatBack(Player preferred) {
        var stack = new ItemStack(ModItems.RAINCOAT.get());
        Player to = preferred != null ? preferred : wearOwner == null ? null : animal.level().getPlayerByUUID(wearOwner);
        if (to != null && to.isAlive() && to.level() == animal.level()) {
            // Vanilla Creative Inventory.add() returns true while dropping overflow on a full bag; check space first.
            boolean fits = !to.hasInfiniteMaterials() || to.getInventory().getSlotWithRemainingSpace(stack) >= 0 || to.getInventory().getFreeSlot() >= 0;
            if (!fits || !to.getInventory().add(stack)) to.drop(stack, false);
        } else animal.spawnAtLocation(stack);
    }
    /** Ownership ends or changes (sale, adoption, abandonment): the lead is released and the worn gear goes back to whoever fitted it.
     *  The same owner taking the pet again (a carrier trip) keeps the gear on. */
    public void ownerChanged(UUID newOwner) {
        if (animal.level().isClientSide) return;
        if (animal.isLeashed()) animal.dropLeash(true, true);
        if (newOwner != null && newOwner.equals(wearOwner)) return;
        stripWear(null);
    }
    /** Death: worn cloth or raincoat stays behind where the pet fell. */
    public void died() {
        if (animal.level().isClientSide) return;
        tidying.abort("died");
        if (animal.isLeashed()) animal.dropLeash(true, true);
        if (swaddle) { animal.spawnAtLocation(swaddleStyle.stack()); GameplayLog.event(animal, "interaction", "swaddle off reason=death dropped=1 style={}", swaddleStyle.id); }
        if (raincoat) { animal.spawnAtLocation(new ItemStack(ModItems.RAINCOAT.get())); GameplayLog.event(animal, "interaction", "raincoat off reason=death dropped=1"); }
        swaddle = false; raincoat = false; nextUncoatAt = 0; clearSwaddleRun(); syncWear();
    }
    /** Ordinary session locks and carrier capture return the lead to its holder. */
    public void released() {
        if (animal.level().isClientSide) return;
        if (animal.isLeashed()) animal.dropLeash(true, true);
        PetPrivileges.note(animal); // about to leave the world in a carrier or a session: the owner's standing is on record
    }
    private void stripWear(Player preferred) {
        if (swaddle) { giveBack(swaddleStyle.stack(), preferred); GameplayLog.event(animal, "interaction", "swaddle off reason=owner_changed style={}", swaddleStyle.id); }
        if (raincoat) { giveRaincoatBack(preferred); GameplayLog.event(animal, "interaction", "raincoat off reason=owner_changed"); }
        swaddle = false; raincoat = false; nextUncoatAt = 0; clearSwaddleRun(); syncWear();
    }
    private void tickWear() {
        if (animal.isLeashed()) {
            var holder = animal.getLeashHolder();
            // Once vanilla resolves the saved holder, release an NPC lead whose walk has ended or did not resume.
            if (holder instanceof HumanNpc npc && !npc.holdsLeadFor(animal)) {
                animal.dropLeash(true, false);
                GameplayLog.event(animal, "pet", "outing lead detached inactive_holder={}", npc.getUUID());
            }
            // A player may only hold the lead of its own pet or of an unowned individual; ownership changing mid-walk releases it.
            if (animal.isLeashed() && holder instanceof Player p && !animal.pet().ownedBy(p.getUUID()) && !animal.status().identity().free())
                animal.dropLeash(true, true);
        }
        if (swaddle) {
            // The cloth comes off by itself when ownership ends, or when it is soaked or burning; it stays on as the wearer grows up.
            if (animal.tickCount % 20 == 5 && (!animal.pet().isPet() || animal.isInWaterOrBubble() || animal.isOnFire())) {
                swaddle = false; clearSwaddleRun(); syncWear(); giveBack(swaddleStyle.stack(), null);
                GameplayLog.event(animal, "interaction", "swaddle off reason={} style={}", !animal.pet().isPet() ? "not_pet"
                        : animal.isOnFire() ? "fire" : "water", swaddleStyle.id);
            } else {
                if (++swaddleClock >= 1200) { swaddleClock = 0; animal.mind().soothe(1, "pet"); } // calms it: stress eases twice as fast while swaddled
                if (animal.tickCount % 40 == 17) tickSwaddlePeer();
            }
        }
        if (raincoat) {
            // Water does not strip the raincoat (immersion still wets the wearer); losing ownership or fire removes and returns it.
            if (animal.tickCount % 20 == 5 && (!animal.pet().isPet() || animal.isOnFire())) {
                raincoat = false; nextUncoatAt = 0; syncWear(); giveRaincoatBack(null);
                GameplayLog.event(animal, "interaction", "raincoat off reason={}", !animal.pet().isPet() ? "not_pet" : "fire");
            } else if (animal.tickCount % 20 == 11) {
                tickRaincoatBirth();
            }
        }
        if (animal.level().getGameTime() % 40 == 0 && animal.visibleWear() != animal.wornBits()) syncWear();
    }
    private void tickRaincoatBirth() {
        if (!raincoatBirthAsking()) { nextUncoatAt = 0; return; }
        long now = animal.level().getGameTime();
        if (now < nextUncoatAt) return;
        nextUncoatAt = RaincoatRules.nextUncoatAt(now, animal.life().personality().temperament());
        requests.askUncoat();
    }
    /** Called when an ignored UNCOAT plea expires so it waits one repeat interval before reopening. */
    void delayUncoat() {
        nextUncoatAt = Math.max(nextUncoatAt, RaincoatRules.nextUncoatAt(animal.level().getGameTime(), animal.life().personality().temperament()));
    }

    private int today() { return (int)(animal.level().getGameTime() / DAY); }
    /** Rolls the daily counters over; returns whether a new day started since the last call. */
    private boolean rollDay() {
        int now = today();
        if (day == now) return false;
        boolean first = day == Integer.MIN_VALUE;
        int yesterdaySnacks = snacks;
        day = now; snacks = 0; habits = 0;
        requests.newDay(!first); walk.newDay();
        if (!first && animal.pet().isPet()) animal.pet().recoverCalmDay(yesterdaySnacks);
        return !first;
    }
    private ServerLevel level() { return (ServerLevel) animal.level(); }

    /** The step last written to the log (not saved: only a change within this session is a transition). */
    private SpoilSteps.Step loggedStep;

    private void logSpoilStep() {
        var step = animal.pet().spoilStep();
        if (loggedStep != null && step != loggedStep)
            GameplayLog.event(animal, "spoil", "step from={} to={} pickiness={} obedience={} selfControl={} friendliness={}",
                    loggedStep.id(), step.id(), animal.life().pickiness(), animal.pet().obedience(),
                    animal.life().personality().selfControl(), animal.life().personality().friendliness());
        loggedStep = step;
    }

    // After the pet uses its bowl or toilet, its owner has a short window to praise it.
    public boolean habitWindow() { return habitLeft > 0; }
    public void habit() {
        if (animal.level().isClientSide || !animal.isAlive() || !animal.pet().isPet() || habitLeft > 0 || animal.pet().lessons().awaitingFeedback()) return;
        rollDay();
        if (habits >= HABITS_PER_DAY) return;
        var owner = animal.level().getPlayerByUUID(animal.pet().owner());
        if (owner == null || !owner.isAlive() || owner.isSpectator() || owner.distanceToSqr(animal) > HABIT_RANGE * HABIT_RANGE || !owner.hasLineOfSight(animal)) return;
        habitLeft = HABIT_WINDOW;
        habitAsks = true;
    }
    /** Opens the existing teaching feedback window after a home-guard response so owner praise/scolding counts. */
    public void guardFeedback(boolean praiseWorthy) {
        if (animal.level().isClientSide || !animal.isAlive() || !animal.pet().isPet() || animal.pet().lessons().awaitingFeedback()) return;
        rollDay();
        habitLeft = HABIT_WINDOW * 2;
        habitAsks = true;
        guardPraiseWorthy = praiseWorthy;
    }
    /** It looks up at its owner and waits for a word about what it has just done; false while another beat of its own still runs or it cannot see its owner. */
    boolean askWord(UUID owner) {
        var to = level().getPlayerByUUID(owner);
        if (to == null || animal.life().isSleeping() || animal.life().mealTicks() > 0 || !Senses.sees(animal, to)) return false;
        if (!Performances.play(animal, "neutral.await_word", Facts.of("").to(to))) return false;
        animal.getLookControl().setLookAt(to, 30, 30);
        return true;
    }
    private Vec3 markPos() { return animal.position().add(0, animal.getBbHeight() + .6, 0); }
    private void closeHabit() { habitLeft = 0; habitAsks = false; guardPraiseWorthy = null; }
    /**
     * The owner's reaction after a care action succeeded (OperationLife and the empty-hand talk). Gentle care inside the habit window is praise
     * (a little stress relief); a reprimand or a flick teaches nothing and only stresses the pet.
     */
    public void affection(Player player) {
        if (!animal.pet().owned(player)) return;
        answerNuzzle();
        animal.life().personality().experienced(Trait.ATTACHMENT, 1, "owner_rub");
        showNewcomerBeat(player, "rub");
    }

    /**
     * Observes a newly bought/adopted pet's settling progress across gentle or rough owner contacts (F16 chain 6).
     * Derived purely from existing mainline relation & personality values; never stores a parallel settling counter.
     */
    public void observeNewcomer(UUID owner, boolean positive) {
        if (animal.level().isClientSide || !animal.pet().ownedBy(owner) || !animal.pet().isPet()) return;
        var personality = animal.life().personality();
        boolean lifted = positive && animal.operations().pose() == OperationLife.Pose.LIFT;
        if (lifted && !personality.recentlyScolded(owner))
            personality.relationshipChanged(owner, 2, -1);
        var assessment = assessNewcomer(owner);
        if (!assessment.stillNewcomer() && lastNewcomerStage == null) return;
        var prev = lastNewcomerStage;
        lastNewcomerStage = assessment.stage();
        if (positive && assessment.stage() != NewcomerSettling.Stage.SLEEP_OK && assessment.attachmentGain() > 0)
            personality.experienced(Trait.ATTACHMENT, assessment.attachmentGain(), "newcomer_contact");
        boolean regressed = prev != null && assessment.stage().ordinal() < prev.ordinal();
        if (lifted && animal.level().getPlayerByUUID(owner) instanceof Player player && assessment.stage() != NewcomerSettling.Stage.SLEEP_OK)
            showNewcomerStage(player, assessment.stage(), "lift");
        GameplayLog.event(animal, "newcomer",
                "stage={} prev={} positive={} regressed={} score={} closeness={} dread={} bold={} att={} friend={} face={} clip={} player={}",
                assessment.stage().id(), prev == null ? "none" : prev.id(), positive, regressed,
                round2(assessment.score()), personality.trust(owner), round2(SocialDisposition.ownerDread(animal, owner)),
                personality.boldness(), personality.attachment(), personality.friendliness(),
                assessment.stage().face, assessment.stage().clip.id(), owner);
    }

    /** Whether the settling ladder has its own beat for this owner's contact (a settled pet has none). */
    public boolean newcomerBeats(Player player) {
        return !animal.level().isClientSide && animal.pet().owned(player) && animal.pet().isPet()
                && assessNewcomer(player.getUUID()).stage() != NewcomerSettling.Stage.SLEEP_OK
                && !animal.pet().conscience().payingTo(player) && !animal.mind().feeling().chastened()
                && SocialDisposition.ownerDread(animal, player.getUUID()) < 0.55;
    }

    private void showNewcomerBeat(Player player, String kind) {
        if (animal.level().isClientSide || !animal.pet().owned(player) || !animal.pet().isPet()) return;
        var assessment = assessNewcomer(player.getUUID());
        if (assessment.stage() != NewcomerSettling.Stage.SLEEP_OK) showNewcomerStage(player, assessment.stage(), kind);
    }

    private void showNewcomerStage(Player player, NewcomerSettling.Stage stage, String kind) {
        if ("rub".equals(kind) && animal.hasReaction()) return;
        if (animal.pet().conscience().payingTo(player) || animal.mind().feeling().chastened()) return;
        if (SocialDisposition.ownerDread(animal, player.getUUID()) >= 0.55) return;
        if (animal.showReaction(stage.clip, stage.face, "", Math.max(20, stage.clip.durationTicks()), FaceRules.Tier.MEDIUM, player))
            animal.beat("newcomer_" + kind + "_" + stage.id(), "");
    }

    private NewcomerSettling.Assessment assessNewcomer(UUID owner) {
        var personality = animal.life().personality();
        return NewcomerSettling.assess(new NewcomerSettling.Subject(
                personality.trust(owner), SocialDisposition.ownerDread(animal, owner),
                personality.boldness(), personality.attachment(), personality.friendliness(),
                animal.getUUID().getLeastSignificantBits()));
    }
    public void nuzzled(Player player) {
        if (!animal.pet().owned(player)) return;
        if (requests.pending() == PetRequests.Kind.NUZZLE) requests.answer(PetRequests.Kind.NUZZLE);
        animal.life().personality().experienced(Trait.ATTACHMENT, 1, "owner_nuzzle");
    }
    private boolean answerNuzzle() {
        if (requests.pending() != PetRequests.Kind.NUZZLE) return false;
        animal.dailyLife().comfort(15); requests.answer(PetRequests.Kind.NUZZLE);
        return true;
    }
    public boolean praise(Player player) {
        if (!animal.pet().owned(player)) return false;
        boolean sleeping = animal.life().isSleeping();
        boolean comforted = !sleeping && answerNuzzle();
        if (habitLeft <= 0) {
            if (comforted) animal.life().personality().experienced(Trait.ATTACHMENT, 1, "requested_affection");
            return false;
        }
        habits++;
        boolean teachPraise = Boolean.TRUE.equals(guardPraiseWorthy);
        animal.life().personality().experienced(Trait.ATTACHMENT, 1, teachPraise ? "guard_praise" : "habit_praise");
        if (teachPraise) animal.pet().feedback(player.getUUID(), Feedback.PRAISE);
        else if (animal.pet().spoilStep() != SpoilSteps.Step.NONE) {
            animal.life().personality().experienced(Trait.SELF_CONTROL, 1, "restraint_praise");
            if (animal.life().pickiness() > 40) animal.life().adjustPickiness(-1);
            animal.pet().feedback(player.getUUID(), Feedback.PRAISE);
        }
        if (sleeping) animal.mind().felt(EmotionEvent.PRAISED, null);
        else {
            animal.playAction("joy_jump");
            animal.mind().feltBy(EmotionEvent.PRAISED, player.getUUID());
            Performances.play(animal, "joy.training_praise", Facts.of("lesson_praised"));
        }
        Staging.sparkle(level(), markPos());
        closeHabit();
        return true;
    }
    public void reprimand(Player player, CareAction action) {
        if (animal.pet().owned(player) && habitLeft > 0) {
            String eventId = "owner_act:" + player.getUUID() + ":" + animal.level().getGameTime();
            boolean cold = action == CareAction.COLD;
            animal.mind().impulse(cold ? Sweetness.Channel.HUMILIATION : Sweetness.Channel.PAIN,
                    cold ? 2 : 4, player.getUUID(), cold ? "cold" : "wounded", eventId, 300, 100);
            closeHabit();
        }
    }

    // "Ask how it is" repeats an open request or lets the pet describe its mood.
    public boolean canAsk() {
        return !animal.life().isSleeping() && !animal.isPanicking() && animal.life().mealTicks()==0;
    }
    /** A stroll stops for the answer: a walking body would show its gait over the answer's clip. */
    private void standToAnswer() {
        if (animal.roaming() != null) animal.roaming().stop();
        SurfaceApproach.halt(animal);
    }
    /** How it is in itself: "bad", "good" or "ok" — what it answers when asked and what the pet window reads. */
    public String mood() {
        var pet = animal.pet(); var life = animal.life(); var daily = animal.dailyLife();
        if (pet.stress() >= BondLevels.UNEASE_DISTRESS || pet.neglect() >= 30 || life.hasUrgentNeed() || life.temperature().cold() || requests.sulking()) return "bad";
        return pet.stress() <= BondLevels.UNEASE_LOW_LIMIT && pet.neglect() == 0 && daily.affectionNeed() < 50 && daily.boredom() < 50 && life.nutrition() >= 50
                ? "good" : "ok";
    }

    public boolean ask(Player player) {
        var pet = animal.pet(); var life = animal.life(); var daily = animal.dailyLife();
        var personality = life.personality(); var temperament = personality.temperament();
        UUID owner = player.getUUID();
        animal.ownerAction();
        // Read freshness before advancing the shared "ask" bucket: an open request still gets its fresh turn first.
        boolean fresh = animal.mind().since(owner, "ask") >= ASK_COOLDOWN;
        var damp = animal.mind().careDamping(owner, "ask", AskRepeat.BUCKET_TAU);
        if (fresh && requests.repeat()) return true;
        var subject = new AskRepeat.Subject(temperament.caring(), temperament.timid(), temperament.patient(),
                personality.trust(owner), SocialDisposition.ownerTie(animal), SocialDisposition.ownerDread(animal, owner),
                animal.mind().unease(), animal.mind().feeling().chastened(), recentlyExposed(player));
        var repeat = AskRepeat.decide(damp, subject);
        if (repeat.kind() != AskRepeat.Kind.PLAIN) {
            String line = repeat.event();
            // One outcome per ask: the clip is part of the reaction, so a face the body refuses shows no clip either (adds 0 unease).
            boolean shown = animal.showReaction(repeat.clip(), repeat.face(), line, repeat.clip().durationTicks(), FaceRules.Tier.MEDIUM);
            if (shown) {
                standToAnswer();
                animal.beat("ask_repeat_" + repeat.kind().name().toLowerCase(Locale.ROOT), line);
            }
            GameplayLog.event(animal, "care", "ask_repeat kind={} heavy={} clip={} face={} line={} h={} f={} worry={} fear={} unease={} shown={} player={}",
                    repeat.kind(), repeat.heavy(), repeat.clip().id(), repeat.face(), line,
                    round2(damp.hBefore()), round2(damp.fBefore()), round2(AskRepeat.worryScore(subject)), round2(AskRepeat.fearScore(subject)),
                    round2(animal.mind().unease()), shown, owner);
            return true;
        }
        String mood = mood();
        boolean bad = mood.equals("bad"), good = mood.equals("good");
        String face = bad ? "teary" : good ? "open_smile" : "neutral";
        // The answer clip lasts its own length, then the body is released (a looping clip is not left running).
        var clip = bad ? YukkuriAction.DROOP : good ? YukkuriAction.GREET : YukkuriAction.LOOK_AROUND;
        boolean shown = good ? Performances.play(animal, "joy.mood_answer", Facts.of("mood_" + mood))
                : animal.showReaction(clip, face, "mood_" + mood, clip.durationTicks(), FaceRules.Tier.MEDIUM);
        if (shown && good) animal.mind().perform(clip.id(), clip.durationTicks());
        if (shown) {
            standToAnswer();
            animal.beat("ask_plain", "mood_" + mood);
        }
        GameplayLog.event(animal, "care", "ask_plain mood={} clip={} face={} h={} f={} unease={} shown={} player={}",
                mood, clip.id(), face, round2(damp.hBefore()), round2(damp.fBefore()), round2(animal.mind().unease()), shown, owner);
        if (fresh && temperament.is(Gate.CLEVER)) player.displayClientMessage(Component.translatable("pet.mcyukkuri.ask.mood." + mood, animal.getDisplayName()), true);
        if (fresh && !good && temperament.is(Gate.CLEVER)) {
            String why = life.nutrition() < 45 ? "hungry" : life.temperature().cold() ? "cold" : requests.sulking() || requests.ignoredToday() > 0 ? "ignored"
                    : pet.neglect() >= 30 || daily.affectionNeed() >= 65 ? "lonely" : daily.boredom() >= 65 ? "bored" : life.energy() < 30 ? "tired"
                    : life.hygiene() < 40 ? "dirty" : pet.stress() >= BondLevels.UNEASE_DISTRESS ? "stressed" : "";
            if (!why.isEmpty()) player.sendSystemMessage(Component.translatable("pet.mcyukkuri.ask.reason." + why, animal.getDisplayName()));
        }
        return true;
    }

    /** Whether this pet was caught/exposed for a breach by {@code player} within the last game day (reads Conscience without mutating it). */
    private boolean recentlyExposed(Player player) {
        var age = animal.pet().conscience().breachAge(player.getUUID());
        if (age.isEmpty() || age.getAsLong() >= DAY) return false;
        return animal.pet().conscience().memory(player).getSiblings().stream()
                .anyMatch(c -> c.getContents() instanceof TranslatableContents t && "rules.mcyukkuri.memory".equals(t.getKey()));
    }

    private static float round2(double value) { return Math.round(value * 100) / 100f; }

    // sweets
    public int snacksToday() { rollDay(); return snacks; }
    /** Counts one sweet eaten today and returns the new count. */
    public int countSnack() { rollDay(); return ++snacks; }
    /** The pet swallowed a sweet from its owner. */
    public void snackEaten() { requests.answer(PetRequests.Kind.SNACK); }

    public void tick() {
        if (animal.level().isClientSide) return;
        rollDay();
        requests.tick(); walk.tick(); tickWear(); commands.tick(); tidying.tick();
        animal.outing().releaseVacatedNest();
        if (habitLeft > 0) {
            if (!animal.isAlive() || --habitLeft <= 0) closeHabit();
            else if (habitAsks && habitLeft % 10 == 0 && askWord(animal.pet().owner())) habitAsks = false;
        }
        if (animal.tickCount % 20 == 0 && animal.pet().isPet()) logSpoilStep();
        if (animal.tickCount % 600 == 123 && animal.pet().isPet() && animal.pet().calm()
                && !animal.life().isSleeping() && !animal.hasReaction()
                && animal.pet().spoilStep().atLeast(SpoilSteps.Step.DEFIANT)) {
            var owner = animal.pet().presentOwner();
            boolean audience = owner != null && Senses.sees(animal, owner)
                    || !animal.level().getEntitiesOfClass(YukkuriEntity.class, animal.getBoundingBox().inflate(6),
                    p -> p != animal && p.isAlive() && Senses.sees(animal, p)).isEmpty();
            if (audience) {
                boolean shown = Performances.play(animal, "anger.food_proud", Facts.of("food_proud"));
                GameplayLog.event(animal, "spoil", "brag step={} shown={} pickiness={} obedience={}",
                        animal.pet().spoilStep().id(), shown, animal.life().pickiness(), animal.pet().obedience());
            }
        }
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        animal.outing().save(tag);
        tag.put("TidyBoxes", tidying.save());
        tag.putDouble("FreeWalkCarry", walk.freeCarry());
        tag.putInt("Day", day); tag.putInt("Snacks", snacks); tag.putInt("Habits", habits);
        tag.putBoolean("Swaddle", swaddle); tag.putBoolean("Raincoat", raincoat); tag.putString("SwaddleStyle", swaddleStyle.id); tag.put("Requests", requests.save());
        tag.putInt("WalkUnits", walk.saveUnits()); tag.putDouble("WalkCarry", walk.carry()); if (wearOwner != null) tag.putUUID("WearOwner", wearOwner);
        return tag;
    }
    public void load(CompoundTag tag) {
        animal.outing().load(tag);
        tidying.load(tag.getList("TidyBoxes", 10));
        day = tag.contains("Day") ? tag.getInt("Day") : Integer.MIN_VALUE;
        snacks = Math.clamp(tag.getInt("Snacks"), 0, 99); habits = Math.clamp(tag.getInt("Habits"), 0, 99);
        closeHabit();
        swaddle = tag.getBoolean("Swaddle"); raincoat = tag.getBoolean("Raincoat"); nextUncoatAt = 0; swaddleStyle = SwaddleStyle.byId(tag.getString("SwaddleStyle")); requests.load(tag.getCompound("Requests"));
        walk.load(tag.getInt("WalkUnits"), tag.getDouble("WalkCarry"), tag.getDouble("FreeWalkCarry")); wearOwner = tag.hasUUID("WearOwner") ? tag.getUUID("WearOwner") : null;
    }
}
