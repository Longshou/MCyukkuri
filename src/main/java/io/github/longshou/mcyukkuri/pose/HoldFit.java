package io.github.longshou.mcyukkuri.pose;

import org.joml.Vector3f;

/**
 * Where the hands take a body that wears or lives in something wide. A bare flank is held where it always was; where what is drawn over it (a table with its
 * quilt, a shell, a hat, a ribbon) is in the way of the arm, the hand goes to the nearest place at which it still lies on the body itself: lower down, forward,
 * and at last under the rim from below. Every frame the arm is then laid on what is really drawn there, as {@link HandTouch} lays one that strokes. One path
 * for every form; nothing here knows a species. No Minecraft imports.
 */
public final class HoldFit {
    /** A place on the side of the body: how far round it goes from the flank (0) to right under it (90), in degrees, and how far toward the holder, in half depths. */
    public record Place(float under, float ahead) {
        public static final Place FLANK = new Place(0, -.12f), UNDER = new Place(90, -.12f);

        /** This share of the way to another place. */
        public Place toward(Place other, float share) { return new Place(under + (other.under - under) * share, ahead + (other.ahead - ahead) * share); }
    }

    /** Half the thickness of an arm, how far it is drawn behind its shoulder end toward its tip, and the cloth of the sleeve over it (blocks). */
    public record Limb(float halfX, float halfZ, float length) {
        /** The sleeve of the player's skin is drawn this much outside the arm. */
        public static final float SLEEVE = .25f / 16;
    }

    private static final float[] TURNS = {0, 20, 40, 60, 80}, AHEAD = {-.12f, .2f, .5f, .8f};
    /** What a degree further under and a half depth further ahead weigh against a gap between hand and skin, in half widths of the body. */
    private static final float TURN = .0022f, STEP = .06f;
    /** What it weighs that the hand lies on the root of a braid under a hem. */
    private static final float COVERED = .22f;
    /** How far below the middle a quiet hold is, in half heights. */
    private static final float LOW = .5f;

    private HoldFit() {}

    /**
     * The nearest place where the arm of this side ({@code side}: -1 or 1 along {@link HandTouch.Frame#across}) reaches the skin past what is worn over it.
     * {@code all} is the skin and what is worn together; {@code body}'s back points away from the holder. {@code root} is where a braid comes out from under a hem or
     * a rim, or null, and {@code room} how much it takes: a hand on it would fill the only way out, and one ahead of it is nothing the braid could lie on, so on its side one under it is preferred.
     */
    public static Place place(HandTouch.Surface skin, HandTouch.Surface all, HandTouch.Frame body, float side, Vector3f shoulder, Limb limb, Vector3f root, float room) {
        Place best = null;
        float least = Float.POSITIVE_INFINITY;
        for (float under : TURNS) for (float ahead : AHEAD) {
            var place = new Place(under, ahead);
            // The hand is there in the quiet hold and in the squeeze.
            float off = Math.max(gap(skin, all, body, place, LOW, side, shoulder, limb), gap(skin, all, body, place, 0, side, shoulder, limb));
            float cost = off / body.halfWidth() + TURN * under + STEP * Math.abs(ahead - Place.FLANK.ahead);
            if (root != null && new Vector3f(root).sub(body.middle()).dot(body.across()) * side > 0) cost += COVERED * wrong(lay(all, body, place, 0, side, shoulder, limb), limb, root, room);
            if (cost < least) { least = cost; best = place; }
        }
        return best;
    }

    /** How badly a hand lies for a braid that comes out at {@code point} and takes {@code room}: on it, or so far ahead that the braid comes out past its finger tips. */
    private static float wrong(HandTouch.Rest arm, Limb limb, Vector3f point, float room) {
        var at = arm.turn().transformTranspose(new Vector3f(point).sub(arm.tip()));
        float deep = Math.min(room - at.y, Math.min(limb.halfX + room - Math.abs(at.x), limb.halfZ + room - Math.abs(at.z)));
        return (Math.clamp(deep, 0, room) + Math.clamp(at.y, 0, room)) / room;
    }

    /** How far what is worn keeps the hand of this side off the skin at a place. */
    public static float gap(HandTouch.Surface skin, HandTouch.Surface all, HandTouch.Frame body, Place place, float low, float side, Vector3f shoulder, Limb limb) {
        return lay(all, body, place, low, side, shoulder, limb).rise() - lay(skin, body, place, low, side, shoulder, limb).rise();
    }

    /**
     * The arm of this side at its place: on the skin, or as near to it as what is worn lets it come. {@code low}: how far below the middle the hand is at least,
     * in half heights ({@link #low}).
     */
    public static HandTouch.Rest lay(HandTouch.Surface all, HandTouch.Frame body, Place place, float low, float side, Vector3f shoulder, Limb limb) {
        var spot = spot(body, place, low, side);
        // Only as much of the arm as is drawn can stand in anything.
        var elbow = new Vector3f(shoulder).sub(spot.at());
        elbow.mul(Math.min(1, limb.length / elbow.length())).add(spot.at());
        return HandTouch.rest(all, spot, elbow, limb.halfX, limb.halfZ, Limb.SLEEVE);
    }

    /** A quiet hold carries the lower cheeks, a squeeze ({@code pressure} 0..1) closes on the middle. */
    public static float low(float pressure) {
        float x = Math.clamp((pressure - .02f) / .28f, 0, 1);
        return LOW * (1 - x * x * (3 - 2 * x));
    }

    static HandTouch.Spot spot(HandTouch.Frame body, Place place, float low, float side) {
        float c = (float) Math.cos(Math.toRadians(place.under)), s = (float) Math.sin(Math.toRadians(place.under));
        // The body is a rounded block: its corners stand farther out than an ellipse's.
        float round = 1 / (float) Math.pow(Math.pow(c, 3) + Math.pow(s, 3), 1 / 3f), front = Math.max(0, place.ahead);
        return new HandTouch.Spot(body.at(side * c * round * (1 - .25f * front * front), Math.min(-low, -s * round), -place.ahead), out(body, place, side));
    }

    /** The way out from the skin at a place. */
    public static Vector3f out(HandTouch.Frame body, Place place, float side) {
        float c = (float) Math.cos(Math.toRadians(place.under)), s = (float) Math.sin(Math.toRadians(place.under)), front = Math.max(0, place.ahead);
        return new Vector3f().fma(side * c, body.across()).fma(-s, body.up()).fma(-.35f * front * c, body.back()).normalize();
    }
}
