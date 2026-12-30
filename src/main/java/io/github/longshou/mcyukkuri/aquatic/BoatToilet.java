package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.headwear.HullBounds;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.life.ToiletContact;
import io.github.longshou.mcyukkuri.life.ToiletNeeds;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.action.Await;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Paddle;
import io.github.longshou.mcyukkuri.motor.geom.Ballistic;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.motor.surface.SeatTarget;
import io.github.longshou.mcyukkuri.motor.surface.HostMove;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;

/**
 * A bladder that has to go (项目设计, user 2026-11-05 #7): the seated owner turns in the hollow so her rear faces open water over the
 * rim, tips onto her front and raises her rear toward that side (the {@code boat_toilet} clip); a young first hops onto a brim place
 * (front of the captain first, as every brim seat), turns its rear out over the water and does the same, then goes back by the
 * ordinary seat rule. At the clip's drop tick the stool leaves the very place the client draws it leaving the rear
 * (ToiletContact.release) along its own direction, pushed just hard enough that its real item flight clears the hat and comes down
 * in the water beyond the rim ({@link #plan}); a rear side that no such push serves is not chosen.
 */
final class BoatToilet implements Intent {
    /**
     * Open water has to lie within CLEAR (blocks) beyond the rim in the chosen direction, and the stool comes down inside that band, at
     * least LAND past the rim beyond its own half length: clear of the brim's edge by a visible gap, not grazing it.
     */
    private static final double CLEAR = .45, LAND = .2;
    private static final int TURN_DEADLINE = 80;

    private final YukkuriEntity body;
    private final PlacedHatEntity hat;
    private final long started;
    private final Runnable onRelieved;
    private HostMove hop;
    private Vec3 out;
    /** Strained (the clip started), relieved (the stool really left), finished (the clip played to its end: she sits back down),
     *  stayedOnBrim (the cabin filled while a young was on the brim, so it stayed safely instead of failing a completed relief). */
    private boolean strained, relieved, finished, stayedOnBrim;
    /** The stool this intent let go and the clip tick after its planned landing, watched only to report where it really came down. */
    private ItemEntity stool;
    private int landTick;

    private BoatToilet(YukkuriEntity body, PlacedHatEntity hat, ToiletNeeds.Kind kind, Runnable onRelieved) {
        this.body = body;
        body.life().selectToiletNeed(kind);
        this.hat = hat;
        this.onRelieved = onRelieved;
        started = body.level().getGameTime();
    }

    /** The want, from the real bladder (or a stool need noticed during a boat dance) and a place this body can really use. */
    static void offer(List<Desire> out, YukkuriEntity body, PlacedHatEntity hat, boolean loosened, Runnable onRelieved) {
        var life = body.life();
        var kind = loosened ? ToiletNeeds.Kind.STOOL : life.leadingToiletNeed();
        double from = AquaticGoal.num("toilet_from", 70);
        double pressure = loosened ? life.bowel() : life.toiletPressure();
        if ((loosened ? pressure < 10 || life.dryConstipated() : pressure < from) || life.wrappedUp()
                || life.isSleeping() || life.mealTicks() > 0 || body.family().birthRole() != null || !hat.steady()) return;
        var place = PlayAboard.place(body, hat);
        boolean adult = body.family().adult();
        if (adult ? !"cabin".equals(place) : !("brim".equals(place) || "cabin".equals(place) && AquaticLife.jumper(body))) return;
        // A young does not go out over the rim of a hull being paddled: it would come down ahead of the moving hull (the captain in turn
        // does not set off while it is out there, overboard).
        if (!adult && hat.owner() != null && hat.owner().motor().current() instanceof Paddle) return;
        // Check open water and usable release beyond the rim before offering/starting boat_toilet (cached 20t per pose/cell).
        boolean onBrim = "brim".equals(place);
        var cacheKey = WatersKeys.key(body.level().dimension(), "toilet_ok", hat.getUUID(), hat.blockPosition(),
                body.getUUID(), place, kind, Math.round(body.yBodyRot / 15f));
        boolean allowed = Waters.cached(body.level(), cacheKey, 20, () -> WatersKeys.boatToiletAllowed(adult, onBrim,
                (adult || onBrim) && outward(body, hat, kind) != null,
                !adult && !onBrim && brimHop(body, hat, kind) != null));
        if (!allowed) return;
        double want = AquaticGoal.num("toilet_want", 40) + Math.max(0, pressure - from) * AquaticGoal.num("toilet_slope", 2);
        var desire = Desire.of(AquaticGoal.DOMAIN, "boat_toilet", want,
                () -> List.of(hat.getUUID(), Objects.requireNonNullElse(PlayAboard.place(body, hat), "none"),
                        loosened ? ToiletNeeds.Kind.STOOL : Objects.requireNonNullElse(body.life().leadingToiletNeed(), kind), loosened),
                () -> String.format(Locale.ROOT, "%s=%.0f place=%s%s", kind, pressure, place, loosened ? " loosened=true" : ""),
                () -> new BoatToilet(body, hat, kind, onRelieved));
        out.add(desire);
    }

