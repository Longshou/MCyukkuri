package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.interaction.CareAction;
import io.github.longshou.mcyukkuri.life.CareBlock;
import io.github.longshou.mcyukkuri.life.CareBlockEntity;
import io.github.longshou.mcyukkuri.life.Sweets;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.mind.Sweetness;
import io.github.longshou.mcyukkuri.notebook.SurvivalProgress;
import io.github.longshou.mcyukkuri.pet.stage.Staging;
import io.github.longshou.mcyukkuri.pet.exam.ExamSession;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath.Feedback;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/** Runs owner lessons and routes their real outcomes to the individual's skills. */
public final class PetLessons {
    public static final String LOCK = "lesson";
    public static final int FEEDBACK_WINDOW = 80, COOLDOWN = 200, DAY = 24000;
    public enum State { IDLE, RUNNING, AWAITING }
    /** Why no lesson can start now, as the owner reads it; {@link #UNSETTLED} is the last resort. */
    public enum Obstacle {
        SCARED, YOUNG, ASLEEP, HUNGRY, TIRED, EATING, HELD, TOILET, DIRTY, WET, COLD, BUSY, UNSETTLED;

        public String key() { return name().toLowerCase(Locale.ROOT); }
    }

    private final YukkuriEntity animal;
    private State state = State.IDLE;
    private Ability kind;
    private UUID owner, markCard;
    /** {@code asks}: the lesson is over and the pet has not yet looked up at its owner to ask how it did. */
    private boolean completed, feedbackFromGesture, asks;
    private int feedbackLeft, today, dayClock, routineObserveLeft;
    private long nextStudy;
    private int lastSeenYoung;

    public PetLessons(YukkuriEntity animal) { this.animal = animal; }
    public State state() { return state; }
    public Ability kind() { return kind; }
    public boolean running() { return state == State.RUNNING; }
    public boolean awaitingFeedback() { return state == State.AWAITING && feedbackLeft > 0; }
    public int today() { return today; }
    public int dayClock() { return dayClock; }
    public boolean practicing(Ability skill) { return running() && kind == skill; }
    public boolean directed() { return running() && LOCK.equals(animal.pet().busyWith()); }

    public boolean studyWithOwner() {
        var exercise = studyExample();
        if (exercise == null) return false;
        PetStudy.answer(animal, exercise);
        return true;
    }

    /** Read-only check for whether {@link #studyExample()} would offer a counting exercise right now. */
    public boolean canStudyExample() {
        long now = level().getGameTime();
        return animal.pet().isPet() && state == State.IDLE && now >= nextStudy && animal.childhood().canLearn()
                && PetStudy.counting(animal) != null;
    }

    public PetStudy.Exercise studyExample() {
        long now = level().getGameTime();
        if (!animal.pet().isPet() || state != State.IDLE || now < nextStudy || !animal.childhood().canLearn()) return null;
        nextStudy = now + 600;
        return PetStudy.counting(animal);
    }

    boolean hasCountedYoung() { return lastSeenYoung > 0; }
    boolean noticesMissingYoung(int count) {
        boolean missing = count < lastSeenYoung;
        lastSeenYoung = count;
        return missing;
    }

    /** Call once at a real action's outcome. Repeated sampling or planning never awards practice. */
    public void performed(Ability skill, boolean success) {
        boolean lesson = practicing(skill);
        if (lesson) finishLesson(success);
        if (success) animal.skills().practise(skill, lesson ? 3 : 1, lesson ? "lesson" : "daily");
    }

    public void restore(int today, int dayClock) { this.today = Math.clamp(today, 0, 999); this.dayClock = Math.clamp(dayClock, 0, DAY); }
    private ServerLevel level() { return (ServerLevel) animal.level(); }

