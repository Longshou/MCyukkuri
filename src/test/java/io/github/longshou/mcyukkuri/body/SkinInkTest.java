package io.github.longshou.mcyukkuri.body;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class SkinInkTest {
    private static final Path PICTURES = Path.of("src/main/resources/assets/mcyukkuri", SkinInk.TEXTURE_DIR, "red_bean");
    private final WoundSurface mesh = WoundSurface.get("reimu");

    private SkinInk.Decal crack(int severity) {
        var tear = SqueezeMarks.pickTearSites(mesh, new io.github.longshou.mcyukkuri.pose.SqueezeDeform.State(
                io.github.longshou.mcyukkuri.pose.SqueezeDeform.Mode.CLAMP, 1, 0, 0), SqueezeMarks.frameFor(mesh), false, 3).getFirst();
        var site = tear.site();
        return SkinInk.crack(mesh, new BodyWound(new UUID(0, 1), WoundKind.TEAR, site.triangle(), site.u(), site.v(), severity, 1, 0, 0, severity,
                WoundShape.CUT, BodyWound.minPoints(severity), tear.crackAngle()));
    }

    @Test void everyGradeOfASplitHasItsPictureAndStandsUpright() {
        for (int severity = 1; severity <= 3; severity++) {
            var decal = crack(severity);
            assertTrue(Files.exists(PICTURES.resolve(decal.picture() + ".png")), decal.picture());
            assertTrue(decal.picture().startsWith("crack_" + severity));
            assertTrue(decal.plane().v.y > .8f, "the split runs down the skin");
            assertEquals(0, decal.from(0));
        }
    }

    @Test void theRunComesDownFromTheCornerAndTheMouthFillsFromBelow() {
        var decals = SkinInk.mouth(mesh, new Vector3f(0, 2.0034f, -5.2f));
        assertEquals(3, decals.size());
        for (var decal : decals) assertTrue(Files.exists(PICTURES.resolve(decal.picture() + ".png")), decal.picture());
        var run = decals.getFirst();
        assertTrue(run.from(0) < run.from(run.bands() - 1) && run.from(run.bands() - 1) <= 1);
        var pool = decals.getLast();
        assertTrue(pool.from(0) > pool.from(pool.bands() - 1) && pool.from(0) <= 1);
    }

    @Test void aCardCornerPastTheRoundingIsNotOnTheSkin() {
        float[] skin = {0, 0, -5, 0, 0, 0, 0, -1, 0, 4, -5, 0, 0, 0, 0, -1, 4, 0, -5, 0, 0, 0, 0, -1};
        assertTrue(SkinInk.onSkin(skin, 0, 3, new Vector3f(1, 1, -5.1f)));
        assertFalse(SkinInk.onSkin(skin, 0, 3, new Vector3f(1, 1, -5.6f)));
        assertFalse(SkinInk.onSkin(skin, 0, 3, new Vector3f(3, 3, -5)));
    }
}
