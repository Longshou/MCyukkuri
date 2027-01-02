package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.life.NestDoorway;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.BodyContact;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.Passage;
import io.github.longshou.mcyukkuri.motor.geom.YieldRule;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.WakeMath;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.ThreatReaction;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Two walking bodies whose lines cross are one encounter: decided once at first contact, stored once for both, ended by a physical
 * fact (the keeper has passed). The yielder turns round, walks to the nearest passing place behind it (never backwards) and watches
 * the keeper pass; the keeper keeps walking and only stops while the yielder is still on its line. The record claims nothing from a
 * third body: the place is re-checked when the yielder arrives and, if taken, the next station is used. The shared occupancy query
 * ({@link #standFree}) and the place search ({@link #place}) are public for other users of "somebody stands where I want to stand".
 */
public final class Encounter {
    /** First-contact gap (blocks between the boxes), how far behind a body a passing place is looked for, the station spacing. */
    static final double TRIGGER_GAP = 3.5, REACH = YieldRule.REACH, STATION = YieldRule.STATION;
    /** A detour shorter than this is a shift aside (a veer while walking on), not a yield. */
    private static final double MINOR = 1.2;

    /** Keeper stops at this gap to a yielder still on its line and goes on once it is off the line or past RELEASE (a band in distance, one stop). */
    static final double HOLD = .6, RELEASE = 2;
    /** Failure bounds (ticks): a yielder that does not move, a keeper that stopped walking or does not move; ticks a body keeps a spoken line to itself. */
    private static final int STUCK = 20, IDLE = 10, STALL = 30;
    /** The whole encounter's hard bound follows the walk: the slowest honest pace (blocks/tick, a tired body measured 0.034) over the way the yielder walks
     *  and the keeper closes, plus a turn in place per leg (ticks). A far place or a retreat is given the time it takes. */
    private static final double FLOOR_PACE = .03;
    private static final int TURN_ALLOWANCE = 40;
    private static final double ARRIVED = .05, ABANDON = 8;
    /** The reason prefix of a pair the ordinary ways could not clear: the yielder walks to a stand off the other and drops the errand it was held up on. */
    private static final String LOCKED = "locked";

    /** The way to a passing place: waypoints (the last is the stand) and their length. */
    public record Place(List<Vec3> legs, double length) {}
    private record Found(Place place, Vec3 farthest, double farthestLength) {}
    private enum Phase { NOTICE, WAKE, WALK, WATCH }

    private final YukkuriEntity keeper, yielder;
    private final YukkuriGroundNavigation keeperNav, yielderNav;
    /** Unit vector from the keeper to the yielder at the decision: the lane direction. */
    private final Vec3 axis;
    private final long start;
    private final String reason;
    private final boolean deadEnd;
    private final boolean minor;
    /** A locked pair (see {@link #settle}), where the yielder's held-up walk was going, and where the way it is a leg of ends. */
    private final boolean lock;
    private final Vec3 errand, wayEnd;
    private final int notice;
    /** A locked pair whose keeper sleeps: how the yielder wakes it (decided once, at the decision; NONE turns back as before), the session
     *  that plays it, and whether the keeper was woken (the lane is then settled by its own answer, not given up). */
    private WakeMath.Style wake = WakeMath.Style.NONE;
    private PeerWake wakeSession;
    private boolean woken;
    /** The walk speed request the yielder gives way at, and the tick after which the encounter is failed. */
    private final double pace, length;
    private long deadline;
    /** What ended it (a name for the end line). */
    private String cause = "";
    private List<Vec3> legs;
    private int leg;
    private Vec3 legFrom;
    private Phase phase = Phase.NOTICE;
    private float watchYaw;
    private boolean still = true, released;
    private boolean retreating, researched, stuck;
    private final EncounterOverlap overlaps = new EncounterOverlap();
    private long checkedAt = -1, sampleTick;
    private Vec3 samplePos;
    private int keeperIdle, holds;
    private long keeperTick;
    private Vec3 keeperAt;
    private int noticeSpeechSeq = -1;
    /** A notice this encounter showed: released when the exchange is over so the body's own state shows next. */
    private record Notice(YukkuriEntity body, String event, String face, long shownAt) {}
    private final List<Notice> notices = new ArrayList<>(2);
    /** The shortest a notice reads before the encounter's end may release it (FACE-MOTION rule 1: half a second). */
    private static final int NOTICE_READ = 10;
    /** One side's forced-wait clock and its single impatience beat; {@code waited} counts only ticks the body really stands waiting. */
    private static final class Impatience {
        final YukkuriEntity body;
        final String role;
        int waited;
        boolean played, refused;
        Impatience(YukkuriEntity body, String role) { this.body = body; this.role = role; }
        int budget() { return body.life().personality().waitingTicks(); }
        boolean due() { return waited >= WaitImpatience.triggerTick(body, budget()); }
    }
    private final Impatience yielderWait, keeperWait;

    private Encounter(YukkuriGroundNavigation keeperNav, YukkuriEntity keeper, YukkuriGroundNavigation yielderNav, YukkuriEntity yielder,
                      Vec3 axis, Found found, String reason, boolean deadEnd) {
        this.keeper = keeper; this.yielder = yielder; this.keeperNav = keeperNav; this.yielderNav = yielderNav;
        this.axis = axis; this.reason = reason; this.deadEnd = deadEnd; this.start = yielder.level().getGameTime();
        this.retreating = found.place() == null;
        this.lock = reason.startsWith(LOCKED);
        this.errand = yielderNav.errand();
        this.wayEnd = yielderNav.wayEnd();
        this.yielderWait = new Impatience(yielder, "yielder");
        this.keeperWait = new Impatience(keeper, "keeper");
        this.pace = Math.min(1.4, Math.max(1.2 + .2 * eagerness(yielder), yielderNav.requestedSpeed()));
        List<Vec3> way = retreating ? (found.farthestLength() > 0 ? List.of(found.farthest()) : List.of()) : found.place().legs();
        // A short detour is a veer on the way it was walking: aside and a little farther ahead along the lane (under 40 degrees off it), no turn
        // round, no pause. Its own next step may lead across the lane, where it would stand in the keeper's way after all.
        boolean veer = !retreating && !lock && yielderNav.heading() != null
                && found.place().length() < MINOR && found.place().legs().size() == 1;
        if (veer) {
            Vec3 stand = found.place().legs().getFirst(), ahead = stand.subtract(axis.scale(Math.max(.8, 1.25 * stand.distanceTo(yielder.position()))));
            if (free(yielder, yielder.position(), ahead, keeper)) way = List.of(ahead); else veer = false;
        }
        this.legs = way;
        this.minor = veer;
        this.notice = minor ? 0 : 2 + (int) Math.round(3 * (1 - eagerness(yielder)));
        this.length = retreating ? found.farthestLength() : found.place().length();
        this.deadline = start + budget(length);
    }

    private static long budget(double length) { return (long) Math.ceil((length + TRIGGER_GAP + 1.5) / FLOOR_PACE) + 3 * TURN_ALLOWANCE; }

    // ---------------------------------------------------------------------------------------------------------- shared queries

    /** A stand a body can be at: supported floor reachable by a clear step from {@code from}, no block in the way, no other living body in it. */
    public static boolean standFree(YukkuriEntity body, Vec3 from, Vec3 stand) {
        return SurfaceApproach.clearLastStep(body, from, stand) && body.level().noCollision(body, box(body, stand)) && !occupied(body, stand);
    }

    public static boolean standFree(YukkuriEntity body, Vec3 stand) { return body.onGround() && standFree(body, body.position(), stand); }

    /** A free stand to give {@code other} its way at that keeps off any person standing by and avoids stepping into a placed hat. */
    private static boolean free(YukkuriEntity body, Vec3 from, Vec3 stand, Entity other) {
        return standFree(body, from, stand) && !YukkuriGroundNavigation.crowds(body, stand, other) && !intoPlacedHat(body, from, stand);
    }

    /** True when stepping from {@code from} to {@code stand} moves {@code body} deeper into a placed hat's walking footprint. */
    private static boolean intoPlacedHat(YukkuriEntity body, Vec3 from, Vec3 stand) {
        double foot = Occupancy.foot(body.getBbWidth());
        var area = body.getBoundingBox().move(stand.subtract(body.position())).inflate(foot + .2);
        for (var hat : body.level().getEntitiesOfClass(PlacedHatEntity.class, area, h -> h.isAlive() && h.blocksWalking(stand.y))) {
            var box = YukkuriGroundNavigation.footprint(hat).box();
            double to = box.gap(stand.x, stand.z);
            if (to < foot && to < box.gap(from.x, from.z)) return true;
        }
        return false;
    }

    /** Another living body (not a rider, the mount or one on its way aside for it) stands where {@code body} would stand at {@code stand}. */
    public static boolean occupied(YukkuriEntity body, Vec3 stand) {
        return !body.level().getEntitiesOfClass(LivingEntity.class, box(body, stand), other -> other != body && other.isAlive()
                && !other.isSpectator() && !body.hasPassenger(other) && body.getVehicle() != other
                && !(other instanceof YukkuriEntity y && y.directNavigation() instanceof YukkuriGroundNavigation way && way.makingRoomFor(body))).isEmpty();
    }

    /** Entity ids of living bodies currently overlapping {@code stand} (for {@code WorldSignature} blocker sets). */
    public static Set<Integer> occupantIds(YukkuriEntity body, Vec3 stand) {
        if (stand == null) return Set.of();
        var ids = new LinkedHashSet<Integer>();
        for (var other : body.level().getEntitiesOfClass(LivingEntity.class, box(body, stand), other -> other != body && other.isAlive()
                && !other.isSpectator() && !body.hasPassenger(other) && body.getVehicle() != other)) ids.add(other.getId());
        return ids;
    }

    /** True when {@code actor} is carrying out a task and {@code other} is its own dependent young. */
    public static boolean parentOnErrand(YukkuriEntity actor, YukkuriEntity other) {
        return actor != other && !other.family().adult() && actor.family().caresFor(other)
                && (actor.family().active() || actor.motor().current() != null || actor.family().laboring());
    }

    /** True when {@code other} can yield its stand to {@code actor} (either already stepping aside or its own young making way). */
    public static boolean givesWayTo(YukkuriEntity actor, YukkuriEntity other) {
        return other.motor().stepsAside() || parentOnErrand(actor, other) && other.onGround() && canYield(other)
                && !other.life().isSleeping() && !other.isCommandPlaying() && !other.pairedContact();
    }

    /** True when a body that does not give way to {@code body} already occupies {@code stand}. */
    public static boolean blockingStand(YukkuriEntity body, Vec3 stand) {
        if (stand == null) return false;
        return !body.level().getEntitiesOfClass(LivingEntity.class, box(body, stand), other -> other != body && other.isAlive()
                && !other.isSpectator() && !body.hasPassenger(other) && body.getVehicle() != other
                && !(other instanceof YukkuriEntity peer && givesWayTo(body, peer))).isEmpty();
    }

    /** Entity ids of other living bodies overlapping {@code body}, riding {@code host} or standing beside it (for {@code WorldSignature}). */
    public static Set<Integer> hostBlockers(YukkuriEntity body, Entity host) {
        var ids = new LinkedHashSet<>(occupantIds(body, body.position()));
        if (host != null) {
            for (var p : host.getPassengers()) if (p != body && p.isAlive()) ids.add(p.getId());
            for (var other : host.level().getEntitiesOfClass(LivingEntity.class, host.getBoundingBox().inflate(1.5),
                    e -> e != body && e != host && e.isAlive() && !e.isSpectator())) ids.add(other.getId());
        }
        return ids;
    }

    /** First standing yukkuri occupying {@code stand}, or null if none. */
    public static YukkuriEntity standingOccupant(YukkuriEntity body, Vec3 stand) {
        if (stand == null) return null;
        for (var other : body.level().getEntitiesOfClass(YukkuriEntity.class, box(body, stand), other -> other != body && other.isAlive()
                && !body.hasPassenger(other) && body.getVehicle() != other)) return other;
        return null;
    }

    private static AABB box(YukkuriEntity body, Vec3 stand) { return body.getBoundingBox().move(stand.subtract(body.position())); }

    /**
     * The nearest stand where {@code body} leaves {@code other} its way, looking back from where it stands along {@code away} (a unit
     * horizontal vector pointing away from {@code other}) up to {@link #REACH} blocks; the station-0 sidestep is the first candidate.
     * A body walks the {@link Place#legs()} in order. Its way is the line it stands on and the step it is taking: short of a narrow
     * opening the two lie apart, and a stand clear of the first alone blocked the opening. With nothing clear of both, its line counts.
     */
    private static Found search(YukkuriEntity body, Vec3 away, YukkuriEntity other) {
        Vec3 perp = new Vec3(-away.z, 0, away.x), at = other.position();
        double half = Passage.halfWidth(other, perp);
        if (other.directNavigation() instanceof YukkuriGroundNavigation nav && nav.aimed() != null) {
            var step = nav.aimed();
            var found = search(body, away, other, at.lerp(step, .5), half + Math.abs(step.subtract(at).dot(perp)) * .5, REACH);
            if (found.place() != null) return found;
        }
        return search(body, away, other, at, half, REACH);
    }

    /** A level place when there is one, else one a step down or up: a ledge or a trench has no level way out, and the body walks the step. */
    private static Found search(YukkuriEntity body, Vec3 away, Entity other, Vec3 otherAt, double otherHalf, double reach) {
        var level = search(body, away, other, otherAt, otherHalf, reach, false);
        if (level.place() != null) return level;
        var stepped = search(body, away, other, otherAt, otherHalf, reach, true);
        return stepped.place() != null ? stepped : level;
    }

    private static Found search(YukkuriEntity body, Vec3 away, Entity other, Vec3 otherAt, double otherHalf, double reach, boolean steps) {
        Vec3 side = new Vec3(-away.z, 0, away.x);
        if (body.position().subtract(otherAt).multiply(1, 0, 1).dot(side) < 0) side = side.reverse();
        double width = Passage.halfWidth(body, side) + otherHalf, margin = margin(body);
        Vec3 previous = body.position(), farthest = previous;
        double reached = 0;
        for (double s = 0; s <= reach; s += STATION) {
            Vec3 at = body.position().add(away.scale(s));
            if (s > 0) {
                var next = footing(body, previous, at, other, steps);
                if (next == null) {
                    // Astride a step's edge no stand holds the whole body: the next stand may lie a body's width on.
                    if (steps && s * s <= previous.subtract(body.position()).horizontalDistanceSqr() + Mth.square(body.getBbWidth() + STATION)) continue;
                    break;
                }
                at = next; previous = at; farthest = at; reached = s;
            }
            Vec3 station = at;
            Vec3 aside = Passage.aside(station, station.subtract(otherAt).multiply(1, 0, 1), side, width, margin,
                    to -> footing(body, station, to, other, steps) != null);
            if (aside != null) {
                Vec3 stand = footing(body, station, aside, other, steps);
                var legs = new ArrayList<Vec3>();
                if (s > 0) legs.add(station);
                legs.add(stand);
                return new Found(new Place(List.copyOf(legs), s + station.distanceTo(stand)), farthest, reached);
            }
        }
        return new Found(null, farthest, reached);
    }

    /** The stand at {@code at} reached from {@code from}: level, else with {@code steps} the floor a step below or above; null when none is free. */
    private static Vec3 footing(YukkuriEntity body, Vec3 from, Vec3 at, Entity other, boolean steps) {
        Vec3 level = new Vec3(at.x, from.y, at.z);
        if (free(body, from, level, other)) return level;
        if (!steps) return null;
        for (int step : new int[]{-1, 1}) {
            var top = SurfaceApproach.top(body.level(), body, body.getBbWidth(), level.add(0, step, 0));
            if (top != null && free(body, from, top, other)) return top;
        }
        return null;
    }

    /**
     * The way off the line {@code other} takes along {@code heading} (a unit vector) for an idle {@code body} on it: a step aside, else,
     * when it may go {@code on} ahead of the other, to the nearest stand beside the lane. A lane with none it follows as far as it leads,
     * at most until it is clear of where it stood (a bank spit, the end of a hollow). Empty when there is nowhere to go.
     */
    static List<Vec3> offLine(YukkuriEntity body, Vec3 heading, Entity other, boolean on) {
        var found = search(body, heading, other, other.position(), Passage.halfWidth(other, new Vec3(-heading.z, 0, heading.x)), 0);
        if (found.place() == null && on) {
            Vec3 lane = axis(heading);
            found = search(body, lane, other, other.position(), Passage.halfWidth(other, new Vec3(-lane.z, 0, lane.x)), REACH);
            double onward = Math.min(found.farthestLength(), Passage.halfWidth(body, lane) + Passage.halfWidth(other, lane) + Passage.MARGIN);
            if (found.place() == null && onward > 0) return List.of(body.position().add(lane.scale(onward)));
        }
        return found.place() == null ? List.of() : found.place().legs();
    }

    /** The grid axis a direction mostly points along: a lane is straight, and a few hundredths of drift would put the first station in its wall. */
    private static Vec3 axis(Vec3 d) {
        return Math.abs(d.x) >= Math.abs(d.z) ? new Vec3(Math.signum(d.x), 0, 0) : new Vec3(0, 0, Math.signum(d.z));
    }

    // ------------------------------------------------------------------------------------------------------------- the decision

    /** Positive: {@code a} keeps its line against {@code b} (heavier, carrying a child, more urgent, bolder, surer of itself). */
    static double score(YukkuriEntity a, YukkuriEntity b) {
        return YieldRule.score(BodyContact.mass(a), BodyContact.mass(b), BodyAbility.carrying(a) < 1, BodyAbility.carrying(b) < 1, urgency(a), urgency(b),
                a.life().personality().boldness(), b.life().personality().boldness(),
                SocialDisposition.confidence(SocialDisposition.selfEsteem(a)), SocialDisposition.confidence(SocialDisposition.selfEsteem(b)));
    }

    private static double urgency(YukkuriEntity body) { return (body.isPanicking() ? 1 : 0) + (body.life().nutrition() < 30 ? .5 : 0); }

    /** How readily a body gives way: timid and unsure of itself yield sooner and with more of a start. */
    static double eagerness(YukkuriEntity body) {
        return ((100 - body.life().personality().boldness()) / 100.0 + 1 - SocialDisposition.confidence(SocialDisposition.selfEsteem(body))) / 2;
    }

    /** The room (blocks) a body leaves beyond both boxes when it steps aside, at most. */
    static double margin(YukkuriEntity body) { return Passage.MARGIN + .4 * eagerness(body); }

    /** Awake, on its feet and free to walk: what a body must be to give way at all. */
    private static boolean able(YukkuriEntity body) {
        return body.isAlive() && !body.isNoAi() && !body.isPassenger() && body.onGround() && !body.life().isSleeping() && !body.isCommandPlaying()
                && !body.pairedContact() && body.directNavigation() instanceof YukkuriGroundNavigation;
    }

    /** Able, and not at a nest's doorway (those keep their own queue rules). */
    private static boolean mobile(YukkuriEntity body) {
        return able(body) && NestDoorway.at(body, body.position()) == null && NestDoorway.doorstep(body) == null;
    }

    /** A body in a bound flight carry is not its own to turn aside (as with FRIGHT at {@code YukkuriEntity}); it waits or keeps as before. */
    static boolean canYield(YukkuriEntity body) { return !body.isLeashed() && !body.isPanicking() && !body.family().carry().bound(); }

    /** A fighter closes on its opponent for contact. It can still pass any other walker. */
    private static boolean opponents(YukkuriEntity a, YukkuriEntity b) {
        return b.getUUID().equals(a.fightingOpponent()) || a.getUUID().equals(b.fightingOpponent());
    }

    /** Looks for oncoming bodies round a walker; the first whose line crosses starts an encounter (or makes the walker wait for one running). */
    static void scan(YukkuriGroundNavigation nav, YukkuriEntity me, List<Entity> near) {
        if (nav.encounter != null || !nav.walking() || !mobile(me)) return;
        for (var e : near) if (e instanceof YukkuriEntity other && consider(nav, me, other)) return;
    }

    /** True when {@code a} met {@code b} head-on (an encounter began, or one of {@code b}'s is running and {@code a} waits for it). */
    static boolean consider(YukkuriGroundNavigation an, YukkuriEntity a, YukkuriEntity b) {
        if (a == b || !b.isAlive() || an.encounter != null || !mobile(a) || !mobile(b) || a.careApproach().cooperatingWith(b)
                || !(b.directNavigation() instanceof YukkuriGroundNavigation bn)) return false;
        if (a.groupInteraction().meeting(b) || opponents(a, b) || a.family().comingTogether(b) || an.walksTo(b) || bn.walksTo(a)) return false;
        Vec3 ha = an.heading(), hb = bn.heading();
        if (ha == null || hb == null || ha.dot(hb) > -.5 || Math.abs(a.getY() - b.getY()) >= 1) return false;
        Vec3 d = b.position().subtract(a.position()).multiply(1, 0, 1), closing = ha.subtract(hb);
        // The lane axis is the way the two close on each other (not the offset between them: side by side that would be the wrong axis).
        Vec3 u = axis(closing), perp = new Vec3(-u.z, 0, u.x);
        double gap = d.dot(u) - Passage.halfWidth(a, u) - Passage.halfWidth(b, u);
        boolean crossing = d.dot(ha) > 0 && d.dot(hb) < 0 && d.dot(u) > 0 && gap <= TRIGGER_GAP
                && Math.abs(d.dot(perp)) < Passage.halfWidth(a, perp) + Passage.halfWidth(b, perp) + Passage.MARGIN;
        // A pair whose encounter failed is left to the ordinary blocker rules until their lines no longer cross.
        if (!crossing) { if (an.shunned == b) an.shunned = null; if (bn.shunned == a) bn.shunned = null; return false; }
        if (an.shunned == b || bn.shunned == a) return false;
        if (bn.encounter != null) {
            // b is passing someone: when it is the keeper nobody stops it, so this body gives way to it; when it is the yielder this body waits for it to settle.
            if (bn.encounter.keeper != b) { if (parentOnErrand(a, b)) return false; an.waitFor(b); return true; }
            if (!canYield(a)) return false;
            var found = search(a, u.reverse(), b);
            new Encounter(bn, b, an, a, u.reverse(), found, "busy_keeper", true).open(cost(found), 0, gap);
            return true;
        }
        if (!bn.walking()) return false;
        // Opposite approaches end at the single portion between them. Neither body is trying to pass the other.
        var food = a.life().foodAhead(ha);
        if (food != null && food.getItem().getCount() == 1 && Senses.sees(a, b) && Senses.sees(b, a)
                && food == b.life().foodAhead(hb)
                && food.position().subtract(a.position()).multiply(1, 0, 1).dot(food.position().subtract(b.position())) < 0) return false;
        boolean ay = canYield(a) && !parentOnErrand(a, b), by = canYield(b) && !parentOnErrand(b, a);
        if (!ay && !by) return false;
        Found fa = ay ? search(a, u.reverse(), b) : null;
        Found fb = by ? search(b, u, a) : null;
        double ca = ay ? YieldRule.cost(cost(fa), score(a, b)) : Double.POSITIVE_INFINITY, cb = by ? YieldRule.cost(cost(fb), score(b, a)) : Double.POSITIVE_INFINITY;
        boolean tie = YieldRule.tie(ca, cb), aYields = YieldRule.aYields(ca, cb, a.getId(), b.getId());
        var found = aYields ? fa : fb;
        var keeper = aYields ? b : a;
        var yielder = aYields ? a : b;
        var other = aYields ? fb : fa;
        String reason = found.place() == null ? "no_place" : tie ? "tie"
                : other == null || other.place() == null || found.place().length() <= other.place().length() ? "nearer_place" : "stronger";
        var e = new Encounter(aYields ? bn : an, keeper, aYields ? an : bn, yielder, aYields ? u.reverse() : u, found, reason, false);
        e.open(aYields ? ca : cb, aYields ? cb : ca, gap);
        return true;
    }

    /**
     * The ordinary ways round a body that holds {@code a} up are spent (plan round it, ask it to step aside): one of the two goes
     * elsewhere for now. A body that keeps its place (asleep, busy, standing at its stand) never moves for the other; a body walking
     * itself and held up in turn may. The one that can yield, or of two the cheaper by the same rule as {@link #consider}, turns round,
     * walks to the nearest stand clear of the other (none: it stays where it is) and drops the walk it was held up on, which is not
     * made again against that body in that place until something changed. One that has stepped aside for {@code a} and comes back to its
     * stand before {@code a} is by has a's way to leave free, whatever that costs it. True when it was decided; false leaves the ordinary
     * wait (the other is stepping aside or in an encounter or at a nest doorway, the walk is about the other, or neither can give way).
     */
    static boolean settle(YukkuriGroundNavigation an, YukkuriEntity a, YukkuriEntity b) {
        if (a == b || !b.isAlive() || an.encounter != null || !mobile(a) || a.careApproach().cooperatingWith(b) || parentOnErrand(a, b)
                || NestDoorway.at(b, b.position()) != null || NestDoorway.doorstep(b) != null
                || !(b.directNavigation() instanceof YukkuriGroundNavigation bn) || bn.encounter != null
                || a.groupInteraction().meeting(b) || opponents(a, b) || a.family().comingTogether(b) || an.walksTo(b) || bn.walksTo(a) || bn.makingRoomFor(a)
                || bn.gaveUpWithin(YukkuriGroundNavigation.GAVE_UP_REST)) return false;
        boolean ay = canYield(a), by = able(b) && canYield(b) && bn.walking();
        if (!ay && !by) return false;
        Vec3 u = away(an, a, b);
        Found fa = ay ? search(a, u, b) : null;
        Found fb = by ? search(b, u.reverse(), a) : null;
        double ca = ay ? YieldRule.cost(cost(fa), score(a, b)) : Double.POSITIVE_INFINITY, cb = by ? YieldRule.cost(cost(fb), score(b, a)) : Double.POSITIVE_INFINITY;
        boolean parentKeeper = by && parentOnErrand(b, a);
        boolean owes = by && !parentKeeper && bn.madeRoomFor(a);
        boolean aYields = parentKeeper && ay || !owes && YieldRule.aYields(ay, by, ca, cb, a.getId(), b.getId());
        var keeper = aYields ? b : a;
        var yielder = aYields ? a : b;
        var found = aYields ? fa : fb;
        String why = parentKeeper && ay ? "parent" : owes ? "made_room" : !(ay && by) ? "stays" : found.place() == null ? "no_place" : YieldRule.tie(ca, cb) ? "tie" : "cheaper";
        // No stand in reach: it stays where it is and only drops the walk (a retreat to the farthest clear station is for a body being passed).
        if (found.place() == null) found = new Found(null, yielder.position(), 0);
        double gap = a.position().subtract(b.position()).multiply(1, 0, 1).length() - Passage.halfWidth(a, u) - Passage.halfWidth(b, u);
        new Encounter(aYields ? bn : an, keeper, aYields ? an : bn, yielder, aYields ? u : u.reverse(), found, LOCKED + "_" + why, true)
                .open(aYields ? ca : cb, aYields ? cb : ca, gap);
        return true;
    }

    /** The way {@code from} retreats off {@code other}: the {@link #axis} they are mostly apart along, or against its heading when they stand on one another. */
    private static Vec3 away(YukkuriGroundNavigation nav, YukkuriEntity from, YukkuriEntity other) {
        Vec3 d = from.position().subtract(other.position()).multiply(1, 0, 1), heading = nav.heading();
        if (d.lengthSqr() <= 1e-4) d = heading == null ? new Vec3(1, 0, 0) : heading.reverse();
        return axis(d);
    }

    /** The walk's cost: its length, or with no place the way back's: open (clear to the search's end) or a known dead end (a wall short of it, costs most). */
    private static double cost(Found found) {
        return YieldRule.walkCost(found.place() != null, found.place() == null ? 0 : found.place().length(), found.farthestLength());
    }

    private void open(double yielderCost, double keeperCost, double gap) {
        yielderNav.encounter = this;
        // A keeper already passing someone keeps that encounter and its wait; this one only adds a yielder.
        if (keeperNav.encounter == null) { keeperNav.encounter = this; keeperNav.waitFor(yielder); }
        GameplayLog.event(yielder, "move", "encounter begin keeper=#{} yielder=#{} place={} cost=({},{}) reason={} minor={} legs={} gap={} len={}",
                keeper.getId(), yielder.getId(), retreating ? "none" : GameplayLog.at(legs.getLast()), format(yielderCost), format(keeperCost), reason, minor, legs.size(), format(gap), format(length));
        if (minor) {
            if (comfortable(yielder))
                beat(yielder, yielderNav, "yielder", "shift_aside", eagerness(yielder) > .5 ? "confused_small" : "neutral", "", FaceRules.Tier.SHORT, null);
        } else if (lock) {
            // A locked pair's keeper is blocking the lane (asleep, eating or standing): complain about the blocked way instead of yielding a pass.
            // The way to wake a sleeper is chosen before the notice, so the notice already fits it: a gentle waker complains mildly (plain
            // style, task face) instead of scolding and then bowing; the choice is remembered and logged once whatever it is.
            boolean asleep = keeper.life().isSleeping();
            if (asleep && !yielderNav.triedWakeRecently(keeper)) {
                wake = PeerWake.choose(yielder, keeper);
                yielderNav.triedWake(keeper);
            }
            // The notice already wears the face the wake goes on in (a gentle wake opens smiling into its bow with no 0.35 s pursed lag,
            // a rough wake opens angry into its shout), and a body about to speak its wake line does not flash a 3-tick blocked-lane line first.
            boolean gentle = wake == WakeMath.Style.GENTLE, rough = wake == WakeMath.Style.ROUGH;
            String style = gentle ? "plain" : yielder.speechStyle();
            // Stepping aside is a small thing: a timid yielder looks uneasy, never startled (rule 2: mild notices, no onset face).
            String face = gentle ? "closed_smile" : rough ? "angry" : style.equals("timid") ? "confused_small" : style.equals("proud") ? "down_angry" : asleep ? "confused_small" : "pursed";
            String line = gentle || rough ? "" : asleep ? "lane_blocked_sleep" : "lane_blocked";
            if (comfortable(yielder))
                beat(yielder, yielderNav, "yielder", "yield_notice", face, line, FaceRules.Tier.MEDIUM, gentle ? "plain" : null);
        } else {
            // The line and its face take the speaker's own style: a meek body apologises (a mild uneasy look), a prideful one goes
            // smug and a plain one stays plain. Stepping aside is a small thing: no startle and no work face (G3, E3). A body in
            // distress keeps its own face through the pass, spoken or silent.
            String style = yielder.speechStyle();
            String yielderFace = style.equals("timid") ? "confused_small" : style.equals("proud") ? "smug" : "neutral";
            // A parent and its young let each other by without a word: these lines are manners among others.
            if (yielder.family().caresFor(keeper) || keeper.family().caresFor(yielder)) return;
            if (comfortable(yielder) && Senses.sees(yielder, keeper))
                beat(yielder, yielderNav, "yielder", "yield_notice", yielderFace, "yield_way", FaceRules.Tier.MEDIUM, null);
            if (keeper.life().personality().boldness() >= 60 && comfortable(keeper) && Senses.sees(keeper, yielder)) {
                String keeperFace = "closed_smile";
                if (keeper.speechStyleOrder().contains("proud")) keeperFace = "smug";
                beat(keeper, keeperNav, "keeper", "keep_notice", keeperFace, "yield_pass", FaceRules.Tier.SHORT, null);
            }
        }
    }

    /** A walker free of fright, grief, pain, chill or other distress keeps its own face and voice through a routine pass. */
    private static boolean comfortable(YukkuriEntity body) {
        var feeling = body.mind().feeling();
        return !body.isPanicking() && !body.fleeing() && !body.isOnFire()
                && body.status().reactions().threat().stage() == ThreatReaction.Stage.NONE
                && !body.mind().nonYukkuri() && !body.mind().leaking()
                && !body.body().dying() && !body.body().weak() && body.aftermathDrain() == 0 && !body.malnourished()
                && body.life().weakness() < YukkuriLife.WEAKNESS_WARNING
                && !body.body().condition().needsPainExpression()
                && body.life().spicyTicks() == 0 && !body.life().temperature().shivering()
                && !body.waterDistress().active() && !body.strongMoment()
                && (feeling.kind() == null || feeling.kind() == EmotionCourse.Kind.JOY)
                && !body.hasReaction() && !body.faceHeld();
    }

    private static String format(double value) { return Double.isInfinite(value) ? "inf" : String.format(Locale.ROOT, "%.2f", value); }

    /** One visible beat: the face, and its line when the speaker's own gap after its last line allows (a busy street does not repeat it). */
    private void beat(YukkuriEntity body, YukkuriGroundNavigation nav, String role, String name, String face, String line, FaceRules.Tier tier, String style) {
        int before = body.speechSequence();
        boolean speak = !line.isEmpty() && body.quiet();
        boolean shown = body.showReaction(face, speak ? line : "", tier, null, style);
        if (shown) notices.add(new Notice(body, speak ? line : "", face, body.level().getGameTime()));
        GameplayLog.event(body, "move", "encounter beat role={} beat={} face={} line={} keeper=#{} yielder=#{}",
                role, name, shown ? face : "none", shown && speak ? line : "none", keeper.getId(), yielder.getId());
        if (!shown) return;
        if (name.equals("yield_notice") && body.speechSequence() != before) noticeSpeechSeq = body.speechSequence();
        body.beat(name, speak ? line : "", "reason=" + reason);
    }

    /** Drop only a notice still showing. A fight cuts it short even before the usual reading time. */
    private void releaseNotices(long now) {
        for (var notice : notices)
            if ((cause.equals("fight") || now - notice.shownAt() >= NOTICE_READ) && notice.body().reactingTo(notice.event())
                    && notice.body().presentedFace().equals(notice.face())) notice.body().cancelReaction();
        notices.clear();
    }

    /**
     * Forced-wait impatience beat (shared with {@code PlayLife}): each side's clock counts only the ticks it really waits (the yielder
     * standing in {@link Phase#WATCH}, the keeper held). The beat plays once; a refusal (a longer hold, a bound clip, the speech gap)
     * is retried every tick, so it plays as soon as the hold ends, and is logged as dropped if the encounter ends first.
     */
    private void tickImpatience() {
        if (minor || lock) return;
        if (phase == Phase.WATCH) tickWait(yielderWait);
        if (keeperNav.holding()) tickWait(keeperWait);
    }

    private void tickWait(Impatience side) {
        side.waited++;
        if (side.played || !side.due()) return;
        if (!side.body.quiet()) {
            // Once the yielder's own opening yield_notice line has finished and rested briefly (>= 20 ticks), do not let its tail gap drop wait_impatient.
            long now = side.body.level().getGameTime();
            if (side.body == yielder && noticeSpeechSeq >= 0 && side.body.speechSequence() == noticeSpeechSeq
                    && side.body.speechEnd() > 0 && now >= side.body.speechEnd() + 20) {
                side.body.interruptSpeech();
            } else {
                return;
            }
        }
        var beat = WaitImpatience.perform(side.body);
        if (beat == null) { side.refused = true; return; }
        side.played = true;
        // The beat's own log (choreo) names the face that settled after its lead-in, also when the encounter is over by then.
        side.body.beat("wait_impatient", beat.line());
        GameplayLog.event(side.body, "move", "encounter beat role={} beat=wait_impatient line={} keeper=#{} yielder=#{} reason={} waited={}/{}",
                side.role, beat.line(), keeper.getId(), yielder.getId(), reason, side.waited, side.budget());
    }

    private void logDropped(Impatience side) {
        if (side.played || !side.due()) return;
        GameplayLog.event(side.body, "move", "encounter beat role={} beat=wait_impatient dropped={} keeper=#{} yielder=#{} reason={} waited={}/{}",
                side.role, side.refused ? "held" : "speech_gap", keeper.getId(), yielder.getId(), reason, side.waited, side.budget());
    }

    // ----------------------------------------------------------------------------------------------------------------- the tick

    YukkuriEntity yielder() { return yielder; }
    boolean involves(YukkuriEntity body) { return keeper == body || yielder == body; }
    /** The yielder is still driven by the encounter (a veer hands it back to its own walk once it is aside). */
    boolean drives() { return !released; }
    /** The yielder is standing in place on the way (noticing, turning), not walking away or settled: the keeper must not walk into it. */
    boolean yielderStill() { return still && !released; }
    /** The yielder is still clearing the way (noticing, waking, or walking to its passing stand), not yet stopped in WATCH. */
    boolean yielderClearing() { return YieldRule.exemptFromDetour(phase == Phase.WATCH, released); }
    void holdStarted() { holds++; }

    /** Called by each of the two navigations every tick. True when {@code me} is the yielder and drove itself: its route's own step is skipped. */
    boolean tick(YukkuriGroundNavigation nav, YukkuriEntity me) {
        long now = me.level().getGameTime();
        if (checkedAt != now) {
            checkedAt = now;
            String result = verdict(now);
            if (result != null) { end(result, now); return false; }
            tickImpatience();
        }
        return me == yielder && !released && drive(now);
    }

    /** Null while it goes on, else how it ended ({@link #cause} says why). */
    private String verdict(long now) {
        if (!keeper.isAlive() || !yielder.isAlive()) return fail("aborted", "dead");
        // The pair can reach a prize or start fighting during a lane negotiation. Release it before another sidestep.
        if (keeper.groupInteraction().meeting(yielder)) { cause = "contest"; return "joined"; }
        if (opponents(keeper, yielder)) { cause = "fight"; return "joined"; }
        // Put on a leash meanwhile it follows its holder and gives way to nobody: where the two still cross, the other one is asked.
        if (yielder.isLeashed()) { cause = "leashed"; return "joined"; }
        // One of the two now walks to the other (to pick it up, feed or meet it): they no longer pass, and waiting would keep them apart.
        if (keeperNav.walksTo(yielder) || yielderNav.walksTo(keeper)) { cause = "partner"; return "joined"; }
        if (keeper.isPassenger() || yielder.isPassenger()) return fail("aborted", "carried");
        // A locked pair's keeper is a body that keeps its place (asleep, busy): its state is no reason to stop the other leaving.
        if (yielder.life().isSleeping() || !lock && keeper.life().isSleeping()) return fail("aborted", "asleep");
        if (yielder.isCommandPlaying() || !lock && keeper.isCommandPlaying()) return fail("aborted", "command");
        if (yielder.isPanicking()) return fail("aborted", "panic");
        if (keeper.level() != yielder.level() || !lock && keeper.distanceToSqr(yielder) > ABANDON * ABANDON) return fail("aborted", "apart");
        if (lock && phase == Phase.WATCH) { cause = "placed"; return "passed"; }
        Vec3 apart = keeper.position().subtract(yielder.position()).multiply(1, 0, 1), keeps = keeperNav.heading();
        double passed = apart.dot(axis), widths = Passage.halfWidth(keeper, axis) + Passage.halfWidth(yielder, axis);
        // Passed: beyond the yielder along the lane, or heading away from it whichever way the keeper has turned.
        // (A locked keeper is not passing: the yielder's own arrival at its stand ends it.)
        if (!lock && passed > widths + Passage.MARGIN) { cause = "axis"; return "passed"; }
        if (!lock && keeps != null && apart.dot(keeps) > widths + Passage.MARGIN) { cause = "heading"; return "passed"; }
        if (!lock) {
            keeperIdle = keeperNav.walking() ? 0 : keeperIdle + 1;
            if (keeperIdle >= IDLE) {
                // A keeper that stopped for good (its goal is here) beside the yielder, clear of its line, is no longer in the way: the pass is done.
                Vec3 perp = new Vec3(-axis.z, 0, axis.x);
                if (Math.abs(apart.dot(perp)) >= Passage.halfWidth(keeper, perp) + Passage.halfWidth(yielder, perp) + Passage.MARGIN) { cause = "keeper_arrived"; return "passed"; }
                return fail("aborted", "keeper_idle");
            }
            // A keeper that walks but does not move (and is not holding for us) is not coming.
            if (keeperAt == null || now - keeperTick >= STALL) {
                if (keeperAt != null && !keeperNav.holding() && keeper.position().subtract(keeperAt).multiply(1, 0, 1).length() < .1) return fail("aborted", "keeper_stalled");
                keeperAt = keeper.position(); keeperTick = now;
            }
        }
        if (stuck) return fail("stuck", "yielder_blocked");
        if (overlaps.overlapped()) return fail("stuck", "overlap");
        return now >= deadline ? fail("timeout", "deadline") : null;
    }

    private String fail(String result, String why) { cause = why; return result; }

    private void end(String result, long now) {
        if (yielderNav.encounter == this) yielderNav.encounter = null;
        if (keeperNav.encounter == this) keeperNav.encounter = null;
        keeperNav.stopWaiting(yielder);
        // The exchange is over: a notice that has been read yields now, before any new beat (a sulk, a hand-over) or the body's
        // own state is published this tick (a weather beat queued on this very tick must not be logged with the notice's face).
        releaseNotices(now);
        if (!minor && !lock) { logDropped(yielderWait); logDropped(keeperWait); }
        // A woken keeper that gave way settles the lane itself; one that keeps its place is a blocker still, so the walk is given up as for any sleeper.
        if (lock && !result.equals("joined") && (!woken || wakeSession.keepsPlace()) && canYield(yielder)) {
            yielderNav.giveUp(wayEnd, keeper);
            // The walk it was held up on is dropped for good: the body stays at its stand and sulks.
            if (able(yielder)) sulk(yielder);
        } else if (!released) yielderNav.resumed();
        boolean shun = !result.equals("joined") && !(result.equals("passed") && (cause.equals("woken") || cause.equals("woken_kept")));
        if (shun) { keeperNav.shunned = yielder; yielderNav.shunned = keeper; }
        GameplayLog.event(yielder, "move", "encounter end keeper=#{} yielder=#{} result={} cause={} ticks={} holds={} reason={}",
                keeper.getId(), yielder.getId(), result, cause, now - start, holds, reason);
        if (result.equals("no_place") && !deadEnd) handOver();
    }

    /**
     * The walk given up for good: the body stays at its stand and complains about the blocked lane. Bold bodies flick and grumble,
     * ordinary ones sulk, and meek ones droop and look lost, all under a LONG hold. The complaint line waits out the notice's
     * gap via the shared speech clock and stays inside the sulk's hold.
     */
    private void sulk(YukkuriEntity yielder) {
        String style = yielder.speechStyle();
        // The droop clip carries only sulk, sad, shy, sleepy and confusion faces: a pursed (task) face under it was swapped for the water-gasp clip and its landing face.
        String face = style.equals("timid") ? "confused_small" : "hmph";
        YukkuriAction clip = style.equals("proud") ? YukkuriAction.MOOD_FLICK : style.equals("timid") ? YukkuriAction.DROOP : YukkuriAction.SULK;
        if (!yielder.showWithDeferredLine(clip, clip.durationTicks(), face, "lane_giveup", FaceRules.Tier.LONG, 2, style, said ->
                GameplayLog.event(yielder, "move", "encounter sulk speech tick={} beat=yield_giveup event=lane_giveup face={} holdEnd={} spoken={}",
                        said.tick() < 0 ? "none" : said.tick(), face, said.holdEnd(), said.spoken()))) return;
        yielder.beat("yield_giveup", "lane_giveup");
    }

    /** Nowhere to pass behind the yielder: the other body, whose way back is the open side, yields in one new encounter. */
    private void handOver() {
        // The one hand-over may pull a body out of a nest's doorway: the dead end is the stub its own nest sits in.
        if (!canYield(keeper) || !able(keeper) || !able(yielder)) return;
        Vec3 u = axis.reverse();
        var found = search(keeper, u, yielder);
        double gap = keeper.position().subtract(yielder.position()).multiply(1, 0, 1).dot(u) - Passage.halfWidth(keeper, u) - Passage.halfWidth(yielder, u);
        new Encounter(yielderNav, yielder, keeperNav, keeper, u, found, "dead_end", true).open(cost(found), 0, gap);
    }

    private boolean drive(long now) {
        var me = yielder;
        if (phase == Phase.NOTICE) {
            if (now - start < notice) { still = true; SurfaceApproach.haltInput(me); if (!me.activeGoalLook()) me.lookAtAddress(keeper); return true; }
            // Chosen when the encounter opened (the notice fits it); a sleeper that woke by itself since is nothing to wake.
            if (!keeper.life().isSleeping()) wake = WakeMath.Style.NONE;
            phase = wake == WakeMath.Style.NONE ? Phase.WALK : Phase.WAKE;
            if (phase == Phase.WAKE) {
                // Where the yielder was going: the sleeper, awake, gives way off that line.
                Vec3 toward = errand != null ? errand : me.position().add(axis.reverse().scale(3));
                wakeSession = new PeerWake(me, keeper, wake, toward);
                deadline += wakeSession.total() + TURN_ALLOWANCE;
            }
        }
        if (phase == Phase.WAKE) {
            still = true;
            if (wakeSession.tick(now)) return true;
            // The sleeper is awake (it answers by its own values from here) or could not be woken (the lock goes on as it always did).
            if (keeper.life().isSleeping()) phase = Phase.WALK;
            else { woken = true; cause = wakeSession.keepsPlace() ? "woken_kept" : "woken"; end("passed", now); return false; }
        }
        if (phase == Phase.WATCH) {
            if (!minor && !lock) {
                var step = overlaps.tick(keeper.getBoundingBox().intersects(yielder.getBoundingBox()), STUCK);
                if (step == EncounterOverlap.Step.RESEAT) {
                    GameplayLog.event(yielder, "move", "encounter overlap reseat keeper=#{} yielder=#{}", keeper.getId(), yielder.getId());
                    replace(now);
                    phase = Phase.WALK;
                    return true;
                }
            }
            // The head follows the keeper all the way; the body only turns as far as 90 degrees from how it arrived.
            still = false;
            SurfaceApproach.haltInput(me);
            if (!me.activeGoalLook()) me.lookAtAddress(keeper);
            float toward = SurfaceApproach.yaw(me.position(), keeper.position());
            Motor.swing(me, watchYaw + Mth.clamp(Mth.wrapDegrees(toward - watchYaw), -90, 90));
            return true;
        }
        if (leg < legs.size() && !retreating && leg == legs.size() - 1 && occupied(me, legs.getLast())) replace(now);
        if (leg >= legs.size()) {
            if (minor) {
                // On beside the lane until the two are level: back on its own way sooner it meets the keeper again where the lane narrows (a
                // doorway). With no room to go on there it waits. A goal of its own before that point is its own to reach.
                double level = me.position().subtract(keeper.position()).dot(axis) * .5;
                if (level > ARRIVED && (errand == null || me.position().subtract(errand).dot(axis) > level)) {
                    Vec3 on = me.position().subtract(axis.scale(level));
                    if (free(me, me.position(), on, keeper)) { legs = List.of(on); leg = 0; }
                    else { phase = Phase.WATCH; watchYaw = me.yBodyRot; }
                    return true;
                }
                // The veer is done: the yielder walks on by itself; the encounter stays (no second decision for the pair) until the keeper has passed.
                released = true;
                yielderNav.resumed();
                return false;
            }
            if (retreating) {
                // The farthest clear station is a new position: one more search from here is a changed condition; none left is a dead end.
                if (!researched) {
                    researched = true;
                    var found = search(me, axis, keeper);
                    if (found.place() != null) {
                        legs = found.place().legs(); leg = 0; legFrom = null; retreating = false;
                        deadline += budget(found.place().length());
                        GameplayLog.event(me, "move", "encounter place found from={} place={}", GameplayLog.at(me.position()), GameplayLog.at(legs.getLast()));
                        return true;
                    }
                }
                cause = "dead_end";
                end("no_place", now);
                return false;
            }
            phase = Phase.WATCH;
            watchYaw = me.yBodyRot;
            return true;
        }
        Vec3 target = legs.get(leg);
        if (legFrom == null) legFrom = me.position();
        // A leg is done when the body is on its end or has carried past it (a step's momentum): turning back for a few centimetres would be a backward walk.
        Vec3 left = target.subtract(me.position()).multiply(1, 0, 1);
        if (left.length() < ARRIVED || left.dot(target.subtract(legFrom).multiply(1, 0, 1)) <= 0) { leg++; legFrom = null; return true; }
        if (!me.activeGoalLook() && !me.holdingAddressLook() && left.lengthSqr() > 0.25 * 0.25) {
            if (me.getLookControl() instanceof YukkuriLookControl look) look.setIdleLookAt(target.x, me.getEyeY(), target.z);
            else me.getLookControl().setLookAt(target.x, me.getEyeY(), target.z);
        }

        still = false;
        if (samplePos == null) { samplePos = me.position(); sampleTick = now; }
        else if (now - sampleTick >= STUCK) {
            stuck = me.position().subtract(samplePos).multiply(1, 0, 1).length() < .1;
            samplePos = me.position(); sampleTick = now;
        }
        Motor.step(me, target, pace);
        return true;
    }

    /** A third body took the place before the yielder got there: the next station behind it, or the retreat when none is left. */
    private void replace(long now) {
        var me = yielder;
        var found = search(me, axis, keeper);
        GameplayLog.event(me, "move", "encounter place taken was={} next={}", GameplayLog.at(legs.getLast()), found.place() == null ? "none" : GameplayLog.at(found.place().legs().getLast()));
        leg = 0; legFrom = null;
        if (found.place() != null) { legs = found.place().legs(); deadline += budget(found.place().length()); }
        else { retreating = true; researched = false; legs = found.farthestLength() > 0 ? List.of(found.farthest()) : List.of(); deadline += budget(found.farthestLength()); }
    }
}
