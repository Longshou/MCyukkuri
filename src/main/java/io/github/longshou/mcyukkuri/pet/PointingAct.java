package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.cognition.SkillMath.Attempt;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.CommandMath.Arrival;
import io.github.longshou.mcyukkuri.pet.PointingManner.Glance;
import io.github.longshou.mcyukkuri.pet.social.BadgeSocial;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * What a pet makes of its owner's pointing hand, from the hand coming up to it being taken down: it watches the finger and the owner's
 * face, reads a place the finger has rested on (or is puzzled by it in its own way), goes there and looks back. The leanings are
 * {@link PointingManner}, the stillness of the finger is {@link PetCommands}, the faces and clips are presentation rows. {@link PetCommandGoal}
 * owns the body while this runs.
 */
final class PointingAct {
    private enum Phase { WATCH, PUZZLED, SNIFF, GUESS, READ, TURN, GO, TIDY, COME, SEEK, AVERTED, DIZZY }

    /** The hand is at an arm's length from the owner: a pet this near stands under it. */
    private static final double UNDER_HAND = 1.3;
    private static final int PUZZLED_TICKS = 40, SNIFF_TICKS = 62, GUESS_LOOK = 14, GUESS_TICKS = 34, GUESS_BACK = 10, ANSWER_TICKS = 28, AVERTED_TICKS = 36, NOD_TICKS = 18, SPIN_TICKS = 50;

    private final YukkuriEntity pet;
    private Player owner;
    private Arrival arrival;
    private boolean hopOk;
    private Phase phase;
    private Glance glance;
    private long since, glanceEnds, nodEnds, hiddenSince;
    private int span, handled;
    private String shownFace;
    /** The place it is going to or keeps to, and where it goes instead when it cannot get there. */
    private Vec3 target, fallback, aside;
    /** {@code there}: it stands on {@link #target}; {@code stuck}: the last walk to its owner found no way. */
    private boolean there, stuck;
    /** Owner cell where the last attempt to come round to a hidden hand failed (cleared once seen again or the owner moves). */
    private BlockPos seekFailedOwner;
    /** How far the finger has lately run round it (radians, fading) and where it was seen last. */
    private double swirl, lastBearing;

    PointingAct(YukkuriEntity pet) { this.pet = pet; }

    void open(Player owner, Arrival arrival, boolean hopOk) {
        this.owner = owner;
        this.arrival = arrival;
        this.hopOk = hopOk;
        target = fallback = aside = null;
        there = stuck = false;
        seekFailedOwner = null;
        handled = 0;
        hiddenSince = -1;
        swirl = 0;
        lastBearing = Double.NaN;
        // The hand has just come up: first the owner's face, then what the hand does.
        watch(Glance.FACE);
    }

    void close() {
        owner = null;
        target = fallback = aside = null;
        seekFailedOwner = null;
    }

    private PetCommands hand() { return pet.pet().care().commands(); }
    private Tidying tidying() { return pet.pet().care().tidying(); }
    private long now() { return pet.level().getGameTime(); }
    private boolean over() { return now() - since >= span; }
    private int grade() { return pet.skills().grade(Ability.READ_HAND); }
    private double roll() { return pet.getRandom().nextDouble(); }

    private PointingManner.Reader reader() {
        var traits = pet.life().personality();
        return new PointingManner.Reader(traits.intelligence(), traits.boldness(), traits.selfControl(),
                SocialDisposition.ownerDread(pet, owner.getUUID()), !pet.family().adult(), grade());
    }

    private void enter(Phase next, int ticks) {
        phase = next;
        since = now();
        span = ticks;
        shownFace = "";
    }

