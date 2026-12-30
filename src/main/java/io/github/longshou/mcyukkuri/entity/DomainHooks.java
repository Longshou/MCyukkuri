package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.entity.presentation.PresentationGoals;
import io.github.longshou.mcyukkuri.intent.Drive;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import io.github.longshou.mcyukkuri.social.SeveranceCues;
import java.util.function.Predicate;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;

/**
 * What an add-on gives every body without the base naming it (a domain Goal): its goals with their selector
 * priority (a goal that is a {@link Drive.Executor} offers its wants to the body's one chooser and executes the ones it wins), and where
 * a body that joins the world by nature first is (a natural spawn, a generated settlement member).
 * Registered once from the registration entry. A goal factory runs inside the entity's constructor: it may keep the body and
 * bind the goal to the presentation, but must not read the variant or a component yet.
 */
public final class DomainHooks {
    /** Optional input pass on the actual registered goal, even when another goal holds the body. */
    public interface Inputs { void updateInputs(); }

    private record GoalFactory(int priority, BiFunction<YukkuriEntity, PresentationGoals, Goal> create) {}

    private static final List<GoalFactory> GOALS = new CopyOnWriteArrayList<>();
    private static final List<BiConsumer<YukkuriEntity, String>> SPAWNS = new CopyOnWriteArrayList<>();
    private static final List<Predicate<YukkuriEntity>> SEATS = new CopyOnWriteArrayList<>();

    private static final List<Function<YukkuriEntity, SeveranceCues.ActiveVerdict>> VERDICTS = new CopyOnWriteArrayList<>();
    private static final List<Function<YukkuriEntity, SeveranceCues.SiblingAnswerCue>> ANSWERS = new CopyOnWriteArrayList<>();

    private static final List<Predicate<YukkuriEntity>> ESCAPES = new CopyOnWriteArrayList<>();

    /** A body with a home of its own kind that is not a bed: whether it is away from it, has been for long, and what that weighs on it. */
    public interface Homing {
        /** Away from where it rests at ease: it sleeps only lightly, when spent. */
        boolean away(YukkuriEntity body);
        /** Away long enough to tell a keeper. */
        boolean longAway(YukkuriEntity body);
        /** Unease per minute being unable to get back presses on it; 0 for most of the time. */
        float longing(YukkuriEntity body);
    }

    private static final List<Homing> HOMING = new CopyOnWriteArrayList<>();

    private DomainHooks() {}

    public static void homing(Homing home) { HOMING.add(home); }

    public static boolean away(YukkuriEntity body) { return HOMING.stream().anyMatch(home -> home.away(body)); }

    public static boolean longAway(YukkuriEntity body) { return HOMING.stream().anyMatch(home -> home.longAway(body)); }

    public static float longing(YukkuriEntity body) {
        float most = 0;
        for (var home : HOMING) most = Math.max(most, home.longing(body));
        return most;
    }

    /** Where an add-on takes a frightened body off by its own means (the captain paddles her hull away). */
    public static void escape(Predicate<YukkuriEntity> seat) { ESCAPES.add(seat); }

    /** Whether this body has such a way off now: it is not held where it sits, and it does not bolt on its own feet. */
    public static boolean escapes(YukkuriEntity body) { return ESCAPES.stream().anyMatch(seat -> seat.test(body)); }

    private static final List<Predicate<YukkuriEntity>> WAYS = new CopyOnWriteArrayList<>();

    /** Where an add-on leads a body out of the place it stands by its own means (her hat set on the water): while that way is open
     *  its own goal carries it, and the body neither scrapes, leaps nor wades for it. Pure read. */
    public static void wayOut(Predicate<YukkuriEntity> open) { WAYS.add(open); }

    public static boolean wayOut(YukkuriEntity body) { return WAYS.stream().anyMatch(way -> way.test(body)); }

    /** An add-on that runs a parent's severance verdict supplies what the verdict gives off (its spoken beat, its answer to a sibling's plea). */
    public static void severanceCues(Function<YukkuriEntity, SeveranceCues.ActiveVerdict> verdict, Function<YukkuriEntity, SeveranceCues.SiblingAnswerCue> answer) {
        VERDICTS.add(verdict);
        ANSWERS.add(answer);
    }

    /** The overload verdict this parent is speaking aloud, or null. */
    public static SeveranceCues.ActiveVerdict activeVerdict(YukkuriEntity parent) {
        for (var source : VERDICTS) { var cue = source.apply(parent); if (cue != null) return cue; }
        return null;
    }

    /** The parent's answer to an interceding sibling's plea, or null. */
    public static SeveranceCues.SiblingAnswerCue siblingAnswer(YukkuriEntity parent) {
        for (var source : ANSWERS) { var cue = source.apply(parent); if (cue != null) return cue; }
        return null;
    }

    public static void goal(BiFunction<YukkuriEntity, PresentationGoals, Goal> create) {
        GOALS.add(new GoalFactory(YukkuriGoals.VOLUNTARY_PRIORITY, create));
    }

    public static void reflex(int priority, BiFunction<YukkuriEntity, PresentationGoals, Goal> create) {
        GOALS.add(new GoalFactory(priority, create));
    }

    public static void spawn(BiConsumer<YukkuriEntity, String> place) { SPAWNS.add(place); }

    /** A seat where an add-on runs the body's leisure itself (the aquatic captain in her hull dances there, not by a ground session). */
    public static void seatedLeisure(Predicate<YukkuriEntity> seat) { SEATS.add(seat); }

    /** Whether this body sits where an add-on runs its leisure (so a show-rump asks that add-on's dance). */
    public static boolean seatedLeisure(YukkuriEntity body) { return SEATS.stream().anyMatch(seat -> seat.test(body)); }

    /** Registers the add-on goals; those that are {@link Drive.Executor}s are bound to the body's drive once READY. */
    static List<Inputs> addGoals(YukkuriEntity owner, GoalSelector selector, PresentationGoals presentation) {
        var executors = new ArrayList<Drive.Executor>();
        var inputs = new ArrayList<Inputs>();
        for (var factory : GOALS) {
            var goal = factory.create().apply(owner, presentation);
            selector.addGoal(factory.priority(), goal);
            if (goal instanceof Drive.Executor exec) executors.add(exec);
            if (goal instanceof Inputs source) inputs.add(source);
        }
        owner.bindDriveExecutors(List.copyOf(executors));
        return List.copyOf(inputs);
    }

    /** A body joined the world by nature ({@code cause}: natural, chunk_generation, settlement): an add-on may seat it at home. */
    public static void spawned(YukkuriEntity body, String cause) { for (var place : SPAWNS) place.accept(body, cause); }
}
