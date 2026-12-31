package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.interaction.HandArmMath;
import io.github.longshou.mcyukkuri.interaction.HandHold;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.pet.CommandMath.Command;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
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
    /** Why the last command ended, and what came of the last place the finger rested on. */
    private String ended = "";
    private Reading reading = Reading.NONE;
    /** Runtime pointing state: current stillness tracker, last settled spot (and its counter), last place understood, and optional STAY anchor. */
    private PointingMath.State stillness = PointingMath.State.EMPTY;
    private Vec3 settledSpot, understoodSpot, anchorOverride;
    /** Where the finger is right now, and the place the pet has read from it and is on its way to; both null when there is none. */
    private Vec3 aimed, heading;
    /** What lies, and what box stands, where the finger has settled; null when there is none. */
    private ItemEntity settledThing;
    private BlockPos settledBox;
    private int settledSeq;
    private boolean untaughtWatched, beckoned;
    private long lastBeckon = -1;

    /** What the pet made of a place shown to it: it went there, it did not understand or heed it, or there was no way. */
    public enum Reading { NONE, ARRIVED, MISSED, NO_WAY }

    PetCommands(YukkuriEntity pet) { this.pet = pet; }

    public Command current() { return command; }
    public boolean active() { return command != null; }
    public boolean started() { return started; }
    public String ended() { return ended; }
    void read(Reading what) { reading = what; }
    public Reading takeReading() {
        var was = reading;
        reading = Reading.NONE;
        return was;
    }
    /** The tick this command was given: a goal that took up an earlier call of the same kind sees it was replaced. */
    long issued() { return issued; }
    int settledSeq() { return settledSeq; }
    Vec3 settledSpot() { return settledSpot; }
    ItemEntity settledThing() { return settledThing; }
    BlockPos settledBox() { return settledBox; }
    Vec3 aimed() { return aimed; }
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
        forgetFinger();
        HandHold.commanded(pet, by, next);
        if (next == Command.POINT) HandHold.gesture(pet, by, HandHold.Gesture.POINT);
        else if (next == Command.COME) HandHold.gesture(pet, by, HandHold.Gesture.BECKON);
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

    /** Takes the pointing hand down: the pet stays at the place it understood last, one it is still on its way to included (second right click frees it). */
    public boolean lowerPoint(Player owner) {
        boolean stays = heading != null || understoodSpot != null;
        if (!lowerPointTo(owner, heading != null ? heading : understoodSpot, "lowered")) return false;
        if (!stays) Performances.play(pet, "neutral.point_over", Facts.of("").to(owner));
        return true;
    }

    private boolean lowerPointTo(Player owner, Vec3 stayAt, String reason) {
        if (command != Command.POINT) return false;
        boolean watched = untaughtWatched;
        var who = by;
        // Sent for a thing or off to a box with one, it finishes that and stays nowhere (TidyGoal takes it on).
        var tidying = pet.pet().care().tidying();
        if (tidying.ordered() && !tidying.holding()) stayAt = null;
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

    /** The pointing hand waves the pet back to its owner: what the finger rested on before no longer counts. */
    public boolean beckon(Player owner) {
        long now = pet.level().getGameTime();
        if (command != Command.POINT || !started || !owner.getUUID().equals(by)
                || lastBeckon >= 0 && now - lastBeckon < HandArmMath.WAVE_TICKS
                || !Senses.sees(pet, owner) && !heard(pet, owner)) return false;
        lastBeckon = now;
        beckoned = true;
        understoodSpot = null;
        HandHold.gesture(pet, by, HandHold.Gesture.BECKON);
        GameplayLog.event(pet, "command", "point beckon owner={} distance={}", by, distance(owner));
        return true;
    }

    boolean takeBeckon() {
        boolean was = beckoned;
        beckoned = false;
        return was;
    }

    void markUntaughtWatched() { untaughtWatched = true; }

    /** The pet has read this place from the finger and sets off for it; null when it has none (any more). */
    void heading(Vec3 spot) {
        if (heading == null && spot == null) return;
        heading = spot;
        HandHold.read(pet, by, spot);
    }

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

    public void end(String why) {
        if (command == null) return;
        ended = why;
        if (command == Command.STAY && started && !"strayed".equals(why) && pet.level().getGameTime() - issued >= CommandMath.STAY_LEARNT)
            pet.pet().lessons().performed(Ability.WAIT, true);
        GameplayLog.event(pet, "command", "ended kind={} reason={} started={} after={}", command, why, started, pet.level().getGameTime() - issued);
        if (command == Command.POINT) HandHold.gesture(pet, by, HandHold.Gesture.NONE);
        HandHold.commanded(pet, by, null);
        command = null;
        by = null;
        started = false;
        recalled = false;
        forgetFinger();
    }

    private void forgetFinger() {
        stillness = PointingMath.State.EMPTY;
        settledSpot = understoodSpot = anchorOverride = aimed = heading = null;
        settledThing = null;
        settledBox = null;
        settledSeq = 0;
        reading = Reading.NONE;
        untaughtWatched = beckoned = false;
    }

    private double distance(Player owner) { return Math.round(pet.distanceTo(owner) * 10) / 10.0; }

    static String format(Vec3 pos) {
        return String.format(java.util.Locale.ROOT, "(%.1f,%.1f,%.1f)", pos.x, pos.y, pos.z);
    }

    /** Every tick from the pet's care tick: ends the command when nothing is left of it, and tracks crosshair stillness for POINT. */
    public void tick() {
        if (command == null) return;
        String why = cancelReason();
        if (why != null) {
            if (command == Command.POINT) {
                var owner = owner();
                if ("need".equals(why) && owner != null) {
                    String line = pet.life().nutrition() < 30 ? "hungry_pet_cmd_cancel" : pet.life().energy() < 25 ? "sleepy" : "cmd_lost";
                    pet.showReaction("teary", line, FaceRules.Tier.MEDIUM, owner);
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
            var spot = PointingAim.spot(owner, pet.getBbWidth() / 2);
            aimed = spot == null ? null : new Vec3(spot.x(), spot.y(), spot.z());
            stillness = stillness.step(spot);
            if (stillness.settledNow()) {
                var a = stillness.anchor();
                settledSpot = new Vec3(a.x(), a.y(), a.z());
                settledBox = PointingAim.box(owner);
                settledThing = settledBox == null ? PointingAim.thing(owner, settledSpot) : null;
                settledSeq++;
                GameplayLog.event(pet, "command", "point settled seq={} spot={} still={} thing={} box={}", settledSeq, format(settledSpot), stillness.stillTicks(),
                        settledThing == null ? "-" : settledThing.getItem().getItem(), settledBox == null ? "-" : settledBox.toShortString());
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
        if (command == Command.POINT && !started && pet.distanceTo(owner) > CommandMath.LOSE_OWNER) return "lost_owner";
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
