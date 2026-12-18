package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.entity.presentation.PresentationGoals;
import io.github.longshou.mcyukkuri.intent.Drive;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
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

    private DomainHooks() {}

    public static void goal(int priority, BiFunction<YukkuriEntity, PresentationGoals, Goal> create) { GOALS.add(new GoalFactory(priority, create)); }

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
