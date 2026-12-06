package com.tridev.liveweather.domain.scene;

import androidx.annotation.NonNull;

/**
 * Process-local cache of the latest authoritative current-condition values used only for
 * Auto Scene presentation resolution.
 *
 * The shared pipeline updates this state when a new resolved snapshot arrives. UI and
 * preference code can then re-resolve Auto after a variation/options change without
 * reading weather storage or performing work in the GL draw loop.
 */
public final class AutoSceneryContextState {

    private static volatile Conditions conditions;

    private static final class Conditions {
        final float cloud, rain, drizzle, snow, storm, fog, haze;
        final int hour, day;

        Conditions(float cloud, float rain, float drizzle, float snow, float storm,
                   float fog, float haze, int hour, int day) {
            this.cloud = cloud;
            this.rain = rain;
            this.drizzle = drizzle;
            this.snow = snow;
            this.storm = storm;
            this.fog = fog;
            this.haze = haze;
            this.hour = hour;
            this.day = day;
        }
    }

    private AutoSceneryContextState() {
    }

    public static void update(
            float cloud,
            float rain,
            float drizzle,
            float snow,
            float storm,
            float fog,
            float haze,
            int hour,
            int dayOfYear
    ) {
        conditions = new Conditions(cloud, rain, drizzle, snow, storm, fog, haze, hour, dayOfYear);
    }

    @NonNull
    public static SceneryMode resolve(int variant) {
        Conditions current = conditions;
        if (current == null) {
            return AutoSceneryPolicy.resolveNow(variant);
        }
        if (current.hour >= 0) {
            return AutoSceneryPolicy.resolveForCurrentTruth(
                    current.hour, current.day, variant, current.cloud, current.rain,
                    current.drizzle, current.snow, current.storm, current.fog, current.haze
            );
        }
        return AutoSceneryPolicy.resolveNowForCurrentTruth(
                variant, current.cloud, current.rain, current.drizzle, current.snow,
                current.storm, current.fog, current.haze
        );
    }
}
