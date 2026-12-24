package io.github.longshou.mcyukkuri.motor.geom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class BodyShapeTest {
    @Test void aPlaceOnTheStandardBodyIsItselfOnEveryBodyOfThatShape() {
        for (var id : List.of("reimu", "marisa_sparse", "reimu_wasa", "remilia"))
            assertEquals(new Vec(5.2, 8.2, 4), BodyShape.of(id).at(5.2, 8.2, 4), id);
    }

    @Test void onAnotherShapeItLiesAtTheSamePlaceOfThatBody() {
        for (var id : List.of("reimu_bean", "house_marisa")) {
            var shape = BodyShape.of(id);
            var crown = shape.at(6.4, 9.6, 5.9);
            assertEquals(shape.halfWidth(), crown.x(), 1e-6, id);
            assertEquals(shape.height(), crown.y(), 1e-6, id);
            assertEquals(shape.back(), crown.z(), 1e-6, id);
            assertEquals(-shape.front(), shape.at(0, 0, -4.83).z(), 1e-6, id);
        }
    }

    @Test void aLockCountsOnlyWhereOneHangsFromTheReachingChain() {
        assertTrue(BodyShape.of("marisa").rightLock());
        assertTrue(BodyShape.of("reimu_wasa").leftLock());
        assertFalse(BodyShape.of("reimu_bean").rightLock());
        assertTrue(BodyShape.of("marisa_bean").rightLock());
        assertFalse(BodyShape.of("marisa_bean").leftLock());
    }
}