    /** A young of {@code parent} is visibly out on the brim of {@code hat} turning or straining over the rim (never reads its Drive). */
    static boolean overboard(YukkuriEntity parent, PlacedHatEntity hat) {
        return AquaticLife.riders(parent, hat).stream().anyMatch(y -> {
            var action = y.motor().current();
            return action != null && "brim".equals(PlayAboard.place(y, hat))
                    && (Behaviors.BOAT_TOILET.equals(action.pose().clip()) || "toilet_turn".equals(action.id()));
        });
    }

    @Override public String id() { return "boat_toilet"; }
    @Override public long deadline() { return started + (long) AquaticGoal.num("toilet_deadline", 600); }
    @Override public boolean satisfied() { return finished && relieved && (body.family().adult() || stayedOnBrim || "cabin".equals(PlayAboard.place(body, hat))); }
    @Override public List<Method> methods() { return List.of(Plan.of(id(), this::derive)); }

    private List<Supplier<Step>> derive() {
        var place = PlayAboard.place(body, hat);
        if (strained || place == null || "head".equals(place)) return null;
        if ("cabin".equals(place) && !body.family().adult()) {
            hop = brimHop();
            if (hop == null) {
                GameplayLog.limited(body, "aquatic", "toilet_hop:none", 200, "boat_toilet refused hat={} reason=no_brim_place_in_hop_reach", hat.getUUID());
                return null;
            }
            return List.of(this::up, this::turn, this::strain, this::back);
        }
        return List.of(this::turn, this::strain, this::back);
    }

    /** A brim place with open water beyond it that its own hop out of the hollow reaches. */
    private HostMove brimHop() {
        return brimHop(body, hat, body.life().urinating() ? ToiletNeeds.Kind.URINE : ToiletNeeds.Kind.STOOL);
    }

    private static HostMove brimHop(YukkuriEntity body, PlacedHatEntity hat, ToiletNeeds.Kind kind) {
        return HostMove.firstHop(body, hat.places(body, SeatTarget.Kind.BRIM, Integer.MAX_VALUE).stream().filter(place -> {
            var level = levelDir(hat, place);
            return level != null && open(hat, level) && plan(body, hat, level, releaseYaw(kind, level), kind) != null;
        }).toList());
    }

    private static Vec3 levelDir(PlacedHatEntity hat, SeatTarget place) {
        var away = place.world().subtract(hat.position()).multiply(1, 0, 1);
        return away.lengthSqr() < 1e-8 ? null : away.normalize();
    }

    private Step up() { return "cabin".equals(PlayAboard.place(body, hat)) ? new Step.Do(hop.action()) : null; }

