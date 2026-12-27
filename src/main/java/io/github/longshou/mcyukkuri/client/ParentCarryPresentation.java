package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationFit;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.family.BraidFetch;
import io.github.longshou.mcyukkuri.family.LiveBirthGeometry;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.family.ParentCarry.Hold;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.TimelineClock;
import io.github.longshou.mcyukkuri.motor.action.Grab;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.PlaceProp;
import io.github.longshou.mcyukkuri.motor.action.TakeProp;
import io.github.longshou.mcyukkuri.motor.geom.CarryGeometry;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Parent carry as drawn (ParentCarry owns who rides, in which hold, and where the entity is): a mouth child hangs from the
 * carrier's live lips (Reimu opens her mouth, takes it in and carries it there unseen, her cheeks swollen), a brim child sits on the live brim, a tail child on the curled tail of the carrier's last rendered
 * pose, a braid-tip child at its seat with the braid bent to its scruff; all sway a little behind the carrier's turns and
 * steps and ease on and off. The carrier walks steadier under a load, bows to lift with the mouth or tail (its synced Grab),
 * plays the braid clip while its Grab reaches with the braid (the braid bent to the target), lowers a brim child with the
 * braid and a tail child with the tail, curls Chen's tails while they hold one, and carries its hat on the braid through
 * hat_off / hat_on. Only synchronized riders, the hold record, the motor action and animation clocks are read. Timings
 * and angles are project design.
 */
final class ParentCarryPresentation {
    /** Child eases from the ground to its seat / from its seat to where it was set down (ticks). */
    private static final float LIFT_TICKS = 8, SET_DOWN_TICKS = 8;
    /** Carrier bows in for a mouth or tail lift, straightens after it, dips once after setting a child down; tails curl (ticks). */
    private static final float BOW_IN_TICKS = 6, BOW_OUT_TICKS = 8, DIP_TICKS = 10, CURL_TICKS = 8;
    /** A hanging child tips nose-down about its grip; tilt budget for every child (degrees, pitch plus roll). */
    private static final float HANG = 5, TILT_BUDGET = ParentCarry.HOLD_TILT;
    /** A captured carrier pose older than this is not used (ticks); the static seat is drawn instead. */
    private static final float STALE = 3;
    /** Reimu's mouth (rule 灵梦口含多只): ticks a baby takes to slip in from the lips and for the mouth to close after it. Letting one
     *  out follows the markers of her mouth_release clip. */
    private static final float ENTER_TICKS = 6, CLOSE_TICKS = 5;

    private static final class Carrier {
        float time;
        final Set<UUID> riders = new HashSet<>();
        float liftedAt = -1000, dropAt = -1000;
        final float[] curl = new float[2];
        float capturedAt = -1000, yaw;
        Matrix4f mouth, hat;
        final Matrix4f[] cradle = new Matrix4f[2];
        /** The drawn head bone (model units) with its model space (block units from the carrier's feet), belly and contraction. */
        Matrix4f head, space;
        float belly, contraction;
    }
    private static final class Child {
        float time, freeAt = -1000, boardAt = -1000, releaseAt = -1000;
        boolean carried;
        Vec3 free, drawn, liftFrom, releaseFrom;
        float roll, rollSpeed, gait;
    }
    private static final Map<Integer, Carrier> CARRIERS = new HashMap<>();
    private static final Map<Integer, Child> CHILDREN = new HashMap<>();

