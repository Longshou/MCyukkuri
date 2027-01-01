package io.github.longshou.mcyukkuri.motor.geom;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WayOutTest {
    /** '#' is earth, '.' a roofed floor cell, ' ' a floor cell under the sky; z is the row, x the column. */
    private static final String[] DEN = {
            "#########",
            "##...####",
            "##...####",
            "###.#####",
            "###.#####",
            "         ",
            "         "};

    private static boolean leads(String[] map, double width, double x, double z) {
        return WayOut.leads(x, 0, z, 8, (px, pz, y) -> {
            double half = width / 2 - 1e-6;
            for (int cz = (int) Math.floor(pz - half); cz <= (int) Math.floor(pz + half); cz++)
                for (int cx = (int) Math.floor(px - half); cx <= (int) Math.floor(px + half); cx++)
                    if (cz < 0 || cz >= map.length || cx < 0 || cx >= map[cz].length() || map[cz].charAt(cx) == '#') return Double.NaN;
            return 0;
        }, (px, y, pz) -> map[(int) Math.floor(pz)].charAt((int) Math.floor(px)) == ' ');
    }

    @Test void aBodyNarrowerThanTheDoorwayWalksOutOfTheDen() {
        assertTrue(leads(DEN, .96, 3.5, 1.5));
    }

    @Test void aBodyWiderThanTheDoorwayIsShutInTheDenItFitsIn() {
        assertFalse(leads(DEN, 1.44, 3.5, 2));
    }

    @Test void underTheSkyNothingIsAskedOfTheWayOn() {
        assertTrue(leads(DEN, 1.44, 3.5, 6));
    }

    @Test void anOpeningTwoBlocksWideIsMetOffTheCellMiddles() {
        var wide = DEN.clone();
        wide[3] = "###..####";
        wide[4] = "###..####";
        assertTrue(leads(wide, 1.44, 3.5, 2));
    }

    @Test void aRoomLargerThanAnyHollowHoldsNobody() {
        var hall = new String[20];
        for (int z = 0; z < 20; z++) hall[z] = z == 0 || z == 19 ? "#".repeat(20) : "#" + ".".repeat(18) + "#";
        assertTrue(leads(hall, 1.44, 2, 2));
    }
}
