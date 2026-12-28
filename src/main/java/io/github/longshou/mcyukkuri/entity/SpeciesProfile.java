package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.body.BodyConstants;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import io.github.longshou.mcyukkuri.settlement.Diet;
import java.util.EnumMap;

/** Immutable capabilities and presentation coefficients. Never dispatches an ecology routine. */
public record SpeciesProfile(Ecology ecology, BreedingPool pool, FamilyData.BirthKind birth,
                             boolean aquatic, boolean amphibious, boolean wildSociety, boolean landSettler, boolean dangerToYukkuri,
                             boolean boundBySocialRules, boolean hatVessel, boolean jumps, boolean diurnal,
                             int metabolismDivisor, float modelScale, float portionScale, SpeciesTraits traits, Diet diet) {
    public enum Ecology { WILD, HOUSE, PREDATOR, AQUATIC }
    public enum BreedingPool {
        LAND(5), AQUATIC(3), HOUSE(4), PREDATOR(2);
        public final int maxYoung;
        BreedingPool(int maxYoung) { this.maxYoung = maxYoung; }
    }

    private static final EnumMap<YukkuriVariant, EnumMap<SubspeciesLife.Kind, SpeciesProfile>> PROFILES = create();

    /** null birth means the existing pair-specific LIVE/STEM decision must still run; predators are live-born only, house bodies lay eggs. */
    public static SpeciesProfile of(YukkuriVariant variant, SubspeciesLife.Kind kind) {
        return PROFILES.get(variant).get(kind);
    }
    public static SpeciesProfile of(YukkuriVariant variant) { return of(variant, SubspeciesLife.Kind.NORMAL); }

    private static EnumMap<YukkuriVariant, EnumMap<SubspeciesLife.Kind, SpeciesProfile>> create() {
        var profiles = new EnumMap<YukkuriVariant, EnumMap<SubspeciesLife.Kind, SpeciesProfile>>(YukkuriVariant.class);
        for (var variant : YukkuriVariant.values()) {
            var forms = new EnumMap<SubspeciesLife.Kind, SpeciesProfile>(SubspeciesLife.Kind.class);
            for (var kind : SubspeciesLife.Kind.values()) {
                boolean house = variant.isHouse(), predator = variant.isPredator();
                boolean aquatic = kind.aquatic();
                boolean amphibious = kind == SubspeciesLife.Kind.SHELL_MARISA;
                Ecology ecology = house ? Ecology.HOUSE : predator ? Ecology.PREDATOR : aquatic ? Ecology.AQUATIC : Ecology.WILD;
                BreedingPool pool = house ? BreedingPool.HOUSE : predator ? BreedingPool.PREDATOR : aquatic ? BreedingPool.AQUATIC : BreedingPool.LAND;
                forms.put(kind, new SpeciesProfile(ecology, pool,
                        house ? FamilyData.BirthKind.EGG : predator ? FamilyData.BirthKind.LIVE : null,
                        aquatic, amphibious, !house && !predator, !house && !predator && !aquatic, predator, !predator,
                        // A nocturnal carnivore lives from meal to meal: one grown prey (1.0 portion = 50 nut) keeps it ~4 days at divisor 12.
                        variant == YukkuriVariant.MARISA, !house, !house && !predator, house ? 4 : predator ? 12 : 1,
                        house ? BodyConstants.HOUSE_SOURCE_SCALE : 1,
                        house ? BodyConstants.HOUSE_WOUND_SIZE : 1, SpeciesTraits.of(variant),
                        predator ? Diet.CARNIVORE : aquatic || amphibious ? Diet.AQUATIC : Diet.ORDINARY));
            }
            profiles.put(variant, forms);
        }
        return profiles;
    }
    /** Exact identity predicates for existing asymmetric capability checks. */
    public boolean houseBody() { return ecology == Ecology.HOUSE; }
    /** A house yukkuri is nobody's pet: it cannot be kept, led, sold, registered or given an owner. */
    public boolean petable() { return !houseBody(); }
    public boolean surfaceForager() { return !houseBody(); }
    public float woundSize() { return portionScale; }
    public float shadowRadius() { return houseBody() ? .12f : .32f; }
    public double renderMargin() { return houseBody() ? .4 : 1.2; }
    public double bodyOverlayTop() { return houseBody() ? .35 : .87; }
    public float operationTipScale() { return houseBody() ? .25f : .65f; }
    /** The legacy hunger interval multiplies by this value; it does not divide the interval. */
    public int hungerIntervalMultiplier() { return metabolismDivisor; }
}
