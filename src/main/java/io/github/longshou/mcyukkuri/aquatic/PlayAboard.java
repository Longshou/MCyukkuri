package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceTier;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.headwear.HullSurface;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.DriveWeights;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.action.Await;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.HeadLeap;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.Paddle;
import io.github.longshou.mcyukkuri.motor.surface.SeatTarget;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.RainShelter;
import io.github.longshou.mcyukkuri.status.ThunderFear;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.perception.Senses;

/**
 * A young plays where a player can see it: from the hollow it hops out onto the nearest shared brim place its own hop reaches and
 * plays there; on the head it only looks about. A water act (splash, or copying the captain's paddle) needs a braided body, a place out
 * on the brim's edge ring, and real water past the brim's own edge at that place's level, so it happens with the braid side turned out
 * over the pond and never on the head or the level top. A scared young goes to the safest place that really exists, a free cabin place
 * it can hop into (her head is set only by her braid); with none it holds on where it is and shrinks, and it never waits for a place. No
 * food transaction.
 */
final class PlayAboard implements Intent {
    /** How far outside the brim's own edge the water is looked for, in what steps, and how far off the place's own level it may lie
     *  (blocks). */
    private static final double WATER_REACH = .3, WATER_STEP = .06, WATER_BAND = .25;
    private final YukkuriEntity body;
    private final PlacedHatEntity hat;
    private final Supplier<String> fear;
    private final boolean scared;
    private final String cause;
    private final long started;
    private Hop outHop;
    private String act, where;
    /** The dialogue event of the hide reaction this intent started ("" for none): cleanup ends only that reaction, never a newer one. */
    private String hideEvent = "";
    private boolean ended, reacted;

    private PlayAboard(YukkuriEntity body, PlacedHatEntity hat, Supplier<String> fear, boolean scared) {
        this.body = body;
        this.hat = hat;
        this.fear = fear;
        this.scared = scared;
        cause = scared ? fear.get() : "none";
        started = body.level().getGameTime();
    }

    /** One bout of play where this young can really be seen. */
    static PlayAboard create(YukkuriEntity body, PlacedHatEntity hat, Supplier<String> fear) { return new PlayAboard(body, hat, fear, false); }

    /** Cowering while the danger lasts. */
    static PlayAboard shrink(YukkuriEntity body, PlacedHatEntity hat, Supplier<String> fear) { return new PlayAboard(body, hat, fear, true); }

    static double number(String key) { return DriveWeights.of(AquaticGoal.DOMAIN, key); }
    @Override public String id() { return scared ? "hide_aboard" : "play_aboard"; }
    @Override public long deadline() { return started + (long) number("play_deadline"); }
    @Override public boolean satisfied() { return ended; }
    @Override public List<Method> methods() { return List.of(Plan.of(id(), this::derive)); }

    private long now() { return body.level().getGameTime(); }

    /** Where this young sits on its parent's boat: in the hollow, on the head, or on the brim ring. */
    static String place(YukkuriEntity body, PlacedHatEntity hat) {
        if (body.getVehicle() instanceof YukkuriEntity carrier && carrier == hat.placeCarrier()
                && ParentCarry.hold(carrier, body) == ParentCarry.Hold.HEAD) return "head";
        if (body.getVehicle() != hat) return null;
        return hat.insideFloor(hat.riders().local(body.getUUID())) ? "cabin" : "brim";
    }

    /** A young the player can watch play: on the brim, on the head, or in the hollow where the riders leave it a cabin place of its
     *  own and a brim place its own hop out reaches (the same admissions a taken seat and the hop read). */
    static boolean canPlay(YukkuriEntity body, PlacedHatEntity hat) {
        var place = place(body, hat);
        if (!body.childhood().canExercise()) return false;
        // A young that needs feeding stays and asks for it: hungry below her feed line, or her feeding already on its way to it.
        var parent = AquaticLife.parent(body);
        if (body.careApproach().waiting() || parent != null && Care.hungry(parent, body)) return false;
        if ("cabin".equals(place)) return !hat.places(body, SeatTarget.Kind.CABIN, 1).isEmpty() && hopOut(body, hat) != null;
        return "brim".equals(place) || "head".equals(place);
    }

