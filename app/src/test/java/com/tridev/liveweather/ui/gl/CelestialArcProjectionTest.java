package com.tridev.liveweather.ui.gl;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CelestialArcProjectionTest {
    @Test
    public void equinoxTransitRunsFromEastEdgeThroughTopCenterToWestEdge() {
        float[] latitudes = {0f, 28.61f, -34f, 65f};
        for (float latitude : latitudes) {
            var rise = CelestialArcProjection.project(0, 90, latitude);
            var transit = CelestialArcProjection.project(90 - Math.abs(latitude),
                    latitude < 0 ? 0 : 180, latitude);
            var set = CelestialArcProjection.project(0, 270, latitude);
            assertEquals(0.022f, rise.x, 0.0001f);
            assertEquals(0.5f, transit.x, 0.0001f);
            assertEquals(0.978f, set.x, 0.0001f);
            assertEquals(rise.y, set.y, 0.0001f);
            assertTrue(transit.y < 0.10f);
        }
    }

    @Test
    public void belowHorizonAndPolarCoordinatesStayFinite() {
        var below = CelestialArcProjection.project(-26, 79, 28.61);
        var polar = CelestialArcProjection.project(14, 180, 90);
        assertTrue(below.y > 0.49f);
        assertTrue(polar.x >= 0f && polar.x <= 1f);
        assertTrue(polar.y >= 0f && polar.y <= 1f);
    }
}
