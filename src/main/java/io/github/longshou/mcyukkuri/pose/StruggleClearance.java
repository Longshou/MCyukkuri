package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Shared squeeze-aware struggle animation and collision solver (no per-species lists, no Minecraft imports).
 * Drives lively additive whipping on braids, side locks, ribbons, ears, tails and wings while bounding every
 * exposed vertex against the squeezed {@link SqueezeDeform} body silhouette and active player arm boxes.
 * Chains lift outward only as far as needed and bend onward along the surface instead of curling straight
 * through cheeks, face cards, or arms. Unused during limp/dead collapse and ordinary unsqueezed poses.
 */
public final class StruggleClearance {
    public static final int KIND_HAIR = 0;
    public static final int KIND_BOW = 1;
    public static final int KIND_WING = 2;
    public static final int KIND_EAR = 3;
    public static final int KIND_TAIL = 4;

    /** Margins (model units) kept outside squeezed body skin and player arm boxes during active struggle. */
    private static final float BODY_MARGIN = 0.16f;
    private static final float ARM_MARGIN = 0.14f;
    /** Slightly wider analytic sweep margin matching the arm box clearance. */
    private static final float SWEEP_MARGIN = 0.16f;
    /** SDF grid resolution covering the rest body bounds (lazy-built once per model). */
    private static final int SDF_N = 20;
    private static final float SDF_PAD = 1.6f;

    /** Oriented rectangular arm box in drawn model units (origin at shoulder pivot, +Y along arm length to tip). */
    public record ArmBox(Vector3f origin, Matrix3f basis, float hx, float hyMax, float hz) {
        /** Signed depth (>0 means strictly inside box expanded by {@code margin}) in model units. */
        public float depth(Vector3f p, float margin) {
            float dx = p.x - origin.x, dy = p.y - origin.y, dz = p.z - origin.z;
            float lx = dx * basis.m00 + dy * basis.m01 + dz * basis.m02;
            float ly = dx * basis.m10 + dy * basis.m11 + dz * basis.m12;
            float lz = dx * basis.m20 + dy * basis.m21 + dz * basis.m22;
            float px = hx + margin - Math.abs(lx);
            float py = Math.min(ly + margin, hyMax + margin - ly);
            float pz = hz + margin - Math.abs(lz);
            if (px <= 0f || py <= 0f || pz <= 0f) return 0f;
            return Math.min(px, Math.min(py, pz));
        }
    }

    /** Single classified bone inside a parent-to-child chain. */
    public record Node(int bone, int kind, int side, int depth, int[] probes, float[] bodyNeed) {}

    /** Parent-first chain of bones driven together by the struggle solver. */
    public record Chain(int kind, int side, Node[] nodes) {}

    private final Rig.Bone[] bones;
    private final float[] rest;
    private final Skin.Binding[] bindings;
    private final int bodyBone;
    private final Matrix4f bodyRestWorld;
    private final BodySdf sdf;
    private final Chain[] chains;
    private final int[] boneChainDepth;
    // Scratch math buffers (render-thread / single-call only, zero allocation in hot loop).
    private final Matrix4f local = new Matrix4f();
    private final Matrix4f bodyRestFromNow = new Matrix4f();
    private final Vector3f vPos = new Vector3f(), vTmp = new Vector3f(), vRest = new Vector3f();
    private final int[] noFeatures;
    private final Matrix4f[] noFeatureTransforms = new Matrix4f[0];
    private final int[] updateOrder;

    private StruggleClearance(Rig.Bone[] bones, float[] rest, Skin.Binding[] bindings, int bodyBone,
                              Matrix4f bodyRestWorld, BodySdf sdf, Chain[] chains, int[] updateOrder) {
        this.bones = bones;
        this.rest = rest;
        this.bindings = bindings;
        this.noFeatures = new int[bindings.length];
        Arrays.fill(this.noFeatures, -1);
        this.bodyBone = bodyBone;
        this.bodyRestWorld = bodyRestWorld;
        this.sdf = sdf;
        this.chains = chains;
        this.updateOrder = updateOrder;
        this.boneChainDepth = new int[bones.length];
        Arrays.fill(this.boneChainDepth, -1);
        for (var c : chains) for (var n : c.nodes) this.boneChainDepth[n.bone] = n.depth;
    }

    /** Bone index driven by additive body pitch/yaw/roll while struggling ({@code body_motion}, or {@code root}). */
    public int bodyBone() { return bodyBone; }

    /** Chains managed by this solver. */
    public Chain[] chains() { return chains; }

    /** True if this rig has a chain bone index belonging to the struggle layer. */
    public boolean controls(int boneIndex) { return boneIndex >= 0 && boneIndex < boneChainDepth.length && boneChainDepth[boneIndex] >= 0; }

