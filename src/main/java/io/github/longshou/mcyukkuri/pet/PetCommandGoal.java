package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.dialogue.ReactionSpeech;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.family.FamilyNest;
import io.github.longshou.mcyukkuri.life.Facilities;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.pet.CommandMath.Arrival;
import io.github.longshou.mcyukkuri.pet.CommandMath.Command;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.social.BadgeSocial;
import io.github.longshou.mcyukkuri.play.RollingToyEntity;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Carries out the owner's command (see {@link PetCommands}): comes to the owner's side, trails the owner without a lead, keeps still
 * where it stands, or walks to its nest (a scolded pet dragging its feet and looking back, then sulking inside). The addressed order is
 * one urgent offer of the pet's own chooser, made only while the pet's own body can take it up (no need, meal, sleep, lead or carrying);
 * a rescue, a retreat or a witnessed danger offered at a higher strength takes the body from it, and the locks, penance and a strong
 * feeling's peak hold the body above it through their own vanilla priority, not through a veto read here. A hungry, frightened or
 * sleeping pet is not driven by it (the command then ends, see {@link PetCommands#tick}). The walk goes through the shared approach and
 * nest steering and every beat is a shared face and clip; nothing here writes a position.
 */
public final class PetCommandGoal extends DriveGoal {
    /** How strongly an addressed order is wanted: above every errand and daily want, below a rescue or a retreat from danger. */
    private static final double ORDER_WANT = 70;
    /** Centre distance at which a pet that was called counts as beside its owner. */
    private static final double BESIDE = 1.8;
    private static final int FIDGET_TICKS = 50, BEAT_TICKS = 40, LOOK_BACK_PERIOD = 90, LOOK_BACK_TICKS = 30, SULK_PERIOD = 160;
    /** A scolded pet looks back at its owner this many times in all before it faces the wall (F 4.3 一步三回头). */
    private static final int LOOK_BACKS = 3;

    private final YukkuriEntity pet;
    private final PointingAct pointing;
    private Player owner;
    private Command command;
    private Arrival arrival;
    private long begun, startedAt, commandBegan, lureAt, lookingUntil, yawnUntil;
    private int wait, alone, strayAfter, dwell, lookbacks, comeRing;
    private boolean trailing, distracted, fidgeted, restless, strays, afterOwner, hopOk, scolded, settled, facingWall, bedtime;
    private Entity lure;
    private Vec3 anchor, comeOwnerAt;
    /** The farthest a staying pet has been pushed from where it was told to stay. */
    private double drift;

    public PetCommandGoal(YukkuriEntity pet) {
        super(pet);
        this.pet = pet;
        pointing = new PointingAct(pet);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private PetCommands commands() { return pet.pet().care().commands(); }

    /** The owner whose order the pet can take up now, or null: the order stands and the pet's own state lets it answer. */
    private Player addressedBy() {
        var commands = commands();
        if (!commands.active()) return null;
        var who = commands.owner();
        return who != null && startable(who) ? who : null;
    }

    /** The pet's own state lets it take the command up now; otherwise it waits (a meal, a need, sleep) until the command lapses. */
    private boolean startable(Player who) {
        var life = pet.life();
        return !life.hasUrgentNeed() && !life.isSleeping() && life.mealTicks() == 0 && !pet.isLeashed() && !pet.isPassenger();
    }

    @Override protected boolean eligible() { return addressedBy() != null; }

    @Override protected List<Desire> wants() {
        var held = pet.drive().held();
        if (held != null && held.executor() == this) return List.of(held.desire());
        var who = addressedBy();
        var kind = commands().current();
        long issued = commands().issued();
        return List.of(Desire.offer("pet", "command", who.getUUID(), ORDER_WANT, pet.distanceTo(who), Tier.URGENT,
                () -> List.of(kind, issued), () -> kind + " owner=" + who.getUUID()));
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        owner = addressedBy();
        if (owner == null) return false;
        open();
        return true;
    }

    @Override public ExecutorGate.Step advance() {
        // A new order replaces the one taken up: this run is over and the pet answers the new one as a fresh offer.
        if (commands().issued() != commandBegan || command != commands().current()) return ExecutorGate.Step.DONE;
        step();
        return ExecutorGate.Step.RUNNING;
    }

    private void open() {
        command = commands().current();
        var traits = pet.life().personality();
        double dread = SocialDisposition.ownerDread(pet, owner.getUUID());
        arrival = CommandMath.arrival(dread, SocialDisposition.ownerTie(pet));
        hopOk = !BodyAbility.cannotSpring(pet) && pet.childhood().canJump();
        begun = startedAt = pet.level().getGameTime();
        commandBegan = commands().issued();
        afterOwner = trailing = distracted = fidgeted = settled = facingWall = bedtime = false;
        lookbacks = 0;
        comeRing = 0;
        comeOwnerAt = owner.position();
        lookingUntil = yawnUntil = 0;
        lure = null;
        lureAt = begun + CommandMath.LURE_ROLL;
        var sent = commands().takeAnchorOverride();
        anchor = sent != null ? sent : pet.position();
        drift = 0;
        restless = pet.getRandom().nextDouble() < CommandMath.restlessness(traits.selfControl());
        int obedience = pet.pet().obedience();
        alone = 0;
        strays = pet.getRandom().nextDouble() < CommandMath.straying(obedience, traits.selfControl(), pet.skills().grade(Ability.WAIT));
        strayAfter = CommandMath.strayAfter(traits.selfControl(), pet.getRandom().nextDouble());
        switch (command) {
            case COME -> {
                if (pet.getRandom().nextDouble() < CommandMath.defiance(obedience, traits.boldness(), dread, SocialDisposition.ownerTie(pet))) {
                    if (Performances.play(pet, "anger.point_unheeded", Facts.of("").band("bold").stage(pet.family().adult() ? "adult" : "young").to(owner)))
                        pet.speakCueTo(BadgeSocial.reactionLine(pet, "cmd_point_defy", owner), null, owner);
                    commands().end("defied");
                    return;
                }
                var breach = pet.pet().conscience().breachAge(owner.getUUID());
                wait = CommandMath.hesitation(breach.isPresent() && breach.getAsLong() < 2400, traits.selfControl(), pet.getRandom().nextDouble());
                commands().started(CommandMath.WALK + wait);
                if (wait > 0) {
                    pet.ownerAction(); // its answer to the call just given
                    beat(YukkuriAction.SHY, "confused_small", "cmd_come_hesitate");
                }
                else acknowledge();
            }
            case FOLLOW -> {
                commands().started(CommandMath.followTicks(obedience, traits.attachment()));
                acknowledge();
            }
            case STAY -> {
                commands().started(CommandMath.stayTicks(obedience, traits.selfControl(), pet.skills().grade(Ability.WAIT)));
                // On its way to a place read from a finger it goes on; it is already there or stopped here: it answers.
                if (sent == null || pet.distanceToSqr(sent) <= 2.25) acknowledge();
            }
            case POINT -> {
                commands().started(CommandMath.followTicks(obedience, traits.attachment()));
                pointing.open(owner, arrival, hopOk);
            }
            case NEST -> {
                boolean directScold = traits.recentlyScolded(owner.getUUID()) || pet.pet().conscience().payingTo(owner);
                bedtime = !directScold && PetBedtime.ready(pet.level().getDayTime(), pet.life().energy(), pet.life().drowsy());
                scolded = directScold || (!bedtime && sad());
                commands().started(CommandMath.WALK);
            }
        }
        GameplayLog.event(pet, "command", "started kind={} arrival={} wait={} hop={} scolded={} obedience={} selfControl={}", command, arrival, wait,
                hopOk, scolded, obedience, traits.selfControl());
    }

    private boolean sad() {
        var kind = pet.mind().feeling().kind();
        return kind == EmotionCourse.Kind.GRIEF || kind == EmotionCourse.Kind.TERROR;
    }

    private String arrivalFace() {
        return switch (arrival) {
            case EAGER -> "happy";
            case PLAIN -> "closed_smile";
            case WARY -> "teary";
            case AFRAID -> "afraid";
        };
    }

    /** What the call shows at once: the pet's face turns to the owner in the manner its dread and tie to the owner give it. */
    private void acknowledge() {
        pet.showReaction(arrivalFace(), "", FaceRules.Tier.SHORT);
        pet.getLookControl().setLookAt(owner, 30, 30);
    }

    private void beat(YukkuriAction clip, String face, String event) { PetScenes.act(pet, clip, face, event, BEAT_TICKS, owner); }

    private void step() {
        switch (command) {
            case COME -> come();
            case FOLLOW -> follow();
            case STAY -> stay();
            case NEST -> nest();
            case POINT -> pointing.tick();
        }
    }

    // come

    private void come() {
        if (wait > 0) {
            wait--;
            SurfaceApproach.halt(pet);
            pet.getLookControl().setLookAt(owner, 30, 30);
            return;
        }
        double arriveDist = comeRing == 0 ? BESIDE : 2.6;
        if (pet.distanceToSqr(owner) <= arriveDist * arriveDist && (comeRing == 0 || Senses.sees(pet, owner))) {
            arrive();
            return;
        }
        if (comeOwnerAt == null || owner.position().distanceToSqr(comeOwnerAt) > 1.0) {
            comeOwnerAt = owner.position();
            comeRing = 0;
        }
        double speed = hopOk || arrival.speed < 1.15 ? arrival.speed : 1;
        while (comeRing <= 1) {
            double dist = comeRing == 0 ? 1.0 : 1.8;
            double maxH = comeRing == 0 ? 1.0 : 1.2;
            double maxD = comeRing == 0 ? 1.5 : 2.5;
            var stand = SurfaceApproach.beside(pet, owner, dist, maxH, maxD);
            if (stand != null && SurfaceApproach.walkResult(pet, stand, owner, speed) != SurfaceApproach.Result.BLOCKED) {
                pet.getLookControl().setLookAt(owner, 30, 30);
                return;
            }
            // Crowding around the owner (another pet arriving at the same instant) falls back to the wider ring before giving up.
            comeRing++;
        }
        lost("unreachable");
    }

    private void arrive() {
        SurfaceApproach.halt(pet);
        switch (arrival) {
            case EAGER -> beat(hopOk ? YukkuriAction.JOY_JUMP : YukkuriAction.GREET, "happy", ReactionSpeech.cmdCome(true, false));
            case PLAIN -> beat(YukkuriAction.GREET, "closed_smile", ReactionSpeech.cmdCome(false, false));
            case WARY -> beat(YukkuriAction.SHY, "teary", ReactionSpeech.cmdCome(false, false));
            case AFRAID -> beat(YukkuriAction.TREMBLE, "afraid", ReactionSpeech.cmdCome(false, true));
        }
        commands().end("arrived");
    }

    /** The way is shut (no stand beside the owner, no route to the nest, no nest at all): it looks about and gives up, saying so. */
    private void lost(String why) {
        SurfaceApproach.halt(pet);
        beat(YukkuriAction.LOOK_AROUND, "confused_small", "cmd_lost");
        commands().end(why);
    }

    // follow

    private void follow() {
        var traits = pet.life().personality();
        double inner = CommandMath.followInner(traits.boldness(), traits.attachment());
        double outer = CommandMath.followOuter(traits.boldness(), traits.attachment());
        double distance = pet.distanceTo(owner);
        long now = pet.level().getGameTime();
        boolean recalled = commands().takeRecall();
        if (distracted) {
            if (recalled || --dwell <= 0 || distance > outer * 1.6) {
                distracted = false;
                lure = null;
                lureAt = now + CommandMath.LURE_GRACE;
                beat(YukkuriAction.STARTLE, "surprise", "cmd_follow_hurry");
                GameplayLog.event(pet, "command", "follow snapped_back by={} distance={}", recalled ? "recall" : dwell <= 0 ? "noticed" : "owner_left",
                        Math.round(distance * 10) / 10.0);
            } else {
                SurfaceApproach.halt(pet);
                if (lure != null && lure.isAlive()) pet.getLookControl().setLookAt(lure, 30, 30);
                return;
            }
        } else if (recalled) {
            beat(YukkuriAction.GREET, "happy", "cmd_follow_hurry");
        }
        if (now >= lureAt) {
            lureAt = now + CommandMath.LURE_ROLL;
            lure = nearestLure();
            if (lure != null && pet.getRandom().nextDouble() < CommandMath.distraction(pet.pet().obedience(), traits.selfControl())) {
                distracted = true;
                dwell = CommandMath.dwellTicks(traits.selfControl());
                beat(YukkuriAction.LOOK_AROUND, "happy", "cmd_follow_distracted");
                GameplayLog.event(pet, "command", "follow distracted by={} dwell={} chance={} distance={}", lureLabel(lure), dwell,
                        CommandMath.distraction(pet.pet().obedience(), traits.selfControl()), Math.round(distance * 10) / 10.0);
                return;
            }
        }
        boolean was = trailing;
        trailing = trailing ? distance > inner : distance > outer;
        if (trailing != was)
            GameplayLog.event(pet, "command", "follow trailing={} distance={} band={}..{}", trailing, Math.round(distance * 10) / 10.0, inner, outer);
        if (!trailing) {
            SurfaceApproach.halt(pet);
            pet.getLookControl().setLookAt(owner, 30, 30);
            return;
        }
        var stand = SurfaceApproach.beside(pet, owner, 2, 1, 3);
        double speed = distance > outer + 2 && hopOk ? 1.25 : 1;
        if (arrival.speed < 1) speed = Math.min(speed, arrival.speed);
        if (stand != null) SurfaceApproach.walkResult(pet, stand, owner, speed);
        pet.getLookControl().setLookAt(owner, 30, 30);
    }

    private static Object lureLabel(Entity lure) {
        if (lure instanceof RollingToyEntity toy) return toy.toy().getItem();
        if (lure instanceof ItemEntity item) return item.getItem().getItem();
        return lure.getType();
    }

    private Entity nearestLure() {
        var box = pet.getBoundingBox().inflate(CommandMath.LURE_RANGE);
        Entity best = pet.level().getEntitiesOfClass(ItemEntity.class, box, item -> item.isAlive() && !item.getItem().isEmpty()
                        && (item.getItem().is(YukkuriEntity.FOOD) || Facilities.toy(item.getItem())) && Senses.sees(pet, item))
                .stream().min(Comparator.comparingDouble(pet::distanceToSqr)).orElse(null);
        RollingToyEntity toy = pet.level().getEntitiesOfClass(RollingToyEntity.class, box,
                        t -> t.isAlive() && !t.toy().isEmpty() && Senses.sees(pet, t))
                .stream().min(Comparator.comparingDouble(pet::distanceToSqr)).orElse(null);
        if (toy != null && (best == null || pet.distanceToSqr(toy) < pet.distanceToSqr(best))) best = toy;
        return best;
    }

    // stay

    private void stay() {
        var traits = pet.life().personality();
        int stay = CommandMath.stayTicks(pet.pet().obedience(), traits.selfControl(), pet.skills().grade(Ability.WAIT));
        long age = pet.level().getGameTime() - begun;
        if (afterOwner) {
            // Left behind, it will not have it: it trots after its owner and stays with them.
            var stand = SurfaceApproach.beside(pet, owner, 1.5, 1, 2.5);
            pet.getLookControl().setLookAt(owner, 30, 30);
            if (pet.distanceToSqr(owner) <= 6.25 || stand == null
                    || SurfaceApproach.walkResult(pet, stand, owner, hopOk ? 1.25 : 1) == SurfaceApproach.Result.BLOCKED) commands().end("strayed");
            return;
        }
        drift = Math.max(drift, Math.sqrt(pet.distanceToSqr(anchor)));
        if (pet.distanceToSqr(anchor) > 2.25) {
            if (SurfaceApproach.walkResult(pet, anchor, null, 1) == SurfaceApproach.Result.BLOCKED) commands().end("pushed_away");
            return;
        }
        SurfaceApproach.halt(pet);
        pet.getLookControl().setLookAt(owner, 30, 30);
        if (strays && pet.distanceTo(owner) >= CommandMath.LEFT_ALONE && ++alone >= strayAfter) {
            afterOwner = SocialDisposition.ownerTie(pet) >= pet.getRandom().nextDouble();
            GameplayLog.event(pet, "command", "stay strayed after={} manner={}", age, afterOwner ? "after_owner" : "off");
            beat(afterOwner ? YukkuriAction.STARTLE : YukkuriAction.LOOK_AROUND, afterOwner ? "teary" : "happy",
                    afterOwner ? "cmd_follow_hurry" : "cmd_follow_distracted");
            if (!afterOwner) commands().end("strayed");
            return;
        }
        if (restless && !fidgeted && age >= CommandMath.fidgetAt(stay, traits.selfControl())) {
            fidgeted = true;
            beat(YukkuriAction.LOOK_AROUND, "confused_small", "cmd_stay_fidget");
        }
    }

    // nest

    private void nest() {
        var stand = pet.life().homeStand();
        var bed = stand == null ? null : FamilyNest.restPosition(pet, stand);
        long now = pet.level().getGameTime();
        if (!settled) {
            if (bed == null) {
                lost("no_nest");
                return;
            }
            var occ = bedtime ? FamilyNest.bedOccupancy(pet, stand) : null;
            boolean inside = !bedtime || occ == null || occ == Occupancy.INSIDE_SUPPORTED;
            if (inside && pet.distanceToSqr(bed) < .16) {
                settled = true;
                begun = now;
                if (bedtime) {
                    int yawnTicks = Math.max(24, YukkuriAction.DOZE_OFF.durationTicks());
                    yawnUntil = now + yawnTicks;
                    commands().extend(yawnTicks + 12);
                    pet.showReaction(YukkuriAction.DOZE_OFF, "yawn", "", yawnTicks, FaceRules.Tier.MEDIUM);
                    GameplayLog.event(pet, "petting", "yawn nest={} energy={} day_time={} course={}",
                            stand, Math.round(pet.life().energy()), Math.floorMod(pet.level().getDayTime(), 24000L),
                            pet.mind().feeling().describe());
                    GameplayLog.event(pet, "command", "nest reached hold={} scolded=false bedtime=true after={} lookback=0",
                            yawnTicks + 12, now - startedAt);
                    return;
                }
                // A time-out lasts as long as the scolding still weighs on it (its aftermath until it fades), at least the old time-out.
                int hold = CommandMath.nestHold(scolded, SocialDisposition.ownerDread(pet, owner.getUUID()), pet.life().personality().selfControl());
                if (scolded) hold = Math.min(CommandMath.WALK * 2, Math.max(hold, pet.mind().feeling().untilFading()));
                commands().extend(hold);
                GameplayLog.event(pet, "command", "nest reached hold={} scolded={} after={} lookback={}", hold, scolded, now - startedAt, lookbacks);
                return;
            }
            if (SurfaceApproach.walkResult(pet, bed, null, CommandMath.nestSpeed(scolded)) == SurfaceApproach.Result.BLOCKED) {
                lost("unreachable");
                return;
            }
            if (scolded) {
                if ((now - begun) % LOOK_BACK_PERIOD == 0) { lookbacks++; lookingUntil = now + LOOK_BACK_TICKS; }
                if (now < lookingUntil) pet.getLookControl().setLookAt(owner, 30, 30);
                if ((now - begun) % SULK_PERIOD == SULK_PERIOD / 2) Performances.play(pet, "shy.nest_walk_ashamed", Facts.of("cmd_nest_sulk"));
            }
            return;
        }
        SurfaceApproach.halt(pet);
        if (bedtime) {
            if (now >= yawnUntil) {
                bedtime = false;
                if (stand != null && pet.life().bedtimeSleep(stand)) commands().end("bedtime");
                else commands().end("bedtime_skipped");
            }
            return;
        }
        if (!scolded) return;
        long inNest = now - begun;
        // Three looks back in all (a short walk owes the rest from the nest's rim), then it turns its back to the owner and faces the wall.
        if (!facingWall) {
            if (lookbacks < LOOK_BACKS && inNest % LOOK_BACK_PERIOD == 0) { lookbacks++; lookingUntil = now + LOOK_BACK_TICKS; }
            if (now < lookingUntil) { pet.getLookControl().setLookAt(owner, 30, 30); return; }
            if (lookbacks < LOOK_BACKS) return;
            facingWall = true;
            io.github.longshou.mcyukkuri.motor.action.Face.turnAway(pet, owner, 180f, "nest_sulk");
            GameplayLog.event(pet, "command", "nest sulk lookback={} facing=wall after={} course={}", lookbacks, inNest,
                    pet.mind().feeling().describe());
        }
        // Its back stays to the owner: the sulk is shown to the wall.
        if (inNest % SULK_PERIOD == 0) PetScenes.act(pet, YukkuriAction.SULK, "pursed", "cmd_nest_sulk", BEAT_TICKS, owner);
    }

    @Override public void end(String reason) {
        if (command == Command.STAY) GameplayLog.event(pet, "command", "stay held drift={} restless={} fidgeted={}", Math.round(drift * 10) / 10.0, restless, fidgeted);
        SurfaceApproach.stopWalking(pet);
        pointing.close();
        lure = null;
        owner = null;
        command = null;
    }
}
