package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

/**
 * The five innate behavior axes and their bounded, gradual experience.
 *
 * Object closeness and fear deliberately live in {@link YukkuriWorldData}; storing either
 * here would create a second player-only relationship authority.
 */
public final class YukkuriPersonality {
    public enum Trait {
        INTELLIGENCE, FRIENDLINESS, BOLDNESS, ATTACHMENT, SELF_CONTROL
    }

    public enum FearBand { NORMAL, CAUTIOUS, AFRAID }

    /** Immutable five-axis birth result. It is the only trait payload a birth route should persist. */
    public record BirthProfile(int intelligence, int friendliness, int boldness, int attachment, int selfControl) {
        public BirthProfile {
            intelligence = Math.clamp(intelligence, 0, 100);
            friendliness = Math.clamp(friendliness, 0, 100);
            boldness = Math.clamp(boldness, 0, 100);
            attachment = Math.clamp(attachment, 0, 100);
            selfControl = Math.clamp(selfControl, 0, 100);
        }
        public int innate(Trait trait) {
            return switch (trait) {
                case INTELLIGENCE -> intelligence;
                case FRIENDLINESS -> friendliness;
                case BOLDNESS -> boldness;
                case ATTACHMENT -> attachment;
                case SELF_CONTROL -> selfControl;
            };
        }
        public int[] innateValues() { return new int[] {intelligence, friendliness, boldness, attachment, selfControl}; }
        public static BirthProfile fromInnateValues(int[] values) {
            if (values == null || values.length != Trait.values().length)
                throw new IllegalArgumentException("Five innate trait values are required");
            return new BirthProfile(values[0], values[1], values[2], values[3], values[4]);
        }

        public static BirthProfile wild(UUID identity, YukkuriVariant variant, boolean deficient, SubspeciesLife.Kind kind) {
            return wild(identity, variant, deficient, kind, 0);
        }

        /** A member generated into a wild settlement: the wild draw with the self-control bell moved up ten points (same
         *  spread and clamps); its later-born young inherit the ordinary way (FG-03). */
        public static BirthProfile settlement(UUID identity, YukkuriVariant variant, boolean deficient, SubspeciesLife.Kind kind) {
            return wild(identity, variant, deficient, kind, TraitDraw.SETTLEMENT_SELF_CONTROL);
        }

        private static BirthProfile wild(UUID identity, YukkuriVariant variant, boolean deficient, SubspeciesLife.Kind kind,
                                         int selfControlShift) {
            long seed = identity.getMostSignificantBits() ^ identity.getLeastSignificantBits();
            TraitBounds bounds = TraitBounds.forForm(deficient, kind);
            int[] values = new int[Trait.values().length];
            for (Trait trait : Trait.values()) {
                int percent = TraitDraw.wild(seed, trait, variant, selfControlShift);
                values[trait.ordinal()] = TraitDraw.inForm(percent, bounds.minimum(trait), bounds.maximum(trait));
            }
            return fromInnateValues(values);
        }
    }

    /** The legal interval for each axis of one visible form. */
    public static final class TraitBounds {
        private final int[] minimum;
        private final int[] maximum;
        private TraitBounds(int[] minimum, int[] maximum) {
            this.minimum = minimum.clone();
            this.maximum = maximum.clone();
        }
        public int minimum(Trait trait) { return minimum[trait.ordinal()]; }
        public int maximum(Trait trait) { return maximum[trait.ordinal()]; }
        public int clamp(Trait trait, int value) { return Math.clamp(value, minimum(trait), maximum(trait)); }
        public static TraitBounds forForm(boolean deficient, SubspeciesLife.Kind kind) {
            int[] minimum = {0, 0, 0, 0, 0};
            int[] maximum = {100, 100, 100, 100, 100};
            if (deficient) {
                maximum[Trait.INTELLIGENCE.ordinal()] = 25;
                minimum[Trait.FRIENDLINESS.ordinal()] = 75;
            } else if (kind == SubspeciesLife.Kind.WASA_REIMU) {
                maximum[Trait.FRIENDLINESS.ordinal()] = 25;
                minimum[Trait.ATTACHMENT.ordinal()] = 75;
                maximum[Trait.SELF_CONTROL.ordinal()] = 25;
            }
            return new TraitBounds(minimum, maximum);
        }
        private static TraitBounds ordinary() { return forForm(false, SubspeciesLife.Kind.NORMAL); }
    }