    void tick() {
        if (hand().takeBeckon()) {
            handled = hand().settledSeq();
            target = fallback = aside = null;
            there = false;
            hand().heading(null);
            enter(Phase.COME, CommandMath.WALK);
        } else if (hand().settledSeq() != handled && Senses.sees(pet, owner)) {
            handled = hand().settledSeq();
            read(hand().settledSpot());
        }
        if (phase != Phase.TIDY && tidying().holding()) tidy();
        followSwirl();
        switch (phase) {
            case WATCH -> watching();
            case PUZZLED, AVERTED -> {
                halt();
                if (phase == Phase.PUZZLED) towardOwner(); else pet.getLookControl().setLookAt(owner, 30, 30);
                if (over()) watch(Glance.HAND);
            }
            case SNIFF -> sniffing();
            case GUESS -> guessing();
            case READ -> {
                halt();
                towardOwner();
                if (over()) enter(Phase.TURN, PointingManner.turnTicks(reader()));
            }
            case TURN -> {
                halt();
                toward(target);
                if (over() && now() >= nodEnds) enter(tidying().ordered() && !tidying().holding() ? Phase.TIDY : Phase.GO, CommandMath.WALK);
            }
            case GO -> going();
            case TIDY -> {
                keepFace(face("go"));
                tidy();
            }
            case COME -> coming();
            case SEEK -> seeking();
            case DIZZY -> spinning();
        }
    }

    // watching the finger

    private void watch(Glance at) {
        enter(Phase.WATCH, 0);
        glance = at;
        glanceEnds = now() + PointingManner.glanceTicks(at, reader(), roll());
    }

    private void watching() {
        if (there && target != null && pet.distanceToSqr(target) > 2.25) {
            // Pushed off the place it was sent to: it goes back.
            if (SurfaceApproach.walkResult(pet, target, null, 1) == SurfaceApproach.Result.BLOCKED) {
                there = false;
                target = null;
                hand().heading(null);
            }
            return;
        }
        halt();
        if (!Senses.sees(pet, owner)) {
            towardOwner();
            if (seekFailedOwner != null && seekFailedOwner.equals(owner.blockPosition())) {
                hiddenSince = -1;
                return;
            }
            seekFailedOwner = null;
            if (hiddenSince < 0) hiddenSince = now();
            if (now() - hiddenSince >= PointingManner.seekAfter(reader())) {
                hiddenSince = -1;
                enter(Phase.SEEK, CommandMath.WALK);
                Performances.play(pet, "neutral.point_hand_hidden", facts(""));
                GameplayLog.event(pet, "command", "point hand_hidden seq={}", hand().settledSeq());
            }
            return;
        }
        hiddenSince = -1;
        seekFailedOwner = null;
        var aim = hand().aimed();
        // A finger that points at where it already stands gives it nothing to look round for.
        boolean elsewhere = aim != null && pet.distanceToSqr(aim) > 2.25;
        if (now() >= glanceEnds || glance == Glance.ALONG && !elsewhere) {
            glance = PointingManner.next(glance, reader(), elsewhere ? roll() : 1);
            glanceEnds = now() + PointingManner.glanceTicks(glance, reader(), roll());
        }
        switch (glance) {
            case HAND -> { towardHand(); keepFace(face("hand")); }
            case FACE -> { towardOwner(); keepFace(face("face")); }
            case ALONG -> { toward(aim); keepFace(face("along")); }
        }
    }

    /** The face of an attentive or puzzled look, from the shared activity table: by what it looks at, how it stands to its owner, its age and whether it can read hands. */
    private String face(String at) {
        String how = switch (arrival) {
            case AFRAID -> "afraid";
            case WARY -> "wary";
            default -> grade() == 0 ? "untaught" : pet.family().adult() ? "" : "young";
        };
        return StateOverrides.activity("point." + at, how);
    }

    /** Keeps this look on its face for as long as it looks so. */
    private void keepFace(String face) {
        if (face.equals(shownFace) && now() % 10 != 0) return;
        if (pet.showReaction(face, "", FaceRules.Tier.SHORT)) shownFace = face;
    }

    // reading it

