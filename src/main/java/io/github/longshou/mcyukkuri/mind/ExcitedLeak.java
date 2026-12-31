package io.github.longshou.mcyukkuri.mind;

import java.util.HashMap;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Pure physiological leak model: one continuous question asked by every strong emotion or sensation stimulus.
 * Replaces the old discrete stage/stimulus table. Zero Minecraft imports so tests run deterministically.
 */
public final class ExcitedLeak {
    public static final String STARTLE_FACE = "leak_startle", FLOW_FACE = "leak_flow";
    public static final String PUDDLE = "excited_leak";
    public static final float STARTLED_FALL_DISTANCE = 1.5f;
    public static final int TRACE_LIFETIME = 800, TRACE_FADE_TICKS = 200;
    public static final int COOLDOWN_TICKS = 1200;
    /** Immediately after a real voluntary relief, a body cannot leak at all; ramps smoothly up to full over the next 20 s. */
    public static final int FRESH_RELIEF_TICKS = 400, RELIEF_RECOVERY_TICKS = 400;
    /** Minimum effective shock needed before the body even considers letting go. */
    public static final float MIN_SHOCK = 0.08f;
    public static final float MAX_CHANCE = 0.92f;
    public static final float STREAM_LIFT = .01f;
    /** Ticks of squeezing after which the time it has lasted weighs no more. */
    public static final int SQUEEZE_WEAR_TICKS = 160;

    /**
     * What a squeeze is to the bladder: how hard the hand presses (0..1), how long it has been squeezing and how much the body
     * fears the one squeezing (0..1). It comes as hard as it is ({@code suddenness} 1), and no hand at all is no stimulus.
     */
    public static float squeezeIntensity(float force, int ticks, float fear) {
        float lasted = Math.clamp(ticks / (float) SQUEEZE_WEAR_TICKS, 0f, 1f);
        return Math.clamp(force, 0f, 1f) * Math.clamp(.35f + .5f * lasted + .25f * Math.clamp(fear, 0f, 1f), 0f, 1f);
    }

    /** How long (ticks) a squeezed body that is giving way still holds it in: the more self-control, the longer. */
    public static int holdInTicks(int selfControl) {
        return 24 + Math.round(36f * Math.clamp(selfControl / 100f, 0f, 1f));
    }

    /** The face it holds it in with, the full bladder's own: a self-controlled one sets itself to endure, another's face crumples. */
    public static String holdInFace(int selfControl) {
        return selfControl >= 50 ? "endure" : "pressed_teary";
    }

    /**
     * All live body and stimulus facts for a single continuous leak question.
     *
     * @param urine             current bladder fullness (0..100)
     * @param ticksSinceRelieved ticks elapsed since last voluntary urine relief ({@link Long#MAX_VALUE} if never yet)
     * @param growth            continuous developmental maturity from 0 (newborn baby) to 1 (grown adult)
     * @param intensity         strength of the triggering stimulus (0..1)
     * @param suddenness        how abruptly the stimulus hit (0..1)
     * @param selfControl       effective self-control axis (0..100)
     * @param boldness          effective boldness axis (0..100)
     * @param energy            current energy (0..100); lower means more tired
     * @param asleep            true while sleeping
     * @param illOrWeak         true when wounded-weak, sick, poisoned, moldy, or dying
     * @param heldOrSqueezed    true when gripped, lifted tightly, pinned, strapped, hooked, or vibrated
     * @param joy               true for a joyful stimulus (giggles/satisfied face instead of startle/teary)
     */
    public record Inputs(float urine, long ticksSinceRelieved, float growth, float intensity, float suddenness,
                         int selfControl, int boldness, float energy, boolean asleep, boolean illOrWeak,
                         boolean heldOrSqueezed, boolean joy) {
        public static Inputs of(float urine, long ticksSinceRelieved, float growth, float intensity, float suddenness,
                                int selfControl, int boldness, float energy, boolean asleep, boolean illOrWeak,
                                boolean heldOrSqueezed) {
            return new Inputs(urine, ticksSinceRelieved, growth, intensity, suddenness,
                    selfControl, boldness, energy, asleep, illOrWeak, heldOrSqueezed, false);
        }
    }

    /** Derived stimulus strength/suddenness/joy from an emotion channel and unease/course magnitude. */
    public record StimulusParams(float intensity, float suddenness, boolean joy) {}

    public record Outcome(float roll, float chance, Beat beat) {}

