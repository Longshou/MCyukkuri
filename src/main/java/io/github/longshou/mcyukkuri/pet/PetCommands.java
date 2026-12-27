package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.interaction.HandHold;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.pet.CommandMath.Command;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.UUID;
import net.minecraft.world.entity.player.Player;

/**
 * The one command an owner has given this pet by voice (come, follow, stay, nest) and when it ends. Runtime only, never saved: every
 * command has a deadline from the moment it is given, so none can outlast its owner's patience, the pet's needs or a reload. The
 * walking and the beats are {@link PetCommandGoal}; the numbers are {@link CommandMath}. A call reaches the pet only through the
 * shared perception layer ({@link #heard}), so a wall softens it and a sleeper does not hear it.
 */
public final class PetCommands {
    private final YukkuriEntity pet;
    private Command command;
    private UUID by;
    private long issued, deadline;
    private boolean started, recalled;

    PetCommands(YukkuriEntity pet) { this.pet = pet; }

    public Command current() { return command; }
    public boolean active() { return command != null; }
    public boolean started() { return started; }
    /** The tick this command was given: a goal that took up an earlier call of the same kind sees it was replaced. */
    long issued() { return issued; }

    /** Whether this pet hears its owner's voice from where the owner stands (the call is a mild sound: a sleeper never does). */
    public static boolean heard(YukkuriEntity pet, Player owner) {
        return Senses.hears(pet, owner.getEyePosition(), null, Cue.OWNER_CALL);
    }

    /**
     * Whether this pet hears its owner's scold from where the owner stands: an awake pet hears it as it hears a call; a sleeper hears only the
     * loud scold (and wakes), at its shorter carry. A drugged sleeper hears nothing and cannot be scolded while sleeping on.
     */
    public static boolean heardScold(YukkuriEntity pet, Player owner) {
        if (pet.life().drugSleep() > 0) return false;
        return Senses.hears(pet, owner.getEyePosition(), null, pet.life().isSleeping() ? Cue.OWNER_SCOLD : Cue.OWNER_CALL);
    }

    /** The owner who gave the command, while still here with the pet. */
    Player owner() {
        var owner = pet.level().getPlayerByUUID(by);
        return owner != null && owner.isAlive() && !owner.isSpectator() ? owner : null;
    }

    /**
     * The owner's call reached the pet (the caller has checked {@link #heard}). A new command replaces the one before it; calling a
     * follower to follow again is the re-call that snaps it back to its owner's heel.
     */
    public boolean give(Player owner, Command next) {
        long now = pet.level().getGameTime();
        if (command == Command.FOLLOW && next == Command.FOLLOW) {
            recalled = true;
            GameplayLog.event(pet, "command", "recalled kind=FOLLOW owner={} distance={}", owner.getUUID(), distance(owner));
            return true;
        }
        if (command != null) end("replaced");
        command = next;
        by = owner.getUUID();
        issued = now;
        deadline = now + CommandMath.PENDING;
        started = false;
        recalled = false;
        HandHold.commanded(pet, by, next);
        GameplayLog.event(pet, "command", "given kind={} owner={} distance={} hearing={}", next, owner.getUUID(), distance(owner),
                Senses.hears(pet, owner.getEyePosition(), null, Cue.OWNER_CALL) ? Senses.Via.HEARD : "none");
        return true;
    }

    /** The owner lets it go ("you may move"): whatever it was told to do ends now. */
    public boolean free(Player owner) {
        if (command == null) return false;
        end("released");
        return true;
    }

    /** The owner scolded a pet that wandered off its heel: it snaps back like a re-call. */
    public void scolded(Player owner) {
        if (command == Command.FOLLOW && by.equals(owner.getUUID())) recalled = true;
    }

    /** The follower takes the re-call (once). */
    boolean takeRecall() {
        boolean was = recalled;
        recalled = false;
        return was;
    }

    /** The goal has taken the command up: from now on it lasts this many ticks. */
    void started(int ticks) {
        started = true;
        deadline = pet.level().getGameTime() + ticks;
    }

    /** The goal needs longer (the walk to the nest ended, the time-out in it begins). */
    void extend(int ticks) { deadline = pet.level().getGameTime() + ticks; }

    long deadline() { return deadline; }

    void end(String why) {
        if (command == null) return;
        GameplayLog.event(pet, "command", "ended kind={} reason={} started={} after={}", command, why, started, pet.level().getGameTime() - issued);
        HandHold.commanded(pet, by, null);
        command = null;
        by = null;
        started = false;
        recalled = false;
    }

    private double distance(Player owner) { return Math.round(pet.distanceTo(owner) * 10) / 10.0; }

    /** Every tick from the pet's care tick: ends the command when nothing is left of it. */
    public void tick() {
        if (command == null) return;
        String why = cancelReason();
        if (why != null) end(why);
    }

    /**
     * Why the command is over, or null while it stands. Danger, the owner's absence and the deadline end it always; the pet's own state
     * (a need, a meal, sleep, a lock) ends it only once the pet has taken it up, so a pet that is at its meal when called still comes after.
     */
    private String cancelReason() {
        var owner = owner();
        if (owner == null) return "owner_gone";
        if (!pet.pet().ownedBy(by)) return "owner_changed";
        if (!pet.isAlive() || BehaviorContinuity.danger(pet)) return "danger";
        if (pet.level().getGameTime() >= deadline) return started ? "deadline" : "unanswered";
        if (!started) return null;
        if (pet.life().hasUrgentNeed()) return "need";
        if (pet.life().isSleeping()) return "asleep";
        if (pet.life().mealTicks() > 0) return "meal";
        if (pet.isLeashed() || pet.isPassenger()) return "carried";
        if (pet.pet().busy() || pet.operations().active()) return "busy";
        if (command == Command.FOLLOW && pet.distanceTo(owner) > CommandMath.LOSE_OWNER) return "lost_owner";
        return null;
    }
}