    private void read(Vec3 spot) {
        var box = hand().settledBox();
        if (box != null && tidying().ordered()) {
            bring(box);
            return;
        }
        var thing = hand().settledThing();
        if (thing != null && tidying().fetching(thing)) return;
        if (tidying().ordered() && !tidying().holding()) tidying().abort("pointed_elsewhere");
        target = fallback = aside = null;
        there = false;
        hand().heading(null);
        int grade = grade();
        if (grade == 0) {
            hand().markUntaughtWatched();
            pet.pet().lessons().openFeedback(owner, Ability.READ_HAND, true);
            hand().read(PetCommands.Reading.MISSED);
            var puzzle = PointingManner.puzzle(reader(), roll());
            GameplayLog.event(pet, "command", "point attempt grade=0 result=LOOK_HAND seq={} puzzle={}", handled, puzzle);
            switch (puzzle) {
                case ASK -> ask("");
                case SNIFF -> enter(Phase.SNIFF, CommandMath.WALK);
                case GUESS -> {
                    var way = spot.subtract(pet.position()).multiply(1, 0, 1);
                    aside = pet.position().add(way.normalize().scale(Math.min(1.1, way.length() * .35)));
                    target = spot;
                    enter(Phase.GUESS, GUESS_LOOK + GUESS_TICKS);
                }
            }
            return;
        }
        var attempt = pet.skills().attempt(Ability.READ_HAND);
        if (attempt != Attempt.DONE) hand().read(PetCommands.Reading.MISSED);
        switch (attempt) {
            case DONE -> {
                target = spot;
                if (thing != null && Senses.sees(pet, thing) && tidying().takes(thing)) {
                    target = thing.position();
                    tidying().fetch(thing);
                }
                hand().heading(target);
                nodEnds = now() + NOD_TICKS;
                enter(Phase.READ, PointingManner.readTicks(reader()));
                say(Performances.play(pet, "joy.point_understood", facts(manner())), "cmd_point_go");
                GameplayLog.event(pet, "command", "point attempt grade={} result=DONE seq={} spot={}", grade, handled, PetCommands.format(spot));
            }
            case CLUMSY -> {
                pet.pet().lessons().openFeedback(owner, Ability.READ_HAND, false);
                ask("half");
                GameplayLog.event(pet, "command", "point attempt grade={} result=CLUMSY seq={}", grade, handled);
            }
            case DEFIED -> {
                enter(Phase.AVERTED, AVERTED_TICKS);
                say(Performances.play(pet, "anger.point_unheeded", facts(pet.life().personality().boldness() >= 50 ? "bold" : "")), "cmd_point_defy");
                GameplayLog.event(pet, "command", "point attempt grade={} result=DEFIED seq={}", grade, handled);
            }
        }
    }

    // sent for a thing, and with it to a box

    /** The finger is on a box and it has the thing, or is on its way to it: whether it goes in is what it has learnt of tidying, led by the hand. */
    private void bring(BlockPos box) {
        var attempt = pet.skills().attempt(Ability.TIDYING, grade());
        GameplayLog.event(pet, "command", "point box seq={} box={} holding={} result={}", handled, box.toShortString(), tidying().holding(), attempt);
        if (attempt == Attempt.DEFIED) {
            tidying().abort("defied");
            hand().heading(null);
            enter(Phase.AVERTED, AVERTED_TICKS);
            say(Performances.play(pet, "anger.point_unheeded", facts(pet.life().personality().boldness() >= 50 ? "bold" : "")), "cmd_point_defy");
            return;
        }
        boolean sets = tidying().holding();
        tidying().bring(box, attempt == Attempt.DONE);
        if (!sets) return;
        target = hand().settledSpot();
        hand().heading(target);
        nodEnds = now() + NOD_TICKS;
        enter(Phase.READ, PointingManner.readTicks(reader()));
        Performances.play(pet, "joy.point_understood", facts(manner()));
    }

    private void tidy() {
        var step = tidying().step();
        if (step == Tidying.Step.GOING || step == Tidying.Step.HOLDING && phase != Phase.TIDY) return;
        GameplayLog.event(pet, "command", "point tidy seq={} result={}", handled, step);
        target = null;
        hand().heading(null);
        switch (step) {
            case PUT, LAID -> {
                hand().read(PetCommands.Reading.ARRIVED);
                enter(Phase.PUZZLED, PUZZLED_TICKS);
                towardOwner();
                boolean put = step == Tidying.Step.PUT;
                Performances.play(pet, put ? "joy.tidy_done" : "neutral.tidy_beside", Facts.of(put ? "tidy_done" : "tidy_beside").to(owner));
                pet.pet().lessons().openFeedback(owner, Ability.TIDYING, put);
            }
            case FAILED -> {
                hand().read(PetCommands.Reading.NO_WAY);
                enter(Phase.PUZZLED, PUZZLED_TICKS);
                say(Performances.play(pet, "sad.point_unreachable", facts("")), "cmd_lost");
            }
            // With the thing in its mouth it looks up: and now where?
            default -> watch(Glance.FACE);
        }
    }

    /** From the hand up to the owner's face, its head on one side: what is meant? */
    private void ask(String band) {
        enter(Phase.PUZZLED, PUZZLED_TICKS);
        say(Performances.play(pet, "fear.point_puzzled", facts(band)), "cmd_point_puzzled");
    }

