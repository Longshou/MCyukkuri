package io.github.longshou.mcyukkuri.shop;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.human.HumanCommerce;

/** Stock shelf time. */
public final class CommodityLife {
    private CommodityLife() {}

    // ---- days on the shelf ----------------------------------------------------------------------------------------------

    /** Whole game days this individual has been on the shelf, or -1 when it is not stock or the clock has not started. */
    public static int forSaleDays(YukkuriEntity y) {
        var tag = HumanCommerce.data(y);
        if (Custody.fromData(tag).role() != Custody.Role.STOCK || !tag.contains(ShopTrade.FOR_SALE_SINCE)) return -1;
        return (int) Math.max(0, (y.level().getGameTime() - tag.getLong(ShopTrade.FOR_SALE_SINCE)) / ShopStock.DAY);
    }
}
