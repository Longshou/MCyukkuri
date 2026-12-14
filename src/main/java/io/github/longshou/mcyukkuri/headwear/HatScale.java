package io.github.longshou.mcyukkuri.headwear;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/**
 * One size for a Marisa's hat in every form, worn, held, set down or capsized (design Q3, decision R6): her growth times the
 * factor of her kind in hat_vessel.json {@code scale} (aquatic_marisa 1.4, every other kind 1), the multiplier the aquatic
 * hat always had. It reads only synced facts (kind flags, growth), so the hat drawn on the client and the hat entity agree.
 */
public final class HatScale {
    /** How much wider than its own collision box a worn hat's silhouette reaches (Marisa's broad witch-hat crown overhangs the
     *  body outline; a ribbon or any other accessory's rendered shape already fits inside the body's own width). The room camera
     *  framing ({@code CareInspection}) already reserved for it; spacing that must not let two hats overlap reuses the same figure. */
    public static final float HAT_WIDTH_ROOM = 1.25f;
    private static final Map<SubspeciesLife.Kind, Float> FACTORS = read();

    private HatScale() {}

    private static Map<SubspeciesLife.Kind, Float> read() {
        var out = new EnumMap<SubspeciesLife.Kind, Float>(SubspeciesLife.Kind.class);
        var table = HatGeometry.scales();
        for (var kind : SubspeciesLife.Kind.values()) {
            var key = kind.name().toLowerCase(Locale.ROOT);
            if (table != null && table.has(key)) out.put(kind, table.get(key).getAsFloat());
        }
        return out;
    }

    public static float factor(SubspeciesLife.Kind kind) { return FACTORS.getOrDefault(kind.behaviorKind(), 1f); }

    /** Whether {@code body}'s accessory is a visible, worn hat right now (not knocked off, not a ribbon or any other headwear). */
    public static boolean wearingHat(YukkuriEntity body) {
        return body.hasVisibleAccessory() && body.getVariant().accessory() == YukkuriVariant.Accessory.HAT;
    }

    /** The factor for synced or saved subspecies flags (the kind is their low four bits). */
    public static float factor(int subspeciesFlags) {
        var kinds = SubspeciesLife.Kind.values();
        int kind = subspeciesFlags & 15;
        return kind < kinds.length ? factor(kinds[kind]) : 1;
    }

    /** The hat's size relative to the worn standard of a full-grown ordinary Marisa. */
    public static float of(YukkuriView owner) { return of(owner.growthScale(), owner.subspeciesFlags()); }

    /** The same for a hat away from its owner (an item): the size it was taken at and the kind it belongs to. */
    public static float of(float growth, int subspeciesFlags) { return growth * factor(subspeciesFlags); }
}
