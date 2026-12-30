package io.github.longshou.mcyukkuri.predator;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.Pin;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.predator.PredatorFlight.Task;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** The playful part of a hunt: a not-very-hungry hunter's pursuit reads as play, and every pass is one playful move
 *  (nip, swat, pin or lift-and-drop) chosen from its personality and its kind's taste. The body and its motor still
 *  belong to {@link PredatorLife}, the single owner; every move made here is made through it. */
final class PredatorPlay {
    /** The nutrition band below {@link PredatorLife#huntLine()} where a landed contact plays instead of killing: the ordinary span,
     *  widened by a patient self-control (ramp 25..85) and by a bold, friendly willingness (boldness+friendliness
     *  average, ramp 30..80). A hungrier hunter (nutrition under the widened floor) hunts as it always has. */
    private static final double PLAY_SPAN_BASE = 15, PLAY_SPAN_PATIENT = 15, PLAY_SPAN_WARMTH = 10;
    /** Play-tick budget, same shift: a hunter at the comfortable (huntLine) edge of the band gets the full budget, one
     *  at the hungry (floor) edge gets half, and a patient, sociable hunter gets more of either. */
    private static final int PLAY_TICKS_BASE = 240, PLAY_TICKS_PATIENT = 180, PLAY_TICKS_WARMTH = 120;
    /** The playful withdraw gives the prey a real head start: further and longer than the ordinary pull-away. */
    private static final double PLAY_WITHDRAW_DISTANCE = 10;
    private static final int PLAY_WITHDRAW_LIMIT = 120;
    /** The ordinary pull-away's own limit, which the non-playful withdraw of the same pass keeps. */
    private static final int WITHDRAW_LIMIT = 64;
    /** A play nip is a light bite and a wing swat a blunt blow (user 12-08: "轻咬伤害 1.25、拍打 1.5 钝伤（仍可致死）"):
     *  a healthy 10-health young takes eight nips where the tearing bite needs four, and either can still finish a worn
     *  prey (user 12-06: play may kill, the kill is eaten). */
    private static final float NIP_DAMAGE = 1.25f, SWAT_DAMAGE = 1.5f;
    /** Where a nip's low pass cuts in: slightly ahead of the prey's run (in the hunter's own body widths) and a wide
     *  berth (blocks) to its side, outside the 2.5-block close zone so the hunter curves smoothly into a flowing swoop
     *  without whipping around or stopping face-to-face in front of the prey (WT-27). */
    private static final double NIP_LEAD = 1.1, NIP_BERTH = 3.2;
    /** Glide-in speed multiplier for a flowing nip pass (blocks/tick scaled by flight pace). */
    private static final double NIP_SWOOP_SPEED = 1.35;
    /** The swat's level pass along the prey's flank (project design: a side skim, never the stoop), in blocks: the run-in
     *  before the prey, the gap kept between the two bodies side by side, the skim sweep speed (brisk enough to overtake
     *  a fleeing prey through windup), the run-out beyond the prey, and the sweeping wing's reach out of the body's side. */
    private static final double SKIM_RUN_IN = 4, SKIM_GAP = .08, SKIM_SWEEP_SPEED = 1.1, SKIM_RUN_OUT = 3,
            WING_REACH = .50;
    /** The authored playful clips; their beat timings are read from {@link ClipMarkers}, never restated here. */
    private static final String SWAT_CLIP = "predator_tease_swat", PIN_CLIP = "predator_tease_pin", DROP_CLIP = "predator_tease_drop",
            NIP_CLIP = "predator_tease_nip";

    private final YukkuriEntity animal;
    private final PredatorLife life;
    /** True from the start of a not-very-hungry pursuit through its play budget: the whole pursuit reads as play, every
     *  landed contact is a play move, and the withdraw leg is the longer, lazier playful one. Decided once per pursuit
     *  ({@link #intendPlay}); its budget clock starts at the first landed play move ({@link #beginPlayClock}). */
    private boolean playful, playStarted;
    private int playNips, playStart, playUntil;
    /** The move this pass's play takes and the one before it (anti-repetition). */
    private PredatorPlayMove.Move playMove, lastPlayMove;
    /** Ticks into the nip clip (wind-back -> peck -> recoil -> head-cock sway), -1 outside it; whether its peck landed. */
    private int nipTicks = -1;
    private boolean nipDealt;
    private int nipSide;
    private Vec3 nipAhead;
    /** Ticks left hanging back and watching the just-released prey before the next pass is picked; -1 outside it. */
    private int nipWatchTicks = -1;
    /** The swat pass's own level line (the prey rides on its right); null outside a swat pass. */
    private Vec3 skimHeading;
    /** Ticks into the current wing swat, -1 outside one; whether its one impact has been resolved. */
    private int swatTicks = -1;
    private boolean swatHit;
    /** The predator's pin in progress; the motor owns the actual hold and the prey's own goal reads it. */
    private Pin activePin;
    /** She came down to the ground for a pin; she takes off again once that pin is over, however it ended. */
    private boolean pinGrounded;
    /** Ticks she has walked toward a pin's pounce since landing; past {@link #PIN_WALK_LIMIT} the pin is missed. */
    private int pinWalkTicks;
    private static final int PIN_WALK_LIMIT = 60;
    /** The lift-and-drop after a snatch: -1 outside it, the stage (0 climb, 1 hover, 2 drop clip), the prey's own ground and the taunting hover left. */
    private int liftTicks = -1, liftStage, liftHover;
    private double liftGround;
    /** Visible stop beat (e.g. bored hmph, tired sleepy, soaked confused_small) and whether boredom released the prey alive. */
    private String stopCueFace = "";
    private int stopCueTicks;
    private boolean boredExit;

    PredatorPlay(YukkuriEntity animal, PredatorLife life) { this.animal = animal; this.life = life; }