    /** Builds the shared solver lazily for one model rig from its rest mesh and idle defaults. */
    public static StruggleClearance of(Rig.Bone[] bones, float[] rest, Skin.Binding[] bindings,
                                       float[][] defaults, String[] partNames, int[] partStarts, int[] partCounts,
                                       String[] partAnatomies) {
        int rootBone = Rig.index(bones, "root");
        int bodyBone = Rig.index(bones, "body_motion");
        if (bodyBone < 0) bodyBone = rootBone;
        var composer = new Compose(bones);
        var restWorld = Rig.matrices(bones.length);
        composer.world(defaults, restWorld, -1, 1f, null);
        var bodyRestWorld = bodyBone >= 0 ? new Matrix4f(restWorld[bodyBone]) : new Matrix4f();

        // Collect closed body_surface triangles for rest-space SDF (1-to-1 invariant under SqueezeDeform.warp!).
        var bodyTris = new ArrayList<Integer>();
        for (int p = 0; p < partNames.length; p++) {
            if (!partAnatomies[p].isEmpty() || partNames[p].contains("puff")) continue;
            if (!LeashRing.bodySurface(partNames[p])) continue;
            for (int v = partStarts[p]; v < partStarts[p] + partCounts[p]; v++) bodyTris.add(v);
        }
        var sdf = BodySdf.build(rest, bodyTris);

        // Classify struggle bones with the same structural convention previously in YukkuriModel.initStruggleBones().
        var meta = new HashMap<Integer, int[]>(); // bone -> {kind, side, depth}
        for (int i = 0; i < bones.length; i++) {
            String n = bones[i].name;
            if ((n.startsWith("hand_left") || n.startsWith("hand_right")) && !n.contains("contact")) {
                int side = n.startsWith("hand_left") ? -1 : 1;
                int depth = n.contains("tip") ? 6 + trailingNumber(n, 0) : trailingNumber(n, 0);
                meta.put(i, new int[]{KIND_HAIR, side, depth});
            } else if (n.equals("bow_left") || n.equals("bow_right")) {
                meta.put(i, new int[]{KIND_BOW, n.equals("bow_left") ? -1 : 1, 0});
            } else if (n.startsWith("predator_wing_left") || n.startsWith("predator_wing_right")) {
                meta.put(i, new int[]{KIND_WING, n.contains("left") ? -1 : 1, 0});
            } else if ((n.startsWith("chen_ear_left") || n.startsWith("chen_ear_right")) && !n.endsWith("_rim")) {
                int depth = n.contains("tip") ? 3 : trailingNumber(n, 0);
                meta.put(i, new int[]{KIND_EAR, n.contains("left") ? -1 : 1, depth});
            } else if (n.startsWith("chen_tail_left") || n.startsWith("chen_tail_right")) {
                int depth = n.contains("tip") ? 6 + trailingNumber(n, 0) : trailingNumber(n, 0);
                meta.put(i, new int[]{KIND_TAIL, n.contains("left") ? -1 : 1, depth});
            }
        }

        // Group struggle bones into parent-first chains using bones[].parent.
        var children = new HashMap<Integer, List<Integer>>();
        var roots = new ArrayList<Integer>();
        for (int bi : meta.keySet()) {
            int p = bones[bi].parent;
            if (meta.containsKey(p)) children.computeIfAbsent(p, k -> new ArrayList<>()).add(bi);
            else roots.add(bi);
        }
        roots.sort(Integer::compare);

        // Assign each exposed non-face/non-anatomy/non-puff vertex to the deeper of its influencing struggle bones.
        var vertBuckets = new HashMap<Integer, List<Integer>>();
        var seenPos = new HashMap<Integer, Set<Long>>();
        var restNeedMap = new HashMap<Integer, List<Float>>();
        var vPosTmp = new Vector3f();
        var vSkTmp = new Vector3f();
        var noFeat = new int[bindings.length];
        Arrays.fill(noFeat, -1);
        var noFeatM = new Matrix4f[0];
        for (int p = 0; p < partNames.length; p++) {
            String pn = partNames[p];
            if (!partAnatomies[p].isEmpty() || pn.startsWith("face_") || pn.contains("puff") || LeashRing.bodySurface(pn) || pn.contains("rump_mark")) continue;
            for (int v = partStarts[p]; v < partStarts[p] + partCounts[p]; v++) {
                var b = bindings[v];
                int m0 = meta.containsKey(b.first()) && b.weight() < 0.95f ? b.first() : -1;
                int m1 = meta.containsKey(b.second()) && b.weight() > 0.05f ? b.second() : -1;
                int owner;
                if (m0 >= 0 && m1 >= 0) owner = Rig.descends(bones, m1, m0) ? m1 : m0;
                else if (m1 >= 0) owner = m1;
                else if (m0 >= 0) owner = m0;
                else continue;
                Skin.base(v, vPosTmp, vSkTmp, rest, bindings, restWorld, null, 0f, null, noFeat, noFeatM);
                // Ignore root vertices already deeply seated inside the head/rump at rest.
                float restSd = sdf.signedDist(vPosTmp.x, vPosTmp.y, vPosTmp.z);
                if (restSd < -0.05f) continue;
                var ownerBone = bones[owner];
                float dxP = vPosTmp.x - ownerBone.x, dyP = vPosTmp.y - ownerBone.y, dzP = vPosTmp.z - ownerBone.z;
                boolean atSocket = dxP * dxP + dyP * dyP + dzP * dzP < 0.45f * 0.45f && meta.get(owner)[2] == 0;
                long key = packPos(vPosTmp.x, vPosTmp.y, vPosTmp.z);
                if (!seenPos.computeIfAbsent(owner, k -> new HashSet<>()).add(key)) continue;
                // Follow HairSim.reach rule: keep BODY_MARGIN off skin, but never demand more room than rest pose had;
                // root-socket vertices skip body push (still checked against arms) so temples never kick locks upside down.
                vertBuckets.computeIfAbsent(owner, k -> new ArrayList<>()).add(v);
                restNeedMap.computeIfAbsent(owner, k -> new ArrayList<>()).add(atSocket ? -1f : Math.min(BODY_MARGIN, Math.max(0.0f, restSd)));
            }
        }

        // Build chains with sequential depth index starting at 0 from each chain root.
        var chainList = new ArrayList<Chain>();
        var orderList = new ArrayList<Integer>();
        for (int r : roots) {
            var rm = meta.get(r);
            var nodes = new ArrayList<Node>();
            var q = new ArrayDeque<int[]>(); // {boneIndex, seqDepth}
            q.add(new int[]{r, 0});
            while (!q.isEmpty()) {
                var cur = q.poll();
                int bi = cur[0], seq = cur[1];
                var m = meta.get(bi);
                var vs = vertBuckets.getOrDefault(bi, List.of());
                var rds = restNeedMap.getOrDefault(bi, List.of());
                int[] probes = new int[vs.size()];
                float[] rArr = new float[rds.size()];
                for (int i = 0; i < probes.length; i++) {
                    probes[i] = vs.get(i);
                    rArr[i] = rds.get(i);
                }
                nodes.add(new Node(bi, m[0], m[1], seq, probes, rArr));
                orderList.add(bi);
                var kids = children.get(bi);
                if (kids != null) {
                    kids.sort(Integer::compare);
                    for (int k : kids) q.add(new int[]{k, seq + 1});
                }
            }
            if (nodes.stream().anyMatch(nd -> nd.probes.length > 0)) {
                chainList.add(new Chain(rm[0], rm[1], nodes.toArray(Node[]::new)));
            }
        }
        int[] updateOrder = orderList.stream().mapToInt(i -> i).toArray();
        return new StruggleClearance(bones, rest, bindings, bodyBone, bodyRestWorld, sdf,
                chainList.toArray(Chain[]::new), updateOrder);
    }

