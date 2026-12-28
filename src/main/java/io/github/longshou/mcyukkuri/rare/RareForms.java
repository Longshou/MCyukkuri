package io.github.longshou.mcyukkuri.rare;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.season.Season;
import io.github.longshou.mcyukkuri.settlement.SettlementSeasons;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife.Kind;

/**
 * Behaviour of the appearance forms of komicolle 40720 No.11518905 that need no species of their own (docs/FEATURES.md).
 * The forms themselves are {@link Kind} values (saved, synced, inherited through SubspeciesLife.birthFlags).
 *
 * <ul>
 *   <li>Kotatsu Marisa (wiki marisa/kotatsu-marisa: L12 an accessory form, L23 warm inside, active in winter, sleeping
 *       through summer): while wearing the kotatsu a cold felt temperature is warmed by up to {@link #KOTATSU_WARMTH}, she skips the
 *       winter stay in the den and keeps foraging; in summer she rests day and night (the ordinary heat refuge takes her
 *       to shade first). The heat burns her own food ({@link KotatsuLife}); without the kotatsu she is an ordinary Marisa,
 *       and one whose table broke chills faster.
 *   <li>Long- and round-tailed Chen: appearance only.
 *   <li>Red-eyed Myon: appearance; a settlement that sees one counts it as an omen (settlement/Migration, wiki L05).
 * </ul>
 */
public final class RareForms {
    /** The kotatsu's own heat (L23 "内部发热"; L22 "耐寒怕热"): it warms a cold body up to {@link #KOTATSU_MILD} by at most
     *  this much and never heats a mild or hot one. Project numbers in biome-temperature units: snowy plains in winter
     *  (-0.8 by day) become comfortable, summer stays as hot as for anyone. */
    public static final double KOTATSU_WARMTH = 1.4, KOTATSU_MILD = .8;

    public static boolean kotatsu(YukkuriEntity entity) {
        return entity.subspecies().kind() == Kind.KOTATSU_MARISA && entity.life().hasAccessory();
    }
    public static double kotatsuWarmth(YukkuriEntity entity, double felt) {
        return kotatsu(entity) && entity.kotatsu().fuelled() && felt < KOTATSU_MILD ? Math.min(KOTATSU_WARMTH, KOTATSU_MILD - felt) : 0;
    }
    /** Summer sleep of a kotatsu Marisa: her rest time covers the whole day. */
    public static boolean summerDormant(YukkuriEntity entity) { return kotatsu(entity) && SettlementSeasons.is(entity, Season.SUMMER); }
    /** In winter she stays out and about instead of keeping to the den. */
    public static boolean winterActive(YukkuriEntity entity) { return kotatsu(entity) && SettlementSeasons.is(entity, Season.WINTER); }
    public static boolean redEye(YukkuriEntity entity) { return entity.subspecies().kind() == Kind.REDEYE_MYON; }

    private RareForms() {}
}
