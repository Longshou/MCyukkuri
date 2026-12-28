package io.github.longshou.mcyukkuri.body;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.component.SyncSlot;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataSerializers;

/**
 * Server-owned long-term physiological conditions (no grades: each condition is a value in {@code [0, max]}, an active flag
 * with hysteresis, one look, and smooth debuffs lerped from {@code [mild, worst]}).
 * One {@code int} sync slot carries the active bitmask to clients and observers.
 */
public final class Conditions {
    /** Matches {@code MindLife.SAMPLE}: 100 loaded ticks = 5 real seconds = 1/12 real minute. */
    public static final int SAMPLE = 100;
    private static final float MINUTES_PER_SAMPLE = SAMPLE / 1200f;
    private static final List<ConditionRule> RULES = List.of(new MalnutritionRule());

    /** One bit per condition in {@code conditions.json} order (up to 32 conditions, zero grades). */
    public static final SyncSlot<Integer> ACTIVE_MASK = new SyncSlot<>(EntityDataSerializers.INT, () -> 0);

    private final YukkuriEntity entity;
    private final Map<String, Float> loads = new HashMap<>();
    private final Map<String, String> causes = new HashMap<>();
    private int activeMask;
    private int noticedMask;
    private int careTicks;
    private int sampleTicks;
    private ConditionData.Effects effects = ConditionData.Effects.NONE;

    public Conditions(YukkuriEntity entity) { this.entity = entity; }

    public boolean active(String id) {
        int mask = ConditionTable.current().maskOf(id);
        return mask != 0 && (activeMask & mask) != 0;
    }

    public boolean malnourished() { return active(MalnutritionRule.ID); }
    public boolean blocksConception() { return effects.blocksConception(); }
    public float load(String id) { return loads.getOrDefault(id, 0f); }
    public String cause(String id) { return active(id) ? causes.getOrDefault(id, "") : ""; }
    public ConditionData.Effects effects() { return effects; }

    public void tick() {
        if (entity.level().isClientSide || !entity.isAlive() || entity.inert()) return;
        if (careTicks > 0) careTicks--;
        if (activeMask != noticedMask) notice();
        if (++sampleTicks < SAMPLE) return;
        sampleTicks = 0;
        ConditionData.Table table = ConditionTable.current();
        if (table.specs().isEmpty()) return;
        ConditionRule.Inputs in = inputs();
        boolean changed = false;
        for (ConditionRule rule : RULES) {
            ConditionData.Spec spec = table.get(rule.id());
            if (spec == null) continue;
            float delta = rule.deltaPerMinute(in) * MINUTES_PER_SAMPLE;
            if (delta != 0f) changed |= applyDelta(spec, delta, delta > 0f ? "hunger" : "recover");
        }
        if (changed) refresh(table);
    }

    public void ate(boolean grassLike, boolean scrap, boolean waste, boolean fineOrTreat) {
        if (entity.level().isClientSide || !entity.isAlive()) return;
        if (fineOrTreat && !waste) careTicks = MalnutritionRule.CARE_BOOST_TICKS;
        ConditionData.Table table = ConditionTable.current();
        ConditionRule.Inputs in = inputs();
        ConditionRule.FoodEvent food = new ConditionRule.FoodEvent(grassLike, scrap, waste, fineOrTreat);
        boolean changed = false;
        for (ConditionRule rule : RULES) {
            ConditionData.Spec spec = table.get(rule.id());
            if (spec == null) continue;
            float delta = rule.foodDelta(loads.getOrDefault(spec.id(), 0f), food, in, spec);
            if (delta != 0f) changed |= applyDelta(spec, delta, waste ? "waste" : scrap ? "scrap" : "grass");
        }
        if (changed) refresh(table);
    }

    public void spike(String id, float amount, String cause) {
        if (entity.level().isClientSide || !entity.isAlive() || !Float.isFinite(amount) || amount <= 0f) return;
        ConditionData.Table table = ConditionTable.current();
        ConditionData.Spec spec = table.get(id);
        if (spec == null) return;
        if (applyDelta(spec, amount, cause)) refresh(table);
    }

    /** Direct setter for scenario setup and status commands. */
    public void setLoad(String id, float value, String cause) {
        if (entity.level().isClientSide || !Float.isFinite(value)) return;
        ConditionData.Table table = ConditionTable.current();
        ConditionData.Spec spec = table.get(id);
        if (spec == null) return;
        float before = loads.getOrDefault(id, 0f);
        if (applyDelta(spec, value - before, cause)) refresh(table);
    }

    /** Direct cause setter for scenario setup on an already-active condition. */
    public void setCause(String id, String cause) {
        if (entity.level().isClientSide || !active(id)) return;
        if (cause == null || cause.isEmpty()) causes.remove(id);
        else causes.put(id, cause);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        CompoundTag entries = new CompoundTag();
        for (var entry : loads.entrySet()) {
            if (entry.getValue() > 0f) entries.putFloat(entry.getKey(), entry.getValue());
        }
        if (!entries.isEmpty()) tag.put("Loads", entries);
        if (!causes.isEmpty()) {
            CompoundTag causeTags = new CompoundTag();
            for (var entry : causes.entrySet()) {
                if (active(entry.getKey()) && !entry.getValue().isEmpty()) causeTags.putString(entry.getKey(), entry.getValue());
            }
            if (!causeTags.isEmpty()) tag.put("Causes", causeTags);
        }
        if (activeMask != 0) tag.putInt("Active", activeMask);
        if (careTicks > 0) tag.putInt("CareTicks", careTicks);
        return tag;
    }

