package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.social.TreasureSpots.Point;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TreasureSpotsTest {
    private static final Point REST = new Point(10.5, 20.5);

    /** Three finds set down one after another by a body that stops {@code arrivalError} short of each stand, as the walk's tolerance allows. */
    private static List<Point> fill(double reach, int finds, double arrivalError, float inward) {
        var lying = new ArrayList<Point>();
        for (int i = 0; i < finds; i++) {
            Point placed = null;
            for (var stand : TreasureSpots.stands(REST, inward)) {
                var body = stand.plus(new Point(arrivalError, 0));
                var dir = TreasureSpots.direction(body, reach, inward, lying, p -> true);
                if (dir == null) continue;
                placed = body.plus(dir.times(reach));
                break;
            }
            assertNotNull(placed, "find " + (i + 1) + " has a place (reach " + reach + ", error " + arrivalError + ")");
            lying.add(placed);
        }
        return lying;
    }

    @Test
    void theFirstFindLiesTowardTheDoorwayAtTheRestSpot() {
        var dir = TreasureSpots.direction(REST, .18, 90f, List.of(), p -> true);
        assertNotNull(dir);
        // Yaw 90 faces -x (yaw 0 faces +z).
        assertEquals(-1, dir.x(), 1e-9);
        assertEquals(0, dir.z(), 1e-9);
    }

    @Test
    void threeFindsAlwaysFindAPlaceWithPicturesApart() {
        for (double reach : new double[] {.18, .3, .5, .6}) {
            for (double error : new double[] {0, .2, .35}) {
                for (float inward : new float[] {0, 90, 180, 270}) {
                    var lying = fill(reach, 3, error, inward);
                    for (int i = 0; i < lying.size(); i++)
                        for (int j = i + 1; j < lying.size(); j++)
                            assertTrue(lying.get(i).to(lying.get(j)) >= TreasureSpots.APART, "reach " + reach + " error " + error);
                }
            }
        }
    }

    @Test
    void aStandWhoseEveryLandingIsTakenOrBareHasNoDirection() {
        assertNull(TreasureSpots.direction(REST, .18, 90f, List.of(REST), p -> true));
        assertNull(TreasureSpots.direction(REST, .18, 90f, List.of(), p -> false));
    }

    @Test
    void theNextStandIsFreeWhenTheRestSpotIsCrowded() {
        var lying = List.of(REST.plus(new Point(-.18, 0)));
        var stands = TreasureSpots.stands(REST, 90f);
        assertNull(TreasureSpots.direction(stands.get(0), .18, 90f, lying, p -> true));
        assertNotNull(TreasureSpots.direction(stands.get(1), .18, 90f, lying, p -> true));
    }

    @Test
    void onlyFloorLandingsAreChosen() {
        // Floor only on the doorway side: the other directions are skipped, not the whole stand.
        var dir = TreasureSpots.direction(REST, .4, 90f, List.of(), p -> p.x() < REST.x() - .3);
        assertNotNull(dir);
        assertTrue(dir.x() < 0);
    }
}