    public boolean preconditionOk(Player player, Ability skill) {
        return switch (skill) {
            case WAIT -> snack(player) != null;
            case FOOD_GUARD, TOILET -> facility(skill) != null;
            case COUNTING -> PetStudy.counting(animal) != null;
            case GREETING -> PetStudy.visitor(animal) != null;
            default -> throw new IllegalArgumentException("Not a lesson: " + skill);
        };
    }
    public boolean careReady(Ability skill) {
        return switch (skill) {
            case FOOD_GUARD -> animal.life().canEat() && animal.life().canUseCareFacility(CareBlock.Kind.BOWL);
            case TOILET -> animal.life().toiletPressure() >= 70 && animal.life().canUseCareFacility(CareBlock.Kind.TOILET);
            default -> throw new IllegalArgumentException("Not a care routine: " + skill);
        };
    }
    /** Shared eligibility gates for directed lessons and live gesture feedback (skips only the gesture's own watch clip and where the owner stands). */
    public String gestureRefusal(Player player) {
        boolean tooScared = animal.pet().ownedBy(player.getUUID())
                ? io.github.longshou.mcyukkuri.social.SocialDisposition.ownerDread(animal, player.getUUID()) >= io.github.longshou.mcyukkuri.social.OwnerFear.PLEAD_DREAD
                : animal.life().personality().fear(player.getUUID()) >= BondLevels.SOCIAL_FEAR_LIMIT;
        if (animal.isPanicking() || tooScared) return "scared";
        if (!animal.childhood().canLearn() || !animal.subspecies().acceptsLesson(player.getUUID())) return "distracted";
        if (animal.life().nutrition() < 30) return "hungry";
        if (animal.life().energy() < 25 || animal.life().isSleeping()) return "tired";
        if (animal.isPassenger() || animal.life().mealTicks() > 0) return "distracted";
        if (!animal.pet().isPet() || !animal.pet().settledFor(player)) return "not_ready";
        if (animal.pet().cooldown() > 0) return "cooldown";
        return null;
    }

    /** What the pet window names for a greyed lesson; null when the gate of {@link #refusal} lets the body through (the rest after a lesson
     *  is its own line). Side-effect free. */
    public Obstacle obstacle(Player player) {
        var refusal = gestureRefusal(player);
        if (animal.isCommandPlaying() && (refusal == null || refusal.equals("cooldown"))) return Obstacle.BUSY;
        if (refusal == null || refusal.equals("cooldown")) return null;
        var life = animal.life();
        if (refusal.equals("scared") || animal.hurtTime > 0) return Obstacle.SCARED;
        if (!animal.childhood().canLearn()) return Obstacle.YOUNG;
        if (life.isSleeping()) return Obstacle.ASLEEP;
        if (life.nutrition() < 30 || animal.family().stemFoodUrgent()) return Obstacle.HUNGRY;
        if (life.energy() < 25) return Obstacle.TIRED;
        if (life.mealTicks() > 0) return Obstacle.EATING;
        if (animal.getVehicle() instanceof Player) return Obstacle.HELD;
        if (life.toiletPressure() >= 80) return Obstacle.TOILET;
        if (life.hygiene() < 30) return Obstacle.DIRTY;
        // Wet past what an urgent need allows, or standing in water that harms it.
        if (life.wetness() > 40 || animal.inHostileWater()) return Obstacle.WET;
        if (animal.coldStiff()) return Obstacle.COLD;
        if (animal.pet().busy() || animal.isPassenger() || animal.isCommandPlaying() || animal.operations().active()) return Obstacle.BUSY;
        return Obstacle.UNSETTLED;
    }

