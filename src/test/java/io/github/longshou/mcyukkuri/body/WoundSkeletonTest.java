package io.github.longshou.mcyukkuri.body;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.pose.PresentationModels;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;

/** The wound data of a body and its motions are exported by different families; loaded with another skeleton the game stops
 *  the first time such a body is hurt or relieves itself. */
class WoundSkeletonTest {
    @Test void everyBodyWithWoundDataLoadsOnTheSkeletonOfItsMotions() {
        var ids = new ArrayList<String>();
        PresentationModels.each("motion_corrections", (model, in) -> {
            in.skipValue();
            if (WoundSurface.class.getResource("/assets/mcyukkuri/yukkuri_wounds/" + model + ".json.gz") != null) ids.add(model);
        });
        assertTrue(ids.size() >= 20, () -> "bodies found: " + ids);
        for (var id : ids) assertDoesNotThrow(() -> WoundSurface.get(id), id);
    }
}