    /**
     * Applies the lively squeeze-aware struggle animation onto {@code pose} and updates {@code world} for all
     * controlled bones. When {@code state} is inactive and {@code arms} is empty, still prevents inward clipping
     * against the rest body.
     */
    public void apply(float[][] pose, Matrix4f[] world, Compose composer,
                      float seconds, SqueezeStruggle.Motion motion,
                      SqueezeDeform.State squeezeState, SqueezeDeform.Frame squeezeFrame,
                      List<ArmBox> arms) {
        if (!motion.active()) return;
        // 1. Body wriggle on body_motion (kept moderate so torso stays seated in hands).
        if (bodyBone >= 0) {
            pose[bodyBone][3] += SqueezeStruggle.bodyPitchDeg(seconds, motion);
            pose[bodyBone][4] += SqueezeStruggle.bodyYawDeg(seconds, motion);
            pose[bodyBone][5] += SqueezeStruggle.bodyRollDeg(seconds, motion);
        }
        // Compose initial world matrices after body wriggle (includes any prior clip/bodyLanguage layers).
        composer.world(pose, world, -1, 1f, null);
        if (bodyBone >= 0) {
            bodyRestFromNow.set(bodyRestWorld).mul(new Matrix4f(world[bodyBone]).invert());
        } else {
            bodyRestFromNow.identity();
        }
        boolean hasArms = arms != null && !arms.isEmpty();
        boolean clampMode = hasArms && arms.size() >= 2;
        boolean sqActive = squeezeState != null && squeezeState.active();
        var frame = squeezeFrame == null ? SqueezeDeform.Frame.STANDARD : squeezeFrame;

        // 2. Drive each chain with lively outward-biased traveling whip motion, then enforce clearance smoothly.
        for (var chain : chains) {
            var nodes = chain.nodes;
            int len = nodes.length;
            float s = chain.side;
            float styleScale = motion.stiffen() ? 0.90f : motion.gritTeeth() ? 1.25f : 1.02f;
            // Pre-estimate analytic CLAMP arm lift so multi-bone hair chains damp only the inward/downward
            // struggle delta over the clamping arm (preserving any authored rest curl on pose[bi][5]).
            float sweptRoot = 0f, dampDown = 0f;
            if (chain.kind == KIND_HAIR) {
                sweptRoot = clampMode ? sweptArmClearRoll(pose, world, nodes, s, sqActive, squeezeState, frame, arms) : 0f;
                float rootLiftEst = sweptRoot + 28f * motion.intensity();
                float u = Math.clamp((rootLiftEst - 22f) / 38f, 0f, 1f);
                dampDown = u * u * (3f - 2f * u);
            }
            for (int k = 0; k < len; k++) {
                var nd = nodes[k];
                int bi = nd.bone;
                switch (chain.kind) {
                    case KIND_HAIR -> {
                        double w = seconds * motion.frequency() * Math.PI * 2.0 - 0.42 * k + (s < 0 ? 0.0 : 0.85);
                        float wave = (float) (0.72 * Math.sin(w) + 0.28 * Math.sin(w * 1.9 + 0.4));
                        float wave01 = 0.5f + 0.5f * wave;
                        // Secondary slower front-back ripple keeps motion organic in 3D without slicing across eyes.
                        float ripple = (float) Math.sin(w * 0.71 + 1.2);
                        if (k == 0) {
                            float rootAmp = (clampMode ? 22f : 20f) * styleScale * motion.intensity();
                            pose[bi][5] += s * (6f * motion.intensity() + rootAmp * wave01);
                            pose[bi][3] += -3f * motion.intensity() + 5f * styleScale * motion.intensity() * ripple;
                        } else {
                            // Children bend outward/downward with gentle lag; damp downward curl while over a clamping arm.
                            float segAmp = (len <= 2 ? 10f : 11f) * styleScale * motion.intensity();
                            float segRoll = segAmp * wave;
                            if (segRoll < 0f) segRoll *= (1f - dampDown);
                            pose[bi][5] += s * segRoll;
                            pose[bi][3] += 3.5f * styleScale * motion.intensity() * ripple;
                        }
                    }
                    case KIND_BOW -> {
                        float w = SqueezeStruggle.appendageWaveDeg(seconds, motion, (int) s, 0, 16f);
                        float wave01 = Math.clamp(0.5f + 0.5f * Math.signum(s) * (w / Math.max(1f, 20f * motion.intensity())), 0f, 1f);
                        pose[bi][5] += s * (4f * motion.intensity() + 14f * motion.intensity() * wave01);
                        pose[bi][3] += -5f * motion.intensity() - 6f * motion.intensity() * wave01;
                    }
                    case KIND_WING -> {
                        float w = SqueezeStruggle.appendageWaveDeg(seconds, motion, (int) s, 0, 32f);
                        pose[bi][4] += w * 1.15f;
                        pose[bi][5] += w * 0.55f;
                    }
                    case KIND_EAR -> {
                        if (motion.stiffen() && k == 0) pose[bi][3] += 18f * motion.intensity();
                        float w = SqueezeStruggle.appendageWaveDeg(seconds, motion, (int) s, k, k == 0 ? 14f : 8f);
                        pose[bi][5] += w;
                    }
                    case KIND_TAIL -> {
                        float w = SqueezeStruggle.appendageWaveDeg(seconds, motion, (int) s, k, k == 0 ? 22f : 12f);
                        pose[bi][4] += w * 0.9f;
                        pose[bi][5] += w * 0.45f;
                    }
                }
            }
            recomputeChain(pose, world, nodes, 0);

            // Smooth whole-chain outward root lift: in CLAMP mode, enforce the analytic swept-arm ceiling first.
            if (chain.kind == KIND_HAIR) {
                float armDelta = clampMode
                        ? sweptArmClearRoll(pose, world, nodes, s, sqActive, squeezeState, frame, arms)
                        : 0f;
                if (armDelta > 0f) {
                    pose[nodes[0].bone][5] += s * armDelta;
                    recomputeChain(pose, world, nodes, 0);
                }
                if (len >= 2) {
                    float room = Math.max(0f, 102f - s * pose[nodes[0].bone][5]);
                    float rootAdd = findMinClearShift(pose, world, nodes, 0, 0, len - 1,
                            5, s, room, sqActive, squeezeState, frame, arms, 1.5f);
                    if (rootAdd > 0f) {
                        pose[nodes[0].bone][5] += s * rootAdd;
                        recomputeChain(pose, world, nodes, 0);
                    }
                }
            }

            // Sequential root-to-tip clearance: bend onward along the surface instead of straight through it.
            for (int k = 0; k < len; k++) {
                var nd = nodes[k];
                if (nd.probes.length == 0) continue;
                if (chain.kind == KIND_HAIR) {
                    float maxAdd = k == 0 ? Math.max(0f, 102f - s * pose[nd.bone][5]) : 65f;
                    float dRoll = findMinClearShift(pose, world, nodes, k, k, k,
                            5, s, maxAdd, sqActive, squeezeState, frame, arms, 1.0f);
                    if (dRoll > 0f) {
                        pose[nd.bone][5] += s * dRoll;
                        recomputeChain(pose, world, nodes, k);
                    }
                } else if (chain.kind == KIND_BOW || chain.kind == KIND_TAIL) {
                    float dPitch = findMinClearShift(pose, world, nodes, k, k, k,
                            3, -1f, 50f, sqActive, squeezeState, frame, arms, 1.0f);
                    if (dPitch > 0f) {
                        pose[nd.bone][3] -= dPitch;
                        recomputeChain(pose, world, nodes, k);
                    }
                    if (chainPenetration(world, nodes, k, k, sqActive, squeezeState, frame, arms) > 0.01f) {
                        float dRoll = findMinClearShift(pose, world, nodes, k, k, k,
                                5, s, 50f, sqActive, squeezeState, frame, arms, 1.0f);
                        if (dRoll > 0f) {
                            pose[nd.bone][5] += s * dRoll;
                            recomputeChain(pose, world, nodes, k);
                        }
                    }
                } else {
                    int primaryAxis = chain.kind == KIND_WING ? 4 : 5;
                    float dPri = findMinClearShift(pose, world, nodes, k, k, k,
                            primaryAxis, s, 55f, sqActive, squeezeState, frame, arms, 1.0f);
                    if (dPri > 0f) {
                        pose[nd.bone][primaryAxis] += s * dPri;
                        recomputeChain(pose, world, nodes, k);
                    }
                    if (chainPenetration(world, nodes, k, k, sqActive, squeezeState, frame, arms) > 0.01f) {
                        float dBack = findMinClearShift(pose, world, nodes, k, k, k,
                                3, -1f, 40f, sqActive, squeezeState, frame, arms, 1.0f);
                        if (dBack > 0f) {
                            pose[nd.bone][3] -= dBack;
                            recomputeChain(pose, world, nodes, k);
                        }
                    }
                }
            }
        }
    }