    static boolean onBrim(YukkuriEntity body, PlacedHatEntity hat) { return "brim".equals(place(body, hat)); }

    private List<Supplier<Step>> derive() {
        var place = place(body, hat);
        if (place == null) return null;
        // A scared wait marks the intent satisfied itself when it ends (see over()), so no finishing step follows it: a substitute
        // one-tick wait would start the hide clip over at its first frame instead of the tucked pose it was holding.
        if (scared) return List.of(this::leap, this::inside, this::braidSeat, this::perform);
        if ("cabin".equals(place)) {
            outHop = hopOut(body, hat);
            if (outHop == null) {
                GameplayLog.limited(body, "aquatic", "play_hop:none", 100, "play refused hat={} reason=no_brim_place_in_hop_reach", hat.getUUID());
                return null;
            }
        }
        return List.of(this::out, this::braidSeat, this::turnOut, this::perform, this::quiet, this::inside, this::finish);
    }

    /** A young already seated on the brim whose place the captain's braid sweeps hops to a free play place; null while its seat is clear. */
    private Step braidSeat() {
        if (!"brim".equals(place(body, hat))) return null;
        var here = hat.riders().local(body.getUUID());
        if (!HullSurface.braidHits(hat, body, here)) return null;
        for (var seat : brimSeats(body, hat)) {
            var hop = new Hop(hat, seat.local());
            if (!hop.check(body).ok()) continue;
            GameplayLog.event(body, "aquatic", "play seat move hat={} from={} to={} reason=braid", hat.getUUID(), here, seat.local());
            return new Step.Do(hop);
        }
        GameplayLog.limited(body, "aquatic", "play_seat:none", 100, "play seat kept hat={} reason=no_free_brim_seat", hat.getUUID());
        return null;
    }

    /** The shared brim place nearest this young that its own hop out of the hollow reaches (turn included). */
    private static Hop hopOut(YukkuriEntity body, PlacedHatEntity hat) {
        for (var place : brimSeats(body, hat)) {
            var hop = new Hop(hat, place.local());
            if (hop.check(body).ok()) return hop;
        }
        return null;
    }

    /** Whether its own place is out on the brim's drooping edge ring, where the shared brim places are (not the level top or the hollow). */
    private static boolean onBrimEdge(YukkuriEntity body, PlacedHatEntity hat) {
        var at = hat.riders().local(body.getUUID());
        return hat.profile().surface(at.x, at.z) < hat.profile().rimY() - 1e-6;
    }

    /** The shared brim places this young plays from, the nearest to its own place first. */
    private static List<SeatTarget> brimSeats(YukkuriEntity body, PlacedHatEntity hat) {
        var here = hat.riders().local(body.getUUID());
        return hat.playSeats(body, Integer.MAX_VALUE).stream()
                .sorted(Comparator.comparingDouble(seat -> seat.local().distanceToSqr(here))).toList();
    }

    /** Rain on a young the cabin cannot take: it leaps off her head onto its huddle seat on the brim beside her (BrimHuddle). */
    private Step leap() {
        if (!"rain".equals(cause) || !"head".equals(place(body, hat)) || !BrimHuddle.wanted(body, hat)) return null;
        reactHide();
        GameplayLog.event(body, "aquatic", "play huddle leap hat={} reason=fear:rain", hat.getUUID());
        return new Step.Do(new HeadLeap(() -> BrimHuddle.seat(body, hat), () -> BrimHuddle.yaw(hat),
                () -> hat.places(body, SeatTarget.Kind.BRIM, 1).stream().findFirst().orElse(null)));
    }

    private Step out() { return outHop == null || !"cabin".equals(place(body, hat)) ? null : new Step.Do(outHop); }

    private Step turnOut() {
        var out = outward();
        if (!waterAct(place(body, hat), out)) return null;
        float yaw = braidOutYaw(out);
        return braidOut(yaw) || !Face.admitted(body, yaw) ? null : new Step.Do(new Face(yaw));
    }

    private boolean waterAct(String place, Vec3 out) {
        // a young still on its huddle seat beside her has no room to turn its braid out over the water: it only looks about there
        return !scared && "brim".equals(place) && out != null && ContactGeometry.braided(body) && !BrimHuddle.at(body, hat)
                && onBrimEdge(body, hat) && wet(out);
    }