    private final YukkuriEntity owner;
    private final int[] innate;
    private final int[] experience = new int[Trait.values().length];
    /** Real completed experiences accumulate before changing an axis by one point. */
    private final int[] experienceProgress = new int[Trait.values().length];
    private final CareCooldowns careWaits = new CareCooldowns();
    private String lastDecision = "none";

    public YukkuriPersonality(YukkuriEntity owner) {
        this.owner = Objects.requireNonNull(owner);
        innate = BirthProfile.wild(owner.getUUID(), owner.getVariant(), false, SubspeciesLife.Kind.NORMAL).innateValues();
        protectOwnerRelation();
    }

    private YukkuriWorldData relations() {
        return owner != null && owner.level() instanceof ServerLevel level ? YukkuriWorldData.get(level) : null;
    }

    private void protectOwnerRelation() {
        YukkuriWorldData data = relations();
        if (data == null || owner == null) return;
        // PetLife normally initializes before the constructor creates YukkuriLife. Keep this
        // binding safe for any superclass callback or alternate construction path that observes
        // the entity earlier; the normal personality tick will register it once PetLife exists.
        var pet = owner.pet();
        if (pet == null) return;
        UUID keeper = pet.owner();
        data.protectOwnerRelation(owner.getUUID(), keeper);
    }

    private TraitBounds bounds() {
        if (owner == null || owner.level().isClientSide) return TraitBounds.ordinary();
        return TraitBounds.forForm(owner.subspecies().congenital() != SubspeciesLife.Congenital.NORMAL, owner.subspecies().kind());
    }

    private int value(Trait trait) {
        return bounds().clamp(trait, innate[trait.ordinal()] + experience[trait.ordinal()]);
    }

    public Temperament temperament() {
        return new Temperament(intelligence(), friendliness(), boldness(), attachment(), selfControl());
    }

    public int trait(Trait trait) { return value(trait); }
    public int intelligence() { return value(Trait.INTELLIGENCE); }
    public int friendliness() { return value(Trait.FRIENDLINESS); }
    public int boldness() { return value(Trait.BOLDNESS); }
    public int attachment() { return value(Trait.ATTACHMENT); }
    public int selfControl() { return value(Trait.SELF_CONTROL); }
    public int innate(Trait trait) { return innate[trait.ordinal()]; }
    public int experience(Trait trait) { return experience[trait.ordinal()]; }
    public int potential(Trait trait) { return bounds().clamp(trait, innate(trait) + 20); }

    /** Keeps saved innate values and experience legal when a real form or scenario form changes. */
    public void constrainToForm() {
        TraitBounds bounds = bounds();
        for (Trait trait : Trait.values()) {
            int slot = trait.ordinal();
            innate[slot] = bounds.clamp(trait, innate[slot]);
            applyExperience(slot, Upbringing.bounded(experience[slot], experienceProgress[slot], innate[slot], trait, bounds));
        }
    }


    /** Scenario/setup write of an effective axis; returns false for an unavailable axis. */
    public boolean setTrait(Trait trait, int target) {
        if (trait == null) return false;
        int bounded = bounds().clamp(trait, target);
        int slot = trait.ordinal();
        int nextExperience = Math.clamp(bounded - innate[slot], -Upbringing.LIMIT, Upbringing.LIMIT);
        int nextInnate = bounded - nextExperience;
        boolean changed = innate[slot] != nextInnate || experience[slot] != nextExperience;
        innate[slot] = nextInnate;
        experience[slot] = nextExperience;
        experienceProgress[slot] = 0;
        return changed;
    }