    /**
     * Analytic C0-continuous outward roll (degrees) lifting a hanging hair chain above the matching-side
     * clamping arm's upper surface across its full Z span (no corner-drop snap when tips sway past +/-Z).
     */
    private float sweptArmClearRoll(float[][] pose, Matrix4f[] world, Node[] nodes, float side,
                                    boolean sqActive, SqueezeDeform.State sqState, SqueezeDeform.Frame frame,
                                    List<ArmBox> arms) {
        if (arms == null || arms.isEmpty()) return 0f;
        int rootIdx = nodes[0].bone;
        var rootBone = bones[rootIdx];
        vPos.set(rootBone.x, rootBone.y, rootBone.z);
        world[rootIdx].transformPosition(vPos);
        if (sqActive) sqState.warp(frame, vPos);
        float rx = vPos.x, ry = vPos.y;
        // Find matching-side clamping arm.
        ArmBox arm = null;
        float bestMatch = Float.NEGATIVE_INFINITY;
        for (var a : arms) {
            float cx = a.origin.x + 0.5f * a.hyMax * a.basis.m10;
            float score = side * cx;
            if (score > bestMatch) { bestMatch = score; arm = a; }
        }
        if (arm == null || bestMatch <= 0f) return 0f;
        // Evaluate maximum outward angle required for the arm's upper corners/edge samples (with margin).
        float maxNeedDeg = 0f;
        var b = arm.basis;
        for (int yi = 0; yi <= 6; yi++) {
            float ly = arm.hyMax * (yi / 6f);
            for (float sx : new float[]{-arm.hx - SWEEP_MARGIN, arm.hx + SWEEP_MARGIN}) {
                for (float sz : new float[]{-arm.hz - SWEEP_MARGIN, arm.hz + SWEEP_MARGIN}) {
                    float px = arm.origin.x + sx * b.m00 + ly * b.m10 + sz * b.m20;
                    float py = arm.origin.y + sx * b.m01 + ly * b.m11 + sz * b.m21;
                    float pz = arm.origin.z + sx * b.m02 + ly * b.m12 + sz * b.m22;
                    // Smoothly weight arm points in front of the lock's depth plane (avoids hard-cutoff jumps).
                    float wt = Math.clamp((pz - (vPos.z - 6.0f)) / 3.0f, 0f, 1f);
                    wt = wt * wt * (3f - 2f * wt);
                    if (wt <= 0f) continue;
                    float dx = side * (px - rx);
                    float dy = ry - py;
                    if (dy <= 0.1f) continue;
                    float deg = wt * (float) Math.toDegrees(Math.atan2(dx, dy));
                    if (deg > maxNeedDeg) maxNeedDeg = deg;
                }
            }
        }
        // Only apply the delta above the chain's already-desired root outward roll.
        float curOut = side * pose[rootIdx][5];
        return Math.max(0f, Math.min(92f, maxNeedDeg) - curOut);
    }