    public record Beat(long start, long flowAt, long puddleAt, long endAt, float width, float amount,
                       boolean joy, boolean deliberate, String afterFace) {
        public Beat(long start, long flowAt, long puddleAt, long endAt, float width, float amount, boolean joy) {
            this(start, flowAt, puddleAt, endAt, width, amount, joy, false, joy ? "satisfied" : "side_teary");
        }
        public Beat(long start, long flowAt, long puddleAt, long endAt, float width, float amount, boolean joy, boolean deliberate) {
            this(start, flowAt, puddleAt, endAt, width, amount, joy, deliberate,
                    deliberate ? "smug" : joy ? "satisfied" : "side_teary");
        }

        boolean cooling(long now) { return now < start + COOLDOWN_TICKS; }

        public String face(long now) {
            if (deliberate) return now < endAt ? "smug" : "";
            if (now < flowAt) return STARTLE_FACE;
            if (now < puddleAt) return FLOW_FACE;
            if (now < endAt) return afterFace == null || afterFace.isEmpty() ? (joy ? "satisfied" : "side_teary") : afterFace;
            return "";
        }
    }

    /**
     * One continuous probability in [0, {@link #MAX_CHANCE}]:
     * - empty bladder or freshly relieved -> strictly 0
     * - scales up with fullness, stimulus shock, fatigue, sleep, illness/weakness, and being held/squeezed
     * - scales down steeply with age (growth), self-control, and boldness so adults leak only in extremes.
     */
    public static float chance(Inputs in) {
        if (in.urine() <= 0f || in.ticksSinceRelieved() < FRESH_RELIEF_TICKS) return 0f;
        float intensity = Math.clamp(in.intensity(), 0f, 1f);
        float suddenness = Math.clamp(in.suddenness(), 0f, 1f);
        float shock = Math.clamp(intensity * (0.40f + 0.60f * suddenness), 0f, 1f);
        if (shock < MIN_SHOCK) return 0f;

        float fill = (float) Math.pow(Math.clamp(in.urine() / 80f, 0f, 1f), 1.15);
        float recovered = Math.clamp((in.ticksSinceRelieved() - FRESH_RELIEF_TICKS) / (float) RELIEF_RECOVERY_TICKS, 0f, 1f);
        float age = Math.clamp(in.growth(), 0f, 1f);
        float ctrl = Math.clamp(in.selfControl() / 100f, 0f, 1f);
        float brave = Math.clamp(in.boldness() / 100f, 0f, 1f);
        float tired = Math.clamp((100f - in.energy()) / 100f, 0f, 1f);

        float z = -1.2f
                - 2.7f * age
                + 3.4f * shock
                - 1.8f * ctrl
                - 0.8f * brave
                + 1.0f * tired
                + (in.asleep() ? 0.9f : 0f)
                + (in.illOrWeak() ? 0.9f : 0f)
                + (in.heldOrSqueezed() ? 1.1f : 0f);
        if (in.urine() > 65f) z += 0.9f * Math.clamp((in.urine() - 65f) / 35f, 0f, 1f);
        float raw = 1f / (1f + (float) Math.exp(-z));
        return Math.clamp(fill * recovered * raw, 0f, MAX_CHANCE);
    }

    /** Flow duration (ticks): younger and less self-controlled bodies leak slightly longer. */
    public static int flowTicks(float growth, int selfControl) {
        float age = Math.clamp(growth, 0f, 1f);
        float impulse = 1f - Math.clamp(selfControl / 100f, 0f, 1f);
        return Math.round(20f + 20f * (1f - age) + 20f * impulse);
    }

    public static float portion(float growth, int selfControl, float urine) {
        return Math.min(Math.max(0f, urine), flowTicks(growth, selfControl) * 0.5f);
    }

    public static float width(float growth, int selfControl, float bodyWidth, float released) {
        float impulse = 1f - Math.clamp(selfControl / 100f, 0f, 1f);
        float maxPortion = Math.max(0.5f, flowTicks(growth, selfControl) * 0.5f);
        float full = Math.max(.12f, bodyWidth * (.5f + .2f * impulse));
        return full * (float) Math.sqrt(Math.max(0f, released) / maxPortion);
    }

    /** Maps any shared emotion event magnitude/channel into continuous stimulus strength and suddenness. */
    public static StimulusParams fromEvent(String channelName, float mag, boolean isJoy, float joyPower) {
        if (isJoy) {
            return new StimulusParams(Math.clamp(0.25f + 0.65f * joyPower, 0f, 1f), 0.55f, true);
        }
        if (channelName == null) return null;
        return switch (channelName) {
            case "TERROR", "WITNESS" -> new StimulusParams(Math.clamp(0.35f + mag / 15f, 0f, 1f), 0.75f, false);
            case "PAIN" -> new StimulusParams(Math.clamp(0.30f + mag / 12f, 0f, 1f), 0.80f, false);
            case "HUMILIATION" -> new StimulusParams(Math.clamp(0.28f + mag / 16f, 0f, 1f), 0.65f, false);
            case "LOSS", "DREAD" -> new StimulusParams(Math.clamp(0.30f + mag / 28f, 0f, 1f), 0.60f, false);
            default -> null;
        };
    }

