package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.JunkHeadwear;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * What marks a roaming band at its formation (user 12-13 WT-32: 匪帮需要有一些独特的特征区分; candidate C 拾荒流寇派): the boldest, least
 * friendly member leads the march ({@link SettlementData.Group#leader}, no office) and keeps its own real headwear, battered by
 * the group's rough life; its one or two lowest-esteem followers go bare and wear an existing {@link JunkHeadwear} piece
 * instead (a stray's own scavenged look, not a new item); any further member keeps its own real but frayed headwear. Dirt and
 * scars are the ordinary {@code status.Marks} rules from here on, so they fade in the rain, return from sleeping rough, or stay
 * as scars the same way any free body's do; same-band recognition and the no-mock exemption for the junk-wearing members live in
 * {@link SettlementSociety#sameBand}, read by {@code headwear.Recognition} and {@code headwear.Contempt}.
 */
public final class BanditLook {
    /** Esteem at or above this would refuse the piece or soon shake it off on its own (JunkHeadwear.ACCEPT_HIGH); only members
     *  under it are offered one, so the look holds instead of undoing itself within the hour. */
    private static final double JUNK_ESTEEM_CEILING = JunkHeadwear.ACCEPT_HIGH;
    /** At most this many followers wear junk; a larger band keeps the rest in their own frayed native headwear. */
    private static final int JUNK_FOLLOWERS = 2;

    private BanditLook() {}

    /** The bully/lead score an emergent boss is picked by (no new role, no office): boldest and least friendly leads. */
    private static double bully(YukkuriEntity e) {
        var p = e.life().personality();
        return p.boldness() + .5 * (100 - p.friendliness());
    }
    /** The member a fresh band's march follows: always the boldest, the least friendly of equal-bold members breaking a tie. */
    public static UUID boss(List<YukkuriEntity> band) {
        return band.stream().max(Comparator.comparingInt((YukkuriEntity e) -> e.life().personality().boldness())
                .thenComparingDouble(BanditLook::bully)).orElseThrow().getUUID();
    }

    /**
     * The wear a band begins with, once its membership and leader are set: the boss's own headwear torn and its skin marked
     * by scars and road dirt (one scar on the cheek, a face a blow really left); its lowest-esteem followers begin bare under a
     * junk piece ({@link JunkHeadwear#begin}: no native hat is made and thrown away), with heavier dirt; the rest keep their own headwear, frayed.
     */
    public static void outfit(SettlementData.Group group, List<YukkuriEntity> band) {
        var junked = band.stream().filter(e -> !e.getUUID().equals(group.leader))
                .filter(e -> SocialDisposition.selfEsteem(e) < JUNK_ESTEEM_CEILING)
                .sorted(Comparator.comparingDouble(SocialDisposition::selfEsteem))
                .limit(JUNK_FOLLOWERS).toList();
        for (var e : band) {
            boolean boss = e.getUUID().equals(group.leader);
            boolean junk = junked.contains(e);
            var random = e.getRandom();
            e.status().marks().roughLife(boss || junk ? 2 + (junk ? random.nextInt(2) : 0) : 1, 1 + random.nextInt(2), boss);
            if (junk) JunkHeadwear.begin(e, "bandit");
            else if (e.life().hasAccessory()) e.headwear().setDamage(boss ? 2 : 1);
        }
    }

    /** A free adult band member: the only body the resting face below shows on. */
    private static boolean inBand(YukkuriEntity e) {
        return e.habitat().roaming() && e.status().identity().free() && e.family().adult();
    }

    /** The face condition (moments.json {@code conditions}) a band member wears when nothing else is on its face, or null for a
     *  body that is not one. Followers show their fierce look only on the march or facing a target; resting safe, they relax. */
    public static String restCondition(YukkuriEntity e) {
        if (!inBand(e)) return null;
        var group = e.settlement().group();
        boolean boss = group != null && e.getUUID().equals(group.leader);
        return faceCondition(e.life().personality().temperament(), boss, onPoint(e));
    }

    /** On the march (walking a route, fleeing or hurrying from rain) or facing a target (a den raid, a fight): when a follower
     *  wears its fierce look. A route or weather run in hand keeps it through one-tick shuffle stalls. */
    private static boolean onPoint(YukkuriEntity e) {
        String behavior = e.getBehaviorId();
        return e.life().raidDen() != null || e.fighting() || !e.getNavigation().isDone()
                || Behaviors.FLEE.equals(behavior) || Behaviors.THREAT_RETREAT.equals(behavior) || Behaviors.RAIN_RUN.equals(behavior);
    }

    /** The boss and the cocky or harsh members carry themselves with a swagger while they travel and loaf. */
    public static boolean swaggers(YukkuriEntity e) {
        if (!inBand(e)) return false;
        var group = e.settlement().group();
        boolean boss = group != null && e.getUUID().equals(group.leader);
        var t = e.life().personality().temperament();
        return boss || t.cocky() >= .45 || t.is(Gate.HARSH);
    }

    /**
     * Pure rule, scaled by the member's own numbers: the leader's fierce look is a crooked sneer; a bold follower shows a snarl
     * when harsh or strained bravado, and only while on the march or facing a target; a wary or timid follower wears strained
     * bravado (never the open-mouthed snarl). Safe with no target, all relax to a low smug or bored look.
     */
    static String faceCondition(Temperament t, boolean boss, boolean onPoint) {
        if (boss) return onPoint ? "band_smug" : "band_calm_smug";
        if (!onPoint) return t.is(Gate.BOLDISH) ? "band_calm_smug" : "band_calm_bored";
        if (t.is(Gate.BOLDISH) && t.is(Gate.HARSH)) return "band_scowl";
        return "band_thinking";
    }
}