    private boolean braidOut(float yaw) {
        return Math.abs(Mth.wrapDegrees(yaw - body.yBodyRot)) <= Face.FACE_ARRIVED;
    }

    /** The act this young really performs where it now stands. */
    private Step perform() {
        if (act != null) return null;
        where = place(body, hat);
        var out = outward();
        boolean water = waterAct(where, out) && braidOut(braidOutYaw(out));
        boolean paddling = water && hat.owner() != null && hat.owner().motor().current() instanceof Paddle;
        String reason;
        boolean huddle = scared && "rain".equals(cause) && "brim".equals(where) && BrimHuddle.at(body, hat);
        // The huddle row (cold, shivering) is the huddle's own reaction and face: no weather hide beat is armed over it, so the rain
        // reaction fired at the leap (or the cabin hop) keeps its own face and a re-entry after a thunder hide stays cold.
        if (huddle) { act = Behaviors.KID_BRIM_HUDDLE; reason = "fear:rain huddle"; }
        else if (scared) { reactHide(); act = Behaviors.KID_HIDE_BEHIND; reason = "fear:" + cause; }
        else if (water) { act = paddling ? Behaviors.KID_MIMIC_PADDLE : Behaviors.KID_BRIM_SPLASH; reason = paddling ? "captain_paddle" : "brim_water"; }
        else if ("head".equals(where)) { act = Behaviors.HAT_CRADLE; reason = "head_dry"; }
        else { act = Behaviors.BOAT_RIM_PEEK; reason = "no_water_act"; }
        if (hat.behavior() instanceof HullAfloat hull) {
            hull.playEvent(act);
            if (scared) hull.playEvent("fear_" + cause);
        }
        GameplayLog.event(body, "aquatic", "play kind={} start spot={} reason={} braid_out={} hat={}", act, where, reason, water, hat.getUUID());
        if (huddle) {
            // its cold face and her puzzled one, from the presentation rows (the clips play their own motion)
            Performances.play(body, "body.brim_huddle", Facts.of("huddle"));
            if (hat.placeCarrier() != null) Performances.play(hat.placeCarrier(), "fear.brim_huddle_shelter", Facts.of("huddle"));
        }
        if (huddle) return new Step.Do(new Await(() -> {
            String now = fear.get();
            // It leaves the huddle for a worse danger, when the rain stops, once the hull is moored (the huddle ends first, so she is free
            // to turn and it to go ashore like any brim rider), or once she is no longer aboard to huddle against.
            if (now.equals("none") || rank(now) > rank(cause) || hat.placeCarrier() == null || landed(hat)) return over();
            return false;
        }, (int) number("play_deadline") + 1, act));
        if (scared) return new Step.Do(Await.holding(() -> {
            String now = fear.get();
            // A worse danger (the rain's thunder, a predator) replaces this fright: the drive starts the new one at once.
            // the clap over and the rain going on: a young on its huddle seat goes back to huddling instead of staying tucked
            // her landing under way: the rain hide ends with it (the young follows her ashore at once, not after the drive's sustain)
            if (now.equals("none") || rank(now) > rank(cause) || cause.equals("rain") && leavesWithParent(body, hat, now)
                    || "thunder".equals(cause) && now.equals("rain") && "brim".equals(where) && BrimHuddle.at(body, hat)) return over();
            return false;
        }, (int) number("play_deadline") + 1, act, ClipMarkers.of(act).ticks("tucked", 12), () -> false));
        return pause(act, (int) number("play_loops"));
    }

    /** Her landing is under way (not a call from the water): a young hiding from rain on the hull follows her ashore instead of
     *  crouching on a hull she is leaving, unless it huddles on the brim, which keeps to it until the hull is moored (BrimHuddle). */
    static boolean leavesWithParent(YukkuriEntity body, PlacedHatEntity hat, String fear) {
        if (!fear.equals("rain")) return false;
        var running = IntentRunner.running(hat.placeCarrier());
        // the berth she means to land on, and a way off this young really has from it: until then the hide is its rain response
        return running != null && running.intent() instanceof Ashore ashore && !ashore.calling() && !huddles(body, hat)
                && AquaticLife.jumper(body) && ashore.bankWanted(hat) && Waters.brimAshore(hat, body) != null;
    }