    /** Rear to open water: the owner in the hollow takes the water side she turns least to; a young on the brim looks in from where it stands. */
    private Step turn() {
        out = outward();
        if (out == null) {
            GameplayLog.limited(body, "aquatic", "toilet_water:none", 200, "boat_toilet refused hat={} reason=no_open_water_throw_beyond_rim", hat.getUUID());
            return null;
        }
        float yaw = releaseYaw(out);
        if (Math.abs(Mth.wrapDegrees(yaw - body.yBodyRot)) <= Face.FACE_ARRIVED) return null;
        GameplayLog.event(body, "aquatic", "boat_toilet turn hat={} place={} rear_out={} yaw={}", hat.getUUID(), PlayAboard.place(body, hat),
                GameplayLog.at(out), Math.round(yaw));
        // The hollow admits a real turn; the brim ring does not, so the young turns by the motor's own writer at its own rate.
        return "brim".equals(PlayAboard.place(body, hat)) ? new Step.Do(new Await(() -> turned(yaw), TURN_DEADLINE, Behaviors.HAT_CRADLE, "toilet_turn"))
                : new Step.Do(new Face(yaw));
    }

    private boolean turned(float yaw) {
        double left = Mth.wrapDegrees(yaw - body.yBodyRot);
        if (Math.abs(left) <= Face.FACE_ARRIVED) return true;
        Motor.face(body, body.yBodyRot + (float) Math.copySign(Math.min(Math.abs(left), BodyAbility.of(body).turnRate()), left));
        return false;
    }

    /** The straining clip releases its selected load at the drop tick if the outboard route is still open. */
    private Step strain() {
        if (out == null) return null;
        strained = true;
        int[] tick = {0};
        int length = ToiletContact.ticks(body, Behaviors.BOAT_TOILET);
        return new Step.Do(new Await(() -> {
            if (++tick[0] == ToiletContact.DROP_TICKS) relieved = drop();
            if (tick[0] == Math.min(landTick, length)) landed();
            return finished = tick[0] >= length;
        }, length + 10, Behaviors.BOAT_TOILET));
    }

    private boolean drop() {
        var life = body.life();
        double before = life.urinating() ? life.urine() : life.bowel();
        var plan = plan(out, body.yBodyRot);
        var middle = hat.position();
        if (plan != null && life.urinating()) {
            if (before < 40 || !hat.steady() || PlayAboard.place(body, hat) == null || !open(out)) return false;
            float amount = life.dischargeUrine(life.urine());
            life.relievedUrine();
            var path = Ballistic.itemPath(new Vec(plan.push().x, plan.push().y, plan.push().z), plan.lands().y - plan.release().at().y);
            for (int i = 1; i < path.size(); i++) {
                var a = path.get(i - 1);
                var b = path.get(i);
                var at = plan.release().at();
                ToiletContact.stream(body, at.add(a.x(), a.y(), a.z()), at.add(b.x(), b.y(), b.z()), amount / (path.size() - 1));
            }
            life.personality().relieveFear();
            Performances.play(body, "joy.toilet_relief", Facts.of("toilet_done_boat"));
            GameplayLog.event(body, "needs", "relieved source=boat kind=URINE pressure={} -> {} lands={}", before, life.urine(), plan.lands());
            return true;
        }
        if (plan != null && (!hat.steady() || PlayAboard.place(body, hat) == null || !open(out))) {
            GameplayLog.event(body, "aquatic", "boat_toilet refused hat={} place={} reason=not_open_or_steady bladder={}",
                    hat.getUUID(), PlayAboard.place(body, hat), Math.round(before));
            return false;
        }
        stool = plan == null ? null : body.life().relieveOutboard(plan.release().at(), plan.push());
        if (stool == null) {
            GameplayLog.event(body, "aquatic", "boat_toilet refused hat={} place={} reason={} bladder={}", hat.getUUID(), PlayAboard.place(body, hat),
                    plan == null ? "no_throw_beyond_rim" : "not_released", Math.round(before));
            return false;
        }
        var at = plan.release().at();
        landTick = ToiletContact.DROP_TICKS + plan.ticks() + 1;
        onRelieved.run();
        GameplayLog.event(body, "aquatic", "boat_toilet dropped hat={} place={} at={} release_distance={} push={} lands={} land_distance={} air_ticks={} bladder={} -> {}",
                hat.getUUID(), PlayAboard.place(body, hat), GameplayLog.at(at), distance(at, middle),
                String.format(Locale.ROOT, "%.3f", Math.sqrt(plan.push().lengthSqr())), GameplayLog.at(plan.lands()), distance(plan.lands(), middle),
                plan.ticks(), Math.round(before), Math.round(body.life().bowel()));
        return true;
    }