    // ---- PredatorLife seams ----
    /** Begins an activity from a clean playful slate. */
    void reset() {
        playful = false; playStarted = false; playNips = 0; nipTicks = -1; nipDealt = false; nipWatchTicks = -1;
        playMove = lastPlayMove = null; skimHeading = null; swatTicks = -1; swatHit = false; pinGrounded = false;
        nipSide = 0; nipAhead = null; stopCueFace = ""; stopCueTicks = 0; boredExit = false;
    }
    /** Brief visible stop-reason face after a non-lethal play stop (bored, water, energy). */
    String stopFace() { return stopCueTicks > 0 ? stopCueFace : ""; }
    /** Consumed once by PredatorLife to end the pursuit leaving the prey alive after getting bored. */
    boolean takeBoredExit() {
        if (!boredExit) return false;
        boredExit = false;
        return true;
    }
    /** True while the whole pursuit reads as play. */
    boolean playing() { return playful; }
    /** The one amused face the whole tease holds while any of its beats is on. */
    boolean teasing() {
        return playful || liftTicks >= 0 || swatTicks >= 0 || activePin != null && activePin.contacted()
                || nipTicks >= 0 || nipWatchTicks > 0;
    }
    /** Playful contacts landed so far this pursuit: the finish after play keeps its smile. */
    boolean touchedPrey() { return playNips > 0; }
    /** A nip's and a swat's passes come in level and low, flown, never the nose-down stoop of a kill. */
    boolean levelPass() { return playMove == PredatorPlayMove.Move.NIP || playMove == PredatorPlayMove.Move.SWAT; }
    /** The authored clip the current play beat plays, or null outside one. */
    String clip() {
        if (liftTicks >= 0 && liftStage >= 2) return DROP_CLIP;
        if (swatTicks >= 0) return SWAT_CLIP;
        if (activePin != null) return activePin.contacted() ? PIN_CLIP : YukkuriAction.HOP_LEG.id();
        if (nipTicks >= 0) return NIP_CLIP;
        return null;
    }
    /** A new pass starts with no landed peck carried over. */
    void resetPass() { nipDealt = false; }
    /** The passive clock: a nip clip started just before an interruption still runs its own beat. */
    void tickNip() {
        if (nipTicks >= 0 && ++nipTicks >= ClipMarkers.of(NIP_CLIP).length()) nipTicks = -1;
        if (stopCueTicks > 0 && --stopCueTicks == 0) stopCueFace = "";
    }
    /** True while the hunter hangs back watching the prey it has just nipped. */
    boolean watching() { return nipWatchTicks > 0; }
    /** A pin phase that ended on the ground without its own release (an interrupt) takes off again. */
    void liftOffInterruptedPin() {
        if (pinGrounded && !animal.predatorFlying() && activePin == null
                && !(playMove == PredatorPlayMove.Move.PIN && life.pass == PredatorLife.Pass.STOOP)) {
            pinGrounded = false;
            animal.setPredatorFlying(true);
            life.setPass(PredatorLife.Pass.APPROACH);
            playMove = null;
        }
    }
    /** Takes this approach pass when the playful hunter has already picked a level move for it; false for the stoop. */
    boolean approachMove(YukkuriEntity target, boolean cooled, double horizontal) {
        if (playful && animal.life().nutrition() < playFloor()) endPlay("hunger");
        if (playful && playMove == null) choosePlayMove(target);
        if (playMove == PredatorPlayMove.Move.NIP) { nipApproach(target, cooled, horizontal); return true; }
        if (playMove == PredatorPlayMove.Move.SWAT) { skimApproach(target, cooled, horizontal); return true; }
        return false;
    }
    /** Takes this stoop when a playful move (or a pin already running) owns it; false for the ordinary bite. */
    boolean stoopMove(YukkuriEntity target, double horizontal) {
        if (activePin != null) { pinStep(target); return true; }
        if (playMove == PredatorPlayMove.Move.NIP) { nipStep(target, horizontal); return true; }
        if (playMove == PredatorPlayMove.Move.SWAT) { swatStep(target, horizontal); return true; }
        if (playMove == PredatorPlayMove.Move.PIN) { pinApproach(target); return true; }
        if (playMove == PredatorPlayMove.Move.LIFT_DROP) { liftStep(target); return true; }
        return false;
    }
    /** Takes the withdraw leg while a nip's watch is still running; false when the ordinary pull-away follows. */
    boolean watch(YukkuriEntity target) {
        if (nipWatchTicks > 0) { watchNipped(target); return true; }
        return false;
    }
    double withdrawDistance() { return playful ? PLAY_WITHDRAW_DISTANCE : 6; }
    int withdrawLimit() { return playful ? PLAY_WITHDRAW_LIMIT : WITHDRAW_LIMIT; }
    /** A stoop that ended without its contact: the pass is over, and a playful hunter picks its next move afresh. */
    void forgetMove() {
        playMove = null; skimHeading = null;
        swatTicks = -1; swatHit = false;
        nipTicks = -1; nipDealt = false;
        nipSide = 0; nipAhead = null;
    }

