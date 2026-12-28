package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.interaction.HandHold;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.pet.CommandMath.Command;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The one command an owner has given this pet (come, follow, stay, nest, point) and when it ends. Runtime only, never saved: every
 * command has a deadline from the moment it is given, so none can outlast its owner's patience, the pet's needs or a reload. The
 * walking and the beats are {@link PetCommandGoal}; the numbers are {@link CommandMath} and {@link PointingMath}. A voice call reaches
 * the pet only through the shared perception layer ({@link #heard}), so a wall softens it and a sleeper does not hear it.
 */
public final class PetCommands {
    private final YukkuriEntity pet;
    private Command command;
    private UUID by;
    private long issued, deadline;
    private boolean started, recalled;
    /** Runtime pointing state: current stillness tracker, last settled spot (and its counter), last place understood, and optional STAY anchor. */
    private PointingMath.State stillness = PointingMath.State.EMPTY;
    private Vec3 settledSpot, understoodSpot, anchorOverride;
    private int settledSeq;
    private boolean untaughtWatched;

    PetCommands(YukkuriEntity pet) { this.pet = pet; }

    public Command current() { return command; }
    public boolean active() { return command != null; }
    public boolean started() { return started; }
    /** The tick this command was given: a goal that took up an earlier call of the same kind sees it was replaced. */
    long issued() { return issued; }
    int settledSeq() { return settledSeq; }
    Vec3 settledSpot() { return settledSpot; }
    Vec3 takeAnchorOverride() {
        var out = anchorOverride;
        anchorOverride = null;
        return out;
    }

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
     * The owner's command reached the pet. A new command replaces the one before it; calling a follower to follow again is the re-call
     * that snaps it back to its owner's heel. Starting POINT ends any other pet's active POINT for this owner (one pointing hand).
     */
    public boolean give(Player owner, Command next) {
        long now = pet.level().getGameTime();
        if (command == Command.FOLLOW && next == Command.FOLLOW) {
            recalled = true;
            GameplayLog.event(pet, "command", "recalled kind=FOLLOW owner={} distance={}", owner.getUUID(), distance(owner));
            return true;
        }
        if (next == Command.POINT) {
            for (var other : owner.level().getEntitiesOfClass(YukkuriEntity.class, owner.getBoundingBox().inflate(CommandMath.LOSE_OWNER + 4),
                    y -> y != pet && y.isAlive() && y.pet().owned(owner) && y.pet().care().commands().current() == Command.POINT)) {
                other.pet().care().commands().end("replaced");
            }
        }
        if (command != null) end("replaced");
        command = next;
        by = owner.getUUID();
        issued = now;
        deadline = now + CommandMath.PENDING;
        started = false;
        recalled = false;
        stillness = PointingMath.State.EMPTY;
        settledSpot = understoodSpot = anchorOverride = null;
        settledSeq = 0;
        untaughtWatched = false;
        HandHold.commanded(pet, by, next);
        if (next == Command.POINT) HandHold.tellPointing(pet, by, true);
        GameplayLog.event(pet, "command", "given kind={} owner={} distance={} hearing={}", next, owner.getUUID(), distance(owner),
                Senses.hears(pet, owner.getEyePosition(), null, Cue.OWNER_CALL) ? Senses.Via.HEARD : "none");
        return true;
    }

    /** The owner lets it go ("you may move"): lowering a pointing hand leaves the pet staying where it understood last. */
    public boolean free(Player owner) {
        if (command == null) return false;
        if (command == Command.POINT) return lowerPoint(owner);
        end("released");
        return true;
    }

    /** Takes the pointing hand down: if the pet understood a place, it stays there (second right click frees it). */
    public boolean lowerPoint(Player owner) {
        return lowerPointTo(owner, understoodSpot, "lowered");
    }

    private boolean lowerPointTo(Player owner, Vec3 stayAt, String reason) {
        if (command != Command.POINT) return false;
        boolean watched = untaughtWatched;
        var who = by;
        end(reason);
        if (watched && who != null && "lowered".equals(reason)) pet.pet().lessons().refreshFeedback(who, Ability.READ_HAND);
        if (stayAt == null) return true;
        command = Command.STAY;
        by = owner.getUUID();
        issued = pet.level().getGameTime();
        deadline = issued + CommandMath.PENDING;
        started = false;
        recalled = false;
        anchorOverride = stayAt;
        HandHold.commanded(pet, by, Command.STAY);
        GameplayLog.event(pet, "command", "point {} -> STAY spot={} owner={}", reason, format(stayAt), by);
        return true;
    }

    void markUntaughtWatched() { untaughtWatched = true; }

    void setUnderstood(Vec3 spot) {
        understoodSpot = spot;
        untaughtWatched = false;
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
        if (command == Command.POINT) HandHold.tellPointing(pet, by, false);
        HandHold.commanded(pet, by, null);
        command = null;
        by = null;
        started = false;
        recalled = false;
        stillness = PointingMath.State.EMPTY;
        settledSpot = understoodSpot = anchorOverride = null;
        settledSeq = 0;
        untaughtWatched = false;
    }

    private double distance(Player owner) { return Math.round(pet.distanceTo(owner) * 10) / 10.0; }

    static String format(Vec3 pos) {
        return String.format(java.util.Locale.ROOT, "(%.1f,%.1f,%.1f)", pos.x, pos.y, pos.z);
    }

    private PointingMath.Spot aimSpot(Player owner) {
        if (!(owner.pick(PointingMath.POINT_REACH, 1, false) instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK)
            return null;
        var face = hit.getDirection();
        var loc = hit.getLocation();
        var offset = PointingMath.offsetFromHit(loc.x, loc.y, loc.z, face.getStepX(), face.getStepY(), face.getStepZ(), pet.getBbWidth() / 2);
        if (offset == null || face == Direction.UP) return offset;
        var probe = BlockPos.containing(offset.x(), offset.y(), offset.z());
        for (int dy = 0; dy <= 2; dy++) {
            var check = probe.below(dy);
            var shape = pet.level().getBlockState(check).getCollisionShape(pet.level(), check);
            if (!shape.isEmpty()) return new PointingMath.Spot(offset.x(), check.getY() + shape.max(Direction.Axis.Y), offset.z());
        }
        return offset;
    }

    /** Every tick from the pet's care tick: ends the command when nothing is left of it, and tracks crosshair stillness for POINT. */
    public void tick() {
        if (command == null) return;
        String why = cancelReason();
        if (why != null) {
            if (command == Command.POINT) {
                var owner = owner();
                if ("need".equals(why) && owner != null) {
                    String line = pet.life().nutrition() < 30 ? "hungry" : pet.life().energy() < 25 ? "sleepy" : "cmd_lost";
                    pet.showReaction("teary", line, FaceRules.Tier.MEDIUM);
                    lowerPointTo(owner, pet.position(), "need");
                } else if ("lost_owner".equals(why) && owner != null) {
                    lowerPointTo(owner, understoodSpot, "lost_owner");
                } else {
                    end(why);
                }
                return;
            }
            end(why);
            return;
        }
        if (command == Command.POINT) {
            var owner = owner();
            if (owner == null) return;
            stillness = stillness.step(aimSpot(owner));
            if (stillness.settledNow()) {
                var a = stillness.anchor();
                settledSpot = new Vec3(a.x(), a.y(), a.z());
                settledSeq++;
                GameplayLog.event(pet, "command", "point settled seq={} spot={} still={}", settledSeq, format(settledSpot), stillness.stillTicks());
            }
        }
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
        if (command != Command.POINT && pet.level().getGameTime() >= deadline) return started ? "deadline" : "unanswered";
        if (!started) return null;
        if (pet.life().hasUrgentNeed()) return "need";
        if (pet.life().isSleeping()) return "asleep";
        if (pet.life().mealTicks() > 0) return "meal";
        if (pet.isLeashed() || pet.isPassenger()) return "carried";
        if (pet.pet().busy() || pet.operations().active()) return "busy";
        if ((command == Command.FOLLOW || command == Command.POINT) && pet.distanceTo(owner) > CommandMath.LOSE_OWNER) return "lost_owner";
        return null;
    }
}