    /** Applies a child profile exactly once after its subspecies form has been initialized. */
    public void applyBirthProfile(BirthProfile profile) {
        if (profile == null) return;
        TraitBounds bounds = bounds();
        for (Trait trait : Trait.values()) {
            int slot = trait.ordinal();
            innate[slot] = bounds.clamp(trait, profile.innate(trait));
            experience[slot] = 0;
            experienceProgress[slot] = 0;
        }
    }

    /**
     * Normalize each parent's innate values in its form interval before mapping to the child's.
     * An unknown second parent contributes an independent wild draw for the child's variant.
     */
    public static BirthProfile inheritBirth(UUID childIdentity, YukkuriVariant childVariant, YukkuriPersonality parentA,
            YukkuriPersonality parentB, boolean deficient, SubspeciesLife.Kind childKind) {
        long seed = childIdentity.getMostSignificantBits() ^ childIdentity.getLeastSignificantBits();
        TraitBounds childBounds = TraitBounds.forForm(deficient, childKind);
        int[] values = new int[Trait.values().length];
        for (Trait trait : Trait.values()) {
            int axis = trait.ordinal();
            int second = parentB == null ? TraitDraw.unknownParent(seed, trait, childVariant) : parentB.innatePercent(trait);
            values[axis] = TraitDraw.inherit(seed, axis, parentA.innatePercent(trait), second,
                    childBounds.minimum(trait), childBounds.maximum(trait));
        }
        return BirthProfile.fromInnateValues(values);
    }

    /** Both form widths (25 and 100) express every innate point as a whole percentage. */
    private int innatePercent(Trait trait) {
        TraitBounds bounds = bounds();
        int min = bounds.minimum(trait);
        return 100 * (innate(trait) - min) / (bounds.maximum(trait) - min);
    }

    /** Records one real, completed experience. */
    public void experienced(Trait trait, int amount, String cause) {
        int slot = trait.ordinal();
        var current = new Upbringing(experience[slot], experienceProgress[slot]);
        var next = current.after(amount, !owner.family().adult(), innate[slot], trait, bounds());
        applyExperience(slot, next);
        if (!next.equals(current)) GameplayLog.event(owner, "upbringing",
                "cause={} trait={} value={} -> {} remainder={} -> {}", cause, trait,
                innate[slot] + current.points(), innate[slot] + next.points(), current.remainder(), next.remainder());
    }

    public void indulged(String cause) {
        experienced(Trait.FRIENDLINESS, -1, cause);
        experienced(Trait.SELF_CONTROL, -1, cause);
    }

    public void bulliedBy(YukkuriPersonality attacker) {
        attacker.experienced(Trait.FRIENDLINESS, -1, "bullied_peer");
        experienced(Trait.FRIENDLINESS, -1, "bullied");
        experienced(Trait.BOLDNESS, -1, "bullied");
    }

    private void applyExperience(int slot, Upbringing learned) {
        experience[slot] = learned.points();
        experienceProgress[slot] = learned.remainder();
    }