    /**
     * Monotonic coarse-scan + binary refinement along a single outward Euler channel to find the smallest
     * {@code add >= 0} (up to {@code maxAdd} degrees) that clears all vertices in {@code [checkFrom, checkTo]}.
     * Always searches outward from {@code 0}, guaranteeing continuity with respect to pressure and time.
     */
    private float findMinClearShift(float[][] pose, Matrix4f[] world, Node[] nodes,
                                    int editIdx, int checkFrom, int checkTo,
                                    int axis, float sign, float maxAdd,
                                    boolean sqActive, SqueezeDeform.State sqState, SqueezeDeform.Frame frame,
                                    List<ArmBox> arms, float stepDeg) {
        if (chainPenetration(world, nodes, checkFrom, checkTo, sqActive, sqState, frame, arms) <= 0f) return 0f;
        int bi = nodes[editIdx].bone;
        float orig = pose[bi][axis];
        float prev = 0f;
        float best = maxAdd;
        boolean found = false;
        for (float add = stepDeg; add <= maxAdd + 1e-4f; add += stepDeg) {
            float a = Math.min(add, maxAdd);
            pose[bi][axis] = orig + sign * a;
            recomputeChain(pose, world, nodes, editIdx);
            if (chainPenetration(world, nodes, checkFrom, checkTo, sqActive, sqState, frame, arms) <= 0f) {
                float lo = prev, hi = a;
                for (int it = 0; it < 5; it++) {
                    float mid = 0.5f * (lo + hi);
                    pose[bi][axis] = orig + sign * mid;
                    recomputeChain(pose, world, nodes, editIdx);
                    if (chainPenetration(world, nodes, checkFrom, checkTo, sqActive, sqState, frame, arms) <= 0f) hi = mid;
                    else lo = mid;
                }
                best = hi;
                found = true;
                break;
            }
            prev = a;
        }
        if (!found) {
            // Return the smallest outward shift reaching near the minimum residual penetration so a tiny
            // 0.001 graze never snaps the joint all the way to maxAdd on one frame and back on the next.
            float minPen = Float.POSITIVE_INFINITY;
            float[] pens = new float[(int) Math.ceil(maxAdd / stepDeg) + 2];
            float[] adds = new float[pens.length];
            int count = 0;
            for (float add = 0f; add <= maxAdd + 1e-4f && count < pens.length; add += stepDeg) {
                float a = Math.min(add, maxAdd);
                pose[bi][axis] = orig + sign * a;
                recomputeChain(pose, world, nodes, editIdx);
                float pen = chainPenetration(world, nodes, checkFrom, checkTo, sqActive, sqState, frame, arms);
                pens[count] = pen;
                adds[count] = a;
                if (pen < minPen) minPen = pen;
                count++;
                if (a >= maxAdd) break;
            }
            float tol = minPen + 0.015f;
            best = 0f;
            for (int i = 0; i < count; i++) {
                if (pens[i] <= tol) { best = adds[i]; break; }
            }
        }
        pose[bi][axis] = orig;
        recomputeChain(pose, world, nodes, editIdx);
        return best;
    }

    private float chainPenetration(Matrix4f[] world, Node[] nodes, int from, int to,
                                   boolean sqActive, SqueezeDeform.State sqState, SqueezeDeform.Frame frame,
                                   List<ArmBox> arms) {
        int end = Math.min(to, nodes.length - 1);
        float worst = 0f;
        for (int k = from; k <= end; k++) {
            var nd = nodes[k];
            for (int i = 0; i < nd.probes.length; i++) {
                int v = nd.probes[i];
                Skin.base(v, vPos, vTmp, rest, bindings, world, null, 0f, null, noFeatures, noFeatureTransforms);
                // 1) Squeezed body test: exact in pre-warp body-local space because SqueezeDeform.warp is bijective.
                if (nd.bodyNeed[i] >= 0f) {
                    bodyRestFromNow.transformPosition(vPos, vRest);
                    float bodySd = sdf.signedDist(vRest.x, vRest.y, vRest.z);
                    float bodyPen = nd.bodyNeed[i] - bodySd;
                    if (bodyPen > worst) worst = bodyPen;
                }
                // 2) Arm test: apply SqueezeDeform.warp so vPos is in exact drawn model space.
                if (arms != null && !arms.isEmpty()) {
                    if (sqActive) sqState.warp(frame, vPos);
                    for (int ai = 0; ai < arms.size(); ai++) {
                        float ap = arms.get(ai).depth(vPos, ARM_MARGIN);
                        if (ap > worst) worst = ap;
                    }
                }
            }
        }
        return worst;
    }

