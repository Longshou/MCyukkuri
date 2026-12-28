package io.github.longshou.mcyukkuri.settlement;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NewGroundTest {
    @Test void onlyHomesNearDestinationCountOrMayBeShared() {
        assertTrue(NewGround.onDestination(-656, 461, -664, 461));
        assertFalse(NewGround.onDestination(-712, 467, -664, 461), "old den 48 blocks away must not stretch new ground");
        assertFalse(NewGround.onDestination(-640, 461, -664, 461), "exactly minimum move distance (24) is excluded");

        assertFalse(NewGround.allowsSharedHome(true, false, -712, 467, -664, 461), "cannot share old den while moving");
        assertFalse(NewGround.allowsSharedHome(false, true, -712, 467, -664, 461), "cannot share old den while searching new site");
        assertTrue(NewGround.allowsSharedHome(false, true, -656, 461, -664, 461), "may share mate's new den on destination");
        assertTrue(NewGround.allowsSharedHome(false, false, -712, 467, -664, 461), "normal sharing outside migration");
    }

    @Test void newGroundAcceptsOnlyWithinEightBlocksOfMiddleAndValidHome() {
        assertTrue(NewGround.holds(-664, 461, -664, 461, -664, 461));
        assertFalse(NewGround.holds(-712, 467, -664, 461, -664, 461));
    }
}
