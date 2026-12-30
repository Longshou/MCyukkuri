package io.github.longshou.mcyukkuri.body;

import io.github.longshou.mcyukkuri.body.WoundInk.Bary;
import io.github.longshou.mcyukkuri.body.WoundInk.Piece;
import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import java.util.List;
import org.joml.Vector3f;

/**
 * Pixel ink painted on the squeezed skin (split skin, filling at the mouth). Every piece is cut out of the very triangles the
 * body is drawn with, after the same subdivision and the same warp, so the ink bends with the squeeze and can neither hang off
 * the surface nor sink into it. No Minecraft imports: the game and the offline pictures share it.
 */
public final class SkinInk {
    /** Receives one finished corner: posed model units, texture coordinate, face normal. */
    @FunctionalInterface public interface Out { void corner(Vector3f point, float u, float v, Vector3f normal); }

    /** What bends the skin after the bones: the squeeze, then the cheeks held full. */
    public record Bend(SqueezeDeform.State state, SqueezeDeform.Frame frame, float cheekFill) {
        public boolean active() { return state.active() || cheekFill > .02f; }
        public void apply(Vector3f point) {
            if (state.active()) state.warp(frame, point);
            if (cheekFill > .02f) SqueezeDeform.applyCheekPuff(frame, cheekFill, point);
        }
    }

    /**
     * Paints the part of one skin or face-card triangle under {@code plane}. {@code rest} are its rest corners, {@code posed} the same
     * corners after the bones, {@code card} the lift of a face card's own layer (zero for skin), {@code lift} the ink's own.
     */
    public static void paint(WoundInk.Plane plane, Vector3f[] rest, Vector3f[] posed, Bend bend, Vector3f card, float lift, Out out) {
        if (!plane.bounds(rest[0], rest[1], rest[2], 1f, false) || !plane.facing(rest[0], rest[1], rest[2])) return;
        if (!bend.active()) {
            piece(plane, rest, posed, WoundInk.A, WoundInk.B, WoundInk.C, bend, card, lift, out);
            return;
        }
        SqueezeDeform.subdivideByEdge(posed[0], posed[1], posed[2], SqueezeDeform.skinSubdivEdge(bend.frame()), SqueezeDeform.SUBDIV_MAX_DEPTH,
                (a0, a1, a2, b0, b1, b2, c0, c1, c2) -> piece(plane, rest, posed,
                        new Bary(a0, a1, a2), new Bary(b0, b1, b2), new Bary(c0, c1, c2), bend, card, lift, out));
    }

    private static void piece(WoundInk.Plane plane, Vector3f[] rest, Vector3f[] posed, Bary a, Bary b, Bary c,
                              Bend bend, Vector3f card, float lift, Out out) {
        var ra = mix(rest, a); var rb = mix(rest, b); var rc = mix(rest, c);
        var fragments = plane.ink(List.of(new Piece(plane.x(ra), plane.y(ra), WoundInk.A),
                new Piece(plane.x(rb), plane.y(rb), WoundInk.B), new Piece(plane.x(rc), plane.y(rc), WoundInk.C)));
        if (fragments.isEmpty()) return;
        var flat = new Vector3f[]{ra, rb, rc};
        var drawn = new Vector3f[]{mix(posed, a), mix(posed, b), mix(posed, c)};
        if (bend.active()) for (var p : drawn) bend.apply(p);
        var normal = new Vector3f(drawn[1]).sub(drawn[0]).cross(new Vector3f(drawn[2]).sub(drawn[0]));
        if (normal.lengthSquared() < 1e-12f) return;
        normal.normalize();
        for (var corners : fragments) for (var corner : corners) {
            var at = mix(flat, corner);
            out.corner(mix(drawn, corner).add(card).fma(lift, normal), plane.u(at), plane.v(at), normal);
        }
    }

    /** Whether a face card's rest triangle lies on the skin all over: a corner of a card that sticks out past a rounding carries no ink. */
    public static boolean onSkin(WoundSurface mesh, Vector3f[] rest) {
        for (var p : rest) {
            var hit = mesh.ray(new Vector3f(p.x, p.y, p.z - .1f), new Vector3f(0, 0, 1), null, List.of());
            if (hit == null || Math.abs(mesh.anchor(hit).z - p.z) > .3f) return false;
        }
        return true;
    }

    private static Vector3f mix(Vector3f[] p, Bary w) {
        return new Vector3f(p[0]).mul(w.a()).fma(w.b(), p[1]).fma(w.c(), p[2]);
    }

    private SkinInk() {}
}