    private void recomputeChain(float[][] pose, Matrix4f[] world, Node[] nodes, int startIdx) {
        for (int k = startIdx; k < nodes.length; k++) {
            int bi = nodes[k].bone;
            var bone = bones[bi];
            Compose.local(local.identity(), bone, pose[bi]);
            if (bone.parent < 0) world[bi].set(local);
            else world[bi].set(world[bone.parent]).mul(local);
        }
    }

    /** Limp gravity droop for collapsed/dead bodies in hand (unchanged from original YukkuriModel behavior). */
    public void applyCollapsed(float[][] pose) {
        if (bodyBone >= 0) pose[bodyBone][3] += 4f;
        for (var c : chains) {
            for (var nd : c.nodes) {
                int bi = nd.bone;
                switch (c.kind) {
                    case KIND_HAIR, KIND_BOW -> {
                        if (nd.depth == 0) {
                            pose[bi][3] += 4f;
                            pose[bi][5] += nd.side * 6f;
                        }
                    }
                    case KIND_WING -> pose[bi][5] += nd.side * 28f;
                    case KIND_EAR -> {
                        pose[bi][3] += 26f;
                        pose[bi][5] += nd.side * 22f;
                    }
                    case KIND_TAIL -> pose[bi][3] -= 22f;
                }
            }
        }
    }

    private static int trailingNumber(String name, int fallback) {
        int end = name.length(), start = end;
        while (start > 0 && Character.isDigit(name.charAt(start - 1))) start--;
        if (start == end) return fallback;
        int val = 0;
        for (int i = start; i < end; i++) val = val * 10 + (name.charAt(i) - '0');
        return val;
    }

    private static long packPos(float x, float y, float z) {
        long ix = Math.round(x * 100f) & 0x1FFFFFL;
        long iy = Math.round(y * 100f) & 0x1FFFFFL;
        long iz = Math.round(z * 100f) & 0x1FFFFFL;
        return (ix << 42) | (iy << 21) | iz;
    }

    /** Compact trilinear signed distance field of the closed rest body_surface mesh (+outside, -inside). */
    static final class BodySdf {
        private final float x0, y0, z0, dx, dy, dz, invDx, invDy, invDz;
        private final float[] values;
        private final int nx, ny, nz;

        private BodySdf(float x0, float y0, float z0, float dx, float dy, float dz, int nx, int ny, int nz, float[] values) {
            this.x0 = x0; this.y0 = y0; this.z0 = z0;
            this.dx = dx; this.dy = dy; this.dz = dz;
            this.invDx = 1f / dx; this.invDy = 1f / dy; this.invDz = 1f / dz;
            this.nx = nx; this.ny = ny; this.nz = nz;
            this.values = values;
        }

        static BodySdf build(float[] rest, List<Integer> bodyVerts) {
            int nt = bodyVerts.size() / 3;
            float[] tris = new float[nt * 9];
            float[] minx = new float[nt], maxx = new float[nt];
            float[] miny = new float[nt], maxy = new float[nt];
            float[] minz = new float[nt], maxz = new float[nt];
            float gx0 = Float.POSITIVE_INFINITY, gx1 = Float.NEGATIVE_INFINITY;
            float gy0 = Float.POSITIVE_INFINITY, gy1 = Float.NEGATIVE_INFINITY;
            float gz0 = Float.POSITIVE_INFINITY, gz1 = Float.NEGATIVE_INFINITY;
            for (int t = 0; t < nt; t++) {
                int i0 = bodyVerts.get(t * 3) * 8, i1 = bodyVerts.get(t * 3 + 1) * 8, i2 = bodyVerts.get(t * 3 + 2) * 8;
                int k = t * 9;
                tris[k] = rest[i0]; tris[k + 1] = rest[i0 + 1]; tris[k + 2] = rest[i0 + 2];
                tris[k + 3] = rest[i1]; tris[k + 4] = rest[i1 + 1]; tris[k + 5] = rest[i1 + 2];
                tris[k + 6] = rest[i2]; tris[k + 7] = rest[i2 + 1]; tris[k + 8] = rest[i2 + 2];
                minx[t] = Math.min(tris[k], Math.min(tris[k + 3], tris[k + 6]));
                maxx[t] = Math.max(tris[k], Math.max(tris[k + 3], tris[k + 6]));
                miny[t] = Math.min(tris[k + 1], Math.min(tris[k + 4], tris[k + 7]));
                maxy[t] = Math.max(tris[k + 1], Math.max(tris[k + 4], tris[k + 7]));
                minz[t] = Math.min(tris[k + 2], Math.min(tris[k + 5], tris[k + 8]));
                maxz[t] = Math.max(tris[k + 2], Math.max(tris[k + 5], tris[k + 8]));
                gx0 = Math.min(gx0, minx[t]); gx1 = Math.max(gx1, maxx[t]);
                gy0 = Math.min(gy0, miny[t]); gy1 = Math.max(gy1, maxy[t]);
                gz0 = Math.min(gz0, minz[t]); gz1 = Math.max(gz1, maxz[t]);
            }
            if (nt == 0) return new BodySdf(0, 0, 0, 1, 1, 1, 2, 2, 2, new float[]{10, 10, 10, 10, 10, 10, 10, 10});
            float bx0 = gx0 - SDF_PAD, bx1 = gx1 + SDF_PAD;
            float by0 = gy0 - SDF_PAD, by1 = gy1 + SDF_PAD;
            float bz0 = gz0 - SDF_PAD, bz1 = gz1 + SDF_PAD;
            int n = SDF_N;
            float dx = (bx1 - bx0) / (n - 1), dy = (by1 - by0) / (n - 1), dz = (bz1 - bz0) / (n - 1);
            float[] vals = new float[n * n * n];
            for (int iz = 0; iz < n; iz++) {
                float pz = bz0 + iz * dz;
                for (int iy = 0; iy < n; iy++) {
                    float py = by0 + iy * dy;
                    for (int ix = 0; ix < n; ix++) {
                        float px = bx0 + ix * dx;
                        boolean inside = inside(px, py, pz, gx0, gx1, gy0, gy1, gz0, gz1, tris, minx, maxx, miny, maxy, minz, maxz);
                        float dist = closestDist(px, py, pz, tris, minx, maxx, miny, maxy, minz, maxz);
                        vals[(iz * n + iy) * n + ix] = inside ? -dist : dist;
                    }
                }
            }
            return new BodySdf(bx0, by0, bz0, dx, dy, dz, n, n, n, vals);
        }