    /** A head rider that can huddle on the brim, or a rider already huddled there. */
    private static boolean huddles(YukkuriEntity body, PlacedHatEntity hat) {
        return !landed(hat) && (BrimHuddle.at(body, hat) || "head".equals(place(body, hat)) && BrimHuddle.wanted(body, hat));
    }

    /** Her landing has brought the hull to its berth: she is about to leave it and the young with her. */
    private static boolean landed(PlacedHatEntity hat) {
        var captain = hat.placeCarrier();
        var running = IntentRunner.running(captain);
        // at its berth: the hull still and a bank within reach of it, not merely stopped out on the pond for a stroke or a call
        return running != null && running.intent() instanceof Ashore ashore && !ashore.calling() && Waters.moored(hat)
                && !Waters.edges(captain, hat.position(), 4, false).isEmpty() && ashore.bankWanted(hat);
    }

    /** How urgent a hide cause is: a worse one replaces the hide that answers a lesser one, a lesser never interrupts it. */
    private static int rank(String cause) {
        return switch (cause) {
            case "hard_rock" -> 4;
            case "thunder" -> 3;
            case "predator" -> 2;
            case "rushing_player" -> 1;
            case "rain" -> 0;
            default -> -1;
        };
    }

    /** The scared face and line for the cause this hide answers (once per hide intent): a perceived thunder clap, or the
     *  first rain the body takes on its bare place. */
    private void reactHide() {
        if (reacted || !scared) return;
        reacted = true;
        int boldness = body.life().personality().boldness();
        if ("thunder".equals(cause)) {
            String face = ThunderFear.hideFace(boldness), line = ThunderFear.hideLine(boldness);
            body.forceReaction(face, line, FaceTier.Tier.LONG);
            body.beat("thunder_hide", face, line);
            hideEvent = line;
        } else if ("rain".equals(cause)) {
            String face = RainShelter.face(boldness), line = RainShelter.line();
            body.forceReaction(face, line, FaceTier.Tier.MEDIUM);
            body.beat("rain_hide", face, line);
            GameplayLog.event(body, "aquatic", "rain reaction face={} line={} wetness={} boldness={} hat={}",
                    face, line, Math.round(body.life().wetness()), boldness, hat.getUUID());
        }
    }

    /** A quiet pause on the spot once the act is over: the young keeps playing where it can be seen. */
    private Step quiet() { return pause(Behaviors.HAT_CRADLE, (int) number("play_rest_loops")); }

    private Step pause(String clip, int loops) {
        int ticks = ClipMarkers.of(clip).length() * loops;
        long until = now() + ticks;
        return new Step.Do(new Await(() -> now() >= until, ticks + 1, clip));
    }

    /**
     * Fright, or a gasp after the water, takes a young on the brim to a free cabin place its own hop reaches. With none it stays
     * and holds on while the parent's ordinary care can lift it to her free head. Nothing here waits for a place.
     */
    private Step inside() {
        if (!"brim".equals(place(body, hat)) || !scared && !Care.upset(body)) return null;
        String why = scared ? "fear:" + cause : "care";
        var cabin = hat.places(body, SeatTarget.Kind.CABIN, 1);
        var hop = cabin.isEmpty() ? null : new Hop(hat, cabin.getFirst().local());
        var check = hop == null ? null : hop.check(body);
        if (check != null && check.ok()) {
            // The reaction is armed only for an act that shows it: a child sent back inside hides with the weather face; one left on
            // the brim gets it in perform (tucked) or huddles on the huddle row's own cold face.
            reactHide();
            GameplayLog.event(body, "aquatic", "play return inside hat={} place=cabin reason={}", hat.getUUID(), why);
            return new Step.Do(hop);
        }
        GameplayLog.event(body, "aquatic", "play stays on brim hat={} cabin={} head={} reason={}", hat.getUUID(),
                check == null ? "none" : check.reason(), hat.places(body, SeatTarget.Kind.HEAD, 1).isEmpty() ? "none" : "free", why);
        return null;
    }

