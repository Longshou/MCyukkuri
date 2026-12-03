package io.github.longshou.mcyukkuri.body;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Food from a real bite; no item, independent live-body balance or second health bar. */
public final class BodyFood {
    private BodyFood() {}

    public static float capacity(YukkuriEntity source) {
        float portions = switch (source.family().stage()) {
            case BABY -> 1;
            case JUVENILE -> 3;
            case ADULT -> 6;
        };
        return portions * source.profile().portionScale();
    }

    public static Bite live(YukkuriEntity source, float actualLoss) {
        if (!Float.isFinite(actualLoss) || actualLoss <= 0 || source.getMaxHealth() <= 0) return Bite.EMPTY;
        float portions = capacity(source) * Math.min(actualLoss / source.getMaxHealth(), 1);
        boolean foul = source.mind().foulFilling();
        float perPortion = foul ? 30 : 50;
        return new Bite(portions, portions * perPortion, foul ? 90 : 0, foul ? "foul" : "fresh");
    }

    /**
     * Nutrition is the total delayed reward for this mouthful, not a per-portion rate.
     * {@code source} is the world remains the portion was taken from (null for a live bite or carried remains):
     * an interrupted bite goes back to it, to the half {@code side} it came out of when those remains lie in two halves (else null).
     */
    public record Bite(float portions, float nutrition, int odor, String taste, UUID source, HalfFood.Side side) {
        public static final Bite EMPTY = new Bite(0, 0, 0, "");

        public Bite(float portions, float nutrition, int odor, String taste) { this(portions, nutrition, odor, taste, null, null); }

        public Bite {
            portions = Float.isFinite(portions) ? Math.max(0, portions) : 0;
            nutrition = Float.isFinite(nutrition) ? Math.max(0, nutrition) : 0;
            odor = Math.clamp(odor, 0, 100);
            taste = taste == null ? "" : taste;
            if (portions == 0) nutrition = 0;
        }

        public boolean isEmpty() { return portions <= 0; }

        /** The same mouthful, remembering the remains it came out of. */
        public Bite from(UUID remains, HalfFood.Side half) { return new Bite(portions, nutrition, odor, taste, remains, half); }

        public CompoundTag save() {
            var tag = new CompoundTag();
            tag.putFloat("Portions", portions);
            tag.putFloat("Nutrition", nutrition);
            tag.putInt("Odor", odor);
            tag.putString("Taste", taste);
            if (source != null) tag.putUUID("Source", source);
            if (side != null) tag.putString("Side", side.name());
            return tag;
        }

        public static Bite load(CompoundTag tag) {
            return new Bite(tag.getFloat("Portions"), tag.getFloat("Nutrition"),
                    tag.getInt("Odor"), tag.getString("Taste"), tag.hasUUID("Source") ? tag.getUUID("Source") : null,
                    tag.contains("Side") ? HalfFood.Side.valueOf(tag.getString("Side")) : null);
        }
    }
}
