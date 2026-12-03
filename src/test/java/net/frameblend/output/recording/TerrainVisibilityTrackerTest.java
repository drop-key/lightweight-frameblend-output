package net.frameblend.output.recording;

import org.junit.Test;
import static org.junit.Assert.*;

public class TerrainVisibilityTrackerTest {
    @Test public void rendererWithoutVanillaVisibilityEvidenceMustUseFullRender() {
        var tracker = new TerrainVisibilityTracker(); tracker.reset();
        assertFalse(tracker.canReuse());
    }
    @Test public void fullyVisibleTerrainCanBeShared() {
        var tracker = new TerrainVisibilityTracker(); tracker.reset();
        tracker.observe(1); tracker.observe(1);
        assertTrue(tracker.canReuse());
    }
    @Test public void anyFadingOrInvalidVisibilityRejectsTheWholeFrame() {
        for (float value : new float[]{0, .99f, 1.01f, Float.NaN, Float.POSITIVE_INFINITY}) {
            var tracker = new TerrainVisibilityTracker(); tracker.reset();
            tracker.observe(1); tracker.observe(value); tracker.observe(1);
            assertFalse(tracker.canReuse());
        }
    }
    @Test public void evidenceDoesNotCarryIntoTheNextFrame() {
        var tracker = new TerrainVisibilityTracker(); tracker.reset(); tracker.observe(1);
        assertTrue(tracker.canReuse()); tracker.reset(); assertFalse(tracker.canReuse());
    }
}