    // ---- moves ----
    /** A nip's pass: low over the prey's ground, it curves out to a wide flank berth ahead of the running prey and
     *  lines up a flowing predatory swoop-in (WT-27), never crabbing sideways or stalling face-to-face. */
    private void nipApproach(YukkuriEntity target, boolean cooled, double horizontal) {
        boolean seen = life.seesPrey(target);
        Vec3 at = life.aim(target);
        Vec3 run = seen ? target.getDeltaMovement().multiply(1, 0, 1) : Vec3.ZERO;
        if (run.lengthSqr() > 0.0025) nipAhead = run.normalize();
        else if (nipAhead == null || life.passTicks <= 1) nipAhead = life.flatUnit(at.subtract(animal.position()));
        Vec3 ahead = nipAhead;
        // Keep the chosen flank for the whole pass so hovering over the prey's track never flips the cut across it.
        Vec3 side = new Vec3(-ahead.z, 0, ahead.x);
        if (nipSide == 0 || life.passTicks <= 1) nipSide = side.dot(animal.position().subtract(at)) < 0 ? -1 : 1;
        side = side.scale(nipSide);
        double width = animal.getBbWidth();
        Vec3 cut = at.add(ahead.scale(width * NIP_LEAD)).add(side.scale(NIP_BERTH));
        double height = Math.min(life.clearHeight(cut), PredatorPlayMove.nipHeight(animal.life().personality().boldness()));
        Vec3 goal = cut.add(0, height, 0);
        life.phase(Task.CHASE);
        life.fly(goal, 1.25);
        if (!life.chasing(target)) return;
        boolean arrived = animal.position().subtract(goal).horizontalDistanceSqr() < 2.25 && Math.abs(animal.getY() - goal.y) < 1.0;
        if (life.passTicks == 1)
            GameplayLog.event(animal, "predator", "nip pass low prey={} height={} lead={} distance={}",
                    target.getUUID(), height, width * NIP_LEAD, Math.sqrt(horizontal));
        if (cooled && seen && (arrived || life.passTicks > 55 && horizontal < 36)) life.setPass(PredatorLife.Pass.STOOP);
    }
    /** Real horizontal velocity of the prey in blocks/tick (recovers grounded speed before vanilla friction). */
    private static Vec3 preyMotion(YukkuriEntity target) {
        Vec3 raw = target.onGround() ? BodyAbility.groundMotion(target) : target.getDeltaMovement().multiply(1, 0, 1);
        return raw.lengthSqr() > .09 ? raw.normalize().scale(.3) : raw;
    }
    /** Contact-height target for a flowing nip, shifted forward by {@code leadTicks} of the prey's horizontal run when clear. */
    private Vec3 nipLeadContact(Vec3 contact, Vec3 preyRun, int leadTicks) {
        if (leadTicks <= 0 || preyRun.lengthSqr() < 1e-6) return contact;
        Vec3 led = contact.add(preyRun.scale(leadTicks));
        return life.flightSweepClear(animal.position(), led) ? led : contact;
    }
    /** A teasing nip's flowing swoop: glides continuously down to {@link PredatorLife#biteApproach} contact height, starts
     *  {@code predator_tease_nip} on the fly at the windup lead distance while staying at contact height, requires real
     *  {@link PredatorLife#mouthTouches} contact on the peck beat, and only peels up and out afterward in {@link #watchNipped} (WT-27). */
    private void nipStep(YukkuriEntity target, double horizontal) {
        boolean seen = life.seesPrey(target);
        Vec3 lastAt = life.aim(target);
        if (!seen && nipTicks < 0) {
            if (horizontal < 1.0 || life.stoop.stalled(life.passTicks, animal.position().distanceTo(lastAt), life.mouthReach())) {
                life.withdraw("prey_hidden", target, lastAt);
                life.directFlight(animal.position().add(0, .8, 0), .85);
            } else {
                Vec3 heading = life.stoopHeading != null ? life.stoopHeading : life.flatUnit(lastAt.subtract(animal.position()));
                life.directFlight(life.levelCarryThrough(lastAt, heading), NIP_SWOOP_SPEED);
            }
            return;
        }
        Vec3 contact = seen ? life.biteApproach(target) : lastAt;
        if (contact == null || !life.flightSweepClear(animal.position(), contact)) {
            life.withdraw(contact == null ? "mouth_below_clearance" : "body_path_blocked", target, contact);
            life.directFlight(animal.position().add(0, .8, 0), .85);
            return;
        }
        var clip = ClipMarkers.of(NIP_CLIP);
        int nipAt = clip.ticks("nip", 6);
        Vec3 preyRun = seen ? preyMotion(target) : Vec3.ZERO;
        if (nipTicks >= 0) {
            if (!nipDealt && nipTicks >= nipAt) {
                if (seen && life.mouthTouches(target)) {
                    nipDealt = true;
                    if (nip(target)) return;
                    life.contactHold = false; life.withdrawGoal = null;
                    life.phase(Task.CHASE);
                    life.setPass(PredatorLife.Pass.WITHDRAW);
                    return;
                }
                if (nipTicks >= nipAt + 6) {
                    nipDealt = true;
                    GameplayLog.event(animal, "predator", "play nip whiffed prey={} distance={}",
                            target.getUUID(), animal.distanceTo(target));
                    life.withdraw("nip_missed", target, contact);
                    return;
                }
            }
            int rem = Math.max(0, nipAt - nipTicks);
            Vec3 leadContact = nipLeadContact(contact, preyRun, rem);
            if (horizontal > .25) life.stoopHeading = life.flatUnit(lastAt.subtract(animal.position()));
            Vec3 heading = life.stoopHeading != null ? life.stoopHeading : life.flatUnit(leadContact.subtract(animal.position()));
            // Hold exact contact height until the mouth actually lands the nip; watchNipped handles the upward peel-out afterward.
            Vec3 aim = seen && life.mouthTouches(target) ? leadContact : life.levelCarryThrough(leadContact, heading);
            if (seen) life.directFlightFacing(aim, 1.25, target);
            else life.directFlight(aim, 1.25);
            return;
        }
        Vec3 leadContact = nipLeadContact(contact, preyRun, nipAt);
        if (horizontal > .25) life.stoopHeading = life.flatUnit(lastAt.subtract(animal.position()));
        Vec3 heading = life.stoopHeading != null ? life.stoopHeading : life.flatUnit(leadContact.subtract(animal.position()));
        double dist = animal.position().distanceTo(leadContact);
        double lead = PredatorPlayMove.nipLeadDistance(BodyAbility.flightPace(animal, NIP_SWOOP_SPEED), nipAt);
        boolean startWindup = (dist <= lead && Math.abs(animal.getY() - leadContact.y) <= .85 || life.mouthTouches(target))
                && seen;
        if (startWindup) {
            nipTicks = 0;
            nipDealt = false;
            Vec3 aim = life.mouthTouches(target) ? leadContact : life.levelCarryThrough(leadContact, heading);
            life.directFlightFacing(aim, 1.25, target);
            return;
        }
        if (horizontal > 100 || life.stoop.stalled(life.passTicks, dist, life.mouthReach())) {
            life.withdraw("contact_missed", target, contact);
            life.directFlight(animal.position().add(0, .8, 0), .85);
            return;
        }
        life.directFlight(life.levelCarryThrough(leadContact, heading), NIP_SWOOP_SPEED);
    }
    /** A swat's pass lines up a level skim along the prey's flank with the prey on the hunter's right, leading the prey's
     *  movement along the exact flank tangent so the right wing's sweep carries cleanly across the flank. */
    private void skimApproach(YukkuriEntity target, boolean cooled, double horizontal) {
        boolean seen = life.seesPrey(target);
        Vec3 at = life.aim(target);
        Vec3 preyRun = seen ? preyMotion(target) : Vec3.ZERO;
        Vec3 lead = at.add(preyRun.scale(10));
        Vec3 line = flankHeading(animal.position(), lead, flankApart(target), skimHeading);
        Vec3 entry = flankPointAt(at, target, line).subtract(line.scale(Math.min(SKIM_RUN_IN, Math.max(2.0, Math.sqrt(horizontal) * .5))));
        life.phase(Task.CHASE);
        life.fly(entry, 1.3);
        if (!life.chasing(target)) return;
        boolean lined = animal.position().subtract(entry).horizontalDistanceSqr() < 1.5 && Math.abs(animal.getY() - entry.y) < 1.0;
        if (cooled && seen && (lined || life.passTicks > 60 && horizontal < 36)) {
            skimHeading = line;
            life.setPass(PredatorLife.Pass.STOOP);
        }
    }
    private double flankApart(YukkuriEntity target) { return (animal.getBbWidth() + target.getBbWidth()) * .5 + SKIM_GAP; }
    private Vec3 flankHeading(Vec3 from, Vec3 targetPos, double apart, Vec3 fallback) {
        Vec h = PredatorFlight.flankHeading(new Vec(from.x, 0, from.z), new Vec(targetPos.x, 0, targetPos.z), apart,
                fallback == null ? null : new Vec(fallback.x, 0, fallback.z));
        return new Vec3(h.x(), 0, h.z());
    }
    /** Beside the prey on the skim line's flank, the prey on the hunter's right: centre to centre the two half widths and
     *  the pass's gap, the feet a quarter of the prey's height over its own so the bodies pass side by side, never below
     *  the real floor or a water surface. */
    private Vec3 flankPoint(YukkuriEntity target, Vec3 line) { return flankPointAt(target.position(), target, line); }
    private Vec3 flankPointAt(Vec3 anchor, YukkuriEntity target, Vec3 line) {
        Vec3 out = new Vec3(line.z, 0, -line.x);
        double apart = flankApart(target);
        Vec3 point = new Vec3(anchor.x + out.x * apart, target.getY() + target.getBbHeight() * .25, anchor.z + out.z * apart);
        double floor = life.flightFloor(point);
        for (var shape : life.level().getBlockCollisions(animal, life.bodyAt(point)))
            if (!shape.isEmpty()) floor = Math.max(floor, shape.bounds().maxY + .04);
        return new Vec3(point.x, Math.max(point.y, floor), point.z);
    }
    /** After a nip the hunter does not turn its back: it backs off facing the prey through the shared FlightMoveControl
     *  and hangs there low, playing the nip clip's recoil and head-cock sway while watching the prey run off, then picks
     *  its next pass. Another nip goes straight back in low from here; any other move banks away on the playful withdraw. */
    private void watchNipped(YukkuriEntity target) {
        life.phase(Task.CHASE);
        if (life.withdrawGoal == null) life.withdrawGoal = watchSpot(target);
        if (life.seesPrey(target)) life.directFlightFacing(life.withdrawGoal, .75, target);
        else life.directFlight(life.withdrawGoal, .75);
        if (--nipWatchTicks > 0) return;
        life.withdrawGoal = null;
        if (playful && animal.life().nutrition() < playFloor()) endPlay("hunger");
        else if (playStarted && life.ticks >= playUntil) finishPlayBudget();
        if (boredExit) { life.setPass(PredatorLife.Pass.WITHDRAW); return; }
        if (playful) choosePlayMove(target);
        life.setPass(playMove == PredatorPlayMove.Move.NIP ? PredatorLife.Pass.APPROACH : PredatorLife.Pass.WITHDRAW);
    }
    private Vec3 watchSpot(YukkuriEntity target) {
        Vec3 away = life.flatUnit(animal.position().subtract(life.aim(target)));
        Vec3 side = new Vec3(-away.z, 0, away.x);
        Vec3 arc = animal.position().add(away.scale(1.8)).add(side.scale(1.0)).add(0, .90, 0);
        if (life.flightSweepClear(animal.position(), arc)) return arc;
        Vec3 fallback = animal.position().add(away.scale(1.2)).add(0, .65, 0);
        return life.flightSweepClear(animal.position(), fallback) ? fallback : animal.position();
    }
    /** Picks the next pass's playful move from the predator's personality, its kind's taste and what the prey's ground allows. */
    private void choosePlayMove(YukkuriEntity target) {
        var p = animal.life().personality();
        boolean swat = swatFeasible(target), pin = pinFeasible(target), lift = liftFeasible(target);
        boolean adult = animal.family().adult(), elder = animal.family().elder();
        double satiety = Temperament.ramp(animal.life().nutrition(), playFloor(), life.huntLine());
        var flavour = animal.getVariant() == YukkuriVariant.FLANDRE ? PredatorPlayMove.Flavour.INNOCENT : PredatorPlayMove.Flavour.HAUGHTY;
        PredatorPlayMove.Move previous = lastPlayMove;
        playMove = PredatorPlayMove.choose(flavour, previous, swat, pin, lift,
                p.boldness(), p.friendliness(), p.selfControl(), satiety, adult, elder, animal.getRandom().nextDouble());
        lastPlayMove = playMove;
        skimHeading = null;
        GameplayLog.event(animal, "predator", "play move chosen move={} swat={} pin={} lift={} last={} flavour={} boldness={} friendliness={} self_control={} satiety={} adult={} elder={}",
                playMove, swat, pin, lift, previous, flavour, p.boldness(), p.friendliness(), p.selfControl(), satiety, adult, elder);
    }
    /** The swat needs the prey clear of water and one body's height of open air above it. */
    private boolean swatFeasible(YukkuriEntity target) {
        return !target.isInWaterOrBubble() && life.clearHeight(target.position()) >= 1.5;
    }
    /** The pin needs free dry ground under the prey, a prey that will not fight back and a body it can mantle. */
    private boolean pinFeasible(YukkuriEntity target) {
        return !target.isPassenger() && !target.isVehicle() && !target.isInWaterOrBubble()
                && Hop.ground(target, target.position()) && !life.fightsBack(target)
                && target.getBbWidth() <= animal.getBbWidth() * 1.15
                && pinFeet(target) != null;
    }
    /** The lift needs a prey small enough for one mouth, a free mouth of its own, open air to hold it up and dry flat ground to drop it on. */
    private boolean liftFeasible(YukkuriEntity target) {
        return !target.isPassenger() && !target.isVehicle() && !target.isInWaterOrBubble() && !target.isInLava()
                && !animal.isInWaterOrBubble() && animal.getPassengers().isEmpty()
                && animal.component(YukkuriComponents.MOUTH).canCarryYoung()
                && ParentCarry.fitsSingleMouth(animal, target.getBbWidth(), target.getBbHeight())
                && life.clearHeight(target.position()) >= 4.2 // matches PredatorPlayMove.liftHeight()'s new 3.2..4.2 ceiling
                && dropGround(target);
    }
    /** Flat, dry, solid ground under the prey and its neighbours: no water, lava or step down the dropped body could catch. */
    private boolean dropGround(YukkuriEntity target) {
        Vec3 feet = target.position();
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) {
                Vec3 at = new Vec3(feet.x + dx, feet.y, feet.z + dz);
                if (!Hop.ground(target, at)) return false;
                var cell = BlockPos.containing(at);
                if (!life.level().getFluidState(cell).isEmpty() || !life.level().getFluidState(cell.below()).isEmpty()) return false;
            }
        return true;
    }
    /** The prey's own rear stand, just clear of its box, where the dive can end in the pounce; the ring is the fallback. */
    private Vec3 pinFeet(YukkuriEntity target) {
        Vec3 stand = Pin.stand(animal, target);
        Vec3 rear = new Vec3(stand.x - target.getX(), 0, stand.z - target.getZ());
        if (rear.lengthSqr() > 1e-9) {
            Vec3 feet = life.landingFeet(stand.add(rear.normalize().scale(.02)), target);
            if (feet != null) return feet;
        }
        BlockPos centre = BlockPos.containing(stand);
        Vec3 best = null;
        for (BlockPos cell : BlockPos.betweenClosed(centre.offset(-1, 0, -1), centre.offset(1, 0, 1))) {
            Vec3 feet = life.landingFeet(Vec3.atBottomCenterOf(cell), target);
            if (feet == null || feet.distanceToSqr(stand) > 4) continue;
            if (best == null || feet.distanceToSqr(stand) < best.distanceToSqr(stand)) best = feet;
        }
        return best;
    }
    /**
     * One swat pass, flown level along the prey's flank on the line fixed as the pass began: the run-in at full pace, the
     * clip's windup and sweep while gliding past the prey at its right, the blow landing on the first tick of the sweep
     * the prey is under the wing, then on out of the pass along the same line and up into the banking withdraw so the
     * hunter circles back for its next pass instead of stopping in mid-air to wait for the prey to rise.
     */
    private void swatStep(YukkuriEntity target, double horizontal) {
        life.phase(Task.DIVE);
        var clip = ClipMarkers.of(SWAT_CLIP);
        int impact = clip.ticks("impact", 9), follow = clip.ticks("follow", 12);
        Vec3 preyRun = preyMotion(target);
        if (swatTicks < 0) {
            if (!life.seesPrey(target)) {
                Vec3 lastAt = life.aim(target);
                if (horizontal < 1.0 || life.stoop.stalled(life.passTicks, animal.position().distanceTo(lastAt), life.mouthReach())) {
                    life.withdraw("prey_hidden", target, lastAt);
                    life.directFlight(animal.position().add(0, .8, 0), .85);
                } else {
                    life.directFlight(lastAt, 1.3);
                }
                return;
            }
            // Re-aim along the exact flank tangent to the prey's predicted impact spot until windup starts (review #1 & audit #2).
            double apart = flankApart(target);
            Vec3 leadTarget = target.position().add(preyRun.scale(impact));
            if (skimHeading == null || animal.position().subtract(leadTarget).horizontalDistance() > apart + .55)
                skimHeading = flankHeading(animal.position(), leadTarget, apart, skimHeading);
            Vec3 line = skimHeading, leadBeside = flankPointAt(leadTarget, target, line), beside = flankPoint(target, line);
            Vec3 runOut = leadBeside.add(line.scale(SKIM_RUN_OUT));
            if (!life.flightSweepClear(animal.position(), leadBeside) || !life.flightSweepClear(leadBeside, runOut)) {
                life.withdraw("body_path_blocked", target, leadBeside);
                life.directFlight(animal.position().add(0, .8, 0), .85);
                return;
            }
            double leadBack = PredatorFlight.swatLeadDistance(BodyAbility.flightPace(animal, SKIM_SWEEP_SPEED), impact);
            Vec3 windup = leadBeside.subtract(line.scale(leadBack));
            Vec3 out = new Vec3(line.z, 0, -line.x);
            double latErr = Math.abs(animal.position().subtract(leadBeside).dot(out));
            double dy = Math.abs(animal.getY() - windup.y);
            double toLeadBeside = leadBeside.subtract(animal.position()).dot(line);
            double toBeside = beside.subtract(animal.position()).dot(line);
            if (toLeadBeside < .2 || toBeside < -.5) {
                life.withdraw("contact_missed", target, leadBeside);
                life.directFlight(animal.position().add(0, .8, 0), .85);
                return;
            }
            // 3D windup gate (review #1): require genuine flank offset and skim height before starting the wing-sweep clip.
            boolean onFlank = latErr <= .35 && dy <= .50;
            boolean inWindup = onFlank && (windup.distanceToSqr(animal.position()) <= .36
                    || toLeadBeside >= .75 && toLeadBeside <= leadBack + .35);
            if (!inWindup) {
                double dist = animal.position().distanceTo(windup);
                if (horizontal > 100 || life.stoop.stalled(life.passTicks, dist, life.mouthReach())) {
                    life.withdraw("contact_missed", target, windup);
                    life.directFlight(animal.position().add(0, .8, 0), .85);
                    return;
                }
                // Fly through windup at full pace once on the flank; otherwise aim straight onto windup to shed lateral/height error.
                Vec3 aim = onFlank && life.flightSweepClear(animal.position(), runOut) ? runOut : windup;
                life.directFlight(aim, 1.4);
                return;
            }
            // A cover miss can withdraw before the clip ends. Keep the run-in heading for that exit too.
            life.stoopHeading = skimHeading;
            swatTicks = 0; swatHit = false;
            GameplayLog.event(animal, "predator", "swat windup prey={} distance={} clip={} impact={} follow={} side_gap={} rise={}",
                    target.getUUID(), animal.distanceTo(target), SWAT_CLIP, impact, follow,
                    Math.abs(leadTarget.subtract(animal.position()).dot(out)), animal.getY() - target.getY());
        }
        Vec3 line = skimHeading, beside = flankPoint(target, line);
        if (swatTicks <= follow && !swatHit) {
            // Fly briskly past the live flank without braking short so a running prey cannot outrun the sweep.
            Vec3 sweepGoal = beside.add(line.scale(SKIM_RUN_OUT));
            life.directFlight(life.flightSweepClear(animal.position(), sweepGoal) ? sweepGoal : beside, SKIM_SWEEP_SPEED);
            if (swatTicks >= impact && swatBlow(target, line, swatTicks == follow)) return;
        } else {
            // Out of the pass along its own line and up, whether the blow landed or whiffed; once the clip ends,
            // Pass.WITHDRAW carries the same heading into a smooth banking climb for the next pass.
            if (life.withdrawGoal == null) {
                Vec3 rise = new Vec3(0, animal.getBbHeight() * 2, 0), out = animal.position().add(line.scale(SKIM_RUN_OUT)).add(rise);
                life.withdrawGoal = life.flightSweepClear(animal.position(), out) ? out : animal.position().add(rise);
            }
            life.directFlight(life.withdrawGoal, 1.5);
        }
        if (++swatTicks >= clip.length()) {
            swatTicks = -1; swatHit = false; playMove = null; skimHeading = null;
            life.contactHold = false; life.withdrawGoal = null;
            life.phase(Task.CHASE);
            life.setPass(PredatorLife.Pass.WITHDRAW);
            if (playful && playStarted && life.ticks >= playUntil) finishPlayBudget();
        }
    }
    /**
     * The swat's one blow, tried each tick of the clip's sweep until the prey is under the sweeping wing: beside the
     * hunter within the wing's reach and level with its body. A blunt hit (no bite mark) that flips a much smaller prey
     * airborne onto its back ({@link BodyAbility#swatKnocksDown}) or shoves a similar-sized prey back on its feet;
     * {@code last} is the sweep's last tick, where a prey still out of reach is a real whiff. Returns true when it killed
     * and the hunter moved to its meal.
     */
    private boolean swatBlow(YukkuriEntity target, Vec3 line, boolean last) {
        Vec3 apart = target.position().subtract(animal.position());
        double reach = (animal.getBbWidth() + target.getBbWidth()) * .5 + WING_REACH;
        boolean alongside = apart.y <= animal.getBbHeight() && apart.y + target.getBbHeight() >= -WING_REACH;
        if (apart.horizontalDistanceSqr() > reach * reach || !alongside || !life.seesPrey(target)
                || animal.getRandom().nextDouble() < PredatorPlayMove.youngClumsyWhiff(animal.family().adult())) {
            if (last) {
                swatHit = true;
                GameplayLog.event(animal, "predator", "swat whiffed prey={} distance={} reach={} rise={} adult={}",
                        target.getUUID(), Math.sqrt(apart.horizontalDistanceSqr()), reach, apart.y, animal.family().adult());
            }
            return false;
        }
        swatHit = true;
        // The cover that hid the prey from the run-in can also carry the sweep past it: coverMissed already withdrew the pass.
        if (life.coverMissed(target)) return true;
        life.hits++; life.lastHit = life.ticks; life.missedStoops = 0;
        beginPlayClock(PredatorPlayMove.Move.SWAT);
        playNips++;
        float before = target.getHealth();
        double beforeY = target.getDeltaMovement().y;
        boolean accepted = target.hurtBlow(life.level().damageSources().mobAttack(animal), SWAT_DAMAGE);
        boolean goesOn = target.isAlive() && !target.body().dying();
        double tossHoriz = 0, tossUp = 0;
        boolean knocked = false;
        if (goesOn) {
            Vec3 sweep = line.add(life.flatUnit(apart).scale(.8));
            Vec3 toss = BodyAbility.swatKnocksDown(animal, target, animal.getRandom().nextDouble())
                    ? target.component(YukkuriComponents.BODY_ROLL).startKnockTumble(animal, sweep, "predator_swat") : null;
            knocked = toss != null;
            if (knocked) {
                tossHoriz = toss.horizontalDistance();
                tossUp = toss.y;
            } else {
                tossHoriz = Motor.shove(animal, target, sweep, beforeY, "predator_swat");
            }
            // When accepted, hurtBlow -> ThreatReaction.struck -> StruckResponse owns the single sad.struck_plea/hurt_plea
            // reaction (audit #8a); only an unaccepted hit needs a fallback startle.
            if (!accepted) Performances.play(target, "fear.struck", Facts.of("predator_swat"));
        }
        GameplayLog.event(animal, "predator", "swat impact prey=#{} uuid={} accepted={} damage={} wound=blunt health={} -> {} alive={} toss={} toss_up={} distance={} knocked={}",
                target.getId(), target.getUUID(), accepted, SWAT_DAMAGE, before, target.getHealth(), target.isAlive(),
                tossHoriz, tossUp, Math.sqrt(apart.horizontalDistanceSqr()), knocked);
        if (goesOn) return false;
        swatTicks = -1; swatHit = false; playMove = null; skimHeading = null; life.withdrawGoal = null;
        life.phase(Task.CHASE);
        endPlay("killed");
        life.rest(PredatorLife.EAT_PAUSE, "prey_kill");
        return true;
    }
    /** One stoop of the pin: dive onto the prey's rear stand, and the dive itself ends in the pounce when it can reach. */
    private void pinApproach(YukkuriEntity target) {
        life.phase(Task.DIVE);
        if (!animal.predatorFlying()) { pinStep(target); return; }
        if (!life.seesPrey(target)) {
            life.phase(Task.CHASE);
            life.setPass(PredatorLife.Pass.APPROACH);
            return;
        }
        Vec3 feet = pinFeet(target);
        if (feet == null) { playMove = PredatorPlayMove.Move.NIP; return; }
        // A running arrival adds its step to the hop's reach, so the pounce may start before the prey's stand is reached.
        boolean grounded = animal.onGround() && !animal.isInWaterOrBubble() && life.freeStand(animal.position(), target);
        if (grounded && (SurfaceApproach.at(animal, feet) || pinCandidate(target).withinReach(animal))) {
            animal.setPredatorFlying(false);
            pinGrounded = true; pinWalkTicks = 0;
            GameplayLog.event(animal, "predator", "pin landed prey={} feet={} distance={}",
                    target.getUUID(), animal.position(), animal.distanceTo(target));
            pinStep(target);
            return;
        }
        life.flyToFeet(feet, true);
    }
    /** The pin this body would start on the prey from where it stands now. */
    private Pin pinCandidate(YukkuriEntity target) {
        return new Pin(animal, target, PredatorPlayMove.pinTicks(animal.life().personality().selfControl(),
                animal.life().personality().boldness()), "predator");
    }
    /** A grounded pounce: close the last step on foot, then let the motor own the hold; a refusal is a real miss. */
    private void pinStep(YukkuriEntity target) {
        if (activePin != null) {
            if (activePin.result() == null) return;
            pinRelease(target);
            return;
        }
        if (!target.isAlive() || target.body().dying()) return; // the pursuit end lands beside the body
        if (!life.seesPrey(target)) {
            animal.setPredatorFlying(true);
            pinGrounded = false;
            life.withdraw("prey_hidden", target, life.aim(target));
            life.setPass(PredatorLife.Pass.APPROACH);
            playMove = null;
            return;
        }
        Pin candidate = pinCandidate(target);
        if (candidate.withinReach(animal)) {
            if (animal.motor().run(life, candidate)) { activePin = candidate; pinWalkTicks = 0; return; }
            var refusal = animal.motor().refusal();
            candidate.refused(animal, refusal != null ? refusal : new Outcome.Interrupted(animal.motor().startRefusal().reason()));
            animal.setPredatorFlying(true);
            life.withdraw("pin_refused", target, target.position());
            life.setPass(PredatorLife.Pass.APPROACH);
            playMove = null;
            return;
        }
        // Wings are her real speed: a prey that keeps its lead on foot is a missed pin, and she takes to the air again.
        if (++pinWalkTicks > PIN_WALK_LIMIT) {
            GameplayLog.event(animal, "predator", "pin missed prey={} distance={} walked={}",
                    target.getUUID(), animal.distanceTo(target), pinWalkTicks);
            animal.setPredatorFlying(true);
            pinGrounded = false;
            life.withdraw("pin_missed", target, target.position());
            life.setPass(PredatorLife.Pass.APPROACH);
            playMove = null;
            return;
        }
        SurfaceApproach.walk(animal, Pin.stand(animal, target), .85);
    }
    /** The pin ended: one last press for a hold carried to its end, then the prey is let go, or the kill goes to the meal. */
    private void pinRelease(YukkuriEntity target) {
        Pin pin = activePin;
        activePin = null;
        playMove = null;
        boolean held = pin.contacted(), completed = pin.result() instanceof Outcome.Done;
        if (held && completed && target.isAlive()) {
            life.hits++; life.lastHit = life.ticks; life.missedStoops = 0;
            beginPlayClock(PredatorPlayMove.Move.PIN);
            playNips++;
            float before = target.getHealth();
            boolean accepted = target.hurtBiteWound(life.level().damageSources().mobAttack(animal), PredatorLife.BITE_DAMAGE);
            if (accepted) { animal.life().spendEnergy(2); life.bittenPrey = target; life.bittenAt = life.level().getGameTime(); }
            GameplayLog.event(animal, "predator", "pin press prey=#{} uuid={} accepted={} damage={} health={} -> {} alive={}",
                    target.getId(), target.getUUID(), accepted, PredatorLife.BITE_DAMAGE, before, target.getHealth(), target.isAlive());
            if (!target.isAlive() || target.body().dying()) {
                endPlay("killed");
                life.rest(PredatorLife.EAT_PAUSE, "prey_kill");
                return;
            }
            if (playful && target.getHealth() <= target.getMaxHealth() * .55f) endPlay("wounded_finish");
        } else {
            if (held) { beginPlayClock(PredatorPlayMove.Move.PIN); playNips++; }
            GameplayLog.event(animal, "predator", "pin released prey={} held={} completed={} outcome={}",
                    target.getUUID(), held, completed, pin.result() == null ? "running" : pin.result().reason());
        }
        animal.setPredatorFlying(true);
        life.contactHold = false; life.withdrawGoal = null;
        life.phase(Task.CHASE);
        life.setPass(held && completed ? PredatorLife.Pass.WITHDRAW : PredatorLife.Pass.APPROACH);
        if (playful && playStarted && life.ticks >= playUntil) finishPlayBudget();
    }
    /** One stoop of the lift-and-drop: snatch the small prey at the lips, climb over its own ground, hover, then let it fall. */
    private void liftStep(YukkuriEntity target) {
        if (liftTicks >= 0) { liftCarry(target); return; }
        life.phase(Task.DIVE);
        if (!life.seesPrey(target)) {
            life.withdraw("prey_hidden", target, life.aim(target));
            life.directFlight(animal.position().add(0, .8, 0), .85);
            return;
        }
        Vec3 contact = life.biteApproach(target);
        if (contact == null || !life.flightSweepClear(animal.position(), contact)) {
            life.withdraw(contact == null ? "mouth_below_clearance" : "body_path_blocked", target, contact);
            life.directFlight(animal.position().add(0, .8, 0), .85);
            return;
        }
        if (!life.mouthTouches(target)) { life.directFlight(contact, 1.6); return; }
        if (life.coverMissed(target)) return;
        // The grab bite is the ordinary bite's damage, paid before the prey leaves the ground.
        life.hits++; life.lastHit = life.ticks; life.missedStoops = 0;
        beginPlayClock(PredatorPlayMove.Move.LIFT_DROP);
        playNips++;
        float before = target.getHealth();
        boolean accepted = target.hurtBiteWound(life.level().damageSources().mobAttack(animal), PredatorLife.BITE_DAMAGE);
        if (accepted) { animal.life().spendEnergy(2); life.bittenPrey = target; life.bittenAt = life.level().getGameTime(); }
        boolean goesOn = target.isAlive() && !target.body().dying();
        GameplayLog.event(animal, "predator", "lift snatch prey=#{} uuid={} accepted={} damage={} health={} -> {} alive={}",
                target.getId(), target.getUUID(), accepted, PredatorLife.BITE_DAMAGE, before, target.getHealth(), target.isAlive());
        if (!goesOn) {
            playMove = null;
            endPlay("killed");
            life.rest(PredatorLife.EAT_PAUSE, "prey_kill");
            return;
        }
        liftGround = target.getY();
        ParentCarry.predatorHold(animal, target);
        int lift = ParentCarry.mouthLift(animal, target);
        if (lift < 0 || !Motor.mount(target, animal, "predator_play_lift")) {
            ParentCarry.endPredatorHold(animal, target);
            life.withdraw(lift < 0 ? "lift_blocked" : "lift_refused", target, target.position());
            life.directFlight(animal.position().add(0, .8, 0), .85);
            return;
        }
        life.contactHold = false; life.withdrawGoal = null;
        liftTicks = 0; liftStage = 0;
        liftHover = PredatorPlayMove.hoverTicks(animal.life().personality().selfControl());
        GameplayLog.event(animal, "predator", "lift mounted prey=#{} uuid={} ground={} height={} hover={} lift_ticks={}",
                target.getId(), target.getUUID(), liftGround,
                PredatorPlayMove.liftHeight(animal.life().personality().boldness()), liftHover, lift);
    }
    /** The held prey rises over its own ground, dangles through the hover clock and falls at the drop clip's release marker. */
    private void liftCarry(YukkuriEntity target) {
        // Once the release marker has let the prey go, the rest of the clip plays out without it.
        if (liftStage < 3 && (target.getVehicle() != animal || !ParentCarry.isPredatorHold(animal, target))) {
            liftTicks = -1; liftStage = 0; playMove = null;
            return;
        }
        if (!life.canSustainFlight() || animal.isInWaterOrBubble()) {
            // No flight or a soak ends the lift: the prey is let go where it really hangs.
            endPlay(animal.isInWaterOrBubble() ? "water" : "energy");
            life.stop();
            return;
        }
        life.phase(Task.CHASE);
        switch (liftStage) {
            case 0 -> {
                double aim = liftGround + PredatorPlayMove.liftHeight(animal.life().personality().boldness());
                double feet = ParentCarry.rawSeat(animal, target, 1f).y;
                double step = Math.min(Math.max(0, aim - feet), .6);
                Vec3 probe = animal.position().add(0, step, 0);
                boolean blocked = step > .05 && !life.flightSweepClear(animal.position(), probe)
                        || animal.verticalCollision && !animal.onGround();
                if (feet >= aim - .05 || blocked) {
                    liftStage = 1; liftTicks = 0;
                    GameplayLog.event(animal, "predator", "lift hover prey={} height={} ground={} ticks={} blocked={}",
                            target.getUUID(), feet - liftGround, liftGround, liftHover, blocked);
                    return;
                }
                life.directFlight(animal.position().add(0, aim - feet, 0), .7);
            }
            case 1 -> {
                life.directFlight(animal.position(), .6);
                if (++liftTicks > liftHover) { liftStage = 2; liftTicks = 0; }
            }
            case 2 -> {
                life.directFlight(animal.position(), .6);
                int release = ClipMarkers.of(DROP_CLIP).ticks("release", 6);
                if (liftTicks == release) {
                    Vec3 at = target.position();
                    ParentCarry.endPredatorHold(animal, target);
                    Motor.dismount(target, at, Vec3.ZERO, "predator_play_drop");
                    target.frightenFrom(animal);
                    GameplayLog.event(animal, "predator", "lift drop prey=#{} uuid={} at={} clip={} release={} height={}",
                            target.getId(), target.getUUID(), GameplayLog.at(at), DROP_CLIP, release, at.y - liftGround);
                    liftStage = 3;
                }
                liftTicks++;
            }
            case 3 -> {
                // The tail of the drop clip: the hunter hangs over the fallen prey facing it, then takes its playful leave.
                life.directFlightFacing(animal.position(), .6, target);
                if (liftTicks > ClipMarkers.of(DROP_CLIP).length()) {
                    liftTicks = -1; liftStage = 0; playMove = null;
                    life.contactHold = false; life.withdrawGoal = null;
                    life.setPass(PredatorLife.Pass.WITHDRAW);
                    if (playful && playStarted && life.ticks >= playUntil) finishPlayBudget();
                    return;
                }
                liftTicks++;
            }
        }
    }
    /** Nutrition floor below {@link PredatorLife#huntLine()} under which a hunter that just caught its prey still finishes it
     *  outright (hungry predators hunt as always); above it, the catch plays first. */
    private double playFloor() {
        var p = animal.life().personality();
        double patience = Temperament.ramp(p.selfControl(), 25, 85);
        double warmth = Temperament.ramp((p.boldness() + p.friendliness()) / 2.0, 30, 80);
        double ageScale = PredatorPlayMove.agePlaySpan(animal.family().adult(), animal.family().elder());
        return life.huntLine() - (PLAY_SPAN_BASE + PLAY_SPAN_PATIENT * patience + PLAY_SPAN_WARMTH * warmth) * ageScale;
    }
    /** How many hunt-elapsed {@link PredatorLife#ticks} a decided play lasts before the next landed hit is the real kill (or bored release). */
    private int playBudget() {
        var p = animal.life().personality();
        double patience = Temperament.ramp(p.selfControl(), 25, 85);
        double warmth = Temperament.ramp((p.boldness() + p.friendliness()) / 2.0, 30, 80);
        double satiety = Temperament.ramp(animal.life().nutrition(), playFloor(), life.huntLine());
        double ageScale = PredatorPlayMove.ageBudgetScale(animal.family().adult(), animal.family().elder());
        return (int) Math.round((PLAY_TICKS_BASE + PLAY_TICKS_PATIENT * patience + PLAY_TICKS_WARMTH * warmth) * (.5 + .5 * satiety) * ageScale);
    }
    /** Ends a full play budget: well-fed predators may get bored and let the prey go alive; hungrier ones finish it. */
    private void finishPlayBudget() {
        var p = animal.life().personality();
        double satiety = Temperament.ramp(animal.life().nutrition(), playFloor(), life.huntLine());
        if (PredatorPlayMove.boredLetsGo(satiety, p.boldness(), p.friendliness(), animal.getRandom().nextDouble())) {
            boredExit = true;
            endPlay("bored");
            return;
        }
        endPlay("budget");
    }
    /** Sets a short visible face cue when play stops for a non-kill reason so the player sees why it ended. */
    private void showStopCue(String reason) {
        String face = switch (reason) {
            case "bored" -> StateOverrides.activity("hunt.stare", "thwarted");
            case "energy" -> "sleepy";
            case "water" -> "confused_small";
            case "hunger" -> StateOverrides.activity("hunt.stare");
            case "wounded_finish", "budget" -> StateOverrides.activity("hunt.tease");
            default -> "";
        };
        if ("bored".equals(reason) || "energy".equals(reason) || "water".equals(reason)) {
            stopCueFace = face;
            stopCueTicks = 40;
        }
        if (!face.isEmpty())
            GameplayLog.event(animal, "predator", "play stop cue reason={} face={}", reason, face);
    }
    /** Decided once, as a predation pursuit begins (never a retaliation), from the hunter's own hunger: a not-very-hungry
     *  hunter (nutrition at or above {@link #playFloor()}) means to play with this catch, so the whole pursuit reads as play
     *  from takeoff (its face, its low first pass); a hungry one hunts as any hungry hunt does. A parent whose nestlings
     *  wait to be fed brings its catch home instead of playing with it (design j7 tease-distinct, note 6). */
    void intendPlay() {
        double floor = playFloor();
        boolean rearing = life.provisionChild() != null;
        playful = !rearing && !animal.body().condition().hasSkinOrBurnDamage() && animal.life().nutrition() >= floor;
        playStarted = false;
        playStart = life.ticks;
        if (playful || rearing)
            GameplayLog.event(animal, "predator", "play intended={} nutrition={} floor={} rearing={} adult={} elder={}",
                    playful, animal.life().nutrition(), floor, rearing, animal.family().adult(), animal.family().elder());
    }
    /** Starts the play budget clock on the first landed playful contact of whichever move opened play. */
    private void beginPlayClock(PredatorPlayMove.Move firstMove) {
        if (!playful || playStarted) return;
        playStarted = true;
        playStart = life.ticks; playUntil = life.ticks + playBudget();
        lastPlayMove = firstMove;
        GameplayLog.event(animal, "predator", "play started nutrition={} floor={} budget={} first_move={}",
                animal.life().nutrition(), playFloor(), playUntil - playStart, firstMove);
    }
    /** A playful landed contact is a light nip (user 12-08: 1.25, half the kill bite) fired on the nip clip's marker:
     *  after wind-back and dab, the clip continues through recoil and head-cock sway while {@link #watchNipped} hangs
     *  back facing the prey. A nip can still fell a worn prey (user 12-06): a kill ends play and moves to the eat pause. */
    boolean nip(YukkuriEntity target) {
        if (life.coverMissed(target)) return true;
        life.biteTicks = 0;
        if (nipTicks < 0) nipTicks = 0;
        life.hits++; life.lastHit = life.ticks; life.missedStoops = 0;
        beginPlayClock(PredatorPlayMove.Move.NIP);
        boolean accepted = target.hurtBiteWound(life.level().damageSources().mobAttack(animal), NIP_DAMAGE);
        if (accepted) { animal.life().spendEnergy(2); life.bittenPrey = target; life.bittenAt = life.level().getGameTime(); }
        playNips++;
        boolean goesOn = target.isAlive() && !target.body().dying();
        GameplayLog.event(animal,"predator","play nip n={} prey_health={} damage={} accepted={} alive={}",
                playNips, target.getHealth(), NIP_DAMAGE, accepted, target.isAlive());
        if (!goesOn) { endPlay("killed"); life.rest(PredatorLife.EAT_PAUSE, "prey_kill"); return true; }
        var p = animal.life().personality();
        nipWatchTicks = ClipMarkers.of(NIP_CLIP).length() + PredatorPlayMove.nipWatchExtra(p.selfControl(), p.friendliness());
        GameplayLog.event(animal, "predator", "play nip watch begin prey={} ticks={}", target.getUUID(), nipWatchTicks);
        return false;
    }
    /** Single reset point for play: no-ops once play is already over, logs once otherwise. Reached from the budget
     *  running out (after a nip's watch or a move), the pursuit ending in {@code tick}, any interruption ({@link PredatorLife#stop})
     *  and a switch into combat ({@link PredatorLife#mode}). */
    void endPlay(String reason) {
        cancelPin(reason);
        releaseHeldPrey(reason);
        // The swat pass and a nip watch keep their own spot in withdrawGoal; a later ordinary withdraw picks its own.
        if (swatTicks >= 0 || nipWatchTicks > 0) life.withdrawGoal = null;
        swatTicks = -1; swatHit = false; playMove = null; skimHeading = null;
        liftTicks = -1; liftStage = 0; liftHover = 0;
        nipTicks = -1; nipDealt = false; nipWatchTicks = -1;
        playStarted = false;
        boolean resetNips = PredatorPlayMove.resetsPlayNips(reason);
        if (!playful) {
            if (resetNips) playNips = 0;
            return;
        }
        GameplayLog.event(animal,"predator","play ended reason={} nips={} ticks={}", reason, playNips, life.ticks - playStart);
        showStopCue(reason);
        if (resetNips) playNips = 0;
        playful = false;
    }
    /** Every end of play lets a prey still in the mouth go where it really hangs, never through a family set-down. */
    private void releaseHeldPrey(String reason) {
        for (var rider : animal.getPassengers())
            if (rider instanceof YukkuriEntity prey && ParentCarry.predatorHeld(prey) == animal) {
                ParentCarry.endPredatorHold(animal, prey);
                Motor.dismount(prey, prey.position(), Vec3.ZERO, "predator_play_" + reason);
                GameplayLog.event(animal, "predator", "lift released prey={} reason={} at={}", prey.getUUID(), reason, prey.position());
            }
    }
    /** A held prey left over from a reload (no lift clock survives it) is set down once, where it is. */
    void releaseStaleHold() {
        if (liftTicks >= 0) return;
        releaseHeldPrey("stale");
    }
    /** Every way play can end lets the held prey go: the pin's own cancel also releases the prey's Held. */
    private void cancelPin(String reason) {
        if (activePin == null) return;
        activePin = null;
        animal.motor().cancel(life, reason);
    }
}