    /** Each client tick: the eased game time a brim young's way onto the brim is drawn at ({@link TimelineClock}); the level's
     *  time advanced this tick unless the game is paused or its ticks are frozen (ClientLevel.tickTime). */
    static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        TimelineClock.tick(mc.level, mc.level != null && !mc.isPaused() && mc.level.tickRateManager().runsNormally());
    }

    private static float now(YukkuriView view, float partial) { return view.level().getGameTime() + partial; }
    private static float ease(float q) { q = Math.clamp(q, 0, 1); return q * q * (3 - 2 * q); }
    private static double size(YukkuriView view) { return view.growthScale() * view.getScale(); }
    private static float yaw(YukkuriView view, float partial) { return Mth.rotLerp(partial, view.previousBodyYaw(), view.bodyYaw()); }
    private static void prune(Map<Integer, ?> map, float now) {
        if (map.size() < 128) return;
        map.values().removeIf(state -> now - (state instanceof Carrier c ? c.time : ((Child) state).time) > 200);
    }

    /** The body a carrier's braid reaches for right now (its Grab lifting into the brim or the braid tip), or null. */
    private static YukkuriView braidTarget(YukkuriView carrier) {
        return carrier.motorAction().equals(Grab.ID) ? ParentCarry.braidTarget(carrier) : null;
    }
    /** The clip a carrier plays while its braid reaches (the lift, or the low lean), or null (also for the brim lift, which plays its own
     *  authored clip from the Grab's pose). */
    static String liftClip(YukkuriView carrier) {
        var target = braidTarget(carrier);
        if (BraidFetch.REACH.equals(carrier.getAnimationId()) || BraidFetch.HOLD.equals(carrier.getAnimationId())) return null;
        return target == null || ParentCarry.hold(carrier, target) == Hold.BRIM ? null
                : ParentCarry.braidLean(carrier, target) ? Grab.BRAID_LEAN : Grab.BRAID_LIFT;
    }

    /** How far a Reimu's mouth child is in her mouth (0 at the lips .. 1 inside, unseen); 0 for every other hold. Letting it out, it is
     *  inside until the clip's open marker and out at its release marker. */
    private static float inside(YukkuriView carrier, YukkuriView child, float partial) {
        if (ParentCarry.retainedLowering(carrier, child)) return 0;
        if (!ParentCarry.multi(carrier) || ParentCarry.hold(carrier, child) != Hold.MOUTH) return 0;
        float out = ParentCarry.mouthReleaseTicks(carrier, child, partial);
        if (out < 0) return ease(ParentCarry.sinceMouthLift(carrier, child, partial) / ENTER_TICKS);
        var clip = ClipMarkers.of(ParentCarry.MOUTH_RELEASE);
        int open = clip.ticks("open", 7);
        return 1 - ease((out - open) / (clip.ticks("release", 20) - open));
    }
    /** How wide Reimu's mouth is open for this child (0..1): from late in the lift until it is in, and from the release clip's start
     *  to its open marker until its closed marker. */
    private static float opening(YukkuriView carrier, YukkuriView child, float partial) {
        if (ParentCarry.retainedLowering(carrier, child)) return 0;
        if (!ParentCarry.multi(carrier) || ParentCarry.hold(carrier, child) != Hold.MOUTH) return 0;
        float out = ParentCarry.mouthReleaseTicks(carrier, child, partial);
        if (out >= 0) {
            var clip = ClipMarkers.of(ParentCarry.MOUTH_RELEASE);
            int release = clip.ticks("release", 20);
            return ease(out / clip.ticks("open", 7)) * (1 - ease((out - release) / (clip.ticks("closed", 26) - release)));
        }
        float since = ParentCarry.sinceMouthLift(carrier, child, partial);
        return since < 0 ? ease((ParentCarry.mouthLiftProgress(carrier, child, partial) - .5f) / .4f) : 1 - ease((since - ENTER_TICKS) / CLOSE_TICKS);
    }
    /** Carrier's mouth over its children: how far open, and how full the cavity is with babies (fractions while one goes in or out). */
    private static float[] mouth(YukkuriView carrier, float partial) {
        float open = 0, load = 0;
        for (var rider : carrier.passengerViews()) {
            open = Math.max(open, opening(carrier, rider, partial));
            load += inside(carrier, rider, partial) * ParentCarry.cavityShare(carrier, rider);
        }
        return new float[]{open, load};
    }
    /** A baby wholly inside its carrier's closed mouth: not drawn at all. */
    static boolean swallowed(YukkuriView child, YukkuriView carrier, float partial) {
        return carrier.hasPassengerId(child.getUUID()) && inside(carrier, child, partial) >= 1;
    }
    /** True while a multi-mouth carrier's jaw is opened past the carry threshold to scoop or release a baby. */
    static boolean openingMouth(YukkuriView carrier) {
        return carrier.isVehicle() && ParentCarry.multi(carrier) && mouth(carrier, 0)[0] > .3f;
    }
    /** The face a carrier shows (texture and face geometry, at the tick): wide open while a baby goes in, cheeks puffed while
     *  babies are inside, else its own; her mouth_release clip has its own faces, and physical/sleep/death/broken-mind faces win. */
    static String expression(YukkuriView carrier, String own) {
        if (MouthFace.HELD.equals(own) || !carrier.isVehicle() || !ParentCarry.multi(carrier)
                || ParentCarry.MOUTH_RELEASE.equals(carrier.getAnimationId())) return own;
        var m = mouth(carrier, 0);
        return MouthFace.resolve(own, m[0], m[1]);
    }

    /** Pure mouth-carry face rule for a multi-mouth carrier; a broken mind's held face wins in every carry state. */
    static final class MouthFace {
        /** The face a broken mind holds (the state table's seizure face): it wins in every mouth-carry state. */
        private static final String HELD = StateOverrides.face("seizure");
        /** Physical, sleep, death and broken-mind faces stay readable over puffed cheeks (M5). */
        private static final Set<String> EXEMPT = Set.of(
                HELD, StateOverrides.face("struck.wound"), StateOverrides.face("struck.knock"),
                StateOverrides.face("pain"), StateOverrides.face("spicy"), StateOverrides.face("chilled"),
                StateOverrides.face("stiff"), StateOverrides.face("death"),
                StateOverrides.face("sleep"), StateOverrides.face("sleep.teary"));
        /** Cheeks full of babies show the neutral full-mouth face in calm care and the worried-brow variant under threat/distress. */
        private static final String FULL = StateOverrides.face("mouth.full");
        private static final String FULL_WORRIED = StateOverrides.face("mouth.full_worried");
        /** Open mouth while taking in a baby under threat/distress vs calm care. */
        private static final String OPEN_TROUBLED = StateOverrides.face("mouth.open_troubled");
        private static final String OPEN_CALM = StateOverrides.face("mouth.open_calm");

        static String resolve(String own, float open, float load) {
            if (EXEMPT.contains(own)) return own;
            boolean troubled = PresentationFit.troubled(PresentationFit.RULES, own);
            if (open > .3f) return troubled ? OPEN_TROUBLED : OPEN_CALM;
            return load > 0 ? (troubled ? FULL_WORRIED : FULL) : own;
        }

        private MouthFace() {}
    }

    /** A child's scruff (where the mouth or the braid takes it) above its feet, the child turned to {@code yaw}. */
    private static Vector3f scruff(YukkuriView child, Vec3 feet, float yaw) {
        var at = ParentCarry.scruff(child);
        return new Vector3f((float) at.x(), (float) at.y(), (float) at.z()).mul((float) size(child) / 16)
                .rotateY((180 - yaw) * Mth.DEG_TO_RAD).add((float) feet.x, (float) feet.y, (float) feet.z);
    }
    /** A world point in the carrier's model space (model units), the inverse of the renderer's turn and scale. */
    private static Vector3f modelPoint(YukkuriView carrier, Vector3f world, float partial) {
        var origin = carrier.getPosition(partial);
        return world.sub((float) origin.x, (float) origin.y, (float) origin.z).rotateY(-(180 - yaw(carrier, partial)) * Mth.DEG_TO_RAD)
                .mul(16 / (float) size(carrier));
    }

    /** Before the carrier's model is posed: carry gait, bow, tail curl, and the braid bent to the body it reaches for or holds (or to
     *  where it hands her held stack over, HeldItemPresentation). */
    static void configure(YukkuriView carrier, YukkuriModel model, HeldItemPresentation.Now held, float partial) {
        float now = now(carrier, partial);
        String action = carrier.motorAction();
        HeldItemPresentation.braid(carrier, model, held, partial);
        float heldBow = HeldItemPresentation.bow(held);
        var reaching = braidTarget(carrier);
        // The brim lift is an authored clip: its own braid carries the young (ParentCarry.BRIM_LIFT), nothing is bent to it here.
        if (reaching != null && ParentCarry.hold(carrier, reaching) != Hold.BRIM) {
            // The braid closes on the child's scruff over the clip's reach, then keeps it while the lift runs.
            boolean fetch = BraidFetch.REACH.equals(carrier.getAnimationId()) || BraidFetch.HOLD.equals(carrier.getAnimationId())
                    || "braid_head_take".equals(carrier.getAnimationId());
            var clip = ClipMarkers.of(fetch ? carrier.getAnimationId() : liftClip(carrier));
            var at = carrier.hasPassengerId(reaching.getUUID()) ? ParentCarry.rawSeat(carrier, reaching, partial) : reaching.getPosition(partial);
            model.setBraidReach(modelPoint(carrier, scruff(reaching, at, yaw(reaching, partial)), partial),
                    BraidFetch.HOLD.equals(carrier.getAnimationId()) ? 1
                            : ease((now - carrier.motorStart()) / Math.max(1, clip.ticks("contact", clip.ticks("contact_closed", clip.length())))));
        } else if (carrier.isVehicle()) for (var rider : carrier.passengerViews()) {
            // The braid holds its own child all the way out and opens off it as it lets go (a brim young rides the brim clips' own braid).
            if (ParentCarry.hold(carrier, rider) != Hold.BRAID) continue;
            model.setBraidReach(modelPoint(carrier, scruff(rider, ParentCarry.rawSeat(carrier, rider, partial), yaw(carrier, partial)), partial),
                    ParentCarry.braidShare(carrier, rider, partial));
            break;
        }
        if (action.equals(TakeProp.ID) || action.equals(PlaceProp.ID)) {
            // The clip moves the hat with the braid; between its grip and release a belly that lifts the braid takes the hat along with it.
            var clip = ClipMarkers.of(carrier.getAnimationId());
            int grip = clip.ticks(TakeProp.GRIP_MARKER, 0), release = clip.ticks(TakeProp.RELEASE_MARKER, clip.length() - 1);
            float at = now - carrier.motorStart(), ramp = 4f / Math.max(1, release - grip);
            model.setHatInBraid(ease((at - grip) * ramp) * ease((release - at) * ramp));
        }
        // The braid sets a brim child on its own; the other lifts are bowed to.
        boolean lifting = reaching == null && action.equals(Grab.ID) && carrier.passengerViews().stream().noneMatch(r -> ParentCarry.placing(carrier, r, partial));
        var state = CARRIERS.get(carrier.getId());
        if (state == null && !carrier.isVehicle() && !lifting) {
            // Laying her stack down from her lips she bows to it like a mouth lift.
            if (heldBow > 0) model.setCarryPose(0, heldBow, 0, 0);
            return;
        }
        if (state == null) { prune(CARRIERS, now); CARRIERS.put(carrier.getId(), state = new Carrier()); }
        float dt = Math.clamp(now - state.time, 0, 4);
        state.time = now;
        var riders = new HashSet<UUID>();
        float[] tails = new float[2];
        for (var rider : carrier.passengerViews()) {
            riders.add(rider.getUUID());
            var hold = ParentCarry.hold(carrier, rider);
            // A tail holds its child curled, and uncurls as it lowers it.
            if (hold.tail()) tails[hold == Hold.TAIL_LEFT ? 0 : 1] = 1 - Math.max(0, ParentCarry.lowering(carrier, rider, partial));
        }
        if (!riders.containsAll(state.riders)) state.dropAt = now;
        state.riders.clear();
        state.riders.addAll(riders);
        for (int side = 0; side < 2; side++) state.curl[side] = Mth.approach(state.curl[side], tails[side], dt / CURL_TICKS);
        if (lifting) state.liftedAt = now;
        float bow = lifting ? ease((now - carrier.motorStart()) / BOW_IN_TICKS) : 0;
        for (var rider : carrier.passengerViews()) if (ParentCarry.hold(carrier, rider) == Hold.MOUTH)
            bow = Math.max(bow, Math.max(0, ParentCarry.lowering(carrier, rider, partial)));
        if (!lifting && now - state.liftedAt < BOW_OUT_TICKS) bow = Math.max(bow, 1 - ease((now - state.liftedAt) / BOW_OUT_TICKS));
        if (now - state.dropAt < DIP_TICKS) bow = Math.max(bow, Mth.sin((now - state.dropAt) / DIP_TICKS * Mth.PI));
        bow = Math.max(bow, heldBow);
        model.setCarryPose(riders.isEmpty() ? 0 : 1, bow, state.curl[0], state.curl[1]);
        var m = mouth(carrier, partial);
        model.setMouthLoad(m[0], m[1]);
        if (riders.isEmpty() && !lifting && state.curl[0] == 0 && state.curl[1] == 0 && now - state.dropAt > DIP_TICKS && now - state.liftedAt > BOW_OUT_TICKS)
            CARRIERS.remove(carrier.getId());
    }

    /** Right after the carrier's model was drawn: keep its live lips, brim and tail seats relative to the carrier. */
    static void capture(YukkuriView carrier, YukkuriModel model, Matrix4f start, Matrix4f drawn, float yaw, float partial) {
        var state = CARRIERS.get(carrier.getId());
        if (state == null || !carrier.isVehicle()) return;
        // Model render space (block units) to block offsets from the carrier's feet: the camera part of the stack cancels.
        var space = new Matrix4f(start).invert().mul(drawn);
        state.mouth = ParentCarry.mouthCarrying(carrier) ? new Matrix4f(space).mul(model.mouthAttachmentPose()) : null;
        var hat = model.hatFollowPose();
        state.hat = hat == null ? null : new Matrix4f(space).scale(1 / 16f).mul(hat);
        for (int side = 0; side < 2; side++) {
            var cradle = model.carryCradle(side);
            state.cradle[side] = cradle == null ? null : new Matrix4f(space).scale(1 / 16f).mul(cradle);
        }
        boolean head = carrier.passengerViews().stream().anyMatch(rider -> ParentCarry.hold(carrier, rider) == Hold.HEAD);
        state.head = head ? model.bonePose(ParentCarry.headBone(carrier)) : null;
        state.space = new Matrix4f(space).scale(1 / 16f);
        state.belly = LiveBirthGeometry.drawnBelly(carrier,partial);
        state.contraction = LiveBirthRenderer.contraction(carrier, partial);
        state.yaw = yaw;
        state.capturedAt = now(carrier, partial);
    }

    /**
     * Pose a carried child on its carrier, from the child's own render origin. Returns the body yaw it is drawn with.
     * Falls back to the plain seat when the carrier has not been drawn lately, and while a brim or braid-tip child is being set down.
     */
    static float place(YukkuriView child, YukkuriView carrier, PoseStack pose, float partial) {
        float now = now(child, partial);
        var me = CHILDREN.get(child.getId());
        if (me == null) { prune(CHILDREN, now); CHILDREN.put(child.getId(), me = new Child()); }
        if (!me.carried) {
            me.carried = true;
            me.boardAt = now;
            me.liftFrom = me.free != null && now - me.freeAt < 4 ? me.free : null;
        }
        var state = CARRIERS.get(carrier.getId());
        var hold = ParentCarry.hold(carrier, child);
        float lowering = ParentCarry.lowering(carrier, child, partial);
        boolean down = lowering >= 0;
        boolean live = state != null && now - state.capturedAt <= STALE && (!down || hold == Hold.MOUTH || hold.tail());
        boolean hopping = hold == Hold.BRIM && ParentCarry.brimHopping(carrier, child);
        float yaw = live && !hopping ? state.yaw : yaw(carrier, partial);
        var origin = carrier.getPosition(partial);

        // Sway: a damped swing behind the carrier's turning, plus a lagging copy of its step while it walks.
        float dt = Math.clamp(now - me.time, 0, 3);
        me.time = now;
        float turn = Mth.wrapDegrees(carrier.bodyYaw() - carrier.previousBodyYaw());
        float target = Math.clamp(turn * .6f, -3, 3);
        me.rollSpeed += (.15f * (target - me.roll) - .55f * me.rollSpeed) * dt;
        me.roll = Math.clamp(me.roll + me.rollSpeed * dt, -4, 4);
        me.gait = Mth.approach(me.gait, carrier.getAnimationId().equals("waddle") ? 1 : 0, dt / 6);
        float phase = (carrier.level().getGameTime() - carrier.getAnimationStartTick() + partial) / 20f / 1.2f * Mth.TWO_PI;

        Vector3f feet;
        var facing = new Quaternionf().rotationY((180 - yaw) * Mth.DEG_TO_RAD);
        var turnTo = new Quaternionf(facing);
        float pitch, roll;
        var at = ParentCarry.rawSeat(carrier, child, partial).subtract(origin);
        var seated = new Vector3f((float) at.x, (float) at.y, (float) at.z);
        switch (hold) {
            case HEAD -> {
                // It rests on the hair its carrier was just drawn with (that clip's time and squash, her belly, her hull's tilt),
                // turned its own way; the server's seat is the same spot on the same bone in the clip.
                pitch = roll = 0;
                if (live && state.head != null) {
                    feet = state.space.transformPosition(ParentCarry.headPoint(carrier.assetId(), state.head, ParentCarry.headSeat(carrier, child), state.belly, state.contraction));
                    new Matrix4f(state.space).mul(state.head).getUnnormalizedRotation(turnTo).rotateY((yaw - yaw(child, partial)) * Mth.DEG_TO_RAD);
                } else {
                    feet = seated;
                    turnTo.rotationY((180 - yaw(child, partial)) * Mth.DEG_TO_RAD);
                }
            }
            case BRIM -> {
                // On the brim the child faces out over the brim edge with the crown at its back and neighbours at its
                // sides: it may tip outward, hardly back toward the crown, and only a little sideways.
                pitch = Math.min(.5f, me.gait * Mth.sin(phase * 2 - .7f));
                roll = Math.clamp(me.roll * .4f + .8f * me.gait * Mth.sin(phase - .7f), -1.2f, 1.2f);
                var seat = ParentCarry.brimSeat(carrier, child);
                float out = seat == null ? 0 : seat[3];
                if (ParentCarry.placing(carrier, child, partial)) {
                    feet = seated;
                    if (hopping)
                        turnTo.rotateY(ParentCarry.brimHopFacing(carrier, child, partial, out) * Mth.DEG_TO_RAD);
                }
                else if (live && state.hat != null && seat != null) {
                    feet = state.hat.transformPosition(new Vector3f(seat[0], seat[1], seat[2]));
                    state.hat.getUnnormalizedRotation(turnTo).rotateY(out * Mth.DEG_TO_RAD);
                } else {
                    feet = seated;
                    ParentCarry.brimRotation(carrier, partial, out).getNormalizedRotation(turnTo);
                }
                if (child.motorAction().equals(Hop.ID)) turnTo.rotationY((180 - yaw(child, partial)) * Mth.DEG_TO_RAD);
            }
            case TAIL_LEFT, TAIL_RIGHT -> {
                pitch = 1.2f * me.gait * Mth.sin(phase * 2 - .6f);
                roll = me.roll + 2 * me.gait * Mth.sin(phase - .6f);
                var cradle = live ? state.cradle[hold == Hold.TAIL_LEFT ? 0 : 1] : null;
                if (cradle != null) {
                    // Set down, it rides the uncurling tail down; once let go it eases to where the server put it (settle).
                    feet = cradle.getTranslation(new Vector3f());
                    cradle.getUnnormalizedRotation(turnTo);
                } else feet = seated;
            }
            case BRAID -> {
                // At the braid tip beside the carrier: the braid is bent to this seat's scruff (configure), the child swings under it.
                feet = seated;
                pitch = 1.2f * me.gait * Mth.sin(phase * 2 - .6f);
                roll = me.roll + 2 * me.gait * Mth.sin(phase - .6f);
            }
            default -> {
                var lane = ParentCarry.mouthLane(carrier, child);
                pitch = HANG + 1.5f * me.gait * Mth.sin(phase * 2 - .9f);
                roll = me.roll + 1.5f * me.gait * Mth.sin(phase - .9f) + lane.roll();
                roll = Math.clamp(roll, -(TILT_BUDGET - Math.abs(pitch)), TILT_BUDGET - Math.abs(pitch));
                float unit = (float) size(carrier) / 16, childUnit = (float) size(child) / 16;
                double rho = size(child) / Math.max(1e-6, size(carrier));
                Vector3f lip;
                if (live && state.mouth != null) lip = state.mouth.getTranslation(new Vector3f());
                else lip = MouthPlacement.anchor(carrier).add(0, 0, .35f).mul(unit).rotate(facing);
                // The bite: on the lip line at the lane's grip, a little in front of the lips.
                var bite = new Vector3f((float) ((lane.side() + lane.gripX() * rho) * unit), 0, (float) (-ParentCarry.biteForward(lane) * unit)).rotate(facing).add(lip);
                turnTo.rotateY(-lane.fan() * Mth.DEG_TO_RAD).rotateX(-pitch * Mth.DEG_TO_RAD).rotateZ(roll * Mth.DEG_TO_RAD);
                var grip = new Vector3f((float) lane.gripX(), (float) lane.gripY(), (float) lane.gripZ()).mul(childUnit).rotate(turnTo);
                feet = bite.sub(grip);
                feet.y = Math.max(feet.y, (float) ParentCarry.MOUTH_FLOOR * unit);
                // Reimu letting one out keeps it at her live lips until it drops from them (mouthDrop); other set-downs leave the lips early.
                float drop = ParentCarry.mouthDrop(carrier, child, partial);
                feet = new Vector3f(seated).lerp(feet, drop >= 0 ? 1 - drop
                        : (float) CarryGeometry.mouthBlend(ParentCarry.mouthLiftProgress(carrier, child, partial), Math.max(0, lowering)));
                // Reimu's open lips take it in: from the bite back into her mouth, where her face hides it, and out the same way.
                float in = inside(carrier, child, partial);
                if (in > 0) feet.lerp(new Vector3f(0, -child.getBbHeight() / 2, child.getBbWidth() * .6f).rotate(facing).add(lip), in);
                pitch = roll = 0;
            }
        }
        if (hold != Hold.MOUTH) {
            roll = Math.clamp(roll, -(TILT_BUDGET - Math.abs(pitch)), TILT_BUDGET - Math.abs(pitch));
            turnTo.rotateX(pitch * Mth.DEG_TO_RAD).rotateZ(roll * Mth.DEG_TO_RAD);
        }
        if (ParentCarry.retainedLowering(carrier, child)) feet = seated;
        // Held over a host (the hat it came from) the feet stay on or above its surface, as the server seat does.
        feet.y = (float) (ParentCarry.pinned(carrier, child, origin.add(feet.x, feet.y, feet.z)) - origin.y);
        // Tail lifts keep their presentation arc. Mouth, brim and braid-tip children use the shared physical route above.
        float q = (now - me.boardAt) / LIFT_TICKS;
        if (q < 1 && me.liftFrom != null && hold.tail()) {
            var from = me.liftFrom.subtract(origin);
            var start = new Vector3f((float) from.x, (float) from.y, (float) from.z);
            float over = over(ParentCarry.carryHost(carrier, child), child, origin, start, feet);
            if (over > Math.max(start.y, feet.y)) {
                float rise = ease(q / .35f), across = ease((q - .35f) / .4f), drop = ease((q - .75f) / .25f);
                feet.set(Mth.lerp(across, start.x, feet.x), Mth.lerp(drop, Mth.lerp(rise, start.y, over), feet.y), Mth.lerp(across, start.z, feet.z));
            } else {
                float p = Math.min(1, q / .45f), e = ease(p);
                feet.set(Mth.lerp(e, start.x, feet.x), Mth.lerp(e, start.y, feet.y) + 4 * p * (1 - p) * child.getBbHeight(),
                        Mth.lerp(e, start.z, feet.z));
            }
        }
        me.drawn = origin.add(feet.x, feet.y, feet.z);
        var self = child.getPosition(partial);
        pose.translate(origin.x - self.x + feet.x, origin.y - self.y + feet.y, origin.z - self.z + feet.z);
        pose.mulPose(turnTo);
        return yaw;
    }
    /** The highest surface of the carry's host (above {@code origin}) the child's footprint passes over on the straight way
     *  from {@code start} to {@code end}, a little clearance added; -infinity without a host or off it all the way. */
    private static float over(SurfaceHost host, YukkuriView child, Vec3 origin, Vector3f start, Vector3f end) {
        float top = Float.NEGATIVE_INFINITY;
        for (int i = 0; host != null && i <= 6; i++) {
            double y = Occupancy.surfaceUnder(host, child.getBbWidth(),
                    origin.add(Mth.lerp(i / 6f, start.x, end.x), Math.max(start.y, end.y), Mth.lerp(i / 6f, start.z, end.z))) - origin.y + .02;
            if (y > top) top = (float) y;
        }
        return top;
    }
    /**
     * A child on its own feet: remember where it stands (for the next lift) and, just after it was set down, ease it from
     * its last seat to where the server put it.
     */
    static void settle(YukkuriView child, PoseStack pose, float partial) {
        if (child.adult()) return;
        float now = now(child, partial);
        var me = CHILDREN.get(child.getId());
        if (me == null) { prune(CHILDREN, now); CHILDREN.put(child.getId(), me = new Child()); }
        me.time = now;
        var self = child.getPosition(partial);
        if (me.carried) {
            me.carried = false;
            me.releaseAt = now;
            me.releaseFrom = child.motorAction().equals(Hop.ID) ? null : me.drawn;
            me.roll = me.rollSpeed = me.gait = 0;
        }
        me.free = self;
        me.freeAt = now;
        float q = (now - me.releaseAt) / SET_DOWN_TICKS;
        if (q < 1 && me.releaseFrom != null) {
            var back = me.releaseFrom.subtract(self).scale(1 - ease(q));
            pose.translate(back.x, back.y, back.z);
        }
    }

    private ParentCarryPresentation() {}
}
