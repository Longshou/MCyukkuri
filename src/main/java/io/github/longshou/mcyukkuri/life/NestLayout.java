package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.motor.geom.SeparationStep.Turn;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/** A sleeper's square body and the circle swept by its headwear when turning. */
public final class NestLayout {
    public record Place(double x, double z, float width, double reach) {
        Place at(double x, double z) { return new Place(x, z, width, reach); }
        /** The daylight between the two bodies' boxes. */
        double apart(Place other) { return Math.max(Math.abs(x-other.x),Math.abs(z-other.z))-(width+other.width)*.5; }
        public double gap(Place other) { return Math.min(apart(other), Math.hypot(x-other.x,z-other.z)-reach-other.reach); }
    }
    private NestLayout() {}

    /** How far a sleeper turns from the bed's centre toward the bed's open front (user 12-08: the two parents' faces at an obtuse
     *  angle with the young asleep between them, not face to face): 22.5 degrees, so two sleepers on opposite sides lie at
     *  180 - 2 x 22.5 = 135 degrees, the middle of the 120-150 the user's "钝角" was read as. */
    public static final double SLEEP_TURN = Math.toRadians(22.5);

    /** The way a sleeper lies in a bed: toward the bed's centre ({@code toward}, from its feet), turned toward the bed's open front
     *  ({@code front}, a unit vector) by {@link #SLEEP_TURN} but never past the front itself. Two sleepers on opposite sides then open
     *  a V toward the front with the young in its hollow; a sleeper already facing the front keeps it, one at the centre faces it.
     *  Horizontal unit vector in (x, z). */
    public static Vec sleepFacing(double towardX, double towardZ, double frontX, double frontZ) {
        double length = Math.hypot(towardX, towardZ);
        if (length < 1e-6) return new Vec(frontX, 0, frontZ);
        double x = towardX / length, z = towardZ / length;
        double cross = x * frontZ - z * frontX, between = Math.atan2(Math.abs(cross), x * frontX + z * frontZ);
        double turn = Math.signum(cross) * Math.min(SLEEP_TURN, between);
        return new Vec(x * Math.cos(turn) - z * Math.sin(turn), 0, x * Math.sin(turn) + z * Math.cos(turn));
    }

    /** Whether the empty bed's floor and the residents' turning clearance can accommodate the group. */
    public static boolean fits(NestResting.Bed bed, List<Place> bodies, double arrival, BiPredicate<Integer,Place> supported) {
        var places = new LinkedHashMap<UUID, Place>();
        for (var body : bodies) {
            int index = places.size();
            var id = new UUID(0, index);
            var place = choose(id, body, bed.levelHalf(), places,
                    p -> supported.test(index, p), false, bed.centreFirst(), arrival);
            if (place == null) return false;
            places.put(id, place);
        }
        return true;
    }

    /** Squared horizontal distance ranks active entrants. A sleeper already at its stand holds it. */
    public static final float SETTLED = -1, INACTIVE = Float.POSITIVE_INFINITY;
    public static Turn turn(float distance, float peerDistance, int order) {
        if (distance == INACTIVE) return peerDistance == INACTIVE ? Turn.ORDINARY : Turn.YIELD;
        if (distance == SETTLED || peerDistance == INACTIVE) return Turn.PASS;
        if (peerDistance == SETTLED) return Turn.AROUND;
        return distance < peerDistance || distance == peerDistance && order < 0 ? Turn.PASS : Turn.WAIT;
    }

    static Place choose(UUID id, Place body, double half, Map<UUID,Place> places, Predicate<Place> supported,
                        boolean sleeping, boolean centre, double arrival) {
        var previous=places.get(id);
        if(previous!=null) {
            var kept=body.at(previous.x,previous.z);
            if(sleeping)return free(id,kept,places,arrival) && supported.test(kept) ? kept : null;
            if ((!centre || !free(id,body,places,arrival) || !supported.test(body))
                    && free(id,kept,places,arrival) && supported.test(kept)) return kept;
        }
        return find(id,body,half,places,supported,centre,arrival);
    }

    /** Other places tried for a body held up at its bed; the nearest nearly always serves. */
    private static final int RESEAT_TRIES = 24;

    /** How a body takes another place: one that leaves every standing nest-mate a way to its own, any it can get to, or the spot it lies on. */
    public enum Fit { CONSIDERATE, SQUEEZE, HERE }

