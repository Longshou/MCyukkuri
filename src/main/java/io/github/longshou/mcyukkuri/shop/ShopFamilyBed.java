package io.github.longshou.mcyukkuri.shop;

import io.github.longshou.mcyukkuri.life.NestLayout;
import io.github.longshou.mcyukkuri.life.NestOccupancy;
import io.github.longshou.mcyukkuri.life.NestResting;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Function;

enum ShopFamilyBed {
    CUSHION, WOVEN;

    record Member(int stage, NestLayout.Place body) {}
    record Pad(NestResting.Bed bed, BiPredicate<Integer,NestLayout.Place> supports) {}

    /** The first bed that holds the whole litter; {@code preview} gives null for one that cannot stand here now. */
    static ShopFamilyBed choose(List<Member> litter, Function<ShopFamilyBed,Pad> preview) {
        for (var layout : values()) {
            var pad = preview.apply(layout);
            if (pad != null && shared(pad, layout == WOVEN, litter)) return layout;
        }
        return null;
    }

    private static boolean shared(Pad pad, boolean large, List<Member> litter) {
        var residents = new LinkedHashMap<UUID, Integer>();
        for (var member : litter) {
            var id = new UUID(0, residents.size());
            if (!NestOccupancy.accepts(large, residents, id, member.stage())) return false;
            residents.put(id, member.stage());
        }
        return NestLayout.fits(pad.bed(), litter.stream().map(Member::body).toList(), SurfaceApproach.ARRIVAL, pad.supports());
    }
}
