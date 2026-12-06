package com.tridev.liveweather.ui.gl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.tridev.liveweather.data.remote.dto.AirQualityResponse;
import com.tridev.liveweather.data.remote.dto.WeatherResponse;
import com.tridev.liveweather.domain.SkyRealityState;
import com.tridev.liveweather.domain.scene.CloudPresenceState;
import com.tridev.liveweather.domain.scene.DynamicRealityComposer;
import com.tridev.liveweather.domain.scene.SceneState;
import com.tridev.liveweather.domain.scene.SeasonalEnvironmentPolicy;
import com.tridev.liveweather.domain.scene.ThermalEnvironmentPolicy;

/**
 * Converts the existing shared reality engine into GPU uniforms.
 *
 * Sun/Moon positions, lunar phase and astronomical star visibility remain authoritative outputs
 * of the shared reality engines. Stage 13 calibrates only renderer-facing Sun visibility and world
 * exposure with observed/modelled solar irradiance; weather truth and celestial position stay intact.
 */
public final class GlRealityAdapter {

    private static final double TWO_PI = Math.PI * 2d;

    private GlRealityAdapter() {
    }

    @NonNull
    public static GlSceneSnapshot compose(
            @NonNull WeatherResponse weather,
            @Nullable AirQualityResponse airQuality,
            double latitude,
            double longitude,
            long epochMillis,
            float parallaxOffset
    ) {
        SceneState state = DynamicRealityComposer.compose(
                weather,
                airQuality,
                latitude,
                longitude,
                epochMillis
        );
        SkyRealityState sky = state.getSky();
        CloudPresenceState clouds = state.getCloudPresence();
        SkyGradientProfile skyProfile = SkyGradientProfile.resolve(state);

        float parallax = clamp(parallaxOffset, 0f, 1f);
        float sunX = celestialX(sky.getSunAzimuth(), parallax);
        float sunY = celestialY(sky.getSunAltitude());
        float moonX = celestialX(sky.getMoonAzimuth(), parallax);
        float moonY = celestialY(sky.getMoonAltitude());

        double resolvedStarVisibility = clamp(
                (sky.getStarVisibilityPercent() / 100d)
                        * AtmosphereLightPolicy.starGate(sky.getSunAltitude())
                        * (1d - state.getAirHazeIntensity() * 0.45d),
                0d,
                1d
        );
        float gpuStarVisibility = resolvedStarVisibility <= 0d
                ? 0f
                : clamp01((float) Math.pow(resolvedStarVisibility, 0.38d));

        WeatherResponse.CurrentWeather current = weather.getCurrent();
        float observerLatitudeRadians = (float) Math.toRadians(clamp(latitude, -89.9d, 89.9d));
        float localSiderealRadians = (float) resolveLocalSiderealRadians(epochMillis, longitude);
        float liveThermalBias = ThermalEnvironmentPolicy.resolve(current);
        float thermalBias = SeasonalEnvironmentPolicy.applyToThermal(
                liveThermalBias,
                latitude,
                epochMillis
        );
        float environmentalMoisture = VegetationMaterialPolicy.resolveAtmosphericMoisture(current);
        float snowDepthMeters = resolveSnowDepthMeters(current);
        float surfaceTemperatureC = resolveSurfaceTemperatureC(current);
        float windDirectionRadians = (float) Math.toRadians(state.getWindDirectionDegrees());

        SolarIrradianceRealityPolicy.State solar = SolarIrradianceRealityPolicy.resolve(
                current,
                sky.getSunAltitude()
        );
        float calibratedSunVisibility = clamp01((float) (
                state.getSunVisibility() * solar.getDirectionalVisibilityFactor()
        ));

        /*
         * R11 world-light contract remains intact. Stage 13 adds bounded solar calibration so
         * bright/dark overcast and hazy sunlight respond to incoming radiation rather than cloud
         * percentage alone. Missing solar observations are exactly neutral.
         */
        float worldSceneLight = clamp01((float) WorldLightingController.resolveSceneLight(
                state.getSceneLight(),
                sky.getSunAltitude(),
                calibratedSunVisibility,
                clouds.getCloudAmount(),
                clouds.getDensity(),
                clouds.getMidLayer(),
                clouds.getNearLayer(),
                clouds.getStormCeiling(),
                clouds.getBrightness(),
                state.getStormIntensity(),
                state.getFogIntensity(),
                state.getAirHazeIntensity(),
                solar.getGlobalLightFactor(),
                solar.getDirectLightFactor(),
                solar.getDiffuseFraction(),
                solar.hasObservation(),
                state.getWindStrength(),
                windDirectionRadians,
                epochMillis
        ));

        GlSceneSnapshot snapshot = new GlSceneSnapshot(
                skyProfile.topR,
                skyProfile.topG,
                skyProfile.topB,
                skyProfile.midR,
                skyProfile.midG,
                skyProfile.midB,
                skyProfile.horizonR,
                skyProfile.horizonG,
                skyProfile.horizonB,
                sunX,
                sunY,
                calibratedSunVisibility,
                (float) sky.getSunAltitude(),
                moonX,
                moonY,
                clamp01((float) state.getMoonVisibility()),
                clamp01((float) (sky.getMoonIlluminationPercent() / 100d)),
                (float) Math.toRadians(normalizeDegrees(sky.getMoonPhaseAngleDegrees())),
                (float) sky.getMoonAltitude(),
                gpuStarVisibility,
                observerLatitudeRadians,
                localSiderealRadians,
                clamp01((float) clouds.getCloudAmount()),
                clamp01((float) clouds.getDensity()),
                clamp01((float) clouds.getFarLayer()),
                clamp01((float) clouds.getMidLayer()),
                clamp01((float) clouds.getNearLayer()),
                clamp01((float) clouds.getStormCeiling()),
                clamp01((float) clouds.getBrightness()),
                clamp01((float) state.getRainIntensity()),
                clamp01((float) state.getDrizzleIntensity()),
                clamp01((float) state.getSnowIntensity()),
                clamp01((float) state.getFogIntensity()),
                clamp01((float) state.getStormIntensity()),
                clamp01((float) state.getAirHazeIntensity()),
                clamp01((float) state.getWindStrength()),
                windDirectionRadians,
                worldSceneLight,
                thermalBias,
                environmentalMoisture,
                snowDepthMeters,
                surfaceTemperatureC,
                clamp01((float) state.getVisibilityFactor()),
                parallax
        );
        Integer code = state.getCondition().getWeatherCode();
        if (code != null) {
            if (code == 56 || code == 57 || code == 66 || code == 67) {
                snapshot.iceIntensity = clamp01(0.25f + Math.max(snapshot.rainIntensity, snapshot.drizzleIntensity));
            } else if (code == 96 || code == 99) {
                snapshot.hailIntensity = code == 99 ? 0.82f : 0.46f;
            } else if (code == 77) {
                snapshot.snowGrainIntensity = Math.max(0.25f, snapshot.snowIntensity);
            }
        }
        snapshot.moonLightRotationRadians = moonLightRotation(sky);
        java.time.ZonedDateTime localTime = java.time.Instant.ofEpochMilli(epochMillis)
                .atZone(weatherZone(weather.getTimezone()));
        snapshot.localHour = localTime.getHour();
        snapshot.localDayOfYear = localTime.getDayOfYear();
        return snapshot;
    }