    /** Preview stays side-effect free. */
    public String refusal(Player player, Ability skill) {
        var base = gestureRefusal(player);
        if (base != null) return base;
        if (!animal.pet().near(player)) return "not_ready";
        if (animal.isCommandPlaying()) return "distracted";
        return preconditionOk(player, skill) ? null : "need_" + skill.key();
    }
    public boolean start(Player player, Ability skill) {
        return !ExamSession.running(animal) && request(player, skill);
    }
    private boolean request(Player player, Ability skill) {
        if (animal.level().isClientSide || state != State.IDLE) return false;
        var reason = refusal(player, skill);
        if (reason != null) {
            GameplayLog.limited(animal, "lesson", "start." + reason, 20,
                    "lesson refused owner={} skill={} reason={}", player.getUUID(), skill, reason);
            animal.showReaction("teary", switch (reason) {
                case "scared" -> "afraid_lesson";
                case "hungry" -> "hungry_pet_refuse";
                case "tired" -> "sleepy";
                default -> "lesson_refused";
            }, FaceRules.Tier.SHORT);
            player.displayClientMessage(Component.translatable("pet.mcyukkuri.lesson.refuse." + reason), true); return false;
        }
        // A button press is the actual lesson request.
        return begin(player,skill);
    }
    private boolean begin(Player player, Ability skill) {
        if (skill != Ability.WAIT && skill != Ability.COUNTING) {
            state = State.RUNNING; kind = skill; owner = player.getUUID(); completed = false; routineObserveLeft = 1200;
            var example = switch (skill) {
                case FOOD_GUARD, TOILET -> Vec3.atCenterOf(facility(skill).block());
                case GREETING -> PetStudy.visitor(animal).position();
                default -> throw new IllegalArgumentException("Not a routine lesson: " + skill);
            };
            markCard = Staging.card(level(), example.add(0, 1.2, 0),
                    Component.translatable("pet.mcyukkuri.skill." + skill.key()), ClipMarkers.of("think").length(), 1.2f);
            animal.getLookControl().setLookAt(example.x, example.y, example.z);
            Performances.play(animal, "fear.lesson_start", Facts.of("lesson_start"));
            animal.life().replanNow();
            GameplayLog.event(animal, "lesson", "lesson started owner={} skill={} mode=routine", owner, skill);
            player.displayClientMessage(Component.translatable("pet.mcyukkuri.lesson.started", animal.getDisplayName(), Component.translatable("pet.mcyukkuri.skill." + skill.key())), true);
            return true;
        }
        var run = new Run(player, skill);
        if (!animal.pet().lock(LOCK, player.getUUID())) return false;
        state = State.RUNNING; kind = skill; owner = player.getUUID(); completed = false;
        GameplayLog.event(animal, "lesson", "lesson started owner={} skill={} mode=directed", owner, skill);
        animal.pet().direct(run);
        player.displayClientMessage(Component.translatable("pet.mcyukkuri.lesson.started", animal.getDisplayName(), Component.translatable("pet.mcyukkuri.skill." + skill.key())), true);
        return true;
    }

