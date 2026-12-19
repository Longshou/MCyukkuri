package io.github.longshou.mcyukkuri.shop;

/** When a paid date request acts: all in game ticks, no world access. */
final class ShopDateClock {
    /** A game day after payment the date pet arrives; a request nobody could serve three days later is refunded. */
    static final long WAIT = ShopStock.DAY, GRACE = 3 * ShopStock.DAY;
    /** How long the two have to court before the broker takes the date pet back. */
    static final long DATE = 6000;

    static boolean arrives(long paid, long now) { return now - paid >= WAIT; }
    static boolean lapsed(long paid, long now) { return now - paid >= WAIT + GRACE; }
    /** The date pet says its goodbye this long before the broker baskets it. */
    static final long PARTING = 100;
    static boolean parted(long since, long now) { return now - since >= PARTING; }
    static boolean over(long since, long now) { return now - since >= DATE; }

    private ShopDateClock() {}
}
