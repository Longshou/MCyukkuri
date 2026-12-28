package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.family.SterilizationSite.Site;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SterilizationSiteTest {
    private static final Vector3f REIMU_ROOT = new Vector3f(0f, 9.7f, -4.5f);
    private static final Vector3f REIMU_NAVEL = new Vector3f(0f, 1.8218f, -4.7848f);

    @Test void foreheadAndNavelPickDistinctSites() {
        assertEquals(Site.STALK, SterilizationSite.classifyHit(new Vector3f(0f, 8.8f, -4.2f), REIMU_ROOT, REIMU_NAVEL, true, -5.5f, 5.5f));
        assertEquals(Site.BELLY, SterilizationSite.classifyHit(new Vector3f(0f, 2.2f, -4.8f), REIMU_ROOT, REIMU_NAVEL, true, -5.5f, 5.5f));
        // Rear / anus and back crown must never match either sterilization site.
        assertEquals(Site.NONE, SterilizationSite.classifyHit(new Vector3f(0f, 2.2f, 4.8f), REIMU_ROOT, REIMU_NAVEL, true, -5.5f, 5.5f));
        assertEquals(Site.NONE, SterilizationSite.classifyHit(new Vector3f(0f, 8.5f, 4.0f), REIMU_ROOT, REIMU_NAVEL, true, -5.5f, 5.5f));
        assertEquals(Site.NONE, SterilizationSite.classifyHit(new Vector3f(0f, 9.4f, 0.5f), REIMU_ROOT, REIMU_NAVEL, true, -5.5f, 5.5f));
    }

    @Test void nonStalkSpeciesRejectForeheadAndKeepNavel() {
        assertEquals(Site.NONE, SterilizationSite.classifyHit(new Vector3f(0f, 8.8f, -4.2f), REIMU_ROOT, REIMU_NAVEL, false, -5.5f, 5.5f));
        assertEquals(Site.BELLY, SterilizationSite.classifyHit(new Vector3f(0f, 2.0f, -4.8f), REIMU_ROOT, REIMU_NAVEL, false, -5.5f, 5.5f));
    }

    @Test void rayFallbackPicksCrownRootAndRejectsRearApproach() {
        assertEquals(Site.STALK, SterilizationSite.classifyRay(
                new Vector3f(0f, 10.5f, -20f), new Vector3f(0f, -0.04f, 1f),
                REIMU_ROOT, REIMU_NAVEL, true, -5.5f, 5.5f, 9.6f));
        assertEquals(Site.NONE, SterilizationSite.classifyRay(
                new Vector3f(0f, 2.0f, 20f), new Vector3f(0f, 0f, -1f),
                REIMU_ROOT, REIMU_NAVEL, true, -5.5f, 5.5f, 9.6f));
        assertEquals(Site.NONE, SterilizationSite.classifyRay(
                new Vector3f(0f, 2.0f, 20f), new Vector3f(0f, 0f, -1f),
                REIMU_ROOT, REIMU_NAVEL, false, -5.5f, 5.5f, 9.6f));
    }

    @Test void houseScaleUsesItsOwnBounds() {
        var root = new Vector3f(0f, 3.7f, -1.55f);
        var navel = new Vector3f(0f, 0.7f, -1.8f);
        assertEquals(Site.BELLY, SterilizationSite.classifyHit(new Vector3f(0f, 0.8f, -1.8f), root, navel, false, -2.0f, 2.0f));
        assertEquals(Site.NONE, SterilizationSite.classifyHit(new Vector3f(0f, 0.8f, 1.8f), root, navel, false, -2.0f, 2.0f));
    }
}