    /** Where the released stool really is a tick after its planned landing (or when the clip ends): outside the rim and in the water, or not. */
    private void landed() {
        if (stool == null) return;
        GameplayLog.event(body, "aquatic", "boat_toilet stool hat={} at={} hull_distance={} in_water={} removed={}", hat.getUUID(),
                GameplayLog.at(stool.position()), distance(stool.position(), hat.position()), stool.isInWater(), stool.isRemoved());
        stool = null;
    }

    private String distance(Vec3 at, Vec3 middle) {
        return String.format(Locale.ROOT, "%.2f/%.2f", Math.hypot(at.x - middle.x, at.z - middle.z), rim());
    }

    /** One release: the stool's place and direction at the drop tick, the push it leaves with, where it comes down and after how many ticks. */
    private record Throw(ToiletContact.Release release, Vec3 push, Vec3 lands, int ticks) {}

    /**
     * The stool's way out for a rear turned to {@code out} with the body at {@code yaw}: released where the stool really is at the clip's
     * drop tick, along its own direction, with the slowest push whose vanilla item path keeps it (its half length either way) above the
     * hull's surface and brings it down on the water beyond the rim, within the open band (Ballistic.itemPush); null when no push the body
     * can give does. The choice of the rear side (outward) and the release itself (drop) both ask this.
     */
    private Throw plan(Vec3 out, float yaw) {
        return plan(body, hat, out, yaw, body.life().urinating() ? ToiletNeeds.Kind.URINE : ToiletNeeds.Kind.STOOL);
    }

    private static Throw plan(YukkuriEntity body, PlacedHatEntity hat, Vec3 out, float yaw, ToiletNeeds.Kind kind) {
        ToiletContact.Release release;
        if (kind == ToiletNeeds.Kind.URINE) {
            var relative = ToiletContact.urineOutlet(body).subtract(body.position());
            var at = body.position().add(relative.yRot((float) Math.toRadians(body.yBodyRot - yaw)));
            release = new ToiletContact.Release(at, out.add(0, .45, 0).normalize(), 0);
        } else release = ToiletContact.release(body, Behaviors.BOAT_TOILET, yaw);
        var middle = hat.position();
        double rim = rim(hat), water = HullAfloat.surface(body.level(), middle.x + out.x * rim, middle.y - 2, middle.z + out.z * rim);
        if (release == null || Double.isNaN(water)) return null;
        var at = release.at();
        double half = release.length() / 2, drop = water - at.y;
        var dir = new Vec(release.direction().x, release.direction().y, release.direction().z);
        var push = Ballistic.itemPush(dir, drop, points -> clears(hat, at, points, half, rim));
        if (push == null) return null;
        var path = Ballistic.itemPath(push, drop);
        var last = path.getLast();
        return new Throw(release, new Vec3(push.x(), push.y(), push.z()), at.add(last.x(), last.y(), last.z()), path.size() - 1);
    }

    /** The path from {@code at} (each tick's chord in quarters; a falling curve lies above its chords) clears the hull and ends on open water past the rim. */
    private static boolean clears(PlacedHatEntity hat, Vec3 at, List<Vec> points, double half, double rim) {
        for (int i = 1; i < points.size(); i++) {
            var a = points.get(i - 1);
            var b = points.get(i);
            for (int quarter = 0; quarter < 4; quarter++) {
                double q = quarter / 4.0;
                if (!aboveHull(hat, at.add(a.x() + (b.x() - a.x()) * q, a.y() + (b.y() - a.y()) * q, a.z() + (b.z() - a.z()) * q), half)) return false;
            }
        }
        var end = at.add(points.getLast().x(), points.getLast().y(), points.getLast().z());
        double reach = Math.hypot(end.x - hat.getX(), end.z - hat.getZ());
        return reach - half >= rim + LAND && reach <= rim + CLEAR;
    }