    /** Formula 1: familiar/urgent callers contribute the documented maximum bonuses. */
    public float helpProbability(boolean familiar, boolean urgent) {
        return Math.clamp(.10f + .008f * friendliness() + (familiar ? .10f : 0) + (urgent ? .10f : 0), .05f, .95f);
    }
    public float helpProbability(int closeness, boolean urgent) {
        return Math.clamp(.10f + .008f * friendliness() + Math.clamp(closeness / 1000f, -.10f, .10f)
                + (urgent ? .10f : 0), .05f, .95f);
    }
    /** Formula 3: one real teaching completion makes one independent draw. */
    public float learningProbability(float stress) {
        float pressurePenalty = Math.min(.15f, .003f * Math.max(stress - 30, 0));
        return Math.clamp(.15f + .0075f * intelligence() - pressurePenalty, .05f, .95f);
    }
    /** Formula 12: learned rules become deterministic from self-control 80 onward. */
    public float ruleProbability() {
        int control = selfControl();
        int[] x = {0, 20, 50, 70, 80, 100};
        float[] y = {.40f, .65f, .90f, .98f, 1f, 1f};
        for (int i = 1; i < x.length; i++)
            if (control <= x[i]) return y[i - 1] + (y[i] - y[i - 1]) * (control - x[i - 1]) / (x[i] - x[i - 1]);
        return 1f;
    }
    /** Formula 5, after a viable close, non-feared companion has been found. */
    public float companionshipProbability() { return Math.clamp(.10f + .008f * attachment(), .10f, .90f); }
    /** Formula 6, returned as simulation ticks. */
    public int waitingTicks() { return Math.round((1 + .1f * selfControl()) * 20); }
    /** Formula 13. */
    public int workSegments() { return Math.min(5, 1 + selfControl() / 25); }
    /** Formula 11 before the dependent-child attachment modifier. */
    public float exploreMultiplier() { return .50f + .01f * boldness(); }
    /** Formula 7; fear expands, but never erases, a physically grounded retreat distance. */
    public float threatDistance(int objectFear) {
        return Math.max(0, 9 - .05f * boldness() + Math.max(0, objectFear - 30) * .05f);
    }

    public int trust(UUID object) { return relation(object).closeness(); }
    public int fear(UUID object) { return relation(object).fear(); }
    public FearBand fearBand(UUID object) { return FearBand.values()[relation(object).fearBand()]; }
    public long lastInteraction(UUID object) { return relation(object).lastInteraction(); }
    public YukkuriWorldData.Relation relation(UUID object) {
        YukkuriWorldData data = relations();
        // Birth assigns the reserved UUID after construction. Relations always follow that live identity.
        return data == null || object == null ? YukkuriWorldData.Relation.NONE : data.relation(owner.getUUID(), object);
    }
    /** The common behavior-event entry point; this writes the world relation authority exactly once. */
    public void relationshipChanged(UUID object, int closenessChange, int fearChange) {
        YukkuriWorldData data = relations();
        if (data != null && object != null) {
            protectOwnerRelation();
            data.interact(owner.getUUID(), object, closenessChange, fearChange);
        }
    }
    public void protectRelation(UUID object) {
        YukkuriWorldData data = relations();
        if (data != null) data.protectRelation(owner.getUUID(), object);
    }
    public void releaseRelation(UUID object) {
        YukkuriWorldData data = relations();
        if (data != null) data.releaseRelation(owner.getUUID(), object);
    }
    /** Called only by actual completed toileting, never cancelled or visual-only toilet actions. */
    public void relieveFear() {
        YukkuriWorldData data = relations();
        if (data != null) data.defecated(owner.getUUID());
    }

    public void tick() {
        careWaits.tick();
        protectOwnerRelation();
    }
    public String lastDecision() { return lastDecision; }
    public void decided(String reason) { lastDecision = reason == null || reason.length() > 64 ? "none" : reason; }
    public boolean knowsWait() { return owner != null && owner.skills().grade(Ability.WAIT) >= 2; }

    // Behavior queries derived from the five axes and the world relation.
    public int shareScore(float nutrition, float peerNutrition, boolean child, int closeness) {
        if (nutrition <= 20) return 0;
        return Math.round(100 * helpProbability(closeness, child || peerNutrition < nutrition));
    }
    public int escalationScore() { return Math.round(100 * Math.clamp(.60f * (1 - friendliness() / 100f) - .003f * selfControl(), 0, .60f)); }
    public int affectionThreshold() { return 65 - attachment() / 2; }