        float depthIfInside(float x, float y, float z) {
            float sd = signedDist(x, y, z);
            return sd < 0f ? -sd : 0f;
        }

        /** Trilinear signed distance (+outside, -inside), smoothly clamped outside the padded grid box. */
        float signedDist(float x, float y, float z) {
            float fx = (x - x0) * invDx;
            float fy = (y - y0) * invDy;
            float fz = (z - z0) * invDz;
            float cx = Math.clamp(fx, 0f, nx - 1.0001f);
            float cy = Math.clamp(fy, 0f, ny - 1.0001f);
            float cz = Math.clamp(fz, 0f, nz - 1.0001f);
            int ix = (int) cx, iy = (int) cy, iz = (int) cz;
            float tx = cx - ix, ty = cy - iy, tz = cz - iz;
            int row = nx, slice = nx * ny;
            int b = iz * slice + iy * row + ix;
            float c00 = values[b] + (values[b + 1] - values[b]) * tx;
            float c10 = values[b + row] + (values[b + row + 1] - values[b + row]) * tx;
            float c01 = values[b + slice] + (values[b + slice + 1] - values[b + slice]) * tx;
            float c11 = values[b + slice + row] + (values[b + slice + row + 1] - values[b + slice + row]) * tx;
            float d0 = c00 + (c10 - c00) * ty;
            float d1 = c01 + (c11 - c01) * ty;
            float base = d0 + (d1 - d0) * tz;
            // Outside padded bounds add Euclidean excess distance so gradient remains positive.
            float ox = Math.max(0f, Math.max(-fx * dx, (fx - (nx - 1)) * dx));
            float oy = Math.max(0f, Math.max(-fy * dy, (fy - (ny - 1)) * dy));
            float oz = Math.max(0f, Math.max(-fz * dz, (fz - (nz - 1)) * dz));
            if (ox > 0f || oy > 0f || oz > 0f) return base + (float) Math.sqrt(ox * ox + oy * oy + oz * oz);
            return base;
        }

        private static boolean inside(float px, float py, float pz,
                                      float gx0, float gx1, float gy0, float gy1, float gz0, float gz1,
                                      float[] tris, float[] minx, float[] maxx, float[] miny, float[] maxy, float[] minz, float[] maxz) {
            if (px <= gx0 || px >= gx1 || py <= gy0 || py >= gy1 || pz <= gz0 || pz >= gz1) return false;
            int votes = 0;
            if ((rayX(px, py + 1.37e-4f, pz + 2.11e-4f, tris, minx, maxx, miny, maxy, minz, maxz) & 1) == 1) votes++;
            if ((rayY(px + 1.73e-4f, py, pz + 1.19e-4f, tris, minx, maxx, miny, maxy, minz, maxz) & 1) == 1) votes++;
            if ((rayZ(px + 1.07e-4f, py + 2.33e-4f, pz, tris, minx, maxx, miny, maxy, minz, maxz) & 1) == 1) votes++;
            return votes >= 2;
        }

        private static int rayX(float px, float py, float pz, float[] tris,
                                float[] minx, float[] maxx, float[] miny, float[] maxy, float[] minz, float[] maxz) {
            int hits = 0;
            for (int t = 0; t < minx.length; t++) {
                if (maxx[t] < px || py < miny[t] || py > maxy[t] || pz < minz[t] || pz > maxz[t]) continue;
                int k = t * 9;
                float y0 = tris[k + 1], z0 = tris[k + 2], y1 = tris[k + 4], z1 = tris[k + 5], y2 = tris[k + 7], z2 = tris[k + 8];
                float d = (y1 - y0) * (z2 - z0) - (z1 - z0) * (y2 - y0);
                if (Math.abs(d) < 1e-8f) continue;
                float u = ((py - y0) * (z2 - z0) - (pz - z0) * (y2 - y0)) / d;
                float v = ((y1 - y0) * (pz - z0) - (z1 - z0) * (py - y0)) / d;
                if (u >= 0f && v >= 0f && u + v <= 1f && tris[k] * (1f - u - v) + tris[k + 3] * u + tris[k + 6] * v > px) hits++;
            }
            return hits;
        }