    /** A point (the stool's bottom) is above the hull's own surface across its half length either way; past the rim there is no hull. */
    private static boolean aboveHull(PlacedHatEntity hat, Vec3 world, double half) {
        var local = hat.toLocal(world);
        double scale = hat.hullScale() / HullBounds.SCALE, radius = Math.hypot(local.x, local.z) * HullBounds.UNIT, height = local.y * HullBounds.UNIT;
        for (double r : new double[]{Math.max(0, radius - half / scale), radius, radius + half / scale}) {
            double surface = HullBounds.surface(r);
            if (!Double.isNaN(surface) && height < surface) return false;
        }
        return true;
    }

    /** Back into the hollow the way it hopped out (the ordinary hop to a cabin place); the owner never left hers. */
    private Step back() {
        if (!"brim".equals(PlayAboard.place(body, hat))) return null;
        var move = HostMove.cabin(body, hat);
        if (move.possible()) {
            GameplayLog.event(body, "aquatic", "boat_toilet back hat={} place=cabin", hat.getUUID());
            return new Step.Do(move.action());
        }
        if (relieved) stayedOnBrim = true;
        GameplayLog.limited(body, "aquatic", "toilet_back:none", 200, "boat_toilet stays on brim hat={} reason={}", hat.getUUID(),
                move.refusal());
        return null;
    }

    /** The hull's outer rim (blocks) at this hat's size. */
    private double rim() { return rim(hat); }
    private static double rim(PlacedHatEntity hat) { return HullBounds.RADIUS * hat.hullScale() / HullBounds.SCALE; }

    /** The level direction from the hull's middle toward water this body's rear can face and its stool can reach, or null. */
    private Vec3 outward() {
        return outward(body, hat, body.life().urinating() ? ToiletNeeds.Kind.URINE : ToiletNeeds.Kind.STOOL);
    }

    private static Vec3 outward(YukkuriEntity body, PlacedHatEntity hat, ToiletNeeds.Kind kind) {
        if ("brim".equals(PlayAboard.place(body, hat))) {
            var away = body.position().subtract(hat.position()).multiply(1, 0, 1);
            return away.lengthSqr() < 1e-8 || !usable(body, hat, away.normalize(), kind) ? null : away.normalize();
        }
        // The owner turns least: the water sides in the order of her turn, the first whose stool clears the rim.
        return IntStream.range(0, 16).mapToObj(k -> new Vec3(Math.cos(k * Math.PI / 8), 0, Math.sin(k * Math.PI / 8)))
                .sorted(Comparator.comparingDouble(dir -> Math.abs(Mth.wrapDegrees(releaseYaw(kind, dir) - body.yBodyRot))))
                .filter(dir -> usable(body, hat, dir, kind)).findFirst().orElse(null);
    }

    /** Open water beyond the rim on that side, and a stool released with the rear turned there comes down in it. */
    private static boolean usable(YukkuriEntity body, PlacedHatEntity hat, Vec3 dir, ToiletNeeds.Kind kind) {
        return open(hat, dir) && plan(body, hat, dir, releaseYaw(kind, dir), kind) != null;
    }

    /** Water at the level of the hull's own surface just beyond the rim. */
    private boolean open(Vec3 dir) { return open(hat, dir); }
    private static boolean open(PlacedHatEntity hat, Vec3 dir) {
        return Waters.openBeyondRim(hat, dir, CLEAR);
    }

    private float releaseYaw(Vec3 dir) { return releaseYaw(body.life().urinating() ? ToiletNeeds.Kind.URINE : ToiletNeeds.Kind.STOOL, dir); }
    private static float releaseYaw(ToiletNeeds.Kind kind, Vec3 dir) { return yawToward(kind == ToiletNeeds.Kind.URINE ? dir : dir.reverse()); }

    private static float yawToward(Vec3 dir) { return (float) (Math.toDegrees(Math.atan2(dir.z, dir.x)) - 90); }

    @Override public void ended(IntentRunner.Result result) {
        if (strained) GameplayLog.event(body, "aquatic", "boat_toilet end hat={} result={} relieved={}", hat.getUUID(), result, relieved);
    }
}