    /**
     * A greeting, stroke or scold. The cooldown gates only the lasting change; it returns false when the click came too soon
     * after the last one of its kind (the caller still shows the pet's answer).
     */
    public boolean talk(UUID object, boolean gentle) {
        if (!careWaits.take(gentle ? CareCooldowns.Bucket.WARM : CareCooldowns.Bucket.SCOLD, 160 + (100 - selfControl()))) return false;
        if (gentle) relationshipChanged(object, 3, -2);
        else owner.pet().disciplined(object, false, 8);
        return true;
    }
    /** Kind words: a closeness gain with its own cooldown, shared with strokes. False when it came too soon. */
    public boolean praised(UUID object) {
        if (!careWaits.take(CareCooldowns.Bucket.WARM, 240)) return false;
        relationshipChanged(object, 4, -3);
        return true;
    }
    /** Cold treatment: a closeness loss with its own cooldown, shared with scolds. False when it came too soon. */
    public boolean slighted(UUID object) {
        if (!careWaits.take(CareCooldowns.Bucket.SCOLD, 240)) return false;
        relationshipChanged(object, -10, 12);
        return true;
    }
    /** "Ask how it is": whether the answer is fresh (spoken aloud) or only a repeat of the pet's visible mood. */
    public boolean askedFresh(int cooldown) { return careWaits.take(CareCooldowns.Bucket.ASK, cooldown); }
    /** Whether a scold landed within its cooldown: the pet is still stinging from it. */
    public boolean recentlyScolded() { return !careWaits.ready(CareCooldowns.Bucket.SCOLD); }
    private int gentleFearChange(UUID object, int ordinary) {
        return owner.pet().isPet()&&owner.pet().ownedBy(object)?-((fear(object)+1)/2):ordinary;
    }
    public void petted(UUID object) { relationshipChanged(object, 0, gentleFearChange(object,0)); }
    public void fed(UUID object, boolean pleasant) {
        int currentFear = fear(object);
        int fearChange = gentleFearChange(object, -5);
        if (pleasant && !owner.family().adult() && currentFear > 0) {
            double fadeRate = (.45 + .25 * SocialDisposition.ramp(friendliness(), 20, 80)
                    + .20 * SocialDisposition.ramp(attachment(), 20, 80))
                    * (owner.family().stage() == FamilyLife.Stage.BABY ? 1.0 : .7);
            fearChange = Math.min(fearChange, -Math.max(5, (int) Math.round(currentFear * fadeRate)));
        }
        relationshipChanged(object, 8, fearChange);
    }
    public void answeredRequest(UUID object) { relationshipChanged(object, 3, -2); }
    public void washed(UUID object) { relationshipChanged(object, 4, -3); }
    public void hurt(UUID object) { attacked(object, false); }
    public void attacked(UUID source, boolean ignoredPlayerFlag) { relationshipChanged(source, -20, 25); }
    public void accessoryTaken(UUID object) { relationshipChanged(object, -10, 12); }
    public void accessoryReturned(UUID object) { relationshipChanged(object, 6, -6); }
    public void treasureTaken(UUID object) { relationshipChanged(object, -10, 14); }
    public void confiscated(UUID object) { relationshipChanged(object, -6, 8); }
    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version", 1);
        tag.putIntArray("Innate", innate);
        tag.putIntArray("Experience", experience);
        tag.putIntArray("ExperienceProgress", experienceProgress);
        tag.putIntArray("CareWaits", careWaits.save());
        tag.putString("LastDecision", lastDecision);
        return tag;
    }

    /** Only the five-axis format is read. This playtest-only change deliberately has no legacy conversion. */
    public void load(CompoundTag tag) {
        protectOwnerRelation();
        int[] born = tag.getIntArray("Innate");
        int[] learned = tag.getIntArray("Experience");
        int[] progress = tag.getIntArray("ExperienceProgress");
        for (Trait trait : Trait.values()) {
            int slot = trait.ordinal();
            if (born.length == innate.length) innate[slot] = born[slot];
            experience[slot] = learned.length == innate.length ? learned[slot] : 0;
            experienceProgress[slot] = progress.length == innate.length ? progress[slot] : 0;
        }
        constrainToForm();
        careWaits.load(tag.getIntArray("CareWaits"));
        lastDecision = tag.contains("LastDecision") ? tag.getString("LastDecision") : "none";
        if (lastDecision.length() > 64) lastDecision = "none";
    }
}