    private void sniffing() {
        if (aside == null) {
            if (pet.distanceTo(owner) > UNDER_HAND && !walkBeside(1.0)) {
                if (stuck || over()) ask("");
                else keepFace(face("sniff"));
                return;
            }
            halt();
            aside = pet.position();
            enter(Phase.SNIFF, SNIFF_TICKS);
            Performances.play(pet, "neutral.point_sniff", facts(pet.family().adult() ? "" : "young"));
        }
        halt();
        towardOwner();
        if (over()) {
            aside = null;
            ask("");
        }
    }

    private void guessing() {
        keepFace(face("along"));
        if (target == null) {
            // It looks back first, then it asks.
            halt();
            towardOwner();
            if (!over()) return;
            aside = null;
            ask("guess");
            return;
        }
        if (now() - since < GUESS_LOOK) {
            halt();
            toward(target);
            return;
        }
        if (!ended(SurfaceApproach.walkResult(pet, aside, null, 1)) && !over()) return;
        target = null;
        enter(Phase.GUESS, GUESS_BACK);
    }

    // going there

    private void going() {
        keepFace(face("go"));
        if (pet.position().distanceToSqr(target) <= PointingMath.ARRIVE_RADIUS * PointingMath.ARRIVE_RADIUS) {
            arrive();
            return;
        }
        double speed = hopOk || arrival.speed < 1.15 ? arrival.speed : 1;
        if (fallback != null) {
            if (ended(SurfaceApproach.walkResult(pet, fallback, null, speed))
                    || pet.position().distanceToSqr(fallback) <= PointingMath.ARRIVE_RADIUS * PointingMath.ARRIVE_RADIUS) giveUp();
            return;
        }
        if (SurfaceApproach.walkResult(pet, target, null, speed) == SurfaceApproach.Result.BLOCKED) {
            fallback = nearestStandToward(target);
            if (fallback == null) giveUp();
        }
    }

    private void arrive() {
        halt();
        fallback = null;
        there = true;
        hand().setUnderstood(target);
        hand().read(PetCommands.Reading.ARRIVED);
        enter(Phase.PUZZLED, ANSWER_TICKS);
        towardOwner();
        say(Performances.play(pet, "joy.point_arrived", facts(manner())), "cmd_point_arrived");
        pet.pet().lessons().openFeedback(owner, Ability.READ_HAND, true);
        GameplayLog.event(pet, "command", "point arrived seq={} spot={} grade={} looked_back=true", handled, PetCommands.format(target), grade());
    }

    /** As near as it gets: it looks back and is sorry about it. */
    private void giveUp() {
        var stopped = fallback != null ? fallback : pet.position();
        GameplayLog.event(pet, "command", "point unreachable seq={} spot={} closest={}", handled, PetCommands.format(target), PetCommands.format(stopped));
        target = fallback = null;
        hand().heading(null);
        hand().read(PetCommands.Reading.NO_WAY);
        halt();
        enter(Phase.PUZZLED, PUZZLED_TICKS);
        towardOwner();
        say(Performances.play(pet, "sad.point_unreachable", facts("")), "cmd_lost");
    }

    private Vec3 nearestStandToward(Vec3 to) {
        double have = pet.position().distanceToSqr(to);
        var centre = BlockPos.containing(to);
        var level = pet.level();
        var candidates = new ArrayList<Vec3>();
        for (var pos : BlockPos.betweenClosed(centre.offset(-6, -2, -6), centre.offset(6, 2, 6))) {
            if (!level.hasChunkAt(pos) || !pet.life().dryStand(pos)) continue;
            var at = Vec3.atBottomCenterOf(pos);
            if (at.distanceToSqr(to) < have - 0.5) candidates.add(at);
        }
        candidates.sort(Comparator.comparingDouble(at -> at.distanceToSqr(to)));
        for (var at : candidates.subList(0, Math.min(8, candidates.size()))) if (SurfaceApproach.canApproach(pet, at)) return at;
        return null;
    }

    // called back, or the hand out of sight