        private static int rayY(float px, float py, float pz, float[] tris,
                                float[] minx, float[] maxx, float[] miny, float[] maxy, float[] minz, float[] maxz) {
            int hits = 0;
            for (int t = 0; t < minx.length; t++) {
                if (maxy[t] < py || px < minx[t] || px > maxx[t] || pz < minz[t] || pz > maxz[t]) continue;
                int k = t * 9;
                float x0 = tris[k], z0 = tris[k + 2], x1 = tris[k + 3], z1 = tris[k + 5], x2 = tris[k + 6], z2 = tris[k + 8];
                float d = (x1 - x0) * (z2 - z0) - (z1 - z0) * (x2 - x0);
                if (Math.abs(d) < 1e-8f) continue;
                float u = ((px - x0) * (z2 - z0) - (pz - z0) * (x2 - x0)) / d;
                float v = ((x1 - x0) * (pz - z0) - (z1 - z0) * (px - x0)) / d;
                if (u >= 0f && v >= 0f && u + v <= 1f && tris[k + 1] * (1f - u - v) + tris[k + 4] * u + tris[k + 7] * v > py) hits++;
            }
            return hits;
        }

        private static int rayZ(float px, float py, float pz, float[] tris,
                                float[] minx, float[] maxx, float[] miny, float[] maxy, float[] minz, float[] maxz) {
            int hits = 0;
            for (int t = 0; t < minx.length; t++) {
                if (maxz[t] < pz || px < minx[t] || px > maxx[t] || py < miny[t] || py > maxy[t]) continue;
                int k = t * 9;
                float x0 = tris[k], y0 = tris[k + 1], x1 = tris[k + 3], y1 = tris[k + 4], x2 = tris[k + 6], y2 = tris[k + 7];
                float d = (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0);
                if (Math.abs(d) < 1e-8f) continue;
                float u = ((px - x0) * (y2 - y0) - (py - y0) * (x2 - x0)) / d;
                float v = ((x1 - x0) * (py - y0) - (y1 - y0) * (px - x0)) / d;
                if (u >= 0f && v >= 0f && u + v <= 1f && tris[k + 2] * (1f - u - v) + tris[k + 5] * u + tris[k + 8] * v > pz) hits++;
            }
            return hits;
        }

        private static float closestDist(float px, float py, float pz, float[] tris,
                                         float[] minx, float[] maxx, float[] miny, float[] maxy, float[] minz, float[] maxz) {
            float bestSq = Float.POSITIVE_INFINITY;
            for (int t = 0; t < minx.length; t++) {
                float dx = Math.max(0f, Math.max(minx[t] - px, px - maxx[t]));
                float dy = Math.max(0f, Math.max(miny[t] - py, py - maxy[t]));
                float dz = Math.max(0f, Math.max(minz[t] - pz, pz - maxz[t]));
                if (dx * dx + dy * dy + dz * dz >= bestSq) continue;
                int k = t * 9;
                float dSq = distPointTriSq(px, py, pz,
                        tris[k], tris[k + 1], tris[k + 2],
                        tris[k + 3], tris[k + 4], tris[k + 5],
                        tris[k + 6], tris[k + 7], tris[k + 8]);
                if (dSq < bestSq) bestSq = dSq;
            }
            return (float) Math.sqrt(bestSq);
        }

        private static float distPointTriSq(float px, float py, float pz,
                                            float ax, float ay, float az,
                                            float bx, float by, float bz,
                                            float cx, float cy, float cz) {
            float abx = bx - ax, aby = by - ay, abz = bz - az;
            float acx = cx - ax, acy = cy - ay, acz = cz - az;
            float apx = px - ax, apy = py - ay, apz = pz - az;
            float d1 = abx * apx + aby * apy + abz * apz;
            float d2 = acx * apx + acy * apy + acz * apz;
            if (d1 <= 0f && d2 <= 0f) return apx * apx + apy * apy + apz * apz;
            float bpx = px - bx, bpy = py - by, bpz = pz - bz;
            float d3 = abx * bpx + aby * bpy + abz * bpz;
            float d4 = acx * bpx + acy * bpy + acz * bpz;
            if (d3 >= 0f && d4 <= d3) return bpx * bpx + bpy * bpy + bpz * bpz;
            float vc = d1 * d4 - d3 * d2;
            if (vc <= 0f && d1 >= 0f && d3 <= 0f) {
                float v = d1 / (d1 - d3);
                float dx = ax + v * abx - px, dy = ay + v * aby - py, dz = az + v * abz - pz;
                return dx * dx + dy * dy + dz * dz;
            }
            float cpx = px - cx, cpy = py - cy, cpz = pz - cz;
            float d5 = abx * cpx + aby * cpy + abz * cpz;
            float d6 = acx * cpx + acy * cpy + acz * cpz;
            if (d6 >= 0f && d5 <= d6) return cpx * cpx + cpy * cpy + cpz * cpz;
            float vb = d5 * d2 - d1 * d6;
            if (vb <= 0f && d2 >= 0f && d6 <= 0f) {
                float w = d2 / (d2 - d6);
                float dx = ax + w * acx - px, dy = ay + w * acy - py, dz = az + w * acz - pz;
                return dx * dx + dy * dy + dz * dz;
            }
            float va = d3 * d6 - d5 * d4;
            if (va <= 0f && (d4 - d3) >= 0f && (d5 - d6) >= 0f) {
                float w = (d4 - d3) / ((d4 - d3) + (d5 - d6));
                float dx = bx + w * (cx - bx) - px, dy = by + w * (cy - by) - py, dz = bz + w * (cz - bz) - pz;
                return dx * dx + dy * dy + dz * dz;
            }
            float denom = 1f / (va + vb + vc);
            float v = vb * denom, w = vc * denom;
            float dx = ax + abx * v + acx * w - px, dy = ay + aby * v + acy * w - py, dz = az + abz * v + acz * w - pz;
            return dx * dx + dy * dy + dz * dz;
        }
    }
}
