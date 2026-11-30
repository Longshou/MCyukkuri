package io.github.longshou.mcyukkuri.plant;

import io.github.longshou.mcyukkuri.entity.SceneHold;

/** Tags and the log category of the processing plant's machines, in one place. */
public final class PlantKeys {
    /** Log category: every `[plant]` line. */
    public static final String LOG = "plant";
    /** A vanilla minecart the plant runs; the tag is the whole record of it (no id is kept anywhere else). */
    public static final String CART = "plant_cart";
    /** The loading claw entity. */
    public static final String CLAW = "plant_claw";
    /** A body a station has claimed (the tray, the vat), see {@link PlantHold}. */
    public static final String HOLD = SceneHold.PLANT_TAG;
    /** A cart that finished the station at this cell carries this tag until an arm lifts its rider off. */
    public static String done(long cell) { return "plant_done_" + cell; }

    private PlantKeys() {}
}
