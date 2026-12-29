package io.github.longshou.mcyukkuri.body;

import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3f;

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
    /** Maximum kept deformation per axis (same cap as {@link SqueezeDeform#MAX_KEPT}). */
    public static final float MAX_KEPT = SqueezeDeform.MAX_KEPT;
    /** Kept deformation gained per tick at {@code force = 1, softness = 1} while squeezed into a bruise wound. */
    public static final float KEPT_GAIN_PER_TICK = 1f / 140f;
    /** Baseline kept-deformation recovery per tick (6 minutes; resting/well-fed/clean speeds it up). */
    public static final float KEPT_RECOVER_PER_TICK = 1f / 7200f;
    /** Cumulative tear strain per tick at {@code force = 1, softness = 1} once bruised (opens thin crack, then gaping). */
    public static final float TEAR_STRAIN_PER_TICK = 1f / 48f;
    /** Maximum distinct squeeze-derived skin cracks opened during sustained pressure before death burst. */
    public static final int MAX_SQUEEZE_TEARS = 3;

    /** One deformation-derived skin tear candidate site with its crack roll angle in {@link WoundInk.Plane} tangent space. */
    public record TearSite(BodyWound.Site site, float crackAngle, float maxStretch) {}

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

    /** Tear strain added per tick at {@code force} and {@code softness} (only accumulates once bruised). */
    public static float tearStrainPerTick(float force, float softness) {
        return Math.max(0f, force) * Math.max(0.4f, softness) * TEAR_STRAIN_PER_TICK;
    }

    /** Computes the model-space rest {@link SqueezeDeform.Frame} from a {@link WoundSurface}'s bounding box. */
    public static SqueezeDeform.Frame frameFor(WoundSurface mesh) {
        var b = mesh.bounds();
        return new SqueezeDeform.Frame(Math.max(Math.abs(b[0]), Math.abs(b[3])), Math.max(0.5f, b[4] * 0.5f));
    }

    /**
     * Picks up to {@code maxSites} spaced bare-skin front sites for squeeze clefts (cheeks beside the eyes, lower cheek/chin
     * sides, and forehead beside the fringe). Per the user's direction, clefts split vertically from top to bottom in BOTH
     * presses ({@code up = (0, 1, 0)} projected onto the local tangent plane). When {@code freeEnds} is true (death burst),
     * targets the widest visible outer cheek and lower chin/temple edges so the burst is unmistakable.
     */
    public static List<TearSite> pickTearSites(WoundSurface mesh, SqueezeDeform.State state, SqueezeDeform.Frame frame,
                                               boolean freeEnds, int maxSites) {
        if (mesh == null || state == null || !state.active() || maxSites <= 0) return List.of();
        float w = frame.halfWidth(), h = frame.halfHeight() * 2f;
        float minSpaceSq = (2.3f * (w / SqueezeDeform.REF_W)) * (2.3f * (w / SqueezeDeform.REF_W));
        record Cand(int tri, Vector3f pt, Vector3f n, float angle, float stretch, float score) {}
        var primary = new ArrayList<Cand>();
        var fallback = new ArrayList<Cand>();
        var worldUp = new Vector3f(0f, 1f, 0f);
        for (int t = 0; t < mesh.skinCount; t += 3) {
            var p = mesh.anchor(t, 1f / 3f, 1f / 3f);
            var n = mesh.normal(t);
            if (n.lengthSquared() < 1e-6f || n.z >= -0.22f) continue;
            var s = SqueezeDeform.principalStretch(state, frame, p, n);
            var baseU = WoundSurface.tangent(n);
            var baseV = new Vector3f(n).cross(baseU);
            // Vertical split direction in BOTH presses: world +Y projected onto local tangent plane.
            var vert = new Vector3f(worldUp).fma(-worldUp.dot(n), n);
            if (vert.lengthSquared() < 1e-4f) vert.set(baseV);
            else vert.normalize();
            float angle = (float) Math.atan2(vert.dot(baseV), vert.dot(baseU));
            float ax = Math.abs(p.x);
            if (freeEnds) {
                boolean outerCheek = ax >= 0.70f * w && ax <= 0.92f * w && p.y >= 0.16f * h && p.y <= 0.56f * h;
                boolean lowerChin = ax >= 0.30f * w && ax <= 0.68f * w && p.y >= 0.08f * h && p.y <= 0.25f * h;
                boolean browSide = ax >= 0.52f * w && ax <= 0.85f * w && p.y >= 0.58f * h && p.y <= 0.74f * h;
                if (outerCheek || lowerChin) {
                    primary.add(new Cand(t, p, n, angle, s.maxStretch(), Math.abs(n.z) * 1.4f + s.maxStretch() * 0.3f));
                } else if (browSide) {
                    fallback.add(new Cand(t, p, n, angle, s.maxStretch(), Math.abs(n.z) * 1.2f + s.maxStretch() * 0.3f));
                }
            } else {
                // Bare front cheeks (clear of eyes |x|<=4.59/6.4=0.717 and mouth |x|<=1.78/6.4=0.278) + lower cheek beside mouth.
                boolean bareCheek = ax >= 0.72f * w && ax <= 0.92f * w && p.y >= 0.22f * h && p.y <= 0.56f * h;
                boolean lowerCheek = ax >= 0.36f * w && ax <= 0.66f * w && p.y >= 0.12f * h && p.y <= 0.28f * h;
                if (bareCheek) {
                    primary.add(new Cand(t, p, n, angle, s.maxStretch(), Math.abs(n.z) * 1.5f + s.maxStretch() * 0.25f));
                } else if (lowerCheek) {
                    primary.add(new Cand(t, p, n, angle, s.maxStretch(), Math.abs(n.z) * 1.25f + s.maxStretch() * 0.25f));
                } else if (ax >= 0.55f * w && ax <= 0.96f * w && p.y >= 0.12f * h && p.y <= 0.66f * h) {
                    fallback.add(new Cand(t, p, n, angle, s.maxStretch(), Math.abs(n.z) + s.maxStretch() * 0.2f));
                }
            }
        }
        var pool = primary.isEmpty() ? fallback : primary;
        pool.sort(Comparator.comparingDouble(Cand::score).reversed());
        var out = new ArrayList<TearSite>(maxSites);
        var chosen = new ArrayList<Vector3f>(maxSites);
        for (var c : pool) {
            boolean close = false;
            for (var prev : chosen) if (prev.distanceSquared(c.pt) < minSpaceSq) { close = true; break; }
            if (close) continue;
            chosen.add(c.pt);
            out.add(new TearSite(new BodyWound.Site(c.tri, 1f / 3f, 1f / 3f), c.angle, c.stretch));
            if (out.size() >= maxSites) break;
        }
        return out;
    }

    /**
     * Picks the next progressive squeeze crack target: opens up to {@link #MAX_SQUEEZE_TEARS} spaced thin cracks first,
     * then deepens the least-severe existing squeeze crack step by step (1 -> 2 -> 3).
     */
    public static TearSite nextTearTarget(WoundSurface mesh, SqueezeDeform.State state, SqueezeDeform.Frame frame,
                                          List<BodyWound> wounds) {
        var existing = wounds.stream().filter(BodyWound::squeezeCrack).toList();
        var candidates = pickTearSites(mesh, state, frame, false, MAX_SQUEEZE_TEARS);
        float wScale = frame.halfWidth() / SqueezeDeform.REF_W;
        float matchDistSq = (2.0f * wScale) * (2.0f * wScale);
        if (existing.size() < MAX_SQUEEZE_TEARS) {
            for (var c : candidates) {
                var pos = mesh.anchor(c.site().triangle(), c.site().u(), c.site().v());
                boolean used = false;
                for (var w : existing) if (mesh.valid(w) && mesh.anchor(w).distanceSquared(pos) < matchDistSq) { used = true; break; }
                if (!used) return c;
            }
        }
        // Deepen the least severe existing squeeze crack so thin cracks widen progressively before hitting grade 3.
        BodyWound shallow = null;
        for (var w : existing) {
            if (w.severity() < 3 && (shallow == null || w.severity() < shallow.severity())) shallow = w;
        }
        if (shallow != null && mesh.valid(shallow)) {
            var p = mesh.anchor(shallow);
            var n = mesh.normal(shallow.triangle());
            var baseU = WoundSurface.tangent(n);
            var baseV = new Vector3f(n).cross(baseU);
            float angle = Float.isFinite(shallow.crackAngle()) ? shallow.crackAngle()
                    : SqueezeDeform.crackAngle(state, frame, p, n, baseU, baseV);
            return new TearSite(shallow.origin(), angle, SqueezeDeform.principalStretch(state, frame, p, n).maxStretch());
        }
        return candidates.isEmpty() ? null : candidates.getFirst();
    }

    /** Base buildup per tick for throat filling under squeeze at {@code force = 1, full, softness = 1, vomitTrait = 0}. */
    public static final float VOMIT_BUILDUP_PER_TICK = 1f / 46f;

    /** Quantized bucket (0..10) for cheek-fill display syncing during squeeze hold-back. */
    public static int cheekFillBucket(float fill) {
        return Math.round(Math.clamp(Float.isFinite(fill) ? fill : 0f, 0f, 1f) * 10f);
    }

    /** Buildup per tick toward mouth filling gush, driven by pressure, fullness, {@code SpeciesTraits.vomit}, and softness. */
    public static float vomitBuildupPerTick(float force, float healthRatio, float vomitTrait, float softness) {
        if (force <= 0.3f || healthRatio <= 0f) return 0f;
        float traitMult = 1f + 0.55f * Math.max(0f, vomitTrait);
        float fillFactor = 0.35f + 0.85f * Math.clamp(healthRatio, 0f, 1f);
        return Math.clamp(force, 0f, 1f) * fillFactor * traitMult * Math.max(0.4f, softness) * VOMIT_BUILDUP_PER_TICK;
    }

    /** Visible cheek swell {@code [0, 1]} as filling rises into the mouth while the body tries to hold back before gushing. */
    public static float cheekFillFor(float buildup) {
        return Math.clamp((buildup - 0.25f) / 0.70f, 0f, 1f);
    }

    /** Real filling (health) units expelled in one squeeze gush, conserved against the emitted mouth effect. */
    public static float vomitLossUnits(float maxHealth, float healthRatio, float force, float vomitTrait) {
        if (maxHealth <= 0f || healthRatio <= 0f || force <= 0f) return 0f;
        float current = maxHealth * Math.clamp(healthRatio, 0f, 1f);
        float base = Math.max(0.45f, maxHealth * (0.09f + 0.05f * Math.max(0f, vomitTrait)));
        float loss = base * Math.max(0.4f, force) * (0.35f + 0.65f * Math.clamp(healthRatio, 0f, 1f));
        return Math.min(current, loss);
    }

    /**
     * Progressive eyes-glazing warning before squeeze death burst, driven strictly by remaining health/filling ratio and open cracks.
     */
    public static boolean isSqueezeGlazing(float healthRatio, List<BodyWound> wounds) {
        if (healthRatio <= 0.28f) return true;
        int severeTears = 0;
        for (var w : wounds) if (w.kind() == WoundKind.TEAR && w.squeezeCrack() && w.severity() >= 2) severeTears++;
        return severeTears >= 2 && healthRatio <= 0.45f;
    }

    /**
     * True when sustained squeezing crosses death strictly from the body's own state (remaining health/filling and accumulated
     * bruises/cracks) — never from a fixed timer.
     */
    public static boolean isSqueezeLethal(float health, float maxHealth, List<BodyWound> wounds, float force) {
        if (force <= 0f || maxHealth <= 0f) return false;
        float ratio = Math.clamp(health / maxHealth, 0f, 1f);
        if (health <= 0.05f || ratio <= 0.04f) return true;
        int tears = 0, tearSeverity = 0, dentSeverity = 0;
        for (var w : wounds) {
            if (w.kind() == WoundKind.TEAR && w.squeezeCrack()) {
                tears++;
                tearSeverity += w.severity();
            } else if (w.kind() == WoundKind.DENT && w.shape() == WoundShape.BLUNT) {
                dentSeverity += w.severity();
            }
        }
        return force >= 0.7f && ratio <= 0.14f && tears >= 1 && (tearSeverity >= 2 || dentSeverity >= 2);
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

    /** Continuous kept-deformation gain per squeeze tick; softer/younger bodies give way fastest. */
    public static float keptGainPerTick(float force, float softness) {
        return Math.max(0f, force) * Math.max(0.4f, softness) * KEPT_GAIN_PER_TICK;
    }

    /**
     * Upper bound on total kept deformation derived strictly from active {@code DENT/BLUNT} wounds so shape and wound
     * remain one truth: zero with no bruise wound, rising smoothly from ~0.29 (single light bruise) through ~0.43
     * (2-site baby bruise after ~3.5 s full squeeze) to {@link #MAX_KEPT} (grade 2/3 crush).
     */
    public static float maxKeptForWounds(List<BodyWound> wounds) {
        float total = 0f;
        for (var w : wounds) {
            if (w.kind() == WoundKind.DENT && w.shape() == WoundShape.BLUNT) {
                total += Math.max(w.points(), BodyWound.minPoints(w.severity()));
            }
        }
        if (total <= 0f) return 0f;
        return Math.clamp(MAX_KEPT * (1f - (float) Math.exp(-0.75 * total)), 0f, MAX_KEPT);
    }

    /** Highest severity among active {@code DENT/BLUNT} wounds (0 if none). */
    public static int maxDentSeverity(List<BodyWound> wounds) {
        int max = 0;
        for (var w : wounds) if (w.kind() == WoundKind.DENT && w.shape() == WoundShape.BLUNT) max = Math.max(max, w.severity());
        return max;
    }

    /** Eases one kept-deformation channel while strictly bounded by its wound state (grade-3 wounds retain >=55% until treated). */
    public static float recoverKept(float current, float maxAllowed, int ticks, float recoveryMultiplier, int maxDentSeverity) {
        if (maxAllowed <= 0f || !Float.isFinite(current) || current <= 0f) return 0f;
        float clamped = Math.min(current, maxAllowed);
        float floor = maxDentSeverity >= 3 ? maxAllowed * 0.55f : 0f;
        float next = Math.max(floor, clamped - Math.max(0, ticks) * Math.max(0f, recoveryMultiplier) * KEPT_RECOVER_PER_TICK);
        return floor == 0f && next < 0.005f ? 0f : next;
    }

    /** Walk/hop speed multiplier for a body carrying kept squeeze deformation (down to 0.55x at full bend). */
    public static float mobilityFactor(float keptGrip, float keptClamp) {
        float t = Math.clamp((Math.max(0f, keptGrip) + Math.max(0f, keptClamp)) / MAX_KEPT, 0f, 1f);
        return 1f - 0.45f * t;
    }

    /** Quantized bucket (0..22) for kept-deformation network sync and dimension refresh. */
    public static int keptBucket(float kept) {
        return Math.round(Math.clamp(Float.isFinite(kept) ? kept : 0f, 0f, MAX_KEPT) * 40f);
    }

    public static boolean keptVisualChanged(float g1, float c1, float g2, float c2) {
        return keptBucket(g1) != keptBucket(g2) || keptBucket(c1) != keptBucket(c2);
    }

    private SqueezeMarks() {}
}