    /** A scared wait ended: the intent is satisfied too, so it ends on the next tick without a substitute wait that would start the
     *  clip it was holding over again at its first frame (the tucked crouch would snap upright for one tick). */
    private boolean over() {
        ended = true;
        return true;
    }

    private Step finish() {
        ended = true;
        return new Step.Wait(this::satisfied, 1, act == null ? Behaviors.HAT_CRADLE : act);
    }

    @Override public void ended(IntentRunner.Result result) {
        if (act != null) GameplayLog.event(body, "aquatic", "play kind={} end spot={} result={} fear={} hat={}",
                act, where, result, fear.get(), hat.getUUID());
        if (scared && "thunder".equals(cause)) {
            endHideReaction();
            if (result == IntentRunner.Result.DONE && body.isAlive()) calmWhenSettled();
        }
    }

    /** Ends the reaction this hide started, and only it: a newer reaction (a death in sight) keeps its own face. */
    private void endHideReaction() {
        if (!hideEvent.isEmpty() && body.reactingTo(hideEvent)) body.cancelReaction();
    }

    /** The thunder relief waits until the fright is no longer the body's strong state (its fading tail), never over onset or peak. */
    private void calmWhenSettled() {
        var feeling = body.mind().feeling();
        // A stronger course that replaced the fright (grief over a death in sight) owns the face now: its relief is superseded.
        if (!body.isAlive() || feeling.kind() != EmotionCourse.Kind.TERROR) return;
        int wait = feeling.subduedLeft();
        if (wait > 0) { PetScenes.later(body, wait, this::calmWhenSettled); return; }
        String calm = ThunderFear.calmFace(body.life().personality().boldness());
        body.forceReaction(calm, "", FaceTier.Tier.SHORT);
        body.beat("thunder_calm", calm, "");
    }

    /** Real water just outside the brim's own edge in this young's outward direction, at the level of its place: a water act needs the
     *  pond past the edge, not the water seen through the cloth under it. */
    private boolean wet(Vec3 out) {
        var at = body.position();
        double edge = hat.profile().reach(0) * hat.unit();
        for (double step = edge + WATER_STEP; step <= edge + WATER_REACH + 1e-6; step += WATER_STEP) {
            double y = HullAfloat.surface(body.level(), hat.getX() + out.x * step, at.y - .1, hat.getZ() + out.z * step);
            if (Math.abs(y - at.y) <= WATER_BAND) return true;
        }
        return false;
    }

    /** The level way out from the hull's middle through where this young stands, or null at the middle itself. */
    private Vec3 outward() {
        var away = body.position().subtract(hat.position()).multiply(1, 0, 1);
        return away.lengthSqr() < 1e-8 ? null : away.normalize();
    }

    /** The yaw that turns the braid side along {@code out}: the bearing less the braid root's own angle off the face, as {@code braidYaw} has it. */
    private static float braidOutYaw(Vec3 out) {
        var root = ContactGeometry.braidRootModel(false);
        return (float) (Math.toDegrees(Math.atan2(out.z, out.x)) - 90 - Math.toDegrees(Math.atan2(root.x, -root.z)));
    }

    static String fear(YukkuriEntity body, PlacedHatEntity hat) {
        if (!hat.steady()) return "hard_rock";
        if (body.status().reactions().weather().thunderFrightened(body.level().getGameTime())) return "thunder";
        double range = number("play_fear_range");
        if (!body.level().getEntitiesOfClass(YukkuriEntity.class, hat.getBoundingBox().inflate(range),
                y -> y.isAlive() && y.getVariant().isPredator() && Senses.sees(body, y)).isEmpty()) return "predator";
        for (var player : body.level().players()) {
            if (player.isSpectator() || !player.isSprinting() || player.distanceToSqr(hat) > range * range) continue;
            if (player.getLookAngle().dot(hat.position().subtract(player.position())) > 0) return "rushing_player";
        }
        // Rain on its own place: nothing on the hat is a roof, so the drops it has taken are past its own tolerance while it rides.
        if (body.life().rainOnBody() && body.life().wetPastTolerance())
            return "rain";
        return "none";
    }
}