    public void load(CompoundTag tag) {
        loads.clear();
        causes.clear();
        activeMask = 0;
        careTicks = 0;
        if (tag != null && !tag.isEmpty()) {
            CompoundTag entries = tag.getCompound("Loads");
            for (String key : entries.getAllKeys()) {
                float value = entries.getFloat(key);
                if (Float.isFinite(value) && value > 0f) loads.put(key, value);
            }
            CompoundTag causeTags = tag.getCompound("Causes");
            for (String key : causeTags.getAllKeys()) {
                String value = causeTags.getString(key);
                if (!value.isEmpty()) causes.put(key, value);
            }
            activeMask = tag.getInt("Active");
            careTicks = Math.max(0, tag.getInt("CareTicks"));
        }
        ConditionData.Table table = ConditionTable.current();
        int valid = 0;
        for (ConditionData.Spec spec : table.specs()) {
            float load = Math.clamp(loads.getOrDefault(spec.id(), 0f), 0f, spec.max());
            if (load > 0f) loads.put(spec.id(), load); else loads.remove(spec.id());
            if (ConditionData.nextActive(spec, load, (activeMask & spec.mask()) != 0)) valid |= spec.mask();
            else causes.remove(spec.id());
        }
        activeMask = valid;
        noticedMask = activeMask;
        effects = table.compose(loads, activeMask);
        entity.syncComponentData(ACTIVE_MASK, activeMask);
    }

    private ConditionRule.Inputs inputs() {
        var life = entity.life();
        return new ConditionRule.Inputs(life.nutrition(), life.energy(), life.isSleeping(),
                entity.getVariant().isPredator(), entity.subspecies().deficient(), careTicks > 0);
    }

    private boolean applyDelta(ConditionData.Spec spec, float delta, String cause) {
        float before = loads.getOrDefault(spec.id(), 0f);
        float after = Math.clamp(before + delta, 0f, spec.max());
        if (after == before) return false;
        if (after <= 0f) loads.remove(spec.id());
        else loads.put(spec.id(), after);
        boolean wasActive = (activeMask & spec.mask()) != 0;
        boolean nowActive = ConditionData.nextActive(spec, after, wasActive);
        if (nowActive) {
            if (!wasActive || "status".equals(cause)
                    || MalnutritionRule.CAUSE_EARLY_FALL.equals(cause)
                    || MalnutritionRule.CAUSE_CROWDED_STALK.equals(cause) && !MalnutritionRule.CAUSE_EARLY_FALL.equals(causes.get(spec.id()))) {
                if (cause != null && !cause.isEmpty()) causes.put(spec.id(), cause);
            }
        } else {
            causes.remove(spec.id());
        }
        if (nowActive != wasActive) {
            activeMask = nowActive ? (activeMask | spec.mask()) : (activeMask & ~spec.mask());
            GameplayLog.event(entity, "body", "condition {} {}->{} load={} cause={} nutrition={}",
                    spec.id(), wasActive, nowActive, String.format(Locale.ROOT, "%.2f", after), cause,
                    String.format(Locale.ROOT, "%.1f", entity.life().nutrition()));
        } else if (delta >= 1f) {
            GameplayLog.limited(entity, "body", "cond_spike_" + spec.id(), 100,
                    "condition {} spike load={}->{} cause={} active={} nutrition={}",
                    spec.id(), String.format(Locale.ROOT, "%.2f", before), String.format(Locale.ROOT, "%.2f", after),
                    cause, nowActive, String.format(Locale.ROOT, "%.1f", entity.life().nutrition()));
        }
        return true;
    }

    private void refresh(ConditionData.Table table) {
        effects = table.compose(loads, activeMask);
        entity.syncComponentData(ACTIVE_MASK, activeMask);
    }

    private void notice() {
        var life = entity.life();
        if (entity.mind().muted()) {
            noticedMask = activeMask;
            return;
        }
        if (entity.hasReaction() || life.isSleeping() || entity.isPanicking() || life.mealTicks() > 0
                || entity.hasDelayedLine() || entity.level().getGameTime() < entity.nextSpeech(0)) return;
        ConditionData.Spec spec = ConditionTable.current().get(MalnutritionRule.ID);
        if (spec == null) return;
        int mask = spec.mask();
        boolean isActive = (activeMask & mask) != 0;
        boolean wasNoticed = (noticedMask & mask) != 0;
        if (isActive == wasNoticed) return;
        String event = isActive ? "malnutrition_start" : "malnutrition_recover";
        entity.speakCueThen(event, null, () -> noticedMask = isActive ? (noticedMask | mask) : (noticedMask & ~mask));
    }
}
