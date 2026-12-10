package com.tridev.liveweather.ui.gl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.tridev.liveweather.data.remote.dto.WeatherResponse;

import java.time.Instant;

import org.junit.Test;

public class WallpaperCelestialPositionTest {
    private static final double LATITUDE = 25.4358;
    private static final double LONGITUDE = 81.8463;
    private static final long TIME = Instant.parse("2026-12-10T05:06:30Z").toEpochMilli();
    private final Gson gson = new Gson();

    @Test
    public void approvedSkySnapshotUsesObserverAndCurrentTime() {
        WeatherResponse weather = response(0, 0, 20_000);
        GlSceneSnapshot initial = compose(weather, LATITUDE, LONGITUDE, TIME);

        assertEquals(38.0f, initial.sunAltitude, 0.2f);
        assertEquals(27.2f, initial.moonAltitude, 0.2f);
        assertEquals(0.0137f, initial.moonIllumination, 0.001f);

        GlSceneSnapshot later = compose(weather, LATITUDE, LONGITUDE, TIME + 3_600_000L);
        GlSceneSnapshot fartherWest = compose(weather, LATITUDE, LONGITUDE - 20, TIME);
        assertTrue(later.sunX > initial.sunX);
        assertTrue(later.moonX > initial.moonX);
        assertTrue(fartherWest.sunX < initial.sunX);
        assertTrue(fartherWest.moonX < initial.moonX);
    }

    @Test
    public void rainAndFogChangeAtmosphereWithoutMovingEitherBody() {
        GlSceneSnapshot clear = compose(response(0, 0, 20_000), LATITUDE, LONGITUDE, TIME);
        GlSceneSnapshot rainy = compose(response(63, 95, 2_000), LATITUDE, LONGITUDE, TIME);

        assertEquals(clear.sunX, rainy.sunX, 0f);
        assertEquals(clear.sunY, rainy.sunY, 0f);
        assertEquals(clear.moonX, rainy.moonX, 0f);
        assertEquals(clear.moonY, rainy.moonY, 0f);
        assertTrue(rainy.cloudCover > clear.cloudCover);
        assertTrue(rainy.rainIntensity > clear.rainIntensity);
        assertTrue(rainy.visibilityFactor < clear.visibilityFactor);
    }

    private WeatherResponse response(int code, int cloudCover, int visibility) {
        return gson.fromJson("{\"elevation\":98,\"current\":{\"weather_code\":" + code
                + ",\"cloud_cover\":" + cloudCover + ",\"visibility\":" + visibility + "}}",
                WeatherResponse.class);
    }

    private static GlSceneSnapshot compose(WeatherResponse weather, double latitude,
            double longitude, long time) {
        return GlRealityAdapter.compose(weather, null, latitude, longitude, time, 0.5f);
    }
}
