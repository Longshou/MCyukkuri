package io.github.longshou.mcyukkuri.body;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Pure model and rules for temporary squeeze marks (shallow dough-dent decals with slight reddening) and cumulative squeeze
 * strain that promotes into an ordinary {@link WoundKind#DENT} ({@link WoundShape#BLUNT}) wound. No Minecraft imports.
 *
 * <p>One place, one authority: once a site carries a {@code DENT/BLUNT} wound, its temporary squeeze mark is suppressed so
 * mark and bruise never draw over each other twice.
 */
public final class SqueezeMarks {
    public static final int MAX_MARKS = 6;
    /** Base fade duration (ticks) at full intensity and {@code softness = 1.0} (2.5 minutes; softer/younger bodies stay longer). */
    public static final float BASE_FADE_TICKS = 3000f;
    /** Ticks over which pressing force smoothly ramps from 0 to 1 when a hand closes hard. */
    public static final float FORCE_RAMP_TICKS = 8f;
    /** Base cumulative strain per tick at {@code force = 1, softness = 1} (~32 ticks; babies cross 1.0 sooner, adults later). */
    public static final float STRAIN_PER_TICK = 1f / 32f;
    /** Merge/suppression distance squared (model units squared) between marks or against an existing {@code DENT/BLUNT} wound. */
    public static final float MERGE_RADIUS_SQ = 1.6f * 1.6f;
    public static final float WOUND_COVER_RADIUS_SQ = 2.1f * 2.1f;

    /** One lingering hand-press indentation on the rest skin surface. */
    public record Mark(UUID id, int triangle, float u, float v, float intensity, int remainingTicks, int totalTicks, float strain) {
        public Mark {
            if (id == null) id = UUID.randomUUID();
            triangle = Math.max(0, triangle / 3 * 3);
            u = Float.isFinite(u) ? Math.clamp(u, 0f, 1f) : 0f;
            v = Float.isFinite(v) ? Math.clamp(v, 0f, 1f - u) : 0f;
            intensity = Float.isFinite(intensity) ? Math.clamp(intensity, 0f, 1f) : 0f;
            totalTicks = Math.max(1, totalTicks);
            remainingTicks = Math.clamp(remainingTicks, 0, totalTicks);
            strain = Float.isFinite(strain) ? Math.max(0f, strain) : 0f;
        }

        public BodyWound.Site site() { return new BodyWound.Site(triangle, u, v); }

        public float progress() { return Math.clamp((float) remainingTicks / totalTicks, 0f, 1f); }

        /** Smooth rebound curve: 1 fresh, 0.5 at exact half-fading time, 0 once recovered. */
        public float fade() {
            float t = progress();
            return t * t * (3f - 2f * t);
        }

        public float visibleAlpha() { return Math.clamp(intensity * fade(), 0f, 1f); }

        public float radius() { return 1.05f + 0.40f * intensity; }

        /** Quantized opacity bucket (0..20) used to throttle network syncs during slow fading. */
        public int syncBucket() { return Math.round(visibleAlpha() * 20f); }

        public boolean expired() { return remainingTicks <= 0 || intensity < 0.02f; }

        public Mark decay(int ticks) {
            if (ticks <= 0) return this;
            int nextRem = Math.max(0, remainingTicks - ticks);
            float nextStrain = Math.max(0f, strain - (float) ticks / totalTicks);
            return new Mark(id, triangle, u, v, intensity, nextRem, totalTicks, nextStrain);
        }

        public Mark withStrain(float nextStrain) {
            return new Mark(id, triangle, u, v, intensity, remainingTicks, totalTicks, nextStrain);
        }
    }

    /** Continuous dough softness: babies (~0.22) are softest (~1.22), grown adults (~1.0) firmer (~0.75), deibu thickest (~0.55). */
    public static float softness(double worldScale, boolean deibu) {
        float base = Math.clamp(1.35f - 0.60f * (float) worldScale, 0.65f, 1.35f);
        return deibu ? base * 0.85f : base;
    }

    /** Pressing force ramp in {@code [0, 1]} matching the closing hand. */
    public static float pressForce(int squeezeTicks) {
        return Math.clamp(squeezeTicks / FORCE_RAMP_TICKS, 0f, 1f);
    }

    /** Fading duration (ticks) scaled by mark strength and body softness; fades over ~1.4 to ~3.1 minutes at full squeeze. */
    public static int fadeDurationTicks(float intensity, float softness) {
        return Math.max(200, Math.round(Math.clamp(intensity, 0.15f, 1f) * BASE_FADE_TICKS * Math.max(0.4f, softness)));
    }

    /** Strain added per tick at {@code force} and {@code softness}. */
    public static float strainPerTick(float force, float softness) {
        return Math.max(0f, force) * Math.max(0.4f, softness) * STRAIN_PER_TICK;
    }

    /** Result of advancing one contact site for one squeeze tick. */
    public record StepResult(List<Mark> marks, boolean triggeredBruise, BodyWound.Site site, float force) {}

    /**
     * Applies one tick of pressing pressure at {@code site} onto {@code existing}. Returns the updated list and whether
     * cumulative strain crossed 1.0 (triggering a real {@code DENT/BLUNT} bruise wound at {@code site}).
     */
    public static StepResult press(WoundSurface mesh, List<Mark> existing, BodyWound.Site site,
                                   float force, float softness, UUID freshId, boolean coveredByWound) {
        var next = new ArrayList<>(existing);
        if (site == null || !mesh.valid(site) || force <= 0f) return new StepResult(next, false, site, force);
        var target = mesh.anchor(site.triangle(), site.u(), site.v());
        int match = -1;
        float bestDist = MERGE_RADIUS_SQ;
        for (int i = 0; i < next.size(); i++) {
            var m = next.get(i);
            if (!mesh.valid(m.site())) continue;
            float d = mesh.anchor(m.triangle(), m.u(), m.v()).distanceSquared(target);
            if (d < bestDist) { bestDist = d; match = i; }
        }
        float dStrain = strainPerTick(force, softness);
        float prevStrain = match >= 0 ? next.get(match).strain() : 0f;
        float prevIntensity = match >= 0 ? next.get(match).intensity() : 0f;
        float nextIntensity = Math.max(prevIntensity, Math.clamp(force * Math.min(1f, prevStrain + dStrain + 0.35f), 0f, 1f));
        float totalStrain = prevStrain + dStrain;
        boolean bruise = totalStrain >= 1f;
        if (bruise) totalStrain -= 1f;
        int totalTicks = fadeDurationTicks(nextIntensity, softness);
        if (nextIntensity < 0.05f && !bruise) return new StepResult(next, false, site, force);
        if (coveredByWound && bruise) {
            if (match >= 0) next.remove(match);
            return new StepResult(next, true, site, force);
        }
        if (coveredByWound) {
            if (match >= 0) next.set(match, next.get(match).withStrain(totalStrain));
            return new StepResult(next, bruise, site, force);
        }
        var updated = new Mark(match >= 0 ? next.get(match).id() : freshId,
                site.triangle(), site.u(), site.v(), nextIntensity, totalTicks, totalTicks, totalStrain);
        if (match >= 0) next.set(match, updated);
        else {
            if (next.size() >= MAX_MARKS) next.removeFirst();
            next.add(updated);
        }
        return new StepResult(next, bruise, site, force);
    }

    /** True if any active {@code DENT/BLUNT} wound covers {@code mark}'s surface site (prevents double-drawing mark + wound). */
    public static boolean coveredByDent(WoundSurface mesh, Mark mark, List<BodyWound> wounds) {
        if (mesh == null || wounds.isEmpty() || !mesh.valid(mark.site())) return false;
        var pos = mesh.anchor(mark.triangle(), mark.u(), mark.v());
        for (var w : wounds) {
            if (w.kind() != WoundKind.DENT || w.shape() != WoundShape.BLUNT || !mesh.valid(w)) continue;
            float r = Math.max(WOUND_COVER_RADIUS_SQ, (1.6f * w.size()) * (1.6f * w.size()));
            if (mesh.anchor(w).distanceSquared(pos) <= r) return true;
        }
        return false;
    }

    /** Filters out any temporary mark already superseded by a real {@code DENT/BLUNT} wound. */
    public static List<Mark> visibleWithoutWounds(WoundSurface mesh, List<Mark> marks, List<BodyWound> wounds) {
        if (marks.isEmpty() || wounds.isEmpty()) return marks;
        List<Mark> out = null;
        for (int i = 0; i < marks.size(); i++) {
            var m = marks.get(i);
            if (coveredByDent(mesh, m, wounds)) {
                if (out == null) { out = new ArrayList<>(marks.size()); for (int j = 0; j < i; j++) out.add(marks.get(j)); }
            } else if (out != null) out.add(m);
        }
        return out == null ? marks : out;
    }

    /** True when two mark lists differ in count, identity, site or quantized opacity bucket. */
    public static boolean visualChanged(List<Mark> a, List<Mark> b) {
        if (a.size() != b.size()) return true;
        for (int i = 0; i < a.size(); i++) {
            var x = a.get(i);
            var y = b.get(i);
            if (!x.id().equals(y.id()) || x.triangle() != y.triangle() || x.syncBucket() != y.syncBucket()
                    || Math.abs(x.intensity() - y.intensity()) >= 0.05f) return true;
        }
        return false;
    }

    private SqueezeMarks() {}
}