    /**
     * New places for a bed where {@code id}, now standing at {@code at}, is held up on the way to its own: it takes the nearest spot that
     * clears the bodies there now and that it can walk straight to, and the places of the others are planned round it. Those {@code lying}
     * keep the spot they lie on; those {@code standing} are only in the way for now. With {@code first}, one that is not {@link Fit#CONSIDERATE}
     * takes its spot even when that leaves somebody without a place. Null when it finds no spot.
     */
    static Map<UUID,Place> reseat(UUID id, Place at, double half, Map<UUID,Place> places, Map<UUID,Place> lying, Map<UUID,Place> standing,
                                  BiPredicate<UUID,Place> supported, Fit fit, boolean first, double arrival) {
        if (fit == Fit.HERE) return around(id, at, half, places, lying, Map.of(), supported, first, arrival);
        double limit = half - at.width * .5 - arrival;
        if (limit < 0) return null;
        var spots = new ArrayList<Place>();
        if (Math.max(Math.abs(at.x), Math.abs(at.z)) <= limit) spots.add(at);
        int steps = (int)Math.ceil(limit * 16);
        for (int i = -steps; i <= steps; i++) for (int j = -steps; j <= steps; j++) spots.add(at.at(i * limit / steps, j * limit / steps));
        spots.sort(Comparator.comparingDouble(p -> Math.hypot(p.x - at.x, p.z - at.z)));
        Place nearest = null;
        int tries = 0;
        for (var spot : spots) {
            if (!free(id, spot, lying, arrival) || !free(id, spot, standing, arrival)
                    || !straight(at, spot, lying.values()) || !straight(at, spot, standing.values()) || !supported.test(id, spot)) continue;
            var plan = around(id, spot, half, places, lying, fit == Fit.SQUEEZE ? Map.of() : standing, supported, false, arrival);
            if (plan != null) return plan;
            if (nearest == null) nearest = spot;
            if (++tries >= RESEAT_TRIES) break;
        }
        return fit == Fit.SQUEEZE && first && nearest != null ? around(id, nearest, half, places, lying, Map.of(), supported, true, arrival) : null;
    }

    private static Map<UUID,Place> around(UUID id, Place spot, double half, Map<UUID,Place> places, Map<UUID,Place> lying, Map<UUID,Place> standing,
                                          BiPredicate<UUID,Place> supported, boolean leftOver, double arrival) {
        var plan = new LinkedHashMap<>(lying);
        plan.put(id, spot);
        var settled = List.copyOf(plan.values());
        var others = places.entrySet().stream().filter(e -> !plan.containsKey(e.getKey()))
                .sorted(Comparator.comparingDouble(e -> -e.getValue().width)).toList();
        for (var other : others) {
            var kept = other.getValue();
            var from = standing.get(other.getKey());
            Predicate<Place> way = p -> from == null || straight(from, p, settled);
            var place = free(other.getKey(), kept, plan, arrival) && way.test(kept) ? kept
                    : find(other.getKey(), kept, half, plan, p -> supported.test(other.getKey(), p) && way.test(p), false, arrival);
            if (place != null) plan.put(other.getKey(), place);
            else if (!leftOver) return null;
        }
        return plan;
    }

    /** Whether a body walking straight from one spot to the other stays clear of these; one it already touches it may walk away from. */
    private static boolean straight(Place from, Place to, Collection<Place> others) {
        int steps = Math.max(1, (int)Math.ceil(Math.hypot(to.x - from.x, to.z - from.z) * 16));
        for (var other : others) {
            double near = Math.min(0, from.apart(other));
            for (int i = 1; i <= steps; i++) {
                double gap = from.at(from.x + (to.x - from.x) * i / steps, from.z + (to.z - from.z) * i / steps).apart(other);
                if (gap < near - 1e-6) return false;
                near = Math.min(0, gap);
            }
        }
        return true;
    }

    private static boolean free(UUID id,Place p,Map<UUID,Place> others,double arrival) {
        return others.entrySet().stream().allMatch(e->e.getKey().equals(id)||p.gap(e.getValue())>=2*arrival);
    }

    private static Place find(UUID id,Place body,double half,Map<UUID,Place> places,Predicate<Place> supported,
                              boolean centre,double arrival) {
        var middle=body.at(0,0);
        if(centre && free(id,middle,places,arrival) && supported.test(middle))return middle;
        double limit=half-body.width*.5-arrival;
        if(limit<0)return null;
        // Include both extremes and the centre. Each grid step is at most half a model pixel: two broad-brimmed adults and the
        // limit of a bed differ by a few hundredths, and a coarser grid can step over the one seat that clears both.
        int steps=Math.max(1,(int)Math.ceil(limit*32));
        Place best=null;
        double score=Double.NEGATIVE_INFINITY;
        for(int i=-steps;i<=steps;i++)for(int j=-steps;j<=steps;j++){
            var p=body.at(i*limit/steps,j*limit/steps);
            double space=Double.POSITIVE_INFINITY;
            for(var e:places.entrySet())if(!e.getKey().equals(id))space=Math.min(space,p.gap(e.getValue()));
            if(space<2*arrival)continue;
            // A non-centred search that is capped by some far occupant (e.g. a predator aerie's two reserved young
            // seats, CareBlockEntity) can tie the same minimum gap across a wide swath of otherwise-free floor; the
            // tiny hypot nudge breaks that tie toward the position farthest from the centre (the same direction
            // "most free space" already pushes a lone resident), instead of the first one this grid scan happens to
            // visit. It is far smaller than any real difference in free space, so it never overrides one.
            double rank=centre?-Math.hypot(p.x,p.z):Double.isInfinite(space)?Math.hypot(p.x,p.z):space+Math.hypot(p.x,p.z)*1e-6;
            if(rank>score && supported.test(p)){best=p;score=rank;}
        }
        return best;
    }
}