    private record Stand(BlockPos block, BlockPos stand, CareBlock.Kind kind) {}
    private Stand facility(Ability skill) {
        CareBlock.Kind needed = switch (skill) {
            case FOOD_GUARD -> CareBlock.Kind.BOWL;
            case TOILET -> CareBlock.Kind.TOILET;
            default -> throw new IllegalArgumentException("Not a facility lesson: " + skill);
        };
        var origin = animal.blockPosition(); Stand best = null; double nearest = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-8, -2, -8), origin.offset(8, 2, 8))) {
            if (!level().hasChunkAt(pos) || !(level().getBlockEntity(pos) instanceof CareBlockEntity care) || care.kind() != needed) continue;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                var stand = pos.relative(d);
                if (!animal.life().dryStand(stand) || !animal.life().reachable(stand, false)) continue;
                double distance = animal.distanceToSqr(Vec3.atCenterOf(stand));
                if (distance < nearest) { nearest = distance; best = new Stand(pos.immutable(), stand.immutable(), needed); }
            }
        }
        return best;
    }
    private ItemStack snack(Player player) {
        if (animal.family().carry().mouthBusy()) return null;
        for (var stack : player.getHandSlots())
            if (Sweets.is(stack) && animal.life().acceptsFood(stack) && animal.life().canTakeSweet(stack)) return stack;
        return null;
    }

    public void swallowed(UUID feeder, ItemStack food) {
        if (practicing(Ability.WAIT) && animal.pet().director() instanceof Run run
                && run.treat != null && run.treat.given() && owner.equals(feeder) && Sweets.is(food)) run.swallowed = true;
    }

    private final class Run implements PetLife.Director {
        private final Player player;
        private final Ability skill;
        private final PetStudy.Exercise exercise;
        private int ticks;
        private UUID card;
        private WaitTreat treat;
        private boolean swallowed;

        Run(Player player, Ability skill) {
            this.player = player; this.skill = skill;
            exercise = skill == Ability.WAIT ? null : PetStudy.counting(animal);
        }
        @Override public void tick(YukkuriEntity ignored) {
            if (!player.isAlive() || player.level() != animal.level() || player.distanceToSqr(animal) > 144 || animal.isPanicking()
                    || animal.isPassenger() || animal.operations().active() || animal.life().nutrition() < 15 || animal.life().energy() < 15
                    || animal.isInWaterOrBubble() || animal.isOnFire() || animal.hurtTime > 0) { interrupt(); return; }
            ticks++;
            switch (skill) {
                case WAIT -> waitForSnack();
                case COUNTING -> study();
                default -> throw new IllegalStateException("Not a directed lesson: " + skill);
            }
        }
        private void waitForSnack() {
            animal.getNavigation().stop();
            animal.getLookControl().setLookAt(player, 30, 30);
            if (treat == null) treat = new WaitTreat(animal, player);
            var step = treat.tick(() -> animal.distanceToSqr(player) <= 4 && animal.hasLineOfSight(player) ? snack(player) : null);
            if (step == WaitTreat.Step.GOING) return;
            if (step != WaitTreat.Step.GONE && swallowed) performed(skill, step == WaitTreat.Step.WAITED);
            else interrupt();
        }
        private void study() {
            animal.getNavigation().stop();
            if (ticks == 1) {
                card = Staging.card(level(), player.position().add(0, player.getBbHeight() + .55, 0),
                        exercise.example(), ClipMarkers.of("think").length() + FEEDBACK_WINDOW, 1.2f);
                Performances.play(animal, "fear.lesson_start", Facts.of("lesson_start"));
            }
            if (ticks >= ClipMarkers.of("think").length()) {
                var actual = PetStudy.counting(animal);
                if (!exercise.equals(actual)) { interrupt(); return; }
                PetStudy.answer(animal, actual);
            }
        }
        private void clearCard() {
            if (card != null) Staging.removeCard(level(), card);
            if (treat != null) treat.close();
        }
        private void interrupt() { clearCard(); PetLessons.this.interrupt(player); }
        @Override public void stop(YukkuriEntity ignored) {
            clearCard();
            if (state == State.RUNNING) {
                state = State.IDLE;
            }
        }
    }

    private void finishLesson(boolean success) {
        if (state != State.RUNNING) return;
        completed = success;
        routineObserveLeft = 0;
        animal.pet().setCooldown(COOLDOWN);
        if (dayClock <= 0) dayClock = 1;
        today++; state = State.AWAITING; feedbackLeft = FEEDBACK_WINDOW;
        GameplayLog.event(animal, "lesson", "lesson ended owner={} skill={} success={} awaitingFeedbackTicks={}",
                owner, kind, success, feedbackLeft);
        animal.pet().unlock(LOCK);
        if (markCard != null) Staging.removeCard(level(), markCard);
        markCard = null;
        asks = true;
        var player = level().getPlayerByUUID(owner);
        if (player != null) player.displayClientMessage(Component.translatable("pet.mcyukkuri.lesson." + (success ? "success" : "failure"), animal.getDisplayName()), true);
    }
    private void interrupt(Player player) {
        if (state != State.RUNNING) return;
        animal.pet().unlock(LOCK); state = State.IDLE;
        GameplayLog.event(animal, "lesson", "lesson interrupted owner={} skill={} nutrition={} energy={} panic={} water={} fire={} hurtTime={}",
                owner, kind, animal.life().nutrition(), animal.life().energy(), animal.isPanicking(),
                animal.isInWaterOrBubble(), animal.isOnFire(), animal.hurtTime);
        player.displayClientMessage(Component.translatable("pet.mcyukkuri.lesson.interrupted", animal.getDisplayName()), true);
    }
    private void markGestureLessonDone() {
        if (!feedbackFromGesture) return;
        animal.pet().setCooldown(COOLDOWN);
        if (dayClock <= 0) dayClock = 1;
        today++;
    }
    public boolean praise(Player player) {
        if (!awaitingFeedback() || !player.getUUID().equals(owner)) return false;
        if (completed) {
            animal.pet().feedback(owner, Feedback.PRAISE);
            animal.mind().felt(EmotionEvent.PRAISED);
            SurvivalProgress.award(player, "lesson_praised");
            if (!animal.life().isSleeping() && animal.life().mealTicks() == 0) animal.playAction("joy_jump");
            animal.skills().practise(kind, 1, "feedback");
            animal.life().personality().experienced(Trait.SELF_CONTROL, 1, "lesson_praise");
            markGestureLessonDone();
        }
        end();
        return true;
    }
    public void reprimand(Player player, CareAction action) {
        if (!awaitingFeedback() || !player.getUUID().equals(owner)) return;
        if (!completed) animal.pet().feedback(owner, Feedback.CORRECTION);
        animal.skills().practise(kind, 1, "feedback");
        String eventId = "owner_act:" + player.getUUID() + ":" + animal.level().getGameTime();
        boolean cold = action == CareAction.COLD;
        animal.mind().impulse(cold ? Sweetness.Channel.HUMILIATION : Sweetness.Channel.PAIN,
                cold ? 4 : 10, player.getUUID(), cold ? "cold" : "wounded", eventId, 300, 100);
        markGestureLessonDone();
        end();
    }
    /** The accepted serving carries any timely feedback until it is swallowed or leaves this mouth. */
    public Ability offeredReward(UUID giver) {
        if (!awaitingFeedback() || !owner.equals(giver)) return null;
        Ability earned = completed ? kind : null;
        if (earned != null) markGestureLessonDone();
        end();
        return earned;
    }

    public void ateReward(Ability skill) {
        animal.skills().practise(skill, 2, "feedback");
        animal.mind().ease(5, "warm", animal.pet().owner(), 200);
        animal.life().personality().experienced(Trait.SELF_CONTROL, 1, "lesson_reward");
    }
    /** Opens the existing praise/sweet feedback window for a live gesture attempt under the same eligibility and cooldown rules as lessons. */
    public void openFeedback(Player trainer, Ability skill, boolean success) {
        if (animal.level().isClientSide || !animal.isAlive() || state == State.RUNNING) return;
        var refused = gestureRefusal(trainer);
        if (refused != null) {
            GameplayLog.limited(animal, "lesson", "feedback." + refused, 100, "feedback closed skill={} reason={}", skill, refused);
            return;
        }
        if (state == State.AWAITING && (kind != skill || !trainer.getUUID().equals(owner))) return;
        kind = skill; owner = trainer.getUUID(); completed = success; feedbackFromGesture = true;
        state = State.AWAITING; feedbackLeft = FEEDBACK_WINDOW;
    }
    /** Gives the owner a fresh feedback window after lowering the pointing hand when the pet just responded to it. */
    public void refreshFeedback(UUID trainer, Ability skill) {
        if (animal.level().isClientSide || state != State.AWAITING || kind != skill || !trainer.equals(owner)) return;
        feedbackLeft = FEEDBACK_WINDOW;
    }
    private void end() {
        state = State.IDLE;
        feedbackFromGesture = asks = false;
        feedbackLeft = routineObserveLeft = 0;
        kind = null;
        owner = null;
        if (markCard != null) Staging.removeCard(level(), markCard);
        markCard = null;
    }
    public void tick() {
        if (animal.level().isClientSide) return;
        if (dayClock > 0 && ++dayClock >= DAY) { dayClock = 0; today = 0; }
        if (state == State.RUNNING && routineObserveLeft > 0) {
            var player = level().getPlayerByUUID(owner);
            if (player == null || player.distanceToSqr(animal) > 144 || animal.isPanicking() || !animal.isAlive()
                    || animal.isPassenger() || animal.operations().active() || animal.isInWaterOrBubble() || animal.hurtTime > 0
                    || !animal.pet().owned(player)) end();
            else if (--routineObserveLeft == 0) finishLesson(false);
            return;
        }
        if (state == State.AWAITING && (!animal.isAlive() || --feedbackLeft <= 0)) end();
        // Once the lesson's own last beat has been read, its eyes ask for the owner's word.
        if (asks && feedbackLeft % 10 == 0 && feedbackLeft <= FEEDBACK_WINDOW - 20 && animal.pet().care().askWord(owner)) asks = false;
    }
}
