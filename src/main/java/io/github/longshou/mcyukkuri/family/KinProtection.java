package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.GlassSight;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.GlassPress;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.Provocation;
import io.github.longshou.mcyukkuri.social.ProtectivePuff;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Reactions;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import static io.github.longshou.mcyukkuri.social.SocialDisposition.ramp;

/** One parent's response to a perceived threat. Walking, glass contact and pushing use the ordinary motor. */
public final class KinProtection extends DriveGoal implements MotorOwner {
    private enum Choice { SHIELD, PRESS, TURN_AWAY, FREEZE }

    private final YukkuriEntity parent;
    private record Response(Choice choice, YukkuriEntity child, LivingEntity actor, long until) {}
    private Response response;
    private Action action;
    private boolean started;

    public KinProtection(YukkuriEntity parent) {
        super(parent);
        this.parent = parent;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    public String witnessed(YukkuriEntity child, LivingEntity actor, boolean injured) {
        return choose(child, actor, injured).name();
    }

    private Choice choose(YukkuriEntity child, LivingEntity actor, boolean injured) {
        if (!parent.isAlive() || parent.body().dying() || parent.inert()
                || parent.mind().nonYukkuri() || parent.operations().active()) return Choice.FREEZE;
        var mind = parent.life().personality();
        double attachment = ramp(mind.attachment(), 25, 80);
        double bold = ramp(mind.boldness(), 25, 70);
        double fear = parent.pet().ownedBy(actor.getUUID())
                ? SocialDisposition.ownerDread(parent, actor.getUUID())
                : ramp(mind.fear(actor.getUUID()), 35, 65);
        double closeness = ramp(mind.trust(child.getUUID()), 10, 65);
        double guard = attachment * (.7 + .2 * closeness + .1 * bold) * (1 - .5 * fear);
        double freeze = .2 + .5 * (1 - bold) + .3 * fear;
        double selfish = (1 - attachment) * (.35 + .55 * bold);
        var glass = GlassSight.glassBetween(parent, parent.getEyePosition(), child);
        // GlassSight.glassBetween returns null for both clear air and opaque solid walls: check sight before SHIELD.
        boolean clearAir = glass == null && parent.hasLineOfSight(child);
        var picked = KinProtectionRules.pick(guard > Math.max(freeze, selfish), selfish > freeze, glass != null, clearAir);
        Choice choice = Choice.valueOf(picked.name());
        boolean guarding = KinProtectionRules.guarding(picked);
        boolean puff = guarding && injured && ProtectivePuff.humanWitness(parent, child, actor);
        YukkuriAction pose = puff ? YukkuriAction.PUFF : guarding ? YukkuriAction.STAND_GROUND : KinProtectionRules.braces(picked) ? YukkuriAction.BRACE : YukkuriAction.IDLE;
        String face = KinProtectionRules.faceFor(picked, puff);
        parent.forceReaction(pose, face, guarding ? "protect_taunt" : "", actor);
        if (puff) Provocation.puffAt(parent, actor);
        if (choice != Choice.TURN_AWAY) parent.getLookControl().setLookAt(choice == Choice.PRESS ? child : actor, 30, 30);
        clear();
        if (mobile()) {
            response = new Response(choice, child, actor, parent.level().getGameTime() + pose.durationTicks());
            parent.drive().urgent();
        }
        GameplayLog.event(parent, "family", "kin threat trigger=punishment child={} actor={} response={} attachment={} boldness={} esteem={} fear={}",
                child.getUUID(), actor.getUUID(), choice, mind.attachment(), mind.boldness(),
                SocialDisposition.selfEsteem(parent), mind.fear(actor.getUUID()));
        return choice;
    }

    private boolean mobile() {
        return Reactions.free(parent) && parent.onGround() && !parent.isLeashed() && !parent.isPanicking()
                && !parent.body().weak() && !parent.life().isSleeping() && !parent.life().hasUrgentNeed();
    }

    /** The witnessed response goes on while the child stays in line of sight (glass counts); the witnessing itself was judged by {@link Senses}
     *  when the response began, and a parent turned to face the thief does not un-see its child. */
    private boolean perceived() {
        var child = response.child();
        var actor = response.actor();
        return actor.isAlive() && child.isAlive() && child.level() == parent.level() && actor.level() == parent.level()
                && actor.distanceToSqr(child) <= 64
                && Custody.samePlantStock(parent, child) && ProtectivePuff.parentOf(child, parent) && GlassSight.sees(parent, child);
    }

    @Override public String ownerId() { return Behaviors.PROTECT_APPROACH; }
    @Override public boolean active() {
        return response != null && (action != null || parent.level().getGameTime() < response.until());
    }

    /** A witnessed response not yet begun lapses with its time; one under way goes on while its act does. Dropping a lapsed response is no commitment. */
    @Override protected boolean eligible() {
        if (response == null) return false;
        boolean running = committed();
        if (running ? !active() : parent.level().getGameTime() >= response.until()) return false;
        return mobile() && perceived();
    }

    @Override public Commitment commitment() { return active() ? Commitment.SOFT : Commitment.NONE; }

    @Override protected List<Desire> wants() {
        var held = parent.drive().held();
        if (held != null && held.executor() == this) return List.of(held.desire());
        var child = response.child();
        var actor = response.actor();
        return List.of(Desire.offer("kin", "protect", child.getUUID(), 95, parent.distanceTo(child), Tier.URGENT,
                () -> List.of(parent.blockPosition(), child.blockPosition(), actor.blockPosition()),
                () -> response.choice() + " child=" + child.getUUID()));
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        return response != null && parent.level().getGameTime() < response.until();
    }
    @Override public ExecutorGate.Step advance() {
        step();
        return ExecutorGate.Step.RUNNING;
    }
    @Override public void end(String reason) { clear(); }

    private void startResponse() {
        var child = response.child();
        switch (response.choice()) {
            case FREEZE -> SurfaceApproach.halt(parent);
            case TURN_AWAY -> run(new Face(SurfaceApproach.yaw(child.position(), parent.position())));
            case PRESS -> {
                var sight = GlassSight.glassBetween(parent, parent.getEyePosition(), child);
                if (sight == null) { coverThroughOpening(); return; }
                var stand = GlassSight.stand(parent, child, sight.getBlockPos());
                if (stand == null) clear();
                else run(new Walk(stand));
            }
            case SHIELD -> approach(child);
        }
    }

    /** In touch with {@code child}, between it and {@code danger}. */
    private static boolean shields(YukkuriEntity guard, Vec3 at, YukkuriEntity child, Vec3 danger) {
        Vec3 threat = danger.subtract(child.position()).multiply(1, 0, 1).normalize();
        Vec3 side = at.subtract(child.position()).multiply(1, 0, 1).normalize();
        return side.dot(threat) > .8 && ContactGeometry.inMouthReach(guard, at, child);
    }

    /** Where {@code guard} shields {@code child} from {@code danger}: where it is if it does so there, else the nearest such stand it can walk to, or null. */
    public static Vec3 shieldStand(YukkuriEntity guard, YukkuriEntity child, Vec3 danger) {
        if (shields(guard, guard.position(), child, danger)) return guard.position();
        var distance = (guard.getBbWidth() + child.getBbWidth()) / 2 + Walk.STAND_ARRIVED;
        return SurfaceApproach.beside(guard, child.position(), distance, child, at -> shields(guard, at, child, danger));
    }

    private void approach(YukkuriEntity child) {
        var stand = shieldStand(parent, child, response.actor().position());
        if (stand == null) clear();
        else if (stand.equals(parent.position())) contact(child);
        else run(Walk.around(stand, child));
    }

    private void contact(YukkuriEntity child) {
        if (!shields(parent, parent.position(), child, response.actor().position())) { clear(); return; }
        GameplayLog.event(parent, "family", "kin shield reached child={} actor={}", child.getUUID(), response.actor().getUUID());
        run(new Face(SurfaceApproach.yaw(parent.position(), response.actor().position())));
    }

    private void coverThroughOpening() {
        var child = response.child();
        if (!parent.hasLineOfSight(child)) { clear(); return; }
        response = new Response(Choice.SHIELD, child, response.actor(), response.until());
        approach(child);
    }

    private void step() {
        if (response == null) return;
        if (!started) {
            started = true;
            startResponse();
            return;
        }
        if (action == null || parent.motor().current() == action) return;
        if (action instanceof Walk && parent.motor().last() instanceof Outcome.Done) {
            var child = response.child();
            if (response.choice() != Choice.PRESS) contact(child);
            else {
                var press = GlassPress.toward(parent, child);
                if (press == null) coverThroughOpening();
                else run(press);
            }
        } else if (action instanceof GlassPress && parent.motor().last() instanceof Outcome.Blocked
                && parent.hasLineOfSight(response.child())) {
            coverThroughOpening();
        } else if (action instanceof Face && response.choice() == Choice.SHIELD) action = null;
        else clear();
    }

    private void run(Action move) {
        if (parent.motor().run(this, move)) action = move;
        else clear();
    }

    private void clear() {
        parent.motor().cancel(this, "kin_threat_ended");
        response = null;
        action = null;
        started = false;
    }
}