    /** Matches origin/main MindLife mood activation: only fright, insult, and praise spike activation. */
    public static boolean startsMood(String eventName) {
        return "FRIGHTENED".equals(eventName) || "INSULTED".equals(eventName) || "PRAISED".equals(eventName);
    }

    /** Matches origin/main MindLife flinch rule: fresh TERROR-channel frights always flinch. */
    public static boolean shouldFlinch(boolean fresh, String channelName) {
        return fresh && "TERROR".equals(channelName);
    }

    /** Effective shock used to pick the strongest stimulus when several channels fire in one tick. */
    public static float shock(float intensity, float suddenness) {
        return Math.clamp(intensity, 0f, 1f) * (0.40f + 0.60f * Math.clamp(suddenness, 0f, 1f));
    }

    /**
     * Pure event deduplicator:
     * - Multiple calls/channels in one tick collapse into a single roll using the strongest shock.
     * - A dry (or flowing) outcome blocks every contributing event key until its hold window expires.
     */
    public static final class EventDeduper {
        public record Pending(float intensity, float suddenness, boolean joy, String label, float shock,
                              Map<String, Long> keys) {}

        private final Map<String, Long> heldUntil = new HashMap<>();
        private Pending pending;

        public boolean offer(String eventKey, float intensity, float suddenness, boolean joy,
                             String label, long holdTicks, long now) {
            prune(now);
            String key = eventKey == null || eventKey.isBlank()
                    ? (label == null || label.isBlank() ? "stimulus" : label) : eventKey;
            Long until = heldUntil.get(key);
            if (until != null && now < until) return false;
            float s = shock(intensity, suddenness);
            long hold = Math.max(1L, holdTicks);
            if (pending == null) {
                var keys = new HashMap<String, Long>();
                keys.put(key, hold);
                pending = new Pending(intensity, suddenness, joy, label, s, keys);
            } else {
                pending.keys().merge(key, hold, Math::max);
                if (s > pending.shock()) {
                    pending = new Pending(intensity, suddenness, joy, label, s, pending.keys());
                }
            }
            return true;
        }

        public boolean hasPending() { return pending != null; }

        public Pending consumePending() {
            var out = pending;
            pending = null;
            return out;
        }

        public void clearPending() { pending = null; }

        public void recordHandled(Pending handled, long now) {
            if (handled == null) return;
            for (var e : handled.keys().entrySet()) {
                long expires = now + e.getValue();
                heldUntil.merge(e.getKey(), expires, Math::max);
            }
            prune(now);
        }

        public boolean isHeld(String eventKey, long now) {
            prune(now);
            Long until = heldUntil.get(eventKey);
            return until != null && now < until;
        }

        private void prune(long now) {
            heldUntil.entrySet().removeIf(e -> now >= e.getValue());
        }
    }

    public static Outcome roll(Inputs in, long seed, long now, float bodyWidth) {
        float chance = chance(in);
        var random = new SplittableRandom(seed);
        float roll = random.nextFloat();
        if (chance <= 0f || roll >= chance) return new Outcome(roll, chance, null);
        float amount = portion(in.growth(), in.selfControl(), in.urine());
        if (amount <= 0f) return new Outcome(roll, chance, null);
        long flowAt = now + random.nextInt(6, 11);
        long puddleAt = flowAt + flowTicks(in.growth(), in.selfControl());
        return new Outcome(roll, chance, new Beat(now, flowAt, puddleAt, puddleAt + random.nextInt(60, 101),
                width(in.growth(), in.selfControl(), bodyWidth, amount), amount, in.joy(), false));
    }

    public static int opacity(long ticksSincePuddle) {
        return Math.round(255 * Math.clamp((TRACE_LIFETIME - ticksSincePuddle) / (float) TRACE_FADE_TICKS, 0f, 1f));
    }

    public static int opacity(String expression, boolean hasTrace, long ticksSincePuddle) {
        if (FLOW_FACE.equals(expression)) return 255;
        return hasTrace ? opacity(ticksSincePuddle) : 0;
    }

    public static int soleOpacity(int traceOpacity, float puff, boolean supine) {
        return puff > 0 && !supine ? 0 : traceOpacity;
    }

    public static double puddleReach(float width) { return .2 * width; }

    private ExcitedLeak() {}
}