    private void coming() {
        keepFace(face("go"));
        if (pet.distanceTo(owner) <= UNDER_HAND + .5 || walkBeside(1.0)) {
            halt();
            enter(Phase.PUZZLED, ANSWER_TICKS);
            towardOwner();
            say(Performances.play(pet, "joy.point_arrived", facts(manner())), "cmd_come");
            GameplayLog.event(pet, "command", "point beckoned back distance={}", Math.round(pet.distanceTo(owner) * 10) / 10.0);
        } else if (stuck || over()) giveUpComing();
    }

    private void seeking() {
        if (now() - since < PUZZLED_TICKS) {
            halt();
            return;
        }
        keepFace(face("along"));
        if (Senses.sees(pet, owner) && pet.distanceTo(owner) < 4) {
            seekFailedOwner = null;
            giveUpComing();
        } else if (walkBeside(1.6) || stuck || over()) {
            if (!Senses.sees(pet, owner)) seekFailedOwner = owner.blockPosition();
            giveUpComing();
        }
    }

    private void giveUpComing() {
        halt();
        watch(Glance.FACE);
    }

    private static boolean ended(SurfaceApproach.Result walk) { return walk == SurfaceApproach.Result.ARRIVED || walk == SurfaceApproach.Result.BLOCKED; }

    /** Walks to a stand beside the owner; true once there, {@link #stuck} when there is no way. */
    private boolean walkBeside(double distance) {
        var stand = SurfaceApproach.beside(pet, owner, distance, 1, 2.5);
        var step = stand == null ? SurfaceApproach.Result.BLOCKED : SurfaceApproach.walkResult(pet, stand, owner, hopOk || arrival.speed < 1.15 ? arrival.speed : 1);
        stuck = step == SurfaceApproach.Result.BLOCKED;
        return step == SurfaceApproach.Result.ARRIVED;
    }

    // a finger that runs in circles

    private void followSwirl() {
        var aim = hand().aimed();
        if (aim == null || phase != Phase.WATCH && phase != Phase.DIZZY) {
            lastBearing = Double.NaN;
            return;
        }
        double bearing = Math.atan2(aim.z - pet.getZ(), aim.x - pet.getX());
        swirl = Double.isNaN(lastBearing) ? swirl : PointingMath.swirl(swirl, bearing - lastBearing);
        lastBearing = bearing;
        if (phase == Phase.WATCH && Math.abs(swirl) > PointingManner.dizzyAt(reader())) {
            enter(Phase.DIZZY, SPIN_TICKS);
            pet.showReaction("dull", "", FaceRules.Tier.MEDIUM);
            GameplayLog.event(pet, "command", "point dizzy swirl={}", Math.round(swirl * 10) / 10.0);
        }
    }

    /** It turns after the finger for a while, slower and slower. */
    private void spinning() {
        halt();
        double left = 1 - (now() - since) / (double) span;
        SurfaceApproach.face(pet, (float) (pet.bodyYaw() + Math.signum(swirl) * 45 * Math.max(0, left)));
        if (!over()) return;
        swirl = 0;
        watch(Glance.FACE);
    }

    // the body

    private void halt() { SurfaceApproach.halt(pet); }

    private void toward(Vec3 at) {
        SurfaceApproach.face(pet, SurfaceApproach.yaw(pet.position(), at));
        pet.getLookControl().setLookAt(at.x, at.y + .2, at.z, 30, 30);
    }

    private void towardOwner() {
        SurfaceApproach.face(pet, SurfaceApproach.yaw(pet.position(), owner.position()));
        pet.getLookControl().setLookAt(owner, 30, 30);
    }

    private void towardHand() {
        SurfaceApproach.face(pet, SurfaceApproach.yaw(pet.position(), owner.position()));
        var hand = owner.getEyePosition().add(owner.getLookAngle().scale(.65)).add(0, -.25, 0);
        pet.getLookControl().setLookAt(hand.x, hand.y, hand.z, 30, 30);
    }

    private String manner() {
        return switch (arrival) {
            case EAGER -> hopOk ? "eager" : "";
            case PLAIN -> "";
            case WARY -> "wary";
            case AFRAID -> "afraid";
        };
    }

    private Facts facts(String band) { return Facts.of("").band(band).stage(pet.family().adult() ? "adult" : "young").to(owner); }

    /** The words of a beat that was shown. */
    private void say(boolean shown, String line) {
        if (shown) pet.speakCueTo(BadgeSocial.reactionLine(pet, line, owner), null, owner);
    }
}