    private static float resolveSnowDepthMeters(@Nullable WeatherResponse.CurrentWeather current) {
        if (current == null || current.getSnowDepth() == null) return -1f;
        return Math.max(0f, current.getSnowDepth().floatValue());
    }

    /** Older cached payloads fall back to current air temperature instead of inventing a season. */
    private static float resolveSurfaceTemperatureC(@Nullable WeatherResponse.CurrentWeather current) {
        if (current == null) return 0f;
        if (current.getSoilTemperature0cm() != null) {
            return current.getSoilTemperature0cm().floatValue();
        }
        if (current.getTemperature2m() != null) {
            return current.getTemperature2m().floatValue();
        }
        return 0f;
    }

    /** Greenwich mean sidereal time + observer longitude, normalized to 0..2π. */
    private static double resolveLocalSiderealRadians(long epochMillis, double longitudeDegrees) {
        double julianDate = epochMillis / 86_400_000d + 2_440_587.5d;
        double daysSinceJ2000 = julianDate - 2_451_545.0d;
        double gmstDegrees = 280.46061837d + 360.98564736629d * daysSinceJ2000;
        double localDegrees = normalizeDegrees(gmstDegrees + longitudeDegrees);
        double radians = Math.toRadians(localDegrees) % TWO_PI;
        return radians < 0d ? radians + TWO_PI : radians;
    }

    private static java.time.ZoneId weatherZone(@Nullable String name) {
        if (name != null) {
            try {
                return java.time.ZoneId.of(name);
            } catch (java.time.DateTimeException ignored) {
                // A missing or malformed provider zone cannot shift the real ephemeris.
            }
        }
        return java.time.ZoneOffset.UTC;
    }

    private static float moonLightRotation(SkyRealityState sky) {
        double moonAlt = Math.toRadians(sky.getMoonAltitude());
        double sunAlt = Math.toRadians(sky.getSunAltitude());
        double deltaAz = Math.toRadians(sky.getSunAzimuth() - sky.getMoonAzimuth());
        double right = Math.cos(sunAlt) * Math.sin(deltaAz);
        double up = Math.cos(moonAlt) * Math.sin(sunAlt)
                - Math.sin(moonAlt) * Math.cos(sunAlt) * Math.cos(deltaAz);
        return (float) Math.atan2(-up, right);
    }

    private static float celestialX(double azimuth, float parallaxOffset) {
        double normalized = normalizeDegrees(azimuth);
        float x = (float) (normalized / 360d);
        x += (parallaxOffset - 0.5f) * 0.026f;
        x %= 1f;
        return x < 0f ? x + 1f : x;
    }

    private static float celestialY(double altitude) {
        double normalized = clamp(altitude, -7d, 90d);
        return (float) (0.52d - normalized * 0.0051d);
    }

    private static double normalizeDegrees(double degrees) {
        double value = degrees % 360d;
        return value < 0d ? value + 360d : value;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float clamp01(float value) {
        return Math.max(0f, Math.min(1f, value));
    }
}
